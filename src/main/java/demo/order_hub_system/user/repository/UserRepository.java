package demo.order_hub_system.user.repository;

import demo.order_hub_system.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 사용자 DB 접근을 담당하는 Repository 인터페이스
 *
 * JpaRepository<User, Long> 상속으로 기본 CRUD 메서드 자동 제공:
 *   - save(entity)       : INSERT / UPDATE
 *   - findById(id)       : SELECT WHERE id = ?
 *   - findAll()          : SELECT * FROM users
 *   - delete(entity)     : DELETE
 *   - count()            : SELECT COUNT(*)
 *   - existsById(id)     : SELECT EXISTS(...)
 *   등 수십 가지 메서드 자동 제공
 *
 * Spring Data JPA의 메서드 이름 규칙 (쿼리 메서드):
 *   findBy{필드명}       → WHERE 필드명 = ?
 *   existsBy{필드명}     → SELECT EXISTS(WHERE 필드명 = ?)
 *   countBy{필드명}      → SELECT COUNT(*) WHERE 필드명 = ?
 *   → 메서드 이름만 정의하면 JPA가 구현 코드를 자동 생성
 */
public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * 사용자명으로 사용자 조회
     * Optional<User> : 결과가 없을 수도 있음을 명시 → NullPointerException 방지
     * 생성되는 SQL: SELECT * FROM users WHERE username = ?
     */
    Optional<User> findByUsername(String username);

    /**
     * 사용자명 중복 확인 (회원가입 시 사용)
     * 생성되는 SQL: SELECT EXISTS(SELECT 1 FROM users WHERE username = ?)
     */
    boolean existsByUsername(String username);

    /**
     * 이메일 중복 확인 (회원가입 시 사용)
     * 생성되는 SQL: SELECT EXISTS(SELECT 1 FROM users WHERE email = ?)
     */
    boolean existsByEmail(String email);

    // ---- login-lockout-20261108: 로그인 실패 기록용 UPDATE ----------------------------------------------
    // 이유: "읽고 +1 하고 저장"하면 동시 요청이 서로의 증가분을 덮어써서 병렬로 비밀번호를 시도하면 제한을 넘길 수 있다.
    //   DB가 한 문장으로 증가시키게 해 행 잠금으로 직렬화한다. clearAutomatically: 이후 조회가 영속성 컨텍스트의
    //   옛 값이 아니라 갱신된 값을 보게 한다.

    /** 잠금 시간이 지난 계정의 실패 횟수와 잠금을 초기화 (잠금 해제 후 첫 실패가 1회부터 다시 세어지게 함) */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update User u set u.failedLoginAttempts = 0, u.lockedUntil = null "
            + "where u.username = :username and u.lockedUntil is not null and u.lockedUntil <= :now")
    int clearExpiredLock(@Param("username") String username, @Param("now") LocalDateTime now);

    /** 실패 횟수를 DB에서 원자적으로 +1 (없는 아이디면 0행 갱신 - 아무 일도 일어나지 않음) */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update User u set u.failedLoginAttempts = u.failedLoginAttempts + 1 where u.username = :username")
    int incrementFailedAttempts(@Param("username") String username);

    /** 실패 횟수가 한도 이상이고 아직 잠기지 않았다면 잠금 시각을 설정 (조건과 갱신을 한 문장으로) */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update User u set u.lockedUntil = :until "
            + "where u.username = :username and u.failedLoginAttempts >= :max and u.lockedUntil is null")
    int lockIfExceeded(@Param("username") String username, @Param("max") int max,
                       @Param("until") LocalDateTime until);

    /** 로그인 성공 시 실패 기록 초기화. 바뀔 것이 없는 계정은 UPDATE를 건너뛰어 매 로그인마다 쓰기가 생기지 않게 함 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update User u set u.failedLoginAttempts = 0, u.lockedUntil = null "
            + "where u.username = :username and (u.failedLoginAttempts > 0 or u.lockedUntil is not null)")
    int resetFailures(@Param("username") String username);
}
