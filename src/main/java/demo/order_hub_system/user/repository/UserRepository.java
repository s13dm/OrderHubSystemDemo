package demo.order_hub_system.user.repository;

import demo.order_hub_system.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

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
}
