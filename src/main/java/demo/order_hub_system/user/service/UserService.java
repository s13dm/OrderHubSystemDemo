package demo.order_hub_system.user.service;

import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.common.exception.DuplicateResourceException;
import demo.order_hub_system.user.dto.RegisterRequest;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 사용자 관련 비즈니스 로직을 담당하는 서비스 클래스
 *
 * UserDetailsService 인터페이스 구현:
 *   - Spring Security의 인증 과정에서 사용자 정보를 로드하는 표준 인터페이스
 *   - loadUserByUsername() 메서드를 구현하면 Security가 로그인 시 자동으로 호출
 *   - DaoAuthenticationProvider 에 이 서비스를 등록하면 DB 기반 인증이 동작
 *
 * @Service : 비즈니스 로직 계층의 Bean 선언 (@Component의 특수화)
 */
@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder; // SecurityConfig 에서 등록한 BCryptPasswordEncoder

    /**
     * Spring Security가 로그인 시 자동으로 호출하는 메서드
     *
     * 동작 흐름:
     *   1. 사용자가 로그인 폼에서 username + password 입력
     *   2. DaoAuthenticationProvider 가 이 메서드 호출하여 DB에서 사용자 조회
     *   3. 반환된 UserDetails의 password와 입력한 password를 BCrypt로 비교
     *   4. 일치하면 인증 성공 → SecurityContextHolder에 인증 정보 저장
     *
     * @param username 로그인 폼에서 입력한 사용자명
     * @return Spring Security가 사용하는 UserDetails 객체
     * @throws UsernameNotFoundException 해당 사용자명이 DB에 없을 때
     */
    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // DB에서 사용자 조회 (없으면 UsernameNotFoundException 발생)
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("사용자를 찾을 수 없습니다: " + username));

        // Spring Security의 User 객체로 변환하여 반환
        // roles("USER") → 내부적으로 "ROLE_USER" 형태로 저장됨
        return org.springframework.security.core.userdetails.User.builder()
                .username(user.getUsername())
                .password(user.getPassword())   // 이미 BCrypt 해시된 값
                .roles(user.getRole().name())   // "USER" → "ROLE_USER", "ADMIN" → "ROLE_ADMIN"
                // login-lockout-20261108: 잠긴 계정은 비밀번호 검사 전에 LockedException으로 차단됨
                .accountLocked(user.isLocked())
                .build();
    }

    /**
     * 회원가입 처리
     *
     * @Transactional : 메서드 전체를 하나의 DB 트랜잭션으로 처리
     *   - 중간에 예외 발생 시 모든 변경사항 롤백
     *   - 정상 완료 시 커밋
     *
     * @param request 회원가입 폼/API에서 받은 데이터
     * @return 저장된 User (API가 201 응답 본문을 만들 때 사용. 반환값을 무시하는 기존 호출(화면용 컨트롤러)은 그대로 동작한다)
     * @throws DuplicateResourceException 중복 아이디/이메일
     * @throws IllegalArgumentException   비밀번호 불일치
     */
    @Transactional
    public User register(RegisterRequest request) {
        // 아이디 중복 검사
        if (userRepository.existsByUsername(request.getUsername())) {
            // 수정 전: IllegalArgumentException(400) → 수정 후: DuplicateResourceException(409, 현재 데이터와 충돌). (참고: study/study_20260927_2.md "에러 응답을 어떻게 설계할까")
            throw new DuplicateResourceException("이미 사용 중인 아이디입니다");
        }
        // 이메일 중복 검사
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new DuplicateResourceException("이미 사용 중인 이메일입니다");
        }
        // 비밀번호 일치 여부 확인
        if (!request.getPassword().equals(request.getConfirmPassword())) {
            throw new IllegalArgumentException("비밀번호가 일치하지 않습니다");
        }

        // User 엔티티 생성 (Builder 패턴)
        User user = User.builder()
                .username(request.getUsername())
                .password(passwordEncoder.encode(request.getPassword())) // 비밀번호 해시화
                .email(request.getEmail())
                .role(User.Role.USER) // 회원가입은 항상 USER 권한으로 시작
                .build();

        // DB에 저장 (JPA가 INSERT 쿼리 실행)
        return userRepository.save(user); // 수정 전: void(반환 없음) → API 응답에 쓰려고 저장된 엔티티를 반환
    }

    /**
     * username으로 사용자 조회 (API의 "현재 로그인 사용자 정보" 응답 등에 사용)
     *
     * loadUserByUsername()과 별도로 둔 이유:
     *   loadUserByUsername()은 Spring Security 인증용이라 UserDetails(비밀번호 해시 포함)를 반환하고
     *   못 찾으면 UsernameNotFoundException을 던진다. 여기서는 email 등 화면/API에 필요한 필드가 든
     *   User 엔티티가 필요하고, 못 찾으면 API에서 404로 변환되는 ResourceNotFoundException이어야 한다.
     *
     * @throws ResourceNotFoundException 해당 사용자명이 DB에 없을 때 (예: 로그인 후 계정이 삭제된 경우)
     */
    public User getUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("사용자를 찾을 수 없습니다"));
    }

    /**
     * 모든 사용자 목록 조회 (관리 기능에서 활용 가능)
     */
    public List<User> findAll() {
        return userRepository.findAll();
    }
}
