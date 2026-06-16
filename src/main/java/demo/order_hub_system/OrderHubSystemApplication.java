package demo.order_hub_system;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * OrderHub 시스템의 진입점(Entry Point)
 *
 * @SpringBootApplication 은 아래 3가지 어노테이션을 합친 것:
 *   - @Configuration      : 이 클래스가 Spring 설정 클래스임을 선언
 *   - @EnableAutoConfiguration : 클래스패스 기반으로 Spring Boot 자동 설정 활성화
 *                                (예: JPA, Security, Thymeleaf 자동 설정)
 *   - @ComponentScan      : 현재 패키지 하위의 @Component, @Service, @Repository,
 *                           @Controller 등을 자동으로 스캔해서 Bean으로 등록
 */
@SpringBootApplication
public class OrderHubSystemApplication {

    public static void main(String[] args) {
        // Spring IoC 컨테이너를 생성하고 애플리케이션을 구동
        // 내장 Tomcat 서버가 함께 시작되며, application.yaml에 설정된 포트로 요청을 수신
        SpringApplication.run(OrderHubSystemApplication.class, args);
    }
}
