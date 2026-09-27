# 📘 Study 1 — OrderHubSystemDemo 핵심 문법 정리

> 이 프로젝트(`OrderHubSystemDemo`, Spring Boot 기반 주문 관리 시스템)의 소스코드에서
> 등장하는 **중요 프로그래밍 문법**을 복습용으로 정리한 노트입니다.
> 각 항목은 `개념 → 실제 코드 위치 → 왜 쓰는가` 순서로 구성했습니다.

---

## 📑 목차

1. [Java 언어 기본 문법](#1-java-언어-기본-문법)
2. [Lombok 어노테이션](#2-lombok-어노테이션)
3. [Spring Bean / 의존성 주입(DI)](#3-spring-bean--의존성-주입di)
4. [Spring MVC 웹 계층 문법](#4-spring-mvc-웹-계층-문법)
5. [JPA 엔티티 매핑](#5-jpa-엔티티-매핑)
6. [Spring Data JPA 쿼리 메서드](#6-spring-data-jpa-쿼리-메서드)
7. [Bean Validation (입력값 검증)](#7-bean-validation-입력값-검증)
8. [트랜잭션 처리](#8-트랜잭션-처리)
9. [Spring Security 설정 문법](#9-spring-security-설정-문법)
10. [PRG 패턴 & Flash Attribute](#10-prg-패턴--flash-attribute)
11. [Thymeleaf 템플릿 문법](#11-thymeleaf-템플릿-문법)
12. [예외 처리 패턴](#12-예외-처리-패턴)
13. [감사 로그(Audit Log) 패턴 — 주문 상태 변경 이력](#13-감사-로그audit-log-패턴--주문-상태-변경-이력)
14. [재고(Product) 도메인 연동 — 재고 관리 기능](#14-재고product-도메인-연동--재고-관리-기능)
15. [낙관적 락(@Version) 적용 + TDD 테스트 코드](#15-낙관적-락version-적용--tdd-테스트-코드)
16. [N+1 문제 해결 — @EntityGraph / JOIN FETCH](#16-n1-문제-해결--entitygraph--join-fetch)
17. [비관적 락(Pessimistic Lock) 적용 + 동시성 TDD 테스트](#17-비관적-락pessimistic-lock-적용--동시성-tdd-테스트)
18. [✅ 복습용 체크리스트](#18-복습용-체크리스트)

---

## 1. Java 언어 기본 문법

### 1-1. Enum (열거형) + 생성자/필드

`OrderStatus`, `User.Role` 처럼 **정해진 값만 허용**하고 싶을 때 사용. 각 상수마다 생성자로 부가 데이터(라벨)를 가질 수 있음.

```java
// order/entity/OrderStatus.java
public enum OrderStatus {
    PENDING("대기중"),
    PROCESSING("처리중"),
    COMPLETED("완료"),
    CANCELLED("취소");

    private final String label;

    OrderStatus(String label) {   // enum 전용 생성자 (항상 private)
        this.label = label;
    }

    public String getLabel() { return label; }
}
```

- 💡 **왜 쓰는가**: 문자열 `"PENDING"`을 직접 다루면 오타 위험 + 타입 안전성 없음. enum은 컴파일 시점에 값이 고정되어 안전하고, `values()`로 전체 목록을 순회할 수 있음(`OrderStatus.values()` → 상태 선택 select box에 활용).
- 클래스 내부에 enum을 선언(`User.Role`)하면 **내부(nested) enum**이 되어 `User.Role.ADMIN` 형태로 접근.

### 1-2. Optional<T>

```java
// UserRepository.java
Optional<User> findByUsername(String username);

// 사용하는 쪽 (OrderService.java)
private User findUser(String username) {
    return userRepository.findByUsername(username)
            .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다"));
}
```

- 결과가 없을 수도 있는 조회는 `null` 대신 `Optional`로 감싸서 반환 → `NullPointerException` 예방.
- `.orElseThrow(() -> ...)` : 값이 없으면 람다로 만든 예외를 던짐 (지연 생성이라 성능상 유리).

### 1-3. 람다식(Lambda) & Stream API

```java
// DashboardController.java
boolean isAdmin = userDetails.getAuthorities().stream()
        .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
```

- `.stream()` : 컬렉션을 스트림으로 변환
- `.anyMatch(조건)` : 하나라도 조건을 만족하면 `true` (단축 평가)
- `a -> a.getAuthority().equals(...)` : 람다식 — `(파라미터) -> 실행식` 형태로 함수형 인터페이스를 간결하게 구현

### 1-4. 가변인자(varargs)

```java
// DataInitializer.java
public void run(String... args) { ... }
```

- `String... args` = `String[] args`와 같지만 호출 시 인자 개수를 자유롭게 넘길 수 있음.

### 1-5. Builder 패턴 (메서드 체이닝)

```java
// OrderService.java
Order order = Order.builder()
        .user(user)
        .product(product)
        .productName(product.getName())   // 주문 시점 상품명 스냅샷
        .quantity(req.getQuantity())
        .price(product.getPrice())        // 서버가 조회한 실제 단가 (클라이언트 입력 X)
        .status(OrderStatus.PENDING)
        .build();
```

> 🔄 **최신 코드 기준으로 수정됨**: 예전에는 `req.getProductName()`/`req.getPrice()`처럼 요청 DTO 값을 그대로 저장했지만,
> 재고 관리 도입 후 상품은 `productId`로 선택하고, 가격 조작 취약점 수정 후 가격은 항상 `product.getPrice()`를 쓴다.
> (참고: `study/study_4.md` "가격 조작(Price Tampering) 취약점")

- 생성자에 파라미터를 여러 개 나열하는 대신, `.필드명(값)`을 체이닝하여 **어떤 값이 어떤 필드인지 가독성 있게** 객체를 생성.
- Lombok의 `@Builder`가 이 코드를 자동 생성해줌 (아래 2장 참고).

### 1-6. Map.of() (불변 컬렉션, Java 9+)

```java
// OrderService.java
return Map.of(
    "total",      orderRepository.count(),
    "pending",    orderRepository.countByStatus(OrderStatus.PENDING),
    "processing", orderRepository.countByStatus(OrderStatus.PROCESSING)
);
```

- 리터럴처럼 즉석에서 **읽기 전용 Map**을 생성 (최대 10개 key-value 쌍까지 지원). 이후 `put()` 호출 시 예외 발생.

### 1-7. try-catch 예외 처리 + 커스텀 메시지 전달

```java
// OrderController.java
try {
    orderService.updateStatus(id, status, userDetails.getUsername());
    redirectAttributes.addFlashAttribute("successMsg", "상태가 변경되었습니다");
} catch (AccessDeniedException e) {
    redirectAttributes.addFlashAttribute("errorMsg", e.getMessage());
}
```

---

## 2. Lombok 어노테이션

보일러플레이트(반복 코드)를 어노테이션 한 줄로 자동 생성해주는 라이브러리.

| 어노테이션 | 생성해주는 것 | 사용 예 |
|---|---|---|
| `@Getter` / `@Setter` | 모든 필드의 getter/setter | `Order`, `User` |
| `@NoArgsConstructor` | 파라미터 없는 기본 생성자 (**JPA 필수**) | `Order`, `User` |
| `@AllArgsConstructor` | 모든 필드를 받는 생성자 | `Order`, `User` |
| `@Builder` | 빌더 패턴 코드 (`X.builder()...build()`) | `Order`, `User` |
| `@Data` | `@Getter`+`@Setter`+`@ToString`+`@EqualsAndHashCode`+`@RequiredArgsConstructor` | DTO (`OrderCreateRequest`, `RegisterRequest`) |
| `@RequiredArgsConstructor` | `final` 필드만 받는 생성자 (**생성자 주입 DI**) | 모든 `@Service`/`@Controller` |
| `@Slf4j` | `log` 변수(SLF4J 로거) 자동 생성 | `DataInitializer` |

```java
// config/DataInitializer.java
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {
    private final UserRepository userRepository;   // final 필드 → 생성자 자동 생성 → DI
    ...
    log.info("초기 데이터 생성 완료 - admin(admin123), user1(user123)");
}
```

> 💡 **DTO는 `@Data`, 엔티티는 `@Getter @Setter` 조합을 따로 쓰는 이유**: `@Data`의 `@EqualsAndHashCode`/`@ToString`이 JPA 연관관계 필드(`@ManyToOne` 등)를 건드리면 **무한 루프/N+1 조회** 위험이 있어서 엔티티에는 필요한 것만 선별적으로 붙임.

---

## 3. Spring Bean / 의존성 주입(DI)

| 어노테이션 | 의미 |
|---|---|
| `@Component` | 범용 Spring Bean 등록 |
| `@Service` | 비즈니스 로직 계층 Bean (`@Component`의 특수화) |
| `@Repository` | (JpaRepository는 자동 적용) DB 접근 계층 |
| `@Controller` | View(HTML)를 반환하는 MVC 컨트롤러 |
| `@Configuration` | 설정 클래스 (Bean 정의 모음) |
| `@Bean` | 메서드가 반환하는 객체를 Spring 컨테이너에 등록 |

```java
// config/PasswordEncoderConfig.java
@Configuration
public class PasswordEncoderConfig {
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
```

### 생성자 주입(Constructor Injection) 패턴

```java
@Service
@RequiredArgsConstructor        // final 필드 생성자를 Lombok이 자동 생성
public class OrderService {
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    // → Spring이 이 생성자를 보고 두 Bean을 자동 주입
}
```

- 💡 **왜 필드 주입(`@Autowired` 필드)이 아닌 생성자 주입을 쓰는가**: 불변(`final`) 보장, 테스트 시 mock 주입 용이, 순환 참조를 컴파일 시점에 감지 가능.
- `SecurityConfig`의 주석에서 보듯, **순환 참조 방지**를 위해 `PasswordEncoder` Bean을 별도 클래스(`PasswordEncoderConfig`)로 분리한 것도 이 DI 원리 때문.

---

## 4. Spring MVC 웹 계층 문법

```java
// order/controller/OrderController.java
@Controller
@RequestMapping("/orders")     // 클래스 전체 URL 접두사
@RequiredArgsConstructor
public class OrderController {

    @GetMapping                // GET /orders
    public String list(@AuthenticationPrincipal UserDetails userDetails, Model model) { ... }

    @GetMapping("/{id}")       // GET /orders/5  → id=5
    public String detail(@PathVariable Long id, ...) { ... }

    @PostMapping("/{id}/status")
    public String updateStatus(@PathVariable Long id,
                                @RequestParam OrderStatus status,   // 폼 파라미터 → enum 자동 변환
                                ...) { ... }

    @PostMapping
    public String create(@Valid @ModelAttribute OrderCreateRequest orderCreateRequest,
                          BindingResult bindingResult,              // @Valid 바로 다음에 위치해야 함
                          ...) { ... }
}
```

| 요소 | 설명 |
|---|---|
| `@RequestMapping("/orders")` | 클래스 레벨 URL 접두사 |
| `@GetMapping` / `@PostMapping` | HTTP GET/POST 매핑 (`@RequestMapping(method=...)`의 축약형) |
| `@PathVariable` | URL 경로 `{id}` 값을 파라미터로 추출 |
| `@RequestParam` | 쿼리스트링/폼 파라미터 바인딩 (`required=false`로 선택적 처리 가능) |
| `@ModelAttribute` | 폼 데이터를 객체(DTO)에 자동 바인딩 |
| `@Valid` | Bean Validation 실행 트리거 |
| `BindingResult` | `@Valid` 검증 결과 보관 (반드시 `@Valid` 파라미터 **바로 뒤**에 선언) |
| `@AuthenticationPrincipal` | 현재 로그인 사용자(`UserDetails`)를 세션에서 주입 (DB 재조회 없음) |
| `Model` | 컨트롤러 → View(Thymeleaf)로 데이터 전달 (`model.addAttribute(key, value)`) |
| `RedirectAttributes` | 리다이렉트 시 1회성 데이터 전달 (Flash Attribute, 10장 참고) |

- 반환 문자열(`"order/list"`)은 `templates/order/list.html`을 가리키는 **View 이름** (Thymeleaf ViewResolver가 매핑).
- `"redirect:/orders"`처럼 `redirect:` 접두사를 붙이면 브라우저에 302 리다이렉트 응답.

---

## 5. JPA 엔티티 매핑

```java
// order/entity/Order.java
@Entity
@Table(name = "orders")               // 'order'는 SQL 예약어라 복수형 사용
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // DB AUTO_INCREMENT
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)     // N:1 관계, 지연 로딩
    @JoinColumn(name = "user_id", nullable = false)  // FK 컬럼명
    private User user;

    @Column(nullable = false, length = 200)
    private String productName;

    @Column(nullable = false, precision = 12, scale = 2)  // 총 12자리, 소수 2자리
    private BigDecimal price;

    @Enumerated(EnumType.STRING)           // enum을 문자열로 저장 ("PENDING" 등)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(updatable = false)             // 최초 INSERT만, 이후 UPDATE 제외
    private LocalDateTime createdAt;

    @PrePersist                            // INSERT 직전 자동 실행
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (status == null) status = OrderStatus.PENDING;
    }

    @PreUpdate                             // UPDATE 직전 자동 실행
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
```

| 어노테이션 | 역할 |
|---|---|
| `@Entity` / `@Table(name=...)` | 클래스 ↔ DB 테이블 매핑 |
| `@Id` / `@GeneratedValue` | 기본키 지정 (`IDENTITY` = DB auto-increment) |
| `@Column(nullable, unique, length, precision, scale)` | 컬럼 제약조건 |
| `@ManyToOne(fetch = LAZY)` + `@JoinColumn` | N:1 연관관계, FK 컬럼, 지연 로딩(실제 접근 시점에 SELECT) |
| `@Enumerated(EnumType.STRING)` | enum을 숫자(ORDINAL) 대신 문자열로 저장 → 순서 변경에 안전 |
| `@PrePersist` / `@PreUpdate` | JPA 라이프사이클 콜백 (저장/수정 직전 자동 실행) |

### BigDecimal을 쓰는 이유

```java
public BigDecimal getTotalPrice() {
    return price.multiply(BigDecimal.valueOf(quantity));
}
```

- `double`/`float`은 부동소수점 오차가 있어 **금액 계산에 절대 사용 금지**. `BigDecimal`은 정밀한 십진수 연산을 보장.
- `getTotalPrice()`처럼 DB 컬럼이 아닌 **계산해서만 제공하는 값**(Transient 값)도 엔티티 메서드로 정의 가능.

---

## 6. Spring Data JPA 쿼리 메서드

인터페이스 메서드 **이름 규칙**만으로 JPA가 SQL을 자동 생성.

```java
// order/repository/OrderRepository.java
public interface OrderRepository extends JpaRepository<Order, Long> {

    List<Order> findByUserOrderByCreatedAtDesc(User user);
    // → SELECT * FROM orders WHERE user_id = ? ORDER BY created_at DESC

    List<Order> findAllByOrderByCreatedAtDesc();
    // → SELECT * FROM orders ORDER BY created_at DESC

    long countByUser(User user);
    // → SELECT COUNT(*) FROM orders WHERE user_id = ?

    long countByUserAndStatus(User user, OrderStatus status);
    // → SELECT COUNT(*) FROM orders WHERE user_id = ? AND status = ?
}
```

| 접두사/키워드 | SQL 변환 |
|---|---|
| `findBy{필드}` | `WHERE 필드 = ?` |
| `findBy{필드1}And{필드2}` | `WHERE 필드1 = ? AND 필드2 = ?` |
| `findBy{필드}OrderBy{필드2}Desc` | `WHERE ... ORDER BY 필드2 DESC` |
| `countBy{필드}` | `SELECT COUNT(*) WHERE 필드 = ?` |
| `existsBy{필드}` | `SELECT EXISTS(...)` |

- `JpaRepository<Order, Long>` 상속만으로 `save()`, `findById()`, `findAll()`, `delete()`, `count()` 등 **기본 CRUD가 구현 없이 제공됨**.

---

## 7. Bean Validation (입력값 검증)

```java
// order/dto/OrderCreateRequest.java
@Data
public class OrderCreateRequest {

    @NotNull(message = "상품을 선택해주세요")        // 선택 값(id)은 @NotNull
    private Long productId;

    @NotNull(message = "수량을 입력해주세요")        // 문자열이 아닌 타입은 @NotNull
    @Min(value = 1, message = "수량은 1 이상이어야 합니다")
    private Integer quantity;

    @Size(max = 500, message = "비고는 500자 이하여야 합니다")  // 선택 입력 - 입력했을 때만 길이 제한
    private String orderNote;
    // ※ price 필드는 가격 조작 취약점 수정으로 제거됨 (study/study_4.md 참고)
}
```

```java
// user/dto/RegisterRequest.java
@Email(message = "올바른 이메일 형식이 아닙니다")
private String email;
```

| 어노테이션 | 검증 대상 | null | 빈 문자열 `""` | 공백 `" "` |
|---|---|---|---|---|
| `@NotNull` | 모든 타입 | 거부 | 통과 | 통과 |
| `@NotEmpty` | 문자열/컬렉션 | 거부 | 거부 | 통과 |
| `@NotBlank` | 문자열 전용 | 거부 | 거부 | 거부 |

- `@Valid` + `BindingResult`로 컨트롤러에서 **자동 검증 + 에러 수집** (4장 참고).
- Bean Validation으로 표현하기 어려운 규칙(예: 비밀번호=비밀번호확인 일치)은 **서비스 계층에서 직접 검증**:
  ```java
  // UserService.java
  if (!request.getPassword().equals(request.getConfirmPassword())) {
      throw new IllegalArgumentException("비밀번호가 일치하지 않습니다");
  }
  ```

---

## 8. 트랜잭션 처리

```java
// OrderService.java
@Transactional
public void updateStatus(Long id, OrderStatus status, String username) {
    ...
    Order order = orderRepository.findById(id).orElseThrow(...);
    order.setStatus(status);   // ← save() 호출 안 해도 UPDATE 실행됨!
}
```

- `@Transactional`이 붙은 메서드는 하나의 DB 트랜잭션으로 묶여, **중간에 예외 발생 시 전체 롤백**.
- **변경 감지(Dirty Checking)**: 트랜잭션 범위 안에서 영속 상태 엔티티의 필드를 setter로 바꾸면, 메서드 종료(커밋) 시 JPA가 변경분을 자동 감지해 `UPDATE` 쿼리를 실행 — `save()`를 명시적으로 호출할 필요가 없음.
- 조회 전용 메서드(`getOrdersForUser` 등)에는 `@Transactional`을 붙이지 않음(읽기에는 필수 아님, 필요시 `readOnly=true` 옵션 고려).

---

## 9. Spring Security 설정 문법

```java
// config/SecurityConfig.java
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .authenticationProvider(authenticationProvider())
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/auth/**", "/css/**", "/js/**", "/images/**").permitAll()
                .anyRequest().authenticated()
            )
            .formLogin(form -> form
                .loginPage("/auth/login")
                .loginProcessingUrl("/auth/login")
                .defaultSuccessUrl("/dashboard", true)
                .failureUrl("/auth/login?error=true")
                .permitAll()
            )
            .logout(logout -> logout
                .logoutUrl("/auth/logout")
                .logoutSuccessUrl("/auth/login?logout=true")
                .permitAll()
            );
        return http.build();
    }
}
```

- **람다 기반 DSL 체이닝**: `http.authorizeHttpRequests(auth -> auth. ... )` 형태 — 람다의 파라미터(`auth`, `form`, `logout`)는 각 설정 전용 빌더 객체.
- `UserDetailsService` 구현체(`UserService`)를 통해 DB 기반 인증을 연결 (`user/service/UserService.java`):
  ```java
  @Override
  public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
      User user = userRepository.findByUsername(username)
              .orElseThrow(() -> new UsernameNotFoundException("사용자를 찾을 수 없습니다: " + username));
      return org.springframework.security.core.userdetails.User.builder()
              .username(user.getUsername())
              .password(user.getPassword())
              .roles(user.getRole().name())   // "USER" → 내부적으로 "ROLE_USER"
              .build();
  }
  ```
- **순환 참조 회피**: `SecurityConfig`가 `PasswordEncoder`를 직접 `@Bean`으로 만들지 않고 `PasswordEncoderConfig`라는 별도 클래스에서 주입받는 이유 — `SecurityConfig → UserService → PasswordEncoder`로 이어지는 의존 사이클을 끊기 위함.

---

## 10. PRG 패턴 & Flash Attribute

**PRG(Post-Redirect-Get)**: POST 처리 후 반드시 `redirect:`로 응답 → 사용자가 새로고침해도 폼이 중복 제출되지 않음.

```java
@PostMapping
public String create(@Valid @ModelAttribute OrderCreateRequest orderCreateRequest,
                     BindingResult bindingResult,
                     RedirectAttributes redirectAttributes) {
    if (bindingResult.hasErrors()) {
        return "order/create";       // 검증 실패 → 폼 재렌더링 (redirect 아님, 입력값 유지 목적)
    }
    orderService.create(orderCreateRequest, ...);
    redirectAttributes.addFlashAttribute("successMsg", "주문이 등록되었습니다");
    return "redirect:/orders";       // 성공 → 리다이렉트 (PRG)
}
```

- `redirectAttributes.addFlashAttribute(key, value)` : 리다이렉트 **직후 요청 1번에만** 유효한 임시 데이터(세션에 잠깐 저장 후 자동 삭제) → 새로고침하면 메시지가 사라짐.
- 검증 실패 시에는 리다이렉트하지 않고 **같은 화면을 바로 반환**해야 `th:field`로 입력값이 유지됨.

---

## 11. Thymeleaf 템플릿 문법

`src/main/resources/templates/**/*.html` 에서 반복되는 핵심 문법.

```html
<html xmlns:th="http://www.thymeleaf.org"
      xmlns:sec="http://www.thymeleaf.org/extras/spring-security">

<!-- URL 생성 (컨텍스트 경로 자동 처리) -->
<a th:href="@{/orders/new}">+ 주문 등록</a>
<a th:href="@{/orders/{id}(id=${order.id})}">상세</a>   <!-- 경로 변수 치환 -->

<!-- 텍스트 출력 -->
<span th:text="${order.productName}"></span>

<!-- 조건부 렌더링 -->
<div th:if="${successMsg}" class="alert-success" th:text="${successMsg}"></div>
<table th:unless="${#lists.isEmpty(orders)}"> ... </table>

<!-- 반복문 -->
<tr th:each="order : ${orders}">
    <td th:text="${order.productName}"></td>
</tr>

<!-- 클래스 동적 추가 -->
<span th:classappend="'status-' + ${order.status.name()}" th:text="${order.status.label}"></span>

<!-- 유틸리티 객체 -->
${#lists.isEmpty(orders)}                                       <!-- 리스트 유틸 -->
${#numbers.formatDecimal(order.price, 1, 'COMMA', 0, 'POINT')}  <!-- 숫자 포맷: 1,000 -->
${#temporals.format(order.createdAt, 'yyyy-MM-dd HH:mm')}       <!-- 날짜 포맷 -->
${#strings.isEmpty(order.orderNote)}                             <!-- 문자열 유틸 -->

<!-- Spring Security 연동 (역할별 화면 분기) -->
<div class="action-card" sec:authorize="hasRole('ADMIN')"> ... </div>

<!-- select box 옵션 반복 + 현재값 선택 표시 -->
<select name="status">
    <option th:each="s : ${statuses}"
            th:value="${s.name()}"
            th:text="${s.label}"
            th:selected="${s == order.status}"></option>
</select>

<!-- 폼 action에 경로변수 바인딩 -->
<form th:action="@{/orders/{id}/status(id=${order.id})}" method="post"> ... </form>
```

| 속성 | 역할 |
|---|---|
| `th:href` / `th:action` | 링크/폼 URL (`@{...}` 문법으로 경로변수 치환) |
| `th:text` | 태그 내부 텍스트 삽입 |
| `th:if` / `th:unless` | 조건부 렌더링 (참/거짓) |
| `th:each` | 반복 렌더링 (`item : ${list}`) |
| `th:classappend` | 기존 class에 값 추가 |
| `th:value` / `th:selected` | `<option>` 값/선택 상태 |
| `sec:authorize` | 로그인 사용자의 권한(Role)에 따라 화면 요소 표시/숨김 |

---

## 12. 예외 처리 패턴

```java
// OrderService.java
public Order getOrder(Long id, String username) {
    User user = findUser(username);
    Order order = orderRepository.findById(id)
            .orElseThrow(() -> new IllegalArgumentException("주문을 찾을 수 없습니다"));

    if (user.getRole() != User.Role.ADMIN && !order.getUser().getId().equals(user.getId())) {
        throw new AccessDeniedException("접근 권한이 없습니다");
    }
    if (order.getStatus() == OrderStatus.COMPLETED) {
        throw new IllegalStateException("완료된 주문은 취소할 수 없습니다");
    }
    return order;
}
```

| 예외 타입 | 언제 사용 | 처리 위치 |
|---|---|---|
| `IllegalArgumentException` | 잘못된 인자(존재하지 않는 id 등) | 서비스 → 필요 시 컨트롤러에서 catch |
| `IllegalStateException` | 객체 상태상 불가능한 요청(완료 주문 취소 등) | 서비스 → 컨트롤러 catch |
| `AccessDeniedException` (Spring Security) | 권한 없는 접근 | Security가 자동 403 처리 or 컨트롤러에서 catch해 UX 개선 |
| `UsernameNotFoundException` | 로그인 시 사용자 없음 | Spring Security 인증 흐름 내부 처리 |

- 컨트롤러에서 `try { ... } catch (AccessDeniedException e) { redirectAttributes.addFlashAttribute("errorMsg", e.getMessage()); }` 패턴으로 **403 에러 페이지 대신 사용자 친화적 메시지**를 보여주는 것이 이 프로젝트의 일관된 전략.

---

## 13. 감사 로그(Audit Log) 패턴 — 주문 상태 변경 이력

주문 상태가 바뀔 때마다 **"언제·누가·어떤 상태에서 어떤 상태로"** 바꿨는지 별도 테이블에 쌓는 기능. 새 개념보다는 **앞서 배운 문법들을 조합해서 감사 로그(Audit Log)를 설계하는 패턴**이 핵심.

### 13-1. "최신 상태 1개"가 아니라 "이력 전체"를 별도 엔티티로 관리

```java
// order/entity/OrderStatusHistory.java
@Entity
@Table(name = "order_status_history")
public class OrderStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;                 // 어느 주문의 이력인가

    @Enumerated(EnumType.STRING)
    @Column(length = 20)                 // nullable = false 를 일부러 안 붙임!
    private OrderStatus fromStatus;      // 변경 전 상태 (최초 생성 시 null)

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus toStatus;        // 변경 후 상태 (항상 존재)

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by", nullable = false)
    private User changedBy;              // 누가 변경했는가

    @Column(nullable = false, updatable = false)
    private LocalDateTime changedAt;     // 언제 변경했는가

    @PrePersist
    protected void onCreate() { changedAt = LocalDateTime.now(); }
}
```

- 💡 **왜 `Order.status` 필드 하나로 안 끝내고 별도 테이블을 만드는가**: `Order.status`는 "현재 상태"만 알 수 있고 과거 이력은 덮어써져서 사라짐. 감사(audit)/이력 추적이 필요하면 **상태를 남기는 게 아니라 상태 "변경 사건" 자체를 하나의 로우(row)로 쌓는다** — 이 사고방식이 핵심.
- `fromStatus`만 `nullable = false`를 빼서 **"최초 생성"이라는 특수 케이스**(이전 상태가 없음)를 표현. 하나의 엔티티로 "생성"과 "상태변경"을 모두 표현할 수 있음.
- `Order`, `User` 두 개의 `@ManyToOne`을 동시에 가짐 — **한 엔티티가 여러 연관관계의 "교차점(intersection)"** 역할을 하는 흔한 패턴 (다대다 관계의 연결 테이블과 비슷한 결).

### 13-2. 여러 메서드에서 공통 저장 로직을 private 헬퍼로 추출

```java
// OrderService.java
@Transactional
public Order create(OrderCreateRequest req, String username) {
    ...
    Order saved = orderRepository.save(order);
    recordStatusHistory(saved, null, OrderStatus.PENDING, user);  // 생성 = 이력의 첫 기록
    return saved;
}

@Transactional
public void updateStatus(Long id, OrderStatus status, String username) {
    ...
    OrderStatus previousStatus = order.getStatus();
    order.setStatus(status);
    if (previousStatus != status) {                               // 실제 변경된 경우만!
        recordStatusHistory(order, previousStatus, status, user);
    }
}

@Transactional
public void cancel(Long id, String username) {
    ...
    OrderStatus previousStatus = order.getStatus();
    order.setStatus(OrderStatus.CANCELLED);
    recordStatusHistory(order, previousStatus, OrderStatus.CANCELLED, user);
}

// 3곳(create/updateStatus/cancel)에서 재사용하는 저장 헬퍼
private void recordStatusHistory(Order order, OrderStatus fromStatus, OrderStatus toStatus, User changedBy) {
    OrderStatusHistory history = OrderStatusHistory.builder()
            .order(order).fromStatus(fromStatus).toStatus(toStatus).changedBy(changedBy)
            .build();
    orderStatusHistoryRepository.save(history);
}
```

- 💡 **중복 저장 방지**: `updateStatus()`에서 `previousStatus != status`로 먼저 체크 — **관리자가 이미 PENDING인 주문을 다시 PENDING으로 "변경"해도** 의미 없는 이력이 쌓이지 않게 방어.
- 💡 **DRY(반복 금지) 원칙**: `create`/`updateStatus`/`cancel` 세 곳 모두 "이력 한 줄 저장"이 필요하지만, 로직 자체는 하나의 `private` 메서드로 뽑아서 중복 제거.

### 13-3. 기존 권한 검사 메서드를 재사용해서 새 조회 기능 만들기

```java
// 이미 있던 getOrder()를 그대로 활용 - 주문과 이력을 한 번에 묶어 반환
@Transactional(readOnly = true)
public OrderDetail getOrderDetail(Long id, String username) {
    Order order = getOrder(id, username);  // "본인 것 or ADMIN"인지 여기서 이미 검증됨
    List<OrderStatusHistory> statusHistory =
            orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order);
    return new OrderDetail(order, statusHistory);   // record: 주문 + 이력을 담는 조회 결과
}
```

> 🔄 **최신 코드 기준으로 수정됨**: 예전에는 `getStatusHistory()`를 따로 두고 컨트롤러가 `getOrder()`와 두 번 호출했다.
> 그러면 권한 검사·사용자 조회가 두 번 일어나고 두 호출이 서로 다른 트랜잭션이 된다.
> 지금은 `getOrderDetail()` 하나가 **한 트랜잭션 안에서** 주문과 이력을 함께 조회한다.
> (참고: `study/study_20260927.md` "OrderService 리팩터링")

- 💡 새 기능(이력 조회)을 만들 때 권한 검사 코드를 또 짜지 않고, **이미 검증된 조회 메서드(`getOrder`)를 내부적으로 호출**해서 재사용 — 같은 검증 로직이 여러 군데 흩어지는 것을 방지.

### 13-4. Thymeleaf `th:block` — 화면에 안 남는 "그룹 태그"

```html
<!-- ❌ <template> 태그는 브라우저가 기본적으로 내용을 렌더링하지 않음 (버그) -->
<template th:if="${h.fromStatus != null}"> ... </template>

<!-- ✅ th:block: 조건에 따라 여러 요소를 묶되, 최종 HTML에는 태그 자체가 남지 않음 -->
<th:block th:if="${h.fromStatus != null}">
    <span class="status-badge" th:classappend="'status-' + ${h.fromStatus.name()}" th:text="${h.fromStatus.label}"></span>
    <span>→</span>
</th:block>
<span class="status-badge" th:classappend="'status-' + ${h.toStatus.name()}" th:text="${h.toStatus.label}"></span>
```

- `<div th:if="...">`처럼 조건부 렌더링을 하고 싶은데 **감쌀 실제 태그(div, span 등)가 필요 없을 때** `th:block`을 사용. 렌더링 결과 HTML에는 `th:block` 자체가 남지 않고 내부 태그들만 출력됨.
- ⚠️ **실수 포인트**: HTML5의 `<template>` 태그는 "즉시 렌더링되지 않는 콘텐츠 틀"이라 브라우저가 기본적으로 화면에 그리지 않음(JS로 복제해야 보임). Thymeleaf의 그룹핑 용도로 쓰면 조건이 참이어도 **아무것도 안 보이는 버그**가 됨 — `th:block`과 헷갈리지 말 것.

### 13-5. 전체 데이터 흐름 요약

```
[주문 등록/상태변경/취소]
    OrderController → OrderService (권한 검사 + 상태 변경)
        → order.setStatus(...)                 // 변경 감지로 UPDATE
        → recordStatusHistory(...)              // 이력 INSERT (별도 테이블)

[주문 상세 조회]
    OrderController.detail()
        → orderService.getOrderDetail(id, username)    // 권한 검사 1회 + 주문 + 이력(최신순)을 한 트랜잭션에서 조회
        → model.addAttribute("order", detail.order())
        → model.addAttribute("statusHistory", detail.statusHistory())
        → detail.html 에서 th:each 로 타임라인 렌더링
```

---

## 14. 재고(Product) 도메인 연동 — 재고 관리 기능

주문 시 상품명을 자유 텍스트로 입력하던 방식에서, **실재하는 `Product`(상품 마스터)를 선택하고 재고를 검증·차감**하는 방식으로 바꾼 기능. 새 도메인(`product` 패키지)을 하나 더 추가하고, 기존 `order` 도메인과 연결하는 과정에서 나온 문법/구조를 정리.

### 14-1. 엔티티가 스스로 검증하는 도메인 메서드 (setter가 아닌 "의미 있는 메서드")

```java
// product/entity/Product.java
@Entity
@Table(name = "products")
public class Product {

    @Column(nullable = false)
    private Integer stockQuantity;

    /**
     * 재고 차감 - 재고보다 많은 수량을 차감하려 하면 예외를 던짐
     */
    public void decreaseStock(int quantity) {
        if (this.stockQuantity < quantity) {
            throw new IllegalStateException(
                    "재고가 부족합니다 (상품: " + this.name + ", 현재 재고: " + this.stockQuantity + "개)");
        }
        this.stockQuantity -= quantity;
    }

    public void increaseStock(int quantity) {
        this.stockQuantity += quantity;
    }
}
```

- 기존 `Order.setStatus(status)`처럼 Lombok `@Setter`로 아무 값이나 넣을 수 있게 하지 않고, `decreaseStock(int quantity)`라는 **의미가 담긴 메서드**를 새로 만들어서 그 안에서 검증까지 함께 수행.
- 💡 **왜 서비스(`ProductService`)가 아니라 엔티티(`Product`)에 이 로직을 두는가**: "재고는 음수가 될 수 없다"는 규칙은 `Product`가 가진 데이터(`stockQuantity`) 자체에 대한 규칙이기 때문. 엔티티 스스로 이 규칙을 지키게 하면, 앞으로 누가 재고를 건드리는 코드를 새로 짜더라도 `decreaseStock()`을 통하지 않고는 재고를 깨뜨릴 방법이 없음.

### 14-2. 서비스 계층에서는 엔티티 메서드를 "호출"만 함

```java
// product/service/ProductService.java
@Transactional
public void decreaseStock(Long productId, int quantity) {
    Product product = getProduct(productId);
    product.decreaseStock(quantity); // 검증+차감을 엔티티에 위임, 변경 감지로 UPDATE 자동 실행
}
```

- 서비스는 "누가 호출했는지, 어떤 트랜잭션 범위인지"만 신경 쓰고, **"재고가 부족하면 안 된다"는 판단 자체는 엔티티가 처리**. 서비스와 엔티티의 책임이 명확히 나뉨.

### 14-3. 서로 다른 도메인(Service)끼리 연결하기 — 의존 방향

```java
// order/service/OrderService.java
@Service
@RequiredArgsConstructor
public class OrderService {
    private final OrderRepository orderRepository;
    private final ProductService productService; // ← order 도메인이 product 도메인을 의존

    @Transactional
    public Order create(OrderCreateRequest req, String username) {
        Product product = productService.getProduct(req.getProductId());
        productService.decreaseStock(product.getId(), req.getQuantity()); // 먼저 재고 차감 시도

        Order order = Order.builder()
                .product(product)
                .productName(product.getName()) // 주문 시점 이름을 스냅샷으로 복사
                ...
                .build();

        return orderRepository.save(order);
    }
}
```

- `OrderService`가 `ProductService`를 주입받아 사용 — **한쪽 도메인(주문)이 다른 도메인(상품)의 서비스를 호출하는 구조**. 반대로 `ProductService`는 `OrderService`를 알 필요가 없음(단방향 의존).
- 💡 **재고 차감을 먼저 하고 주문 저장을 나중에 하는 순서가 중요한 이유**: `decreaseStock()`에서 예외가 발생하면 그 아래 코드(주문 생성)는 아예 실행되지 않고, 이미 실행된 재고 차감도 `@Transactional`에 의해 롤백됨. **"검증이 필요한 부수효과(재고 차감)를 먼저 실행"**해서 실패를 앞단에서 걸러내는 패턴.

### 14-4. 여러 Service를 넘나드는 하나의 트랜잭션

```java
@Transactional                                  // ① OrderService.create() 트랜잭션 시작
public Order create(...) {
    productService.decreaseStock(...);           // ② ProductService의 @Transactional 메서드 호출
                                                   //    → 이미 열려있는 ①의 트랜잭션에 합류(REQUIRED, 기본값)
    orderRepository.save(order);                 // ③ 같은 트랜잭션 안에서 실행
}                                                  // ④ 여기서 커밋. 중간에 예외 나면 ②③ 모두 롤백
```

- Spring의 `@Transactional` 기본 전파 옵션은 `REQUIRED` — **이미 트랜잭션이 열려있으면 새로 만들지 않고 거기에 합류**. 그래서 서로 다른 `@Service` 빈을 호출하며 여러 테이블(orders, products)을 건드려도 **"전부 성공하거나 전부 실패"**가 보장됨.

### 14-5. 상태 값에 따라 부수 효과를 분기하기

```java
// OrderService.updateStatus() / cancel()
if (previousStatus != status) {
    recordStatusHistory(order, previousStatus, status, user);

    // "취소"라는 특정 상태로 바뀔 때만 재고를 복구
    if (status == OrderStatus.CANCELLED) {
        productService.increaseStock(order.getProduct().getId(), order.getQuantity());
    }
}
```

- 관리자가 상태 변경 화면에서 상태를 `CANCELLED`로 바꾸는 경우와, 사용자가 "취소" 버튼을 누르는 경우(`cancel()`) **두 가지 경로 모두 재고가 복구되도록** — 같은 결과(취소)로 이어지는 서로 다른 진입점에서 부수 효과(재고 복구)를 빠뜨리지 않는 게 포인트.

### 14-6. 폼 select box와 서버 검증 실패 시 목록 다시 채우기

```java
// OrderController.java
@PostMapping
public String create(@Valid @ModelAttribute OrderCreateRequest orderCreateRequest,
                     BindingResult bindingResult, ..., Model model) {
    if (bindingResult.hasErrors()) {
        model.addAttribute("products", productService.findAll()); // ← 빠뜨리기 쉬운 부분!
        return "order/create";
    }
    try {
        orderService.create(orderCreateRequest, userDetails.getUsername());
    } catch (IllegalStateException e) {           // 재고 부족
        model.addAttribute("errorMsg", e.getMessage());
        model.addAttribute("products", productService.findAll()); // 여기서도 다시 채워야 함
        return "order/create";
    }
    ...
}
```

```html
<select id="productId" th:field="*{productId}">
    <option value="">상품을 선택하세요</option>
    <option th:each="p : ${products}"
            th:value="${p.id}"
            th:text="${p.name} + ' (재고 ' + ${p.stockQuantity} + '개)'"
            th:disabled="${p.stockQuantity == 0}"></option>
</select>
```

- ⚠️ **실수 포인트**: `GET /orders/new`에서만 `products`를 모델에 담고, `POST /orders`가 검증 실패로 같은 화면(`order/create`)을 다시 그릴 때 `products`를 안 채우면 **select box가 텅 비어버림**. 폼을 다시 그리는 모든 반환 경로에서 select box에 필요한 데이터를 매번 다시 채워줘야 함.
- `th:disabled="${p.stockQuantity == 0}"` : 품절 상품은 아예 선택 못 하게 드롭다운에서 비활성화.

---

## 15. 낙관적 락(@Version) 적용 + TDD 테스트 코드

`study_2.md`의 "동시성 문제와 재고 관리"에서 개념만 언급했던 낙관적 락을 실제로 `Product`에 적용하고, **TDD(테스트를 먼저 작성 → 구현 → 통과)** 방식으로 검증한 기록. 개념 설명은 `study_2.md` 9장을 참고하고, 여기서는 **실제 코드가 어떻게 생겼는지**에 집중.

### 15-1. `@Version` 필드 — 엔티티에 한 줄만 추가하면 되는 이유

```java
// product/entity/Product.java
@Entity
@Table(name = "products")
public class Product {
    ...
    @Version
    private Long version;
    ...
}
```

- JPA 표준 어노테이션 `@Version`을 필드에 붙이기만 하면, Hibernate가 이 엔티티를 UPDATE할 때마다 자동으로 `WHERE version = ?` 조건을 붙이고, 성공하면 `version`을 1 증가시킴. **개발자가 직접 버전 비교 코드를 짤 필요가 없음.**
- `@Builder`/`@AllArgsConstructor`를 함께 쓰고 있어도, 새 엔티티를 만들 때 `version`은 그냥 비워두면(null) 최초 INSERT 시 Hibernate가 0으로 채워줌.

### 15-2. 순수 단위 테스트 — Spring 없이 도메인 로직만 검증 (Red → Green)

```java
// test/.../product/entity/ProductTest.java
@Nested
@DisplayName("재고 차감 (decreaseStock)")
class DecreaseStock {

    @Test
    @DisplayName("0 이하의 수량을 차감하려 하면 IllegalArgumentException이 발생한다")
    void decreaseStock_nonPositiveQuantity() {
        assertThatThrownBy(() -> product.decreaseStock(0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
```

- **RED**: 이 테스트를 먼저 작성했을 때는 `Product.decreaseStock()`에 수량 검증이 없어서 `0`을 넣어도 예외 없이 그냥 실행됨 → 테스트 실패.
- **GREEN**: `decreaseStock()` 맨 앞에 `if (quantity <= 0) throw new IllegalArgumentException(...)`를 추가 → 테스트 통과.
- `@Nested` : JUnit 5에서 관련 있는 테스트끼리 내부 클래스로 묶어 `DisplayName`이 계층적으로 보이게 함(`재고 차감 > 0 이하의 수량을...`). `@DisplayName`은 테스트 리포트에 표시되는 사람이 읽기 좋은 설명.
- `assertThatThrownBy(...).isInstanceOf(...)` : AssertJ 문법 — 람다로 감싼 코드가 특정 예외를 던지는지 검증. `spring-boot-starter-test`에 기본 포함되어 별도 의존성 추가 없이 사용 가능.
- **DB/Spring 컨텍스트가 전혀 필요 없는 테스트**라 실행이 빠름 — "이 규칙이 엔티티 자체의 책임"이라는 걸 테스트 형태로도 보여주는 예시(14장의 Rich Domain Model 논의와 연결됨).

### 15-3. 낙관적 락 충돌을 실제로 재현하는 통합 테스트

> ⚠️ **버전 이슈로 한 번 수정됨**: 원래 `@DataJpaTest` + `TestEntityManager`로 작성했으나,
> 이 프로젝트가 쓰는 Spring Boot 4.1.0에서는 `spring-boot-test-autoconfigure` 모듈이
> `spring-boot-test`에만 의존할 뿐 JPA 테스트 슬라이스(`@DataJpaTest`)를 제공하지 않아
> (`./gradlew dependencies`로 전체 의존성 트리를 까봐도 어디에도 없음을 확인)
> `@SpringBootTest` + 표준 JPA `EntityManager`로 재작성했음. 아래는 실제 동작하는 최종 코드.

```java
// test/.../product/entity/ProductOptimisticLockTest.java
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE) // 내장 톰캣 없이 컨텍스트만 로드
@Transactional // 테스트 전체를 하나의 트랜잭션으로 묶고, 끝나면 자동 롤백
class ProductOptimisticLockTest {

    @PersistenceContext
    private EntityManager em;              // jakarta.persistence 표준 API - Boot 버전에 안 흔들림

    @Autowired
    private ProductRepository productRepository;

    @Test
    void concurrentUpdate_throwsOptimisticLockException() {
        // given: 재고 10개 저장 후 영속성 컨텍스트 비우기
        Product saved = productRepository.saveAndFlush(
                Product.builder().name("동시성 테스트 상품").price(new BigDecimal("1000")).stockQuantity(10).build());
        Long id = saved.getId();
        em.clear();

        // "동시에" 같은 상품을 읽은 두 요청을 흉내 (둘 다 version=0)
        Product staleA = productRepository.findById(id).orElseThrow();
        Product staleB = productRepository.findById(id).orElseThrow();
        em.clear(); // 둘 다 영속성 컨텍스트에서 분리(detach)

        // A가 먼저 차감 후 저장 → DB의 version이 0 → 1
        staleA.decreaseStock(3);
        productRepository.saveAndFlush(staleA);
        em.clear();

        // B는 옛 버전(0)을 든 채로 저장 시도 → 충돌 감지!
        staleB.decreaseStock(2);
        assertThatThrownBy(() -> productRepository.saveAndFlush(staleB))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }
}
```

```yaml
# test/resources/application.yaml - src/test/resources는 클래스패스 우선순위가
# src/main/resources보다 높아서, 테스트 실행 시 이 파일이 main의 MySQL 설정을 완전히 대체함
spring:
  datasource:
    url: jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1;MODE=MySQL
    driver-class-name: org.h2.Driver
    username: sa
  jpa:
    hibernate:
      ddl-auto: create-drop
```

- **왜 `@DataJpaTest`가 아니라 `@SpringBootTest`인가**: `@DataJpaTest`는 프레임워크가 제공하는 "테스트 슬라이스"인데, 프레임워크 버전에 따라 그 구성 모듈이 바뀌거나 빠질 수 있음(이번 사례가 그 예). `EntityManager`는 JPA 표준(jakarta.persistence) 자체라 어떤 Spring Boot 버전에서도 흔들리지 않는, **더 낮은 레벨이지만 더 안정적인** 선택.
- **`@PersistenceContext`**: `@Autowired`와 달리 JPA 스펙이 정의한 표준 주입 어노테이션. Spring이 트랜잭션 범위에 맞는 공유 `EntityManager`를 주입해줌.
- **`webEnvironment = WebEnvironment.NONE`**: 내장 톰캣을 아예 띄우지 않음 — Repository 계층만 검증하면 되므로 웹 서버가 필요 없어 컨텍스트 로딩이 더 가볍고 빠름.
- **테스트 전용 `application.yaml`**: Gradle은 `src/test/resources`를 `src/main/resources`보다 클래스패스 앞에 둠. 그래서 테스트 실행 시엔 이 파일이 메인 설정(MySQL)을 통째로 대체하고 H2를 사용하게 됨 — 부수 효과로 기존 `OrderHubSystemApplicationTests`(`contextLoads`)도 이제 실제 MySQL 서버 없이 통과 가능해짐.
- **"동시성"을 스레드 없이 재현하는 트릭**: 진짜로 스레드 두 개를 띄우지 않고도, `em.clear()`로 영속성 컨텍스트를 비우고 다시 조회하는 방식으로 "서로 다른 시점에 각자 읽은 두 트랜잭션"을 **결정적(deterministic)으로** 재현. 매번 같은 순서로 실행되니 테스트가 흔들리지(flaky) 않음.
- **RED → GREEN**: `@Version` 필드를 추가하기 전에는 `staleB`의 `saveAndFlush()`가 예외 없이 그냥 성공해버려서(나중 저장이 먼저 저장을 덮어씀) `assertThatThrownBy`가 실패했음 → `@Version` 추가 후 정확히 통과.
- `ObjectOptimisticLockingFailureException` : Spring이 JPA 표준 예외(`jakarta.persistence.OptimisticLockException`)를 감싸서 던지는 Spring 전용 예외. Spring Data JPA의 `save()`(내부적으로 `EntityManager.merge()` 호출)에서 버전 불일치가 감지되면 이 예외가 발생.
- 💡 **실무 교훈**: 프레임워크가 제공하는 "편의 어노테이션"(`@DataJpaTest` 등)은 편하지만 버전에 따라 내부 구성이 바뀔 수 있음. 표준 스펙(JPA `EntityManager`) 위에 테스트를 짜두면 프레임워크 버전이 바뀌어도 더 오래 살아남는 경우가 많음.

---

## 16. N+1 문제 해결 — @EntityGraph / JOIN FETCH

`order/detail.html`의 상태 변경 이력 타임라인(13장)에 **이미 존재하던 N+1 문제**를 찾아서, TDD로 증명하고 고친 기록.

### 16-1. 문제가 어디 있었는가

```html
<!-- order/detail.html -->
<div class="history-item" th:each="h : ${statusHistory}">
    ...
    <div class="who" th:text="${h.changedBy.username}"></div>  <!-- ← 매 항목마다 LAZY 필드 접근 -->
</div>
```

```java
// order/entity/OrderStatusHistory.java
@ManyToOne(fetch = FetchType.LAZY)
@JoinColumn(name = "changed_by", nullable = false)
private User changedBy;
```

- `statusHistory` 목록을 조회하는 쿼리 1번 + `th:each`가 돌면서 각 항목의 `changedBy.username`에 접근할 때마다 **그 User를 조회하는 쿼리가 추가로 나감**
- 정확히는 "이력 건수만큼"이 아니라 **"이력에 등장하는 서로 다른 사용자 수만큼"** 추가 쿼리가 나감 (같은 사용자를 한 번 로딩하면 영속성 컨텍스트에 캐시되어 재사용됨) — 이게 N+1의 N

### 16-2. 쿼리 횟수를 눈이 아니라 코드로 세기 (Hibernate Statistics)

```java
// test/.../order/repository/OrderStatusHistoryNPlusOneTest.java
SessionFactory sessionFactory = em.getEntityManagerFactory().unwrap(SessionFactory.class);
Statistics statistics = sessionFactory.getStatistics();
statistics.setStatisticsEnabled(true);
...
statistics.clear(); // 세팅 데이터 삽입 쿼리는 카운트에서 제외

List<OrderStatusHistory> histories = historyRepository.findByOrderOrderByChangedAtDesc(order);
for (OrderStatusHistory h : histories) {
    h.getChangedBy().getUsername(); // 화면 렌더링을 흉내냄 - LAZY 필드를 강제로 초기화
}

long queryCount = statistics.getPrepareStatementCount(); // 실제 DB에 나간 쿼리(prepared statement) 개수
assertThat(queryCount).isEqualTo(1);
```

- `em.getEntityManagerFactory().unwrap(SessionFactory.class)` : JPA 표준 인터페이스(`EntityManagerFactory`) 뒤에 숨어있는 Hibernate 전용 객체(`SessionFactory`)를 꺼내는 방법. `unwrap()`은 "JPA 스펙 뒤에 있는 구현체 전용 기능을 쓰고 싶을 때" 쓰는 표준 탈출구.
- `Statistics.getPrepareStatementCount()` : 이번 세션에서 실제로 DB에 날아간 SQL 문 개수를 세어줌 — **콘솔 로그를 눈으로 세는 대신 어서션으로 자동 검증** 가능해짐.
- **RED**: `@EntityGraph`를 붙이기 전엔 `queryCount`가 3(목록 1 + 등장인물 2명)이 나와서 `isEqualTo(1)` 실패.
- **GREEN**: 아래 어노테이션을 추가한 뒤 `queryCount`가 1로 줄어들어 통과.

### 16-3. 해결책 1 — `@EntityGraph`

```java
// order/repository/OrderStatusHistoryRepository.java
@EntityGraph(attributePaths = "changedBy")
List<OrderStatusHistory> findByOrderOrderByChangedAtDesc(Order order);
```

- 메서드 이름 기반 쿼리(Query Method)에 **어노테이션 하나만 추가**하면, Spring Data JPA가 "이 메서드를 호출할 때는 `changedBy`까지 JOIN해서 한 번에 가져와라"는 힌트를 Hibernate에 전달.
- 엔티티 자체의 `fetch = FetchType.LAZY` 설정은 그대로 유지됨 — 다른 곳에서 이 메서드를 안 거치고 `OrderStatusHistory`를 조회하면 여전히 LAZY로 동작. **이 메서드 호출 한정으로만** EAGER처럼 동작하게 만드는 것.

### 16-4. 해결책 2 — JPQL `JOIN FETCH` (비교용으로 같이 구현)

```java
@Query("SELECT h FROM OrderStatusHistory h JOIN FETCH h.changedBy WHERE h.order = :order ORDER BY h.changedAt DESC")
List<OrderStatusHistory> findByOrderWithChangedByOrderByChangedAtDesc(@Param("order") Order order);
```

- `JOIN FETCH` : JPQL 문법으로, "연관된 엔티티를 별도 쿼리가 아니라 이 쿼리의 JOIN 결과에 즉시 포함시켜라"는 뜻. 실행되는 실제 SQL은 `@EntityGraph`를 쓴 경우와 사실상 동일함.
- `@Param("order")` : JPQL의 `:order` 자리표시자와 메서드 파라미터를 이름으로 연결해주는 어노테이션.

| | `@EntityGraph` | `JOIN FETCH` |
|---|---|---|
| 적용 대상 | 메서드 이름 기반 쿼리에도 어노테이션만 추가하면 됨 | 직접 JPQL을 작성해야 함 |
| 가독성 | 무엇을 함께 가져오는지 어노테이션 속성(`attributePaths`)에서 확인 | 쿼리문 자체에 JOIN이 명시적으로 드러남 (조건이 복잡해질수록 유리) |
| 결과 | 실행 SQL 사실상 동일 |  |

두 방식 모두 테스트에서 `queryCount == 1`로 동일하게 검증됨 — **정답이 하나가 아니라, 상황에 맞는 스타일을 고르면 되는 문제**라는 걸 보여주는 예시.

---

## 17. 비관적 락(Pessimistic Lock) 적용 + 동시성 TDD 테스트

낙관적 락(15장)과 대조되는 방식을 실제로 구현하고, **진짜 스레드 두 개**로 "대기(blocking)" 현상 자체를 증명한 기록.

### 17-1. 낙관적 락 테스트와 다르게 짜야 했던 이유

15장의 `ProductOptimisticLockTest`는 스레드 하나로 `em.clear()`를 반복해 "서로 다른 시점"을 흉내내는 것만으로 충분했습니다. 낙관적 락은 **"저장하는 순간에만" 충돌을 확인**하기 때문에, 순서만 맞으면 진짜 동시 실행이 없어도 같은 상황을 재현할 수 있었던 것.

비관적 락은 다릅니다 — **"조회하는 즉시" 잠그고, 다른 트랜잭션을 실제로 멈춰 세우는 것**이 핵심 동작이라, 이걸 증명하려면 **정말로 스레드 두 개를 동시에 띄워서 "하나가 기다리는지"를 시간으로 재는 수밖에 없습니다.**

### 17-2. `@Lock(LockModeType.PESSIMISTIC_WRITE)` — SQL을 바꿔치기

```java
// product/repository/ProductRepository.java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("SELECT p FROM Product p WHERE p.id = :id")
Optional<Product> findByIdForUpdate(@Param("id") Long id);
```

- `@Lock` 어노테이션 하나로, 이 쿼리 메서드가 실행하는 SQL이 평범한 `SELECT`가 아니라 **`SELECT ... FOR UPDATE`**로 바뀝니다.
- `FOR UPDATE`가 붙은 조회는 그 즉시 해당 행에 DB 레벨의 잠금을 겁니다. 이 트랜잭션이 커밋/롤백되기 전까지, 같은 행을 `PESSIMISTIC_WRITE`로 조회하려는 **다른 트랜잭션은 그 시점에서 그냥 멈춰서 기다립니다** — 이게 "비관적"이라는 이름의 이유("설마 충돌 안 나겠지"가 아니라 "충돌 날 걸 대비해서 아예 미리 잠근다").

### 17-3. 테스트 전용 헬퍼를 따로 만든 이유

```java
// test/.../product/service/PessimisticLockTestHelper.java
@Component
public class PessimisticLockTestHelper {
    @Transactional
    public void decreaseStockAndHoldLock(Long productId, int quantity, long holdMillis) throws InterruptedException {
        Product product = productRepository.findByIdForUpdate(productId).orElseThrow();
        if (holdMillis > 0) {
            Thread.sleep(holdMillis); // 잠금을 잡은 채로 일부러 오래 버팀
        }
        product.decreaseStock(quantity);
    }
}
```

- **"잠금을 잡은 채로 일부러 `Thread.sleep()`"** 하는 코드는 순전히 테스트 관찰 목적입니다. 실제 서비스 코드(`ProductService`)에 이런 인위적 지연을 넣을 이유가 없어서, **테스트 전용 `@Component`로 분리**했습니다.
- `src/test/java`에 있어도 `@SpringBootTest`가 메인 애플리케이션과 같은 컴포넌트 스캔 범위(`demo.order_hub_system` 이하)를 쓰기 때문에 **정상적으로 스프링 빈으로 등록**됩니다. 이게 중요한 이유는 아래 17-4에서.

### 17-4. 왜 `@Transactional`이 이번엔 다르게(더) 중요한가

```java
@Autowired private PessimisticLockTestHelper helper;

Future<?> futureA = executor.submit(() -> helper.decreaseStockAndHoldLock(id, 3, 1500));
...
Future<?> futureB = executor.submit(() -> helper.decreaseStockAndHoldLock(id, 2, 0));
```

- `helper.decreaseStockAndHoldLock(...)`는 **테스트 클래스 바깥의 별도 빈**을 호출하는 것이라(자기 자신 호출이 아님), `@Transactional`이 정상적으로 프록시를 거쳐 **매번 새 트랜잭션**을 만듭니다.
- 두 스레드가 **동시에** 이 메서드를 호출하면, Spring의 트랜잭션 관리가 스레드별로 독립적이기 때문에(내부적으로 `ThreadLocal` 기반) **진짜로 독립된 두 개의 트랜잭션/DB 커넥션**이 생깁니다 — 이게 실제 운영 환경에서 서로 다른 사용자의 요청이 각자 별도 트랜잭션을 갖는 것과 동일한 조건.
- ⚠️ **이번 테스트 클래스 자체에는 `@Transactional`을 안 붙였습니다.** 만약 테스트 메서드 전체를 하나의 트랜잭션으로 묶어버리면, "독립된 두 트랜잭션"이라는 전제 자체가 깨져서 비관적 락의 대기 현상을 재현할 수 없습니다.

### 17-5. "대기했다"는 것을 시간으로 증명하기

```java
Thread.sleep(300); // A가 먼저 잠금을 잡을 시간을 벌어줌

long beforeB = System.currentTimeMillis();
Future<?> futureB = executor.submit(() -> helper.decreaseStockAndHoldLock(id, 2, 0));
futureA.get(10, TimeUnit.SECONDS);
futureB.get(10, TimeUnit.SECONDS);
long elapsedForB = System.currentTimeMillis() - beforeB;

assertThat(elapsedForB).isGreaterThanOrEqualTo(900); // A가 풀어줄 때까지 B가 기다렸어야 함
```

- A는 잠금을 잡고 1500ms 동안 버팁니다. B는 A가 시작하고 300ms 뒤에 같은 행에 접근을 시도합니다.
- 비관적 락이 정상 작동한다면, B는 **A가 커밋(=잠금 해제)할 때까지 자기 코드를 실행조차 못 하고 대기**해야 하므로, B를 시작해서 끝날 때까지 걸린 시간이 대략 `1500 - 300 = 1200ms` 근처가 되어야 합니다. (테스트 환경 편차를 감안해 `900ms 이상`으로 여유 있게 검증)
- 마지막에 최종 재고(`10 - 3 - 2 = 5`)가 정확한지도 함께 확인 — **동시에 실행됐어도 순서가 보장되어 데이터가 안전하다**는 걸 보여줌.

### 17-6. 낙관적 락과 나란히 놓고 보면

| | 낙관적 락 테스트 (15장) | 비관적 락 테스트 (17장) |
|---|---|---|
| 실제 스레드 필요한가 | ❌ (한 스레드 + `em.clear()`로 시뮬레이션 가능) | ✅ (진짜 동시 실행이 있어야 "대기"를 관찰 가능) |
| 무엇을 어서션하는가 | 예외 타입(`ObjectOptimisticLockingFailureException`) | **걸린 시간**(대기했다는 증거) + 최종 데이터 정합성 |
| `@Transactional` 위치 | 테스트 메서드 전체 (하나의 트랜잭션) | 헬퍼 메서드에만 (스레드마다 독립된 트랜잭션이어야 함) |
| 실패 시 무엇이 일어나는가 | 두 번째 쪽이 예외를 받고 끝남 | 두 번째 쪽이 그냥 오래 기다렸다가 정상 처리됨 |

> ⚠️ **H2 참고**: 이 테스트는 H2 인메모리 DB(테스트 전용 설정) 위에서 돕니다. `FOR UPDATE`의 행 단위 잠금 동작은 DB 엔진마다 세부 구현이 조금씩 다를 수 있어서(H2 vs 실제 운영 환경의 MySQL), "대기했다"는 큰 그림은 동일하게 확인되지만 정확한 대기 시간 수치는 환경에 따라 다소 흔들릴 수 있습니다 — 그래서 어서션에 넉넉한 여유 마진을 뒀습니다.

---

## 18. ✅ 복습용 체크리스트

스스로 설명할 수 있는지 체크해보세요.

- [ ] `enum`에 생성자와 필드를 넣어 라벨을 관리하는 이유는?
- [ ] `Optional.orElseThrow(() -> ...)`가 `null` 체크보다 나은 점은?
- [ ] `@Builder`가 왜 생성자보다 가독성이 좋은가?
- [ ] `@RequiredArgsConstructor` + `final` 필드 조합이 의존성 주입에서 하는 역할은?
- [ ] `@ManyToOne(fetch = FetchType.LAZY)`와 `EAGER`의 차이, N+1 문제란?
- [ ] `@Enumerated(EnumType.STRING)`을 `ORDINAL` 대신 쓰는 이유는?
- [ ] Spring Data JPA에서 `findByUserOrderByCreatedAtDesc`라는 메서드명만으로 SQL이 생성되는 원리는?
- [ ] `@NotNull` / `@NotEmpty` / `@NotBlank`의 차이를 표로 그릴 수 있는가?
- [ ] `@Transactional`과 JPA 변경 감지(Dirty Checking)의 관계는?
- [ ] PRG 패턴을 쓰지 않으면 어떤 문제가 생기는가? Flash Attribute는 왜 필요한가?
- [ ] `sec:authorize="hasRole('ADMIN')"`이 화면에서 하는 역할은?
- [ ] `BigDecimal`을 금액 계산에 쓰는 이유(`double`을 쓰면 안 되는 이유)는?
- [ ] "현재 상태 필드 1개"와 "이력 테이블"의 차이는? 감사 로그를 별도 테이블로 설계하는 이유는?
- [ ] `OrderStatusHistory.fromStatus`만 `nullable = false`를 빼고 설계한 이유는?
- [ ] 여러 메서드(`create`/`updateStatus`/`cancel`)에서 공통 저장 로직을 `private` 헬퍼로 뽑는 이유(DRY)는?
- [ ] Thymeleaf `th:block`과 HTML `<template>` 태그의 차이는? 왜 `<template>`을 쓰면 화면에 안 보이는 버그가 생기는가?
- [ ] `Product.decreaseStock()`처럼 검증 로직을 setter 대신 엔티티의 별도 메서드로 두는 이유는?
- [ ] `OrderService`가 `ProductService`를 주입받아 호출할 때, 두 서비스의 `@Transactional`이 어떻게 하나로 묶이는가? (전파 옵션 `REQUIRED`)
- [ ] 폼 검증 실패로 같은 화면을 다시 그릴 때 `select` 옵션 목록을 다시 채워야 하는 이유는?
- [ ] `@Version` 필드 하나만 추가하면 Hibernate가 UPDATE 문에 무엇을 자동으로 붙여주는가?
- [ ] `src/test/resources`가 `src/main/resources`보다 클래스패스 우선순위가 높다는 게 왜 테스트에서 MySQL 대신 H2를 쓰게 해주는가?
- [ ] `@DataJpaTest` 같은 프레임워크 편의 어노테이션 대신 JPA 표준 `EntityManager`로 테스트를 짜면 어떤 점에서 더 안정적인가?
- [ ] 스레드를 직접 띄우지 않고도 "동시성 충돌"을 테스트에서 재현할 수 있는 방법은?
- [ ] TDD의 Red → Green → Refactor 사이클을 이번 낙관적 락 구현 과정에 대입해 설명할 수 있는가?
- [ ] N+1 문제의 "N"이 정확히 무엇을 세는 숫자인지 설명할 수 있는가? (이력 건수 vs 등장 인물 수)
- [ ] `SessionFactory.getStatistics().getPrepareStatementCount()`가 무엇을 세어주는지, 이걸로 왜 N+1을 어서션으로 증명할 수 있는지 설명할 수 있는가?
- [ ] `@EntityGraph`와 JPQL `JOIN FETCH`가 결과적으로 같은 SQL을 만들어내는 두 가지 다른 방법이라는 걸 설명할 수 있는가?
- [ ] `@Lock(LockModeType.PESSIMISTIC_WRITE)`이 SQL을 어떻게 바꾸는지, 왜 그게 다른 트랜잭션을 "대기"시키는지 설명할 수 있는가?
- [ ] 낙관적 락 테스트는 스레드 하나로 충분한데, 비관적 락 테스트는 왜 진짜 스레드 두 개가 필요한지 설명할 수 있는가?
- [ ] 테스트에서 "잠금을 잡은 채로 `Thread.sleep()`"하는 헬퍼를 프로덕션 코드가 아니라 별도 테스트 전용 빈으로 분리한 이유는?

---

*(참고 소스: `src/main/java/demo/order_hub_system/**`, `src/main/resources/templates/**`, `build.gradle`)*
