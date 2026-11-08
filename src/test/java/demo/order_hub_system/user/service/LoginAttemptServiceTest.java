package demo.order_hub_system.user.service;

import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * login-lockout-20261108: 로그인 실패 기록/잠금 서비스 검증
 *
 * 검증 내용: 5회 연속 실패 시 15분 잠금, 4회까지는 잠기지 않음, 성공하면 초기화,
 * 잠금 시간이 지난 뒤 첫 실패는 1회부터 다시 셈, 없는 아이디는 조용히 무시.
 * 동시 요청에서 횟수가 유실되지 않는지는 LoginAttemptConcurrencyTest가 따로 검증한다.
 */
@SpringBootTest
@Transactional
class LoginAttemptServiceTest {

    @Autowired
    private LoginAttemptService loginAttemptService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private EntityManager em;

    private User newUser(String username) {
        return userRepository.save(User.builder()
                .username(username).password("hashed").email(username + "@test.com")
                .role(User.Role.USER).build());
    }

    /** 벌크 UPDATE는 영속성 컨텍스트를 거치지 않으므로, DB에 반영된 값을 새로 읽어 확인한다 */
    private User reload(String username) {
        em.flush();
        em.clear();
        return userRepository.findByUsername(username).orElseThrow();
    }

    private void fail(String username, int times) {
        for (int i = 0; i < times; i++) {
            loginAttemptService.recordFailure(username);
        }
    }

    @Test
    @DisplayName("4회 실패까지는 잠기지 않는다")
    void fourFailures_notLocked() {
        newUser("lock_svc_4");

        fail("lock_svc_4", 4);

        User user = reload("lock_svc_4");
        assertThat(user.getFailedLoginAttempts()).isEqualTo(4);
        assertThat(user.getLockedUntil()).isNull();
        assertThat(user.isLocked()).isFalse();
    }

    @Test
    @DisplayName("5회 연속 실패하면 15분 동안 잠긴다")
    void fiveFailures_lockedForFifteenMinutes() {
        newUser("lock_svc_5");
        LocalDateTime before = LocalDateTime.now();

        fail("lock_svc_5", 5);

        User user = reload("lock_svc_5");
        assertThat(user.isLocked()).isTrue();
        assertThat(user.getLockedUntil())
                .isAfter(before.plusMinutes(14))
                .isBefore(LocalDateTime.now().plusMinutes(16));
    }

    @Test
    @DisplayName("로그인에 성공하면 실패 횟수가 초기화된다")
    void success_resetsFailures() {
        newUser("lock_svc_reset");
        fail("lock_svc_reset", 3);

        loginAttemptService.recordSuccess("lock_svc_reset");

        assertThat(reload("lock_svc_reset").getFailedLoginAttempts()).isZero();
    }

    @Test
    @DisplayName("잠금 시간이 지난 뒤의 첫 실패는 1회부터 다시 센다 (곧바로 재잠금되지 않음)")
    void failureAfterLockExpired_countsFromOne() {
        User user = newUser("lock_svc_expired");
        user.setFailedLoginAttempts(5);
        user.setLockedUntil(LocalDateTime.now().minusMinutes(1)); // 이미 만료된 잠금
        userRepository.saveAndFlush(user);

        loginAttemptService.recordFailure("lock_svc_expired");

        User after = reload("lock_svc_expired");
        assertThat(after.getFailedLoginAttempts()).isEqualTo(1);
        assertThat(after.getLockedUntil()).isNull();
        assertThat(after.isLocked()).isFalse();
    }

    @Test
    @DisplayName("존재하지 않는 아이디의 실패 기록은 예외 없이 무시된다")
    void unknownUsername_ignored() {
        assertThatCode(() -> loginAttemptService.recordFailure("nobody_here")).doesNotThrowAnyException();
        assertThatCode(() -> loginAttemptService.recordSuccess("nobody_here")).doesNotThrowAnyException();
    }
}
