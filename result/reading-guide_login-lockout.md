# 📖 읽기 자료 — 로그인 잠금 (코드를 따라가며 이해하기)

> 정답 해설이 아니라 **코드 발췌 + 질문**입니다. 각 단계에서 코드를 읽고 `내 메모:` 칸에 본인 말로 적은 뒤, 마지막에 코드를 덮고 설명해 보세요.
> 자세한 배경 해설은 `study/study_login-lockout-and-spring-security-provider.md`에 있으니 **정리를 마친 뒤 답을 맞춰 보는 용도**로 쓰세요.

## 목차
1. [전체 그림: 로그인 한 번의 여정](#1-전체-그림)
2. [1단계 — 요청이 어느 Provider로 가는가](#2-1단계--요청이-어느-provider로-가는가)
3. [2단계 — 성공·실패를 어디서 기록하는가](#3-2단계--성공실패를-어디서-기록하는가)
4. [3단계 — 실패 한 번에 UPDATE가 3개 도는 이유](#4-3단계--실패-한-번에-update가-3개-도는-이유)
5. [4단계 — 잠긴 계정은 어떻게 막히는가](#5-4단계--잠긴-계정은-어떻게-막히는가)
6. [5단계 — 버그: 실패가 2번 기록되던 문제](#6-5단계--버그-실패가-2번-기록되던-문제)
7. [6단계 — 테스트가 무엇을 증명하는가](#7-6단계--테스트가-무엇을-증명하는가)
8. [이 구현의 한계 (직접 확인한 것 / 하지 않은 것)](#8-이-구현의-한계)
9. [코드를 덮고 하는 자가 점검](#9-코드를-덮고-하는-자가-점검)

---

## 1. 전체 그림

요청 한 번이 지나가는 길입니다. 아래 그림의 빈칸을 읽으면서 채워 보세요.

```
브라우저 POST /auth/login (username, password)
   │
   ▼
Security 필터 체인 (SecurityConfig.filterChain, @Order(2))
   │  formLogin이 요청을 가로채 인증을 시도
   ▼
AuthenticationManager ──▶ LoginAttemptAuthenticationProvider
   │                          ├─ super.authenticate()  ← ① ________________
   │                          ├─ 성공 → recordSuccess()
   │                          └─ BadCredentialsException → recordFailure()
   ▼
성공: /dashboard 로 이동
실패: failureHandler → 잠김이면 ?locked=true, 아니면 ?error=true
```

| 파일 | 역할 |
|---|---|
| `config/SecurityConfig.java` | 필터 체인과 Provider 등록 |
| `config/LoginAttemptAuthenticationProvider.java` | 성공/실패를 감싸서 기록 |
| `user/service/LoginAttemptService.java` | 기록 규칙 (5회, 15분) |
| `user/repository/UserRepository.java` | 기록을 DB에 쓰는 UPDATE 4개 |
| `user/service/UserService.java` | 잠금 상태를 Security에 전달 |
| `user/entity/User.java` | `failedLoginAttempts`, `lockedUntil` |

**질문 0.** ①번 자리, `super.authenticate()`는 누가 만든 코드이고 무엇을 하나요? (힌트: 클래스 선언의 `extends`)

내 메모:

---

## 2. 1단계 — 요청이 어느 Provider로 가는가

`config/SecurityConfig.java` 53~59행

```java
@Bean
public DaoAuthenticationProvider authenticationProvider() {
    DaoAuthenticationProvider provider =
        new LoginAttemptAuthenticationProvider(userService, loginAttemptService);
    provider.setPasswordEncoder(passwordEncoder);
    return provider;
}
```

같은 파일 79행: `.authenticationProvider(authenticationProvider())`

**질문 1-1.** 반환 타입은 `DaoAuthenticationProvider`인데 실제로 만드는 건 `LoginAttemptAuthenticationProvider`입니다. 이게 가능한 이유는?

**질문 1-2.** 원래 Spring Security가 주는 `DaoAuthenticationProvider`를 그대로 쓰지 않고 **상속해서 감싼** 이유는? 감싸지 않고 다른 방식으로 실패를 기록할 수 있는 방법에는 무엇이 있을까요? (힌트: 이벤트 리스너, 실패 핸들러)

내 메모:

---

## 3. 2단계 — 성공·실패를 어디서 기록하는가

`config/LoginAttemptAuthenticationProvider.java`

```java
@Override
public Authentication authenticate(Authentication authentication) throws AuthenticationException {
    String username = authentication.getName();
    try {
        Authentication result = super.authenticate(authentication);
        loginAttemptService.recordSuccess(username);
        return result;
    } catch (BadCredentialsException e) {
        loginAttemptService.recordFailure(username);
        throw e;
    }
}
```

**질문 2-1.** `catch`가 `BadCredentialsException`만 잡습니다. 계정이 잠겨 있을 때 던져지는 `LockedException`은 잡지 않습니다. 잠긴 계정에 계속 시도하면 실패 횟수가 더 올라갈까요? 왜 그렇게 설계했을까요?

**질문 2-2.** 실패를 기록한 뒤 `throw e;`로 다시 던집니다. 던지지 않고 삼키면 어떻게 될까요?

**질문 2-3.** 존재하지 않는 아이디로 로그인하면 어떤 예외가 나고 여기서 잡히나요? (힌트: `hideUserNotFoundExceptions`, `LoginLockoutFormTest`의 `unknownUsername...`)

내 메모:

---

## 4. 3단계 — 실패 한 번에 UPDATE가 3개 도는 이유

`user/service/LoginAttemptService.java`

```java
public static final int MAX_FAILED_ATTEMPTS = 5;
public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

@Transactional
public void recordFailure(String username) {
    LocalDateTime now = LocalDateTime.now();
    userRepository.clearExpiredLock(username, now);
    userRepository.incrementFailedAttempts(username);
    userRepository.lockIfExceeded(username, MAX_FAILED_ATTEMPTS, now.plus(LOCK_DURATION));
}
```

`user/repository/UserRepository.java` 52~80행의 쿼리 4개를 읽고 표를 채우세요.

| 메서드 | 한 줄 요약 (본인 말로) | `WHERE` 조건이 막아 주는 것 |
|---|---|---|
| `clearExpiredLock` | | |
| `incrementFailedAttempts` | | |
| `lockIfExceeded` | | |
| `resetFailures` | | |

**질문 3-1.** 이 코드를 "사용자를 조회 → 횟수 +1 → 저장"으로 쓰면 더 쉬워 보입니다. 동시에 요청 20개가 들어오면 무슨 일이 생길까요? 숫자로 예를 들어 설명해 보세요. (힌트: 읽은 값이 둘 다 3이면 저장하는 값은?)

**질문 3-2.** `incrementFailedAttempts`는 `set failedLoginAttempts = failedLoginAttempts + 1`처럼 **DB가 계산**합니다. 동시 요청 두 개가 같은 행을 UPDATE하면 DB 안에서는 어떻게 처리되나요? (힌트: 행 잠금)

**질문 3-3.** `lockIfExceeded`의 `WHERE`에는 `lockedUntil is null`이 있습니다. 이 조건이 없다면 이미 잠긴 계정에서 실패가 또 들어올 때 무슨 일이 생기나요? (힌트: 잠금 시각이 계속 뒤로 밀림)

**질문 3-4.** 메서드를 `clearExpiredLock → increment → lockIfExceeded` **순서**로 부릅니다. 순서를 바꾸면 어떤 상황에서 틀려질까요? (힌트: 잠금이 만료된 직후의 첫 실패)

**질문 3-5.** 세 메서드에 모두 붙은 `@Modifying(clearAutomatically = true, flushAutomatically = true)`는 각각 무엇을 하나요? 없으면 어떤 값을 잘못 읽게 되나요? (주석: "영속성 컨텍스트의 옛 값")

**질문 3-6.** `@Transactional`이 `recordFailure` 한 곳에만 붙어 있습니다. 세 UPDATE가 하나의 트랜잭션으로 묶이면 무엇이 좋은가요? 하나라도 실패하면 어떻게 되나요?

내 메모:

---

## 5. 4단계 — 잠긴 계정은 어떻게 막히는가

`user/entity/User.java` 85~87행

```java
public boolean isLocked() {
    return lockedUntil != null && lockedUntil.isAfter(LocalDateTime.now());
}
```

`user/service/UserService.java` 54~60행

```java
return org.springframework.security.core.userdetails.User.builder()
        .username(user.getUsername())
        .password(user.getPassword())
        .roles(user.getRole().name())
        .accountLocked(user.isLocked())
        .build();
```

**질문 4-1.** DB에는 `lockedUntil`이 남아 있는데 시각이 지났다면 `isLocked()`는 무엇을 반환하나요? 그럼 잠금 해제는 **누가, 언제** 하나요? (힌트: 배치 없음. 다음 로그인 시 `clearExpiredLock`)

**질문 4-2.** `accountLocked(true)`인 사용자를 Provider가 받으면 **비밀번호 검사보다 먼저** 막습니다 (주석 참고). 이 순서가 왜 중요한가요? 올바른 비밀번호로도 잠겨 있으면 실패하는 것이 테스트(`fiveWrong_thenCorrectPassword_redirectsToLocked`)에 있습니다. 반대로 비밀번호를 먼저 검사하면 어떤 정보가 공격자에게 새나요?

**질문 4-3.** `SecurityConfig`의 `failureHandler`는 `LockedException`이면 `?locked=true`, 그 외엔 `?error=true`로 보냅니다. 그럼 공격자는 "이 계정은 존재한다"는 걸 알 수 있나요? (`unknownUsername_neverRedirectsToLocked` 테스트를 함께 보세요)

내 메모:

---

## 6. 5단계 — 버그: 실패가 2번 기록되던 문제

`config/SecurityConfig.java` 72~75행

```java
// login-lockout-20261108: 부모(전역) AuthenticationManager 연결을 끊는다.
//   이 체인의 매니저가 인증에 실패하면 부모에게 같은 Provider로 한 번 더 시도시키는데
//   (전역 매니저에도 같은 빈이 자동 등록됨), 그러면 한 번의 로그인 실패가 2회로 기록되어
//   3번째 시도에 잠긴다. 위 provider만 쓰면 충분하다.
http.getSharedObject(AuthenticationManagerBuilder.class).parentAuthenticationManager(null);
```

**질문 5-1.** "인증 매니저가 부모에게 재위임한다"를 본인 말로 그림으로 그려 보세요. (`ProviderManager`는 자기 Provider들이 모두 실패하면 `parent`에게 다시 시도시킵니다.)

```
그림 (직접 그리기):


```

**질문 5-2.** 실패가 2번씩 기록되면 몇 번째 시도에 잠기나요? 계산해 보세요. 사용자 입장에서는 어떤 증상으로 보였을까요?

**질문 5-3.** 이 버그를 **테스트로 재현**한 것이 `LoginLockoutFormTest.oneWrongLogin_countsExactlyOnce` 입니다. 이 테스트는 어떤 값을 확인하나요? (`failedLoginAttempts`가 정확히 ___이어야 한다)

**질문 5-4.** 일부러 이 줄(`parentAuthenticationManager(null)`)을 지우면 위 테스트는 어떻게 되어야 할까요? (변이 확인) 이 확인을 왜 하는지 본인 말로 설명해 보세요.

내 메모:

---

## 7. 6단계 — 테스트가 무엇을 증명하는가

| 테스트 | 증명하는 것 | 이 테스트가 없다면 모를 수 있는 문제 |
|---|---|---|
| `LoginAttemptServiceTest` (5건) | 4회까지 잠기지 않음, 5회에 15분 잠금, 성공 시 초기화, 잠금 만료 후 1회부터 재시작, 없는 아이디 무시 | |
| `LoginAttemptConcurrencyTest` | 20개 스레드가 동시에 실패해도 정확히 20 | |
| `LoginLockoutFormTest` (5건) | 폼 로그인 전체 경로, 1회 실패는 정확히 1 증가 | |
| `LoginLockoutApiTest` | `/api/**` 체인에서 5회 실패 시 423 ACCOUNT_LOCKED, 잠금 만료 후 재로그인, 없는 아이디는 401 | |

**질문 6-1.** `LoginAttemptConcurrencyTest`는 클래스에 `@Transactional`을 **일부러 붙이지 않았습니다**(클래스 주석 참고). 붙이면 어떤 이유로 경합이 재현되지 않나요?

**질문 6-2.** 동시성 테스트가 20번 모두 통과해도 "동시성 문제가 없다"고 단정할 수 없습니다. 이 테스트가 못 보는 것은 무엇일까요? (힌트: H2, 스레드 수, 실행 시간)

**질문 6-3.** `failureAfterLockExpired_countsFromOne` 테스트는 어떤 실수를 막으려고 있나요? 이 테스트가 없었다면 사용자에게 어떤 일이 벌어질까요?

내 메모:

---

## 8. 이 구현의 한계

### 직접 확인한 것 (테스트로 검증)
- 5회째에 잠기고 15분 뒤 풀린다, 성공하면 초기화된다.
- 폼 로그인 한 번 실패는 정확히 1회로 기록된다(부모 매니저 문제 수정).
- 동시 20 스레드 실패가 유실되지 않는다. **H2 기준**입니다.

### 확인하지 못했거나 설계상 남은 것
- **계정을 일부러 잠글 수 있다.** 누구든 `admin`으로 5번 틀리면 관리자가 15분간 로그인하지 못합니다. 수동 해제 기능도 없습니다. 아이디 기준 잠금의 고전적인 약점입니다.
- **IP나 기기 기준의 제한이 없다.** 아이디만 기준이라 한 IP가 여러 계정에 한 번씩 시도(비밀번호 스프레이)하는 공격은 막지 못합니다.
- **실제 MySQL에서의 동시성은 확인하지 않았다.** UPDATE의 행 잠금 동작은 일반적으로 같지만, 이 프로젝트에서 MySQL로 재 본 적은 없습니다.
- **잠금 기록은 `users` 테이블의 컬럼뿐이라 감사 이력이 없다.** 언제 누가 몇 번 시도했는지 나중에 알 수 없습니다.
- 잠금 시도 자체에 대한 알림·메트릭은 이 기능에는 없습니다.

**질문 7.** 위 한계 중 **면접에서 먼저 꺼내 말할 1개**를 고른다면? 그 이유와, 본인이라면 어떻게 고치겠는지 한 줄로 적어 보세요.

내 메모:

---

## 9. 코드를 덮고 하는 자가 점검

코드와 이 문서를 모두 덮고, 소리 내어 설명해 보세요. 막히는 질문 번호를 체크하세요.

- [ ] 로그인 실패 한 번이 DB까지 가는 경로를 처음부터 끝까지 (1분)
- [ ] 실패 횟수를 "읽고 +1 저장"이 아니라 DB UPDATE로 한 이유 (30초)
- [ ] `lockIfExceeded`의 `WHERE` 조건이 하는 일 (30초)
- [ ] 실패가 2번 기록되던 원인과 고친 방법 (1분)
- [ ] 이 기능의 한계 한 가지와 개선 방향 (30초)
- [ ] "왜 테스트를 되돌려서 다시 실패시켜 봤나요?"에 대한 답 (30초)

막힌 곳이 없다면 이 메모들을 다듬어 블로그 글의 뼈대로 쓰면 됩니다.

### 글 뼈대 (그대로 써도 되는 제목 후보)
1. 증상: 5번 틀리면 잠겨야 하는데 3번에 잠긴다
2. 원인 추적: 인증 매니저가 부모에게 재위임한다
3. 두 번째 문제: 동시에 시도하면 제한을 넘을 수 있다
4. 검증: 수정을 되돌리면 테스트가 다시 실패한다
5. 남은 한계: 계정을 일부러 잠글 수 있다

> 글 첫머리에는 "AI 도구를 활용해 만든 학습 프로젝트"임을 한 줄로 밝히고, 위 메모에서 **본인이 직접 이해해서 쓴 부분**만 서술하는 것을 권합니다.
