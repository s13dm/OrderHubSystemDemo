package demo.order_hub_system.user.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.ColumnDefault;
import java.time.LocalDateTime;

/**
 * 사용자 정보를 담는 JPA 엔티티 클래스
 *
 * JPA 엔티티란?
 *   - DB 테이블과 1:1로 매핑되는 Java 클래스
 *   - 각 필드가 테이블의 컬럼에 대응됨
 *   - JPA가 이 클래스를 보고 DDL(CREATE TABLE ...)을 자동 생성 가능
 *
 * Lombok 어노테이션 설명:
 *   @Getter          : 모든 필드의 getter 메서드 자동 생성
 *   @Setter          : 모든 필드의 setter 메서드 자동 생성
 *   @NoArgsConstructor : 기본 생성자(파라미터 없는) 자동 생성 - JPA 필수
 *   @AllArgsConstructor: 모든 필드를 파라미터로 받는 생성자 자동 생성
 *   @Builder         : 빌더 패턴 코드 자동 생성
 *                      → User.builder().username("...").build() 형태로 생성 가능
 */
@Entity                  // 이 클래스가 JPA 엔티티임을 선언
@Table(name = "users")   // 매핑될 DB 테이블 이름 지정 ('user'는 MySQL 예약어라 'users' 사용)
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class User {

    /**
     * 기본키(Primary Key) 설정
     * @GeneratedValue(strategy = GenerationType.IDENTITY)
     *   - DB의 AUTO_INCREMENT 기능을 사용
     *   - INSERT 후 DB가 자동으로 id 값을 채워줌
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * nullable = false : DB에서 NOT NULL 제약
     * unique = true    : UNIQUE 제약 (중복 아이디 방지)
     * length = 50      : VARCHAR(50) 으로 컬럼 생성
     */
    @Column(nullable = false, unique = true, length = 50)
    private String username;

    // 비밀번호는 BCrypt 해시값이 저장됨 (평문 절대 저장 금지)
    // BCrypt 해시 길이가 60자이므로 기본 255로 충분
    @Column(nullable = false)
    private String password;

    @Column(nullable = false, unique = true, length = 100)
    private String email;

    /**
     * Enum 타입 컬럼 설정
     * @Enumerated(EnumType.STRING)
     *   - DB에 숫자(0,1) 대신 문자열("USER","ADMIN") 로 저장
     *   - EnumType.ORDINAL(숫자)은 enum 순서 변경 시 데이터 오염 위험이 있어 지양
     * length = 20 : VARCHAR(20) - "USER", "ADMIN" 저장에 충분
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    /**
     * updatable = false : 최초 INSERT 시에만 값이 설정되고, 이후 UPDATE 시 제외됨
     * → createdAt은 한번 저장되면 변경되지 않음을 DB 레벨에서 보장
     */
    @Column(updatable = false)
    private LocalDateTime createdAt;

    // login-lockout-20261108: 로그인 연속 실패 횟수. 재시작/다중 서버에서도 유지되도록 메모리가 아닌 DB에 저장.
    //   @ColumnDefault("0"): 기존 행이 있는 테이블에 NOT NULL 컬럼을 추가해도 실패하지 않게 기본값을 DDL에 포함
    @Column(nullable = false)
    @ColumnDefault("0")
    private int failedLoginAttempts;

    // login-lockout-20261108: 이 시각 전까지 로그인 불가. null이면 잠기지 않음
    private LocalDateTime lockedUntil;

    // login-lockout-20261108: 현재 잠금 상태인지. 만료 시각이 지났으면 DB 값이 남아 있어도 잠긴 것이 아님
    public boolean isLocked() {
        return lockedUntil != null && lockedUntil.isAfter(LocalDateTime.now());
    }

    /**
     * JPA 라이프사이클 콜백 - INSERT 직전에 자동 호출
     * 생성 시각을 자동으로 채워줌 (개발자가 직접 설정할 필요 없음)
     */
    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }

    /**
     * 사용자 권한을 나타내는 내부 enum
     * Spring Security의 역할(Role) 체계와 연동됨
     * → "ROLE_USER", "ROLE_ADMIN" 형태로 Security에 전달됨
     */
    public enum Role {
        USER,   // 일반 사용자 - 본인 주문만 조회/등록/취소
        ADMIN   // 관리자 - 모든 주문 조회, 상태 변경 가능
    }
}
