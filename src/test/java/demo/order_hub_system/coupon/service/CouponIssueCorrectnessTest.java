package demo.order_hub_system.coupon.service;

import demo.order_hub_system.common.exception.DuplicateResourceException;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.common.db.NoConnectionLeakExtension;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * coupon-lock-contention-20261229: 쿠폰 발급이 "방식(락/원자적 UPDATE)과 상관없이" 정합성을 지키는지 검증한다 (가설 H4).
 *
 * 검증 내용 (issueLegacy / issueScoped / issue 세 방식 모두 같은 기대값):
 *   1. 수량 5장에 20명이 동시에 요청하면 정확히 5명만 발급받고, 나머지는 "소진" 예외를 받는다 (초과 발급 없음)
 *   2. 같은 사용자가 동시에 두 번 요청하면 1건만 발급되고, 졌던 쪽의 수량 증가는 롤백되어 issued_count가 1이다
 *   3. 없는 쿠폰은 "찾을 수 없음" 예외
 *
 * 진짜 스레드가 필요한 이유: 수량 검사와 증가 사이의 틈은 한 스레드로 순서대로 호출하면 재현되지 않는다.
 * @Transactional을 테스트에 붙이지 않는다(의도적): 붙이면 스레드들이 하나의 트랜잭션을 못 보고, 커밋도 일어나지 않는다.
 */
// connection-leak-20261229: 각 테스트가 끝난 뒤 반환되지 않은 커넥션이 없는지 검사 (쿠폰 발급이 커넥션을 새지 않음을 보장)
@ExtendWith(NoConnectionLeakExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CouponIssueCorrectnessTest {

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
    }

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
        // 정리가 빠지면 다른 테스트가 아니라 여기서 바로 실패하게 한다
        assertThat(fixture.couponCount()).isEqualTo(couponsBefore);
        assertThat(fixture.issueCount()).isEqualTo(issuesBefore);
        assertThat(fixture.userCount()).isEqualTo(usersBefore);
    }

    private void issueBy(String strategy, long couponId, long userId) {
        switch (strategy) {
            case "legacy" -> couponService.issueLegacy(couponId, userId);
            case "scoped" -> couponService.issueScoped(couponId, userId);
            default -> couponService.issue(couponId, userId);
        }
    }

    /** 모든 작업을 같은 순간에 출발시켜 결과(성공/예외)를 모은다 */
    private List<Object> runConcurrently(List<Callable<Object>> jobs) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(jobs.size());
        CountDownLatch ready = new CountDownLatch(jobs.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> job : jobs) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        return job.call();
                    } catch (Throwable t) {
                        return t;
                    }
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> f : futures) results.add(f.get(30, TimeUnit.SECONDS));
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @ParameterizedTest(name = "{0}: 수량 5장에 20명이 동시에 요청하면 정확히 5명만 발급받는다")
    @ValueSource(strings = {"legacy", "scoped", "atomic"})
    void concurrentRequests_neverIssueMoreThanTotal(String strategy) throws Exception {
        long couponId = fixture.createCoupon("limited", 5);
        List<Long> users = fixture.createUsers(20);

        List<Callable<Object>> jobs = new ArrayList<>();
        for (Long userId : users) {
            jobs.add(() -> {
                issueBy(strategy, couponId, userId);
                return "ok";
            });
        }
        List<Object> results = runConcurrently(jobs);

        long success = results.stream().filter("ok"::equals).count();
        long soldOut = results.stream().filter(r -> r instanceof IllegalStateException).count();
        assertThat(success).as("발급 성공 수").isEqualTo(5);
        assertThat(soldOut).as("소진 예외 수 (그 외 예외가 섞이면 안 됨: %s)", results).isEqualTo(15);
        assertThat(fixture.issuedCountOf(couponId)).isEqualTo(5);
        assertThat(fixture.issueRowsOf(couponId)).isEqualTo(5);
    }

    @ParameterizedTest(name = "{0}: 같은 사용자가 동시에 두 번 요청하면 1건만 발급되고 증가는 롤백된다")
    @ValueSource(strings = {"legacy", "scoped", "atomic"})
    void sameUserTwiceAtOnce_issuesOnlyOnce(String strategy) throws Exception {
        long couponId = fixture.createCoupon("once", 10);
        long userId = fixture.createUsers(1).get(0);

        List<Object> results = runConcurrently(List.of(
                () -> { issueBy(strategy, couponId, userId); return "ok"; },
                () -> { issueBy(strategy, couponId, userId); return "ok"; }));

        assertThat(results.stream().filter("ok"::equals).count()).as("결과: %s", results).isEqualTo(1);
        assertThat(results.stream().filter(r -> r instanceof DuplicateResourceException).count()).isEqualTo(1);
        assertThat(fixture.issuedCountOf(couponId)).as("진 쪽의 수량 증가가 롤백되어야 함").isEqualTo(1);
        assertThat(fixture.issueRowsOf(couponId)).isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}: 없는 쿠폰은 찾을 수 없음 예외")
    @ValueSource(strings = {"legacy", "scoped", "atomic"})
    void unknownCoupon_throwsNotFound(String strategy) {
        long userId = fixture.createUsers(1).get(0);
        assertThatThrownBy(() -> issueBy(strategy, -1L, userId)).isInstanceOf(ResourceNotFoundException.class);
    }
}
