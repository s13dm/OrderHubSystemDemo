package demo.order_hub_system.coupon.service;

import demo.order_hub_system.common.db.NoConnectionLeakExtension;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * coupon-lock-contention-20261229: "FOR UPDATE 락을 쥔 채 느린 쿼리를 돌리면 동시 요청이 한 줄로 선다"는 장애를 재현하고,
 * 두 가지 개선이 각각 얼마나 효과가 있는지 숫자로 비교한다 (가설 H1~H3, process/process_coupon-lock-contention-improvement.md).
 *
 * 무엇을 하나:
 *   - 쌓인 발급 이력(쿠폰 400 × 사용자 300 = 12만 행)을 깔아 풀스캔 중복 검사가 실제로 느려지게 한다
 *   - 수량은 넉넉하게(모두 성공해야 함) 두고, 새 사용자 8명이 같은 쿠폰에 동시에 요청한다 → 순수한 "락 경합" 시간을 잰다
 *   - 세 방식(legacy / scoped / atomic)의 전체 소요 시간을 같은 조건에서 비교한다
 *
 * 통과 기준(상대 비교, 기계 속도에 덜 민감하게):
 *   - 느린 쿼리를 쥔 legacy 대비 scoped(쿼리만 수정)가 훨씬 빠르다 (H2)
 *   - atomic(락 구조 변경)은 legacy보다 훨씬 빠르다 (H3)
 *   - 어느 방식이든 8명 모두 정상 발급되고 issued_count가 8이다 (H4)
 * 절대 시간은 측정 결과를 문서에 남기는 용도로 출력만 한다.
 */
// connection-leak-20261229: 각 테스트가 끝난 뒤 반환되지 않은 커넥션이 없는지 검사 (쿠폰 발급이 커넥션을 새지 않음을 보장)
@ExtendWith(NoConnectionLeakExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CouponLockContentionTest {

    private static final int CONTENDERS = 8;

    @Autowired
    private CouponService couponService;
    @Autowired
    private JdbcTemplate jdbc;

    private CouponFixture fixture;
    private long couponsBefore, issuesBefore, usersBefore;

    @BeforeEach
    void setUp() {
        fixture = new CouponFixture(jdbc);
        couponsBefore = fixture.couponCount();
        issuesBefore = fixture.issueCount();
        usersBefore = fixture.userCount();
        fixture.seedHistory(400, 300);
    }

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
        assertThat(fixture.couponCount()).isEqualTo(couponsBefore);
        assertThat(fixture.issueCount()).isEqualTo(issuesBefore);
        assertThat(fixture.userCount()).isEqualTo(usersBefore);
    }

    /** 한 방식으로 CONTENDERS명이 동시에 요청했을 때의 전체 소요 시간(ms). 모두 성공해야 한다 */
    private long measure(String label, BiConsumer<Long, Long> issue) throws Exception {
        long couponId = fixture.createCoupon("race-" + label, 1000);
        List<Long> users = fixture.createUsers(CONTENDERS);
        ExecutorService pool = Executors.newFixedThreadPool(CONTENDERS);
        CountDownLatch ready = new CountDownLatch(CONTENDERS);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Long>> futures = new ArrayList<>();
            for (Long userId : users) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    long t0 = System.nanoTime();
                    issue.accept(couponId, userId);
                    return (System.nanoTime() - t0) / 1_000_000;
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            long start = System.nanoTime();
            go.countDown();
            List<Long> latencies = new ArrayList<>();
            for (Future<Long> f : futures) latencies.add(f.get(60, TimeUnit.SECONDS)); // 예외면 여기서 테스트 실패
            long total = (System.nanoTime() - start) / 1_000_000;

            assertThat(fixture.issuedCountOf(couponId)).as(label + " issued_count").isEqualTo(CONTENDERS);
            assertThat(fixture.issueRowsOf(couponId)).as(label + " 발급 행").isEqualTo(CONTENDERS);
            latencies.sort(Long::compare);
            System.out.printf("[coupon-lock] %-7s total %5d ms | per-request latency min %d / median %d / max %d ms%n",
                    label, total, latencies.get(0), latencies.get(latencies.size() / 2), latencies.get(latencies.size() - 1));
            return total;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("락을 쥔 채 느린 쿼리를 돌리는 방식은 느리고, 쿼리 수정과 원자적 UPDATE로 갈수록 빨라진다")
    void slowQueryUnderLock_serializesRequests_andImprovementsHelp() throws Exception {
        // 워밍업: 첫 호출의 클래스 로딩/JIT 시간이 비교를 흐리지 않도록 방식마다 한 번씩 먼저 호출
        long warmCoupon = fixture.createCoupon("warm", 1000);
        List<Long> warmUsers = fixture.createUsers(3);
        couponService.issueLegacy(warmCoupon, warmUsers.get(0));
        couponService.issueScoped(warmCoupon, warmUsers.get(1));
        couponService.issue(warmCoupon, warmUsers.get(2));

        long legacy = measure("legacy", couponService::issueLegacy);
        long scoped = measure("scoped", couponService::issueScoped);
        long atomic = measure("atomic", couponService::issue);

        System.out.printf("[coupon-lock] SUMMARY legacy=%dms scoped=%dms atomic=%dms%n", legacy, scoped, atomic);
        assertThat(scoped).as("쿼리만 고쳐도 legacy보다 빨라야 한다 (H2)").isLessThan(legacy / 2);
        assertThat(atomic).as("원자적 UPDATE는 legacy보다 훨씬 빨라야 한다 (H3)").isLessThan(legacy / 2);
    }
}
