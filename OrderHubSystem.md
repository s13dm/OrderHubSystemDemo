# OrderHub System - 소스코드 문서

> 이 문서는 OrderHub 주문 관리 시스템의 전체 소스코드를 설명합니다.
> 기능이 추가될 때마다 해당 섹션을 업데이트합니다.

---

## 목차

1. [프로젝트 개요](#1-프로젝트-개요)
2. [기술 스택](#2-기술-스택)
3. [패키지 구조](#3-패키지-구조)
4. [계층 구조 (아키텍처)](#4-계층-구조-아키텍처)
5. [DB 테이블 구조](#5-db-테이블-구조)
6. [URL 목록](#6-url-목록)
7. [기능별 소스코드 설명](#7-기능별-소스코드-설명)
   - [7-1. 애플리케이션 진입점](#7-1-애플리케이션-진입점)
   - [7-2. 보안 설정](#7-2-보안-설정)
   - [7-3. 초기 데이터](#7-3-초기-데이터)
   - [7-4. 유저 파트](#7-4-유저-파트)
   - [7-5. 주문 파트](#7-5-주문-파트)
8. [주요 개념 정리](#8-주요-개념-정리)
9. [초기 계정 정보](#9-초기-계정-정보)

---

## 1. 프로젝트 개요

**OrderHub**는 Spring Boot 기반의 주문 관리 시스템 데모 프로젝트입니다.

- 회원가입 / 로그인 / 로그아웃
- 주문 등록 / 조회 / 상태 변경 / 취소
- 관리자 / 일반 유저 권한 분리
- 블랙 테마 Thymeleaf UI

---

## 2. 기술 스택

| 항목 | 기술 |
|------|------|
| 언어 | Java 17 |
| 프레임워크 | Spring Boot 4.1.0 |
| 보안 | Spring Security 6.x |
| ORM | Spring Data JPA (Hibernate) |
| DB | MySQL 8.x |
| 뷰 | Thymeleaf + thymeleaf-extras-springsecurity6 |
| 빌드 | Gradle |
| 유틸 | Lombok |
| 유효성 검사 | Jakarta Bean Validation |

---

## 3. 패키지 구조

```
src/main/java/demo/order_hub_system/
│
├── OrderHubSystemApplication.java        ← 메인 진입점
│
├── config/
│   ├── SecurityConfig.java               ← Spring Security 설정
│   └── DataInitializer.java              ← 초기 데이터 생성
│
├── user/                                 ← 유저 파트
│   ├── entity/
│   │   └── User.java                     ← 사용자 엔티티 (users 테이블)
│   ├── dto/
│   │   └── RegisterRequest.java          ← 회원가입 요청 DTO
│   ├── repository/
│   │   └── UserRepository.java           ← 사용자 DB 접근
│   ├── service/
│   │   └── UserService.java              ← 사용자 비즈니스 로직 + 인증
│   └── controller/
│       ├── AuthController.java           ← 로그인/회원가입 페이지
│       └── DashboardController.java      ← 대시보드 페이지
│
└── order/                                ← 주문 파트
    ├── entity/
    │   ├── Order.java                    ← 주문 엔티티 (orders 테이블)
    │   └── OrderStatus.java             ← 주문 상태 열거형
    ├── dto/
    │   └── OrderCreateRequest.java       ← 주문 생성 요청 DTO
    ├── repository/
    │   └── OrderRepository.java          ← 주문 DB 접근
    ├── service/
    │   └── OrderService.java             ← 주문 비즈니스 로직
    └── controller/
        └── OrderController.java          ← 주문 CRUD HTTP 처리

src/main/resources/
├── application.yaml                      ← DB, JPA, Security 설정
└── templates/                            ← Thymeleaf 템플릿 (블랙 테마)
    ├── auth/
    │   ├── login.html                    ← 로그인 페이지
    │   └── register.html                 ← 회원가입 페이지
    ├── dashboard.html                    ← 대시보드 (주문 통계)
    └── order/
        ├── list.html                     ← 주문 목록
        ├── create.html                   ← 주문 등록 폼
        └── detail.html                   ← 주문 상세 + 상태 변경
```

---

## 4. 계층 구조 (아키텍처)

```
[Browser]
    │  HTTP 요청
    ▼
[Controller]  ← @Controller
    │  메서드 호출
    ▼
[Service]     ← @Service
    │  DB 접근
    ▼
[Repository]  ← @Repository (JPA 자동 구현)
    │  SQL 실행
    ▼
[MySQL DB]
```

**각 계층의 역할:**

- **Controller**: HTTP 요청을 받아 파라미터를 추출하고, Service를 호출한 뒤 View(템플릿) 이름을 반환
- **Service**: 비즈니스 로직 처리 (유효성 검사, 권한 분기, 데이터 가공)
- **Repository**: DB 쿼리 실행 (JPA가 메서드 이름으로 SQL 자동 생성)
- **Entity**: DB 테이블과 매핑되는 Java 클래스

---

## 5. DB 테이블 구조

### users 테이블

| 컬럼 | 타입 | 설명 |
|------|------|------|
| id | BIGINT (PK, AUTO_INCREMENT) | 기본키 |
| username | VARCHAR(50) UNIQUE NOT NULL | 로그인 아이디 |
| password | VARCHAR(255) NOT NULL | BCrypt 해시 비밀번호 |
| email | VARCHAR(100) UNIQUE NOT NULL | 이메일 |
| role | VARCHAR(20) NOT NULL | USER 또는 ADMIN |
| created_at | DATETIME | 가입일시 (자동 설정) |

### orders 테이블

| 컬럼 | 타입 | 설명 |
|------|------|------|
| id | BIGINT (PK, AUTO_INCREMENT) | 기본키 |
| user_id | BIGINT (FK → users.id) | 주문자 |
| product_name | VARCHAR(200) NOT NULL | 상품명 |
| quantity | INT NOT NULL | 수량 |
| price | DECIMAL(12,2) NOT NULL | 단가 |
| status | VARCHAR(20) NOT NULL | 주문 상태 |
| order_note | VARCHAR(500) | 비고 (nullable) |
| created_at | DATETIME | 주문일시 (자동 설정) |
| updated_at | DATETIME | 최종 수정일시 |

---

## 6. URL 목록

### 인증 (비로그인 접근 가능)

| Method | URL | 설명 |
|--------|-----|------|
| GET | /auth/login | 로그인 페이지 |
| POST | /auth/login | 로그인 처리 (Spring Security 자동) |
| GET | /auth/register | 회원가입 페이지 |
| POST | /auth/register | 회원가입 처리 |
| POST | /auth/logout | 로그아웃 처리 |

### 대시보드 (로그인 필수)

| Method | URL | 설명 |
|--------|-----|------|
| GET | /dashboard | 대시보드 (주문 통계) |

### 주문 (로그인 필수)

| Method | URL | 설명 | 권한 |
|--------|-----|------|------|
| GET | /orders | 주문 목록 | USER(본인), ADMIN(전체) |
| GET | /orders/new | 주문 등록 폼 | 모두 |
| POST | /orders | 주문 생성 | 모두 |
| GET | /orders/{id} | 주문 상세 | USER(본인), ADMIN(전체) |
| POST | /orders/{id}/status | 상태 변경 | ADMIN 전용 |
| POST | /orders/{id}/cancel | 주문 취소 | USER(본인), ADMIN(전체) |

---

## 7. 기능별 소스코드 설명

### 7-1. 애플리케이션 진입점

**`OrderHubSystemApplication.java`**

```java
@SpringBootApplication
public class OrderHubSystemApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrderHubSystemApplication.class, args);
    }
}
```

- `@SpringBootApplication` = `@Configuration` + `@EnableAutoConfiguration` + `@ComponentScan`
- `SpringApplication.run()` 호출 시 내장 Tomcat이 시작되고 Spring IoC 컨테이너가 구동됨

---

### 7-2. 보안 설정

**`SecurityConfig.java`**

Spring Security의 핵심 설정 파일. 3가지 Bean을 등록한다.

**① PasswordEncoder**
```java
@Bean
public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
}
```
- BCrypt는 단방향 해시 알고리즘 (복호화 불가)
- 같은 비밀번호도 호출마다 다른 해시값 생성 (Salt 자동 포함)
- `encode("1234")` → `$2a$10$...` 형태의 60자 해시 문자열

**② DaoAuthenticationProvider**
```java
@Bean
public DaoAuthenticationProvider authenticationProvider() {
    DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userService);
    provider.setPasswordEncoder(passwordEncoder());
    return provider;
}
```
- 로그인 시 UserService.loadUserByUsername() 으로 DB에서 사용자 조회
- 입력 비밀번호와 DB 해시값을 BCrypt로 비교하여 인증

**③ SecurityFilterChain**
```java
.authorizeHttpRequests(auth -> auth
    .requestMatchers("/auth/**", "/css/**", ...).permitAll()
    .anyRequest().authenticated()
)
```
- `/auth/**` : 로그인/회원가입 → 누구나 접근 가능
- 나머지 모든 URL : 로그인 필수

---

### 7-3. 초기 데이터

**`DataInitializer.java`**

```java
@Component
public class DataInitializer implements CommandLineRunner {
    @Override
    public void run(String... args) {
        if (userRepository.existsByUsername("admin")) return; // 중복 방지
        // admin, user1 계정 생성
    }
}
```

- `CommandLineRunner.run()` : 앱 완전 구동 후 자동 실행
- `admin` 계정 존재 확인 → 없으면 admin/user1 생성

---

### 7-4. 유저 파트

**`User.java` (엔티티)**

```java
@Entity
@Table(name = "users")
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)  // DB에 "USER", "ADMIN" 문자열로 저장
    @Column(nullable = false, length = 20)
    private Role role;

    @PrePersist  // INSERT 직전 자동 실행
    protected void onCreate() { createdAt = LocalDateTime.now(); }
}
```

**`UserService.java`**

`UserDetailsService` 인터페이스를 구현하여 Spring Security와 연동:

```java
@Override
public UserDetails loadUserByUsername(String username) {
    User user = userRepository.findByUsername(username)
            .orElseThrow(() -> new UsernameNotFoundException(...));

    return User.builder()
            .username(user.getUsername())
            .password(user.getPassword())  // BCrypt 해시값
            .roles(user.getRole().name())  // "USER" → "ROLE_USER"
            .build();
}
```

**인증 흐름:**
```
사용자 로그인 폼 입력
    → DaoAuthenticationProvider
    → loadUserByUsername() 호출 (DB 조회)
    → BCrypt로 비밀번호 비교
    → 성공: SecurityContextHolder에 저장
    → 실패: /auth/login?error=true 리다이렉트
```

**`AuthController.java`**

- `GET /auth/login` : 로그인 페이지 반환 (실제 POST 처리는 Security가 자동)
- `POST /auth/register` : `@Valid` + `BindingResult` 로 유효성 검사 후 회원가입 처리

---

### 7-5. 주문 파트

**`Order.java` (엔티티)**

```java
@ManyToOne(fetch = FetchType.LAZY)  // 지연 로딩 (성능 최적화)
@JoinColumn(name = "user_id", nullable = false)
private User user;

@Column(nullable = false, precision = 12, scale = 2)
private BigDecimal price;  // 금액은 반드시 BigDecimal (부동소수점 오차 방지)

public BigDecimal getTotalPrice() {
    return price.multiply(BigDecimal.valueOf(quantity));  // 합계 = 단가 × 수량
}
```

**`OrderStatus.java` (Enum)**

```
PENDING(대기중) → PROCESSING(처리중) → COMPLETED(완료)
                ↘ CANCELLED(취소)
```

완료된 주문은 취소 불가 (OrderService에서 검사)

**`OrderService.java` - 권한 분기 핵심 로직**

```java
// 조회: ADMIN은 전체, USER는 본인 것만
public List<Order> getOrdersForUser(String username) {
    User user = findUser(username);
    if (user.getRole() == User.Role.ADMIN) {
        return orderRepository.findAllByOrderByCreatedAtDesc();
    }
    return orderRepository.findByUserOrderByCreatedAtDesc(user);
}

// 타인 주문 접근 방지
public Order getOrder(Long id, String username) {
    ...
    if (user.getRole() != User.Role.ADMIN
            && !order.getUser().getId().equals(user.getId())) {
        throw new AccessDeniedException("접근 권한이 없습니다");
    }
}
```

**`@Transactional` + 변경 감지(Dirty Checking)**

```java
@Transactional
public void updateStatus(Long id, OrderStatus status, String username) {
    Order order = orderRepository.findById(id)...;
    order.setStatus(status);  // setter만 호출
    // 트랜잭션 종료(commit) 시 JPA가 변경사항을 감지하여 UPDATE 자동 실행
    // save() 를 명시적으로 호출하지 않아도 됨
}
```

---

## 8. 주요 개념 정리

### Spring MVC 요청 처리 흐름

```
HTTP 요청
  → DispatcherServlet (Front Controller)
  → HandlerMapping (URL → 컨트롤러 메서드 매핑)
  → Controller 메서드 실행
  → Model에 데이터 담기
  → ViewResolver (템플릿 이름 → 파일 경로 변환)
  → Thymeleaf 렌더링
  → HTML 응답 반환
```

### PRG 패턴 (Post-Redirect-Get)

폼 POST 처리 후 `redirect:` 를 반환하여 새로고침 시 중복 제출 방지:
```java
@PostMapping
public String create(...) {
    orderService.create(...);
    return "redirect:/orders";  // POST → Redirect → GET
}
```

### Flash Attribute

리다이렉트 후에도 데이터를 전달하는 방법:
```java
redirectAttributes.addFlashAttribute("successMsg", "주문이 등록되었습니다");
return "redirect:/orders";
// 리다이렉트 후 목록 페이지에서 successMsg 를 딱 한번 읽을 수 있음
```

### Bean Validation

```java
// DTO 필드에 어노테이션 선언
@NotBlank(message = "상품명을 입력해주세요")
@Size(max = 200)
private String productName;

// Controller에서 @Valid 로 검사 실행
@PostMapping
public String create(@Valid @ModelAttribute OrderCreateRequest req,
                     BindingResult bindingResult) {
    if (bindingResult.hasErrors()) {
        return "order/create"; // 검증 실패 → 폼 재렌더링
    }
}
```

### JPA 쿼리 메서드 네이밍

```java
// 메서드 이름만으로 SQL 자동 생성
findByUsername(String username)
// → SELECT * FROM users WHERE username = ?

findByUserOrderByCreatedAtDesc(User user)
// → SELECT * FROM orders WHERE user_id = ? ORDER BY created_at DESC

countByUserAndStatus(User user, OrderStatus status)
// → SELECT COUNT(*) FROM orders WHERE user_id = ? AND status = ?
```

---

## 9. 초기 계정 정보

앱 최초 실행 시 `DataInitializer`에 의해 자동 생성됩니다.

| 아이디 | 비밀번호 | 권한 | 이메일 |
|--------|---------|------|--------|
| admin | admin123 | ADMIN | admin@orderhub.com |
| user1 | user123 | USER | user1@orderhub.com |

**ADMIN 계정 가능 기능:**
- 전체 사용자의 주문 조회
- 주문 상태 변경 (대기중 → 처리중 → 완료 등)
- 주문 취소

**USER 계정 가능 기능:**
- 본인 주문만 조회
- 주문 등록
- 본인 주문 취소 (완료된 주문 제외)

---

*최종 업데이트: 2026-06-16*
*구현 기능: 회원가입/로그인, 주문 CRUD*
