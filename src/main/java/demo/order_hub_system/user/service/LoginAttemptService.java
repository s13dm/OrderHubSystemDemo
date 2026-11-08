package demo.order_hub_system.user.service;

import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * login-lockout-20261108: 로그인 연속 실패 기록과 계정 잠금
 *
 * 정책: 5회 연속 실패 시 15분 잠금 / 계정(아이디) 기준 / DB 저장.
 * 화면 폼과 JSON 로그인이 같은 AuthenticationProvider를 쓰므로 이 서비스는 그 한 곳에서만 호출된다.
 */
@Service
@RequiredArgsConstructor
public class LoginAttemptService {

    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;

    /** 잠금 안내 문구 - 화면과 API가 같은 문장을 쓰도록 한 곳에 둔다 */
    public static String lockedMessage() {
        return "로그인 시도가 너무 많아 계정이 잠겼습니다. " + LOCK_DURATION.toMinutes() + "분 후 다시 시도해 주세요";
    }

    /**
     * 로그인 실패 1회를 기록하고, 한도에 도달하면 잠근다.
     *
     * 세 단계가 모두 DB 한 문장짜리 UPDATE라 동시 요청이 와도 횟수가 유실되지 않는다.
     * @Transactional은 REQUIRED(기본): 로그인 경로(필터/컨트롤러)에는 바깥 트랜잭션이 없어 매번 독립적으로 커밋된다.
     *   (실패 예외가 던져져도 이 기록이 롤백되지 않게 하려면 바깥 트랜잭션이 없어야 한다)
     */
    @Transactional
    public void recordFailure(String username) {
        LocalDateTime now = LocalDateTime.now();
        // 1) 잠금 시간이 지난 계정은 먼저 0부터 다시 시작 - 안 하면 해제 직후 첫 실패에 곧바로 재잠금된다
        userRepository.clearExpiredLock(username, now);
        // 2) 실패 +1
        userRepository.incrementFailedAttempts(username);
        // 3) 한도 이상이면 잠금 시각 설정 (이미 잠긴 계정은 조건에서 제외되어 잠금이 연장되지 않음)
        userRepository.lockIfExceeded(username, MAX_FAILED_ATTEMPTS, now.plus(LOCK_DURATION));
    }

    /** 로그인 성공 시 실패 기록 초기화 - "연속" 실패만 세기 위함 */
    @Transactional
    public void recordSuccess(String username) {
        userRepository.resetFailures(username);
    }
}
