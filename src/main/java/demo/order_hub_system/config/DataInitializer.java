package demo.order_hub_system.config;

import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) {
        if (userRepository.existsByUsername("admin")) {
            log.info("초기 데이터가 이미 존재합니다. 건너뜁니다.");
            return;
        }

        User admin = User.builder()
                .username("admin")
                .password(passwordEncoder.encode("admin123"))
                .email("admin@orderhub.com")
                .role(User.Role.ADMIN)
                .build();

        User user = User.builder()
                .username("user1")
                .password(passwordEncoder.encode("user123"))
                .email("user1@orderhub.com")
                .role(User.Role.USER)
                .build();

        userRepository.save(admin);
        userRepository.save(user);

        log.info("초기 데이터 생성 완료 - admin(admin123), user1(user123)");
    }
}
