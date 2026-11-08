# 📕 Study — 로그인 실패 횟수 제한: Provider 한 곳에서 처리하고, 동시 요청에도 안 뚫리게

> 5회 연속 실패 시 15분 동안 계정을 잠그는 기능을 만들었다.
> 화면 폼과 JSON 로그인이 같은 `AuthenticationProvider`를 쓴다는 점을 이용해 한 곳에서 처리했고,
> 그 과정에서 **부모 AuthenticationManager 때문에 실패가 2번 기록되는 함정**과 **동시 요청 유실 문제**를 만났다.

---

## 목차

1. 배경/문제
2. 정책 결정
3. 설계: 왜 Provider인가
4. 함정 1 — 부모 AuthenticationManager가 Provider를 한 번 더 호출한다
5. 함정 2 — 읽고 +1 저장하면 동시 요청이 유실된다
6. 응답/보안 트레이드오프
7. 테스트로 검증
8. 수정 전/후 비교
9. 체크리스트

---

## 1. 배경/문제

- 비밀번호를 틀려도 횟수 제한이 없어서 같은 아이디에 비밀번호를 무제한으로 시도할 수 있었다 (브루트포스).
- `UserService.loadUserByUsername()`은 `User.builder()`에 이름·비밀번호·권한만 넣어, 잠금 상태를 표현할 수단도 없었다.
- 로그인 경로가 **두 갈래**다.
  - 화면: `POST /auth/login` → Security 필터(`formLogin`)가 처리
  - API: `POST /api/auth/login` → `AuthApiController`가 `AuthenticationManager`를 직접 호출
  - 한쪽에만 막으면 다른 쪽으로 우회된다.

## 2. 정책 결정

| 항목 | 결정 |
|---|---|
| 한도 | 5회 연속 실패 → 15분 잠금 |
| 기준 | 계정(아이디) 기준만 (IP 기준은 이번 범위 밖) |
| 저장소 | DB (`users.failed_login_attempts`, `users.locked_until`) |
| 잠금 안내 | 잠긴 계정에는 잠금 안내 표시 |

DB에 저장한 이유: 재시작해도 유지되고, 서버가 여러 대여도 동작한다. 메모리(Map)는 재시작하면 초기화되고 인스턴스 간 공유가 안 된다.

## 3. 설계: 왜 Provider인가

두 로그인 경로는 모두 **같은 `DaoAuthenticationProvider` 빈**을 거친다. 그래서 이 Provider를 상속한
`LoginAttemptAuthenticationProvider`에서 한 번만 처리한다.

```java
public Authentication authenticate(Authentication authentication) {
    try {
        Authentication result = super.authenticate(authentication);
        loginAttemptService.recordSuccess(username);   // 성공 → 연속 실패 초기화
        return result;
    } catch (BadCredentialsException e) {
        loginAttemptService.recordFailure(username);   // 비밀번호 불일치/없는 아이디 → 실패 기록
        throw e;
    }
}
```

**잠금 자체는 Spring Security의 기본 기능을 쓴다.** `loadUserByUsername()`이 `.accountLocked(user.isLocked())`를 주면,
`DaoAuthenticationProvider`가 **비밀번호를 검사하기 전에** `LockedException`을 던진다.

- 잠금 중에는 올바른 비밀번호도 거부된다.
- 잠금 중에는 비밀번호 검사 자체가 일어나지 않아, `BadCredentialsException` catch에 걸리지 않으므로 횟수가 더 늘지 않는다.
- 없는 아이디는 `BadCredentialsException`이 되지만, 기록 쿼리가 0행을 갱신하므로 아무 일도 일어나지 않는다.

잠금 만료는 별도 작업 없이 `isLocked()`가 `lockedUntil`과 현재 시각을 비교해서 처리한다.
만료 후 첫 실패 때 `clearExpiredLock`으로 횟수를 0부터 다시 센다 (안 하면 해제 직후 첫 실패에 곧바로 재잠금된다).

## 4. 함정 1 — 부모 AuthenticationManager가 Provider를 한 번 더 호출한다

### 증상

화면 폼 테스트에서 "4회 틀린 뒤 올바른 비밀번호로 성공" 테스트가 실패했다. 3번째 시도에 이미 `?locked=true`로 이동했다.
틀린 로그인 한 번이 **실패 2회**로 기록되고 있었다. (API 경로 테스트는 통과)

### 원인

폼 로그인 체인의 `AuthenticationManager`는 **부모(전역) 매니저**를 가진다. 전역 매니저에도 같은 `DaoAuthenticationProvider`
빈이 자동으로 등록되어 있어서, 로컬 매니저에서 실패하면 **부모가 같은 Provider를 한 번 더 호출**한다.
API 경로는 `new ProviderManager(authenticationProvider)`로 부모 없이 직접 만들어서 영향이 없었다.

(원인은 이 구조로 추정했고, 부모 연결을 끊자 문제가 사라져 확인했다. Provider 호출 횟수를 로그로 직접 세어 보지는 않았다.)

### 해결

```java
http.getSharedObject(AuthenticationManagerBuilder.class).parentAuthenticationManager(null);
```

폼 체인이 부모로 위임하지 않게 한다. 이 체인은 `.authenticationProvider(...)`로 직접 등록한 Provider만으로 충분하다.

### 교훈

- "인증 실패 시 부수효과(횟수 기록)"를 Provider에 넣을 때는 **Provider가 한 요청에 몇 번 불리는지** 먼저 의심해야 한다.
- 이 함정은 **경로별로 따로 테스트**했기 때문에 발견됐다. API 테스트만 있었다면 놓쳤을 것이다.
- 회귀 방지: `oneWrongLogin_countsExactlyOnce` — 한 번 틀리면 횟수가 정확히 1 증가하는지 확인한다.

## 5. 함정 2 — 읽고 +1 저장하면 동시 요청이 유실된다

```java
// 위험한 방식
user.setFailedLoginAttempts(user.getFailedLoginAttempts() + 1);   // 읽기 → +1 → 쓰기
```

두 요청이 동시에 같은 값(예: 3)을 읽으면 둘 다 4로 저장해서 증가분 하나가 사라진다.
공격자가 비밀번호를 **병렬로** 여러 개 보내면 잠금 한도를 넘겨서 계속 시도할 수 있다.

해결: DB가 한 문장으로 증가시키게 한다.

```sql
update users set failed_login_attempts = failed_login_attempts + 1 where username = ?
```

- 행 잠금으로 직렬화되어 유실이 없다.
- 잠금 설정도 `lockIfExceeded`로 "횟수가 한도 이상이고 아직 안 잠겼다면 잠금 시각 설정"을 한 문장으로 처리한다 (조건 확인과 갱신 사이에 틈이 없다).
- `@Modifying(clearAutomatically = true)`: 벌크 UPDATE는 영속성 컨텍스트를 거치지 않으므로, 이후 조회가 옛 값을 보지 않게 한다.

`recordFailure`의 `@Transactional`은 기본(REQUIRED)이다. 로그인 경로(필터/컨트롤러)에는 바깥 트랜잭션이 없어서 매번 독립적으로 커밋된다.
(바깥 트랜잭션이 있으면 실패 예외로 롤백될 때 이 기록도 같이 사라진다.)

## 6. 응답/보안 트레이드오프

| 항목 | 선택 | 대가 |
|---|---|---|
| 잠금 안내 표시 | 잠긴 계정에 "잠겼습니다" 안내 | 5회 실패 후에만 안내가 나오므로 **그 아이디가 존재한다는 사실이 드러남**. 없는 아이디는 영원히 일반 실패 메시지만 나옴 |
| 계정 기준 잠금 | 구현 단순, 프록시 뒤 IP 판별 불필요 | 남의 아이디를 일부러 틀려서 **잠가 버리는 공격(DoS)** 이 가능 |
| HTTP 상태 | API는 **423 Locked** (`ACCOUNT_LOCKED`) | 429(Too Many Requests)도 후보였으나, 요청자가 아니라 "계정"이 잠긴 상태라 423을 택함 |

- 로그인 실패 메시지("아이디 또는 비밀번호가 올바르지 않습니다")는 기존처럼 통일되어 있다.
- 잠금이 걸린 `admin` 계정도 15분 동안 로그인할 수 없다. 관리자 수동 해제 기능은 아직 없다.

## 7. 테스트로 검증

| 테스트 | 검증 내용 |
|---|---|
| `LoginAttemptServiceTest` | 4회 미잠금 / 5회 15분 잠금 / 성공 시 초기화 / 만료 후 첫 실패는 1부터 / 없는 아이디 무시 |
| `LoginAttemptConcurrencyTest` | 20개 스레드 동시 실패 → 횟수가 정확히 20 (유실 없음) |
| `LoginLockoutApiTest` | 5회 후 올바른 비밀번호도 423 / 4회 후 성공하면 초기화 / 만료 후 로그인 / 없는 아이디는 계속 401 |
| `LoginLockoutFormTest` | 폼에서 같은 규칙, `?locked=true` 이동, 한 번 틀리면 정확히 1 증가 |

**TDD**: 7건 실패(Red) → 구현 → 폼 경로에서 2건 추가 실패 발견 → 부모 매니저 문제 해결 → 전체 통과.

**변이 확인**
- 횟수 증가를 "읽고 +1 저장"으로 바꾸면 동시성 테스트가 **3번 모두 실패**했다.
- `.accountLocked(user.isLocked())`를 지우면 "잠긴 뒤 올바른 비밀번호도 차단" 테스트(API·폼)가 실패했다.

## 8. 수정 전/후 비교

| | 수정 전 | 수정 후 |
|---|---|---|
| 비밀번호 시도 | 무제한 | 5회 연속 실패 시 15분 잠금 |
| 로그인 경로 | 제한 없음 | 화면 폼·JSON 모두 같은 Provider에서 처리 |
| 동시 요청 | - | DB 원자적 UPDATE로 유실 없음 |
| 화면 안내 | 항상 같은 실패 메시지 | 잠긴 계정이면 잠금 안내 (`?locked=true`) |
| API 응답 | 401만 | 잠금 시 423 `ACCOUNT_LOCKED` |

## 9. 체크리스트

- [x] 화면 폼과 JSON 로그인 두 경로를 각각 테스트했다
- [x] 한 번의 실패가 정확히 한 번만 기록되는지 확인했다
- [x] 동시 요청 유실을 테스트와 변이 확인으로 검증했다
- [x] 없는 아이디에는 잠금 안내가 노출되지 않는다
- [ ] IP 기준 제한은 미구현 (계정 기준만) — 한 IP에서 여러 아이디를 순회하는 공격은 막지 못함
- [ ] 한도(5회)와 시간(15분)이 코드 상수다 — 설정 파일로 빼면 환경별 조정 가능
- [ ] 관리자 수동 잠금 해제 기능 없음 (관리자 계정이 잠기면 15분 대기)
- [ ] 잠금/해제 이력(감사 로그) 미기록
