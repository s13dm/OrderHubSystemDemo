package demo.order_hub_system.user.service;

import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * login-lockout-20261108: 동시에 들어온 로그인 실패가 유실 없이 모두 기록되는지 검증
 *
 * 이유: 실패 횟수를 "읽고 +1 해서 저장"하면 병렬 요청이 서로의 증가분을 덮어써서,
 * 공격자가 비밀번호를 동시에 여러 개 시도하면 잠금 한도를 넘겨 계속 시도할 수 있다.
 * DB에서 원자적으로 증가시키므로 20개 스레드가 동시에 실패해도 정확히 20이어야 한다.
 *
 * 트랜잭션을 걸지 않는 테스트다: 스레드마다 별도 트랜잭션으로 커밋되어야 실제 경합이 재현된다.
 * 대신 만든 사용자는 테스트 끝에 직접 지운다.
 */
@SpringBootTest
class LoginAttemptConcurrencyTest {

    private static final String USERNAME = "lock_concurrent_user";
    private static final int THREADS = 20;

    @Autowired
    private LoginAttemptService loginAttemptService;
    @Autowired
    private UserRepository userRepository;

    @AfterEach
    void cleanUp() {
        userRepository.findByUsername(USERNAME).ifPresent(userRepository::delete);
    }

    @Test
    @DisplayName("20개 스레드가 동시에 실패해도 횟수가 유실되지 않고 계정이 잠긴다")
    void concurrentFailures_areNotLost() throws Exception {
        userRepository.saveAndFlush(User.builder()
                .username(USERNAME).password("hashed").email(USERNAME + "@test.com")
                .role(User.Role.USER).build());

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(); // 모든 스레드가 준비된 뒤 동시에 출발
                loginAttemptService.recordFailure(USERNAME);
                return null;
            }));
        }
        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        User user = userRepository.findByUsername(USERNAME).orElseThrow();
        assertThat(user.getFailedLoginAttempts()).isEqualTo(THREADS);
        assertThat(user.isLocked()).isTrue();
    }
}
