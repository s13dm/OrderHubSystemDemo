package demo.order_hub_system.config;

import demo.order_hub_system.product.entity.Product;
import demo.order_hub_system.product.repository.ProductRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 애플리케이션 최초 실행 시 초기 데이터를 DB에 삽입하는 클래스
 *
 * CommandLineRunner 인터페이스:
 *   - Spring 컨텍스트가 완전히 로드된 후 run() 메서드를 자동으로 호출
 *   - 주로 초기 데이터 세팅, 캐시 워밍업 등에 사용
 *
 * 생성되는 계정:
 *   - admin / admin123 (ADMIN 권한)
 *   - user1 / user123  (USER 권한)
 *
 * 중복 실행 방지: admin 계정이 이미 있으면 아무것도 하지 않음
 */
@Slf4j                   // Lombok - log 변수 자동 생성 (SLF4J 기반 로거)
@Component               // Spring Bean 으로 등록 (ComponentScan 대상)
@RequiredArgsConstructor // final 필드 생성자 자동 생성 (의존성 주입)
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder; // BCryptPasswordEncoder (SecurityConfig에서 등록)
    private final ProductRepository productRepository; // 초기 상품(재고) 데이터 생성용

    /**
     * Spring Boot 구동 완료 후 자동 실행
     *
     * @param args main() 메서드에 전달된 커맨드라인 인수 (사용 안 함)
     */
    @Override
    public void run(String... args) {
        // admin 계정 존재 여부 확인 → 이미 있으면 초기화 불필요
        if (userRepository.existsByUsername("admin")) {
            log.info("초기 데이터가 이미 존재합니다. 건너뜁니다.");
            return;
        }

        // 관리자 계정 생성
        // Builder 패턴: Lombok @Builder 가 생성해주는 체이닝 방식 객체 생성
        User admin = User.builder()
                .username("admin")
                .password(passwordEncoder.encode("admin123")) // 평문을 BCrypt 해시로 변환
                .email("admin@orderhub.com")
                .role(User.Role.ADMIN)
                .build();

        // 일반 유저 계정 생성
        User user = User.builder()
                .username("user1")
                .password(passwordEncoder.encode("user123"))
                .email("user1@orderhub.com")
                .role(User.Role.USER)
                .build();

        // DB 저장 (JPA가 INSERT 쿼리 자동 실행)
        userRepository.save(admin);
        userRepository.save(user);

        // 초기 상품(재고) 데이터 생성 - 주문 등록 화면에서 선택할 상품이 있어야 하므로 몇 개 시드로 넣어둠
        productRepository.save(Product.builder()
                .name("무선 키보드").price(new BigDecimal("45000")).stockQuantity(50).build());
        productRepository.save(Product.builder()
                .name("무선 마우스").price(new BigDecimal("25000")).stockQuantity(80).build());
        productRepository.save(Product.builder()
                .name("27인치 모니터").price(new BigDecimal("320000")).stockQuantity(15).build());
        productRepository.save(Product.builder()
                .name("노트북 거치대").price(new BigDecimal("18000")).stockQuantity(0).build()); // 품절 상태 예시

        log.info("초기 데이터 생성 완료 - admin(admin123), user1(user123), 샘플 상품 4종");
    }
}
