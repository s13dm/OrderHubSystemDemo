# 📙 Study 3 — Docker & 배포 개념 정리

> `study_1.md`가 "소스코드 문법", `study_2.md`가 "설계 방법론"이었다면,
> 이 문서는 **배포/인프라 쪽 개념**을 정리한 노트입니다.
> 이 프로젝트를 Docker로 컨테이너화하면서(`Dockerfile`, `docker-compose.yml`) 실제로 마주친
> 개념들을, 다른 프로젝트에 그대로 옮겨써도 되는 일반적인 지식 위주로 정리했습니다.

---

## 📑 목차

1. [컨테이너란 무엇인가 — 왜 필요한가](#1-컨테이너란-무엇인가--왜-필요한가)
2. [이미지(Image) vs 컨테이너(Container)](#2-이미지image-vs-컨테이너container)
3. [`Dockerfile` — 이미지를 만드는 레시피](#3-dockerfile--이미지를-만드는-레시피)
4. [멀티스테이지 빌드(Multi-stage Build)](#4-멀티스테이지-빌드multi-stage-build)
5. [레이어 캐싱(Layer Caching)](#5-레이어-캐싱layer-caching)
6. [`docker-compose` — 여러 컨테이너 오케스트레이션](#6-docker-compose--여러-컨테이너-오케스트레이션)
7. [컨테이너 간 통신 — 서비스 이름이 곧 주소](#7-컨테이너-간-통신--서비스-이름이-곧-주소)
8. [환경변수로 설정 주입 — 12-Factor App](#8-환경변수로-설정-주입--12-factor-app)
9. [Healthcheck와 시작 순서 제어](#9-healthcheck와-시작-순서-제어)
10. [Volume — 컨테이너를 지워도 남는 데이터](#10-volume--컨테이너를-지워도-남는-데이터)
11. [이 프로젝트에 실제 적용한 전체 구성](#11-이-프로젝트에-실제-적용한-전체-구성)
12. [MySQL 8 "Public Key Retrieval is not allowed" 에러](#12-mysql-8-public-key-retrieval-is-not-allowed-에러)
13. [✅ 이해도 점검 체크리스트](#13-이해도-점검-체크리스트)

---

## 1. 컨테이너란 무엇인가 — 왜 필요한가

**"내 컴퓨터에서만 되는" 문제를 해결하는 게 컨테이너의 핵심 동기**입니다.

```
[컨테이너 없이]
개발자 PC: Java 17, MySQL 8.0 설치되어 있음 → 앱이 잘 돌아감
서버:      Java 11만 있음, MySQL 버전 다름 → 앱이 이상하게 동작하거나 아예 안 뜸

[컨테이너로]
"Java 17 + 이 앱 + 필요한 모든 것"을 하나의 상자(컨테이너)로 통째로 포장
→ 그 상자를 어디서 열든(내 PC든, 서버든, 클라우드든) 항상 똑같이 동작함
```

컨테이너는 **"애플리케이션 + 그걸 실행하는 데 필요한 모든 환경(OS 라이브러리, 런타임 등)을 하나로 묶어서, 어디서든 동일하게 실행되게 만드는 기술"**입니다.

### 가상머신(VM)과 무엇이 다른가 (참고)

| | 가상머신(VM) | 컨테이너 |
|---|---|---|
| 격리 단위 | 전체 OS를 통째로 가상화 (게스트 OS 커널까지 별도) | 호스트 OS의 커널을 공유하되, 프로세스/파일시스템만 격리 |
| 무게 | 무겁다 (GB 단위, 부팅에 분 단위 시간) | 가볍다 (MB 단위, 시작에 초 단위) |
| 격리 수준 | 더 강함 (커널까지 분리) | VM보다는 약함 (커널 공유) |

컨테이너가 훨씬 가볍기 때문에, 같은 서버에서 VM보다 훨씬 많은 인스턴스를 띄울 수 있고 시작도 즉각적입니다 — 그래서 요즘 배포 환경에서 컨테이너가 기본값처럼 쓰입니다.

---

## 2. 이미지(Image) vs 컨테이너(Container)

자주 헷갈리는 부분인데, 객체지향의 **클래스 vs 인스턴스** 관계와 똑같습니다.

- **이미지** = 클래스(설계도) — "이걸 실행하면 이런 상태가 된다"는 정적인 청사진
- **컨테이너** = 인스턴스(실행된 것) — 그 이미지를 실제로 "실행"한 결과물

```
Dockerfile (레시피)  --docker build-->  Image (청사진)  --docker run-->  Container (실행 중인 것)
```

같은 이미지에서 컨테이너를 여러 개 띄울 수도 있습니다 — 마치 같은 클래스로 인스턴스를 여러 개 만들 수 있는 것처럼.

---

## 3. `Dockerfile` — 이미지를 만드는 레시피

`Dockerfile`은 **"이 이미지를 어떤 순서로 만들지"**를 한 줄씩 명령어로 적어두는 파일입니다. 주요 명령어:

| 명령어 | 역할 |
|---|---|
| `FROM` | 어떤 베이스 이미지 위에서 시작할지 (예: `eclipse-temurin:17-jdk`) |
| `WORKDIR` | 이후 명령어들이 실행될 작업 디렉터리 지정 |
| `COPY` | 호스트(내 컴퓨터)의 파일을 이미지 안으로 복사 |
| `RUN` | 이미지를 만드는 "그 순간"(빌드 시점)에 실행할 명령어 |
| `EXPOSE` | 이 컨테이너가 어떤 포트를 쓰는지 문서화(실제 포트 개방은 `docker run -p`/`docker-compose ports`가 함) |
| `ENTRYPOINT` | 컨테이너가 "실행될 때"(런타임) 수행할 명령어 |

> 💡 **`RUN`과 `ENTRYPOINT`의 차이**: `RUN`은 이미지를 만드는 과정(빌드 타임)에 한 번 실행되고 결과가 이미지에 저장됩니다. `ENTRYPOINT`는 그 이미지로 컨테이너를 띄울 때마다(런타임) 실행되는 명령입니다.

---

## 4. 멀티스테이지 빌드(Multi-stage Build)

우리 `Dockerfile`은 `FROM`이 두 번 나옵니다:

```dockerfile
FROM eclipse-temurin:17-jdk AS build   # 1단계: 빌드용
WORKDIR /app
COPY gradlew . 
COPY gradle gradle
COPY build.gradle settings.gradle ./
RUN ./gradlew dependencies --no-daemon || true
COPY src src
RUN ./gradlew bootJar --no-daemon -x test

FROM eclipse-temurin:17-jre            # 2단계: 실행용
WORKDIR /app
COPY --from=build /app/build/libs/*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
```

- **왜 두 단계로 나누는가**: 빌드할 때 필요한 것(Gradle, 자바 컴파일러, 소스코드 전체)과, 실행할 때 필요한 것(만들어진 jar 파일 하나)이 완전히 다르기 때문입니다.
- 1단계(`AS build`로 이름 붙임)에서 만든 건 전부 버려지고, **딱 결과물(jar)만** `COPY --from=build`로 2단계에 가져옵니다.
- **효과**:
  - 최종 이미지 용량이 훨씬 작아짐 (Gradle, 소스코드, 중간 산출물이 전부 안 들어감)
  - 불필요한 빌드 도구가 없으니 보안 관점에서도 유리 (공격 표면 축소)
- `eclipse-temurin:17-jdk`(빌드용, 컴파일러 포함) vs `eclipse-temurin:17-jre`(실행용, 실행기만) — JDK와 JRE의 차이가 딱 이 두 단계의 차이와 대응됩니다.

---

## 5. 레이어 캐싱(Layer Caching)

Docker는 `Dockerfile`의 각 명령어(`COPY`, `RUN` 등)를 **레이어**로 쌓아가며 이미지를 만들고, **이전 레이어와 입력이 동일하면 재실행하지 않고 캐시를 재사용**합니다.

```dockerfile
COPY build.gradle settings.gradle ./     # ① 의존성 정의 파일만 먼저 복사
RUN ./gradlew dependencies --no-daemon || true   # ② 의존성 다운로드

COPY src src                              # ③ 소스코드는 나중에 복사
RUN ./gradlew bootJar --no-daemon -x test
```

- **왜 소스코드보다 `build.gradle`을 먼저 복사하는가**: 자바 코드만 고쳐서 재빌드하면, `build.gradle`이 안 바뀌었으니 ①②(의존성 다운로드) 레이어는 캐시에서 그대로 재사용됩니다 → 인터넷에서 라이브러리를 매번 다시 안 받아도 됨 → 재빌드 속도가 훨씬 빨라짐.
- 반대로 소스코드를 먼저 복사했다면: 코드 한 줄만 바꿔도 그 이후 모든 레이어(의존성 다운로드 포함)의 캐시가 무효화되어 매번 처음부터 다시 받아야 합니다.

> 💡 **일반화하면**: "자주 안 바뀌는 것을 먼저, 자주 바뀌는 것을 나중에" 배치하는 게 레이어 캐싱을 최대한 활용하는 원칙입니다.

---

## 6. `docker-compose` — 여러 컨테이너 오케스트레이션

`Dockerfile`은 **컨테이너 하나**를 어떻게 만들지 정의하는 것이고, `docker-compose.yml`은 **여러 컨테이너를 어떻게 "함께" 띄우고 서로 연결할지** 정의하는 것입니다.

```yaml
services:
  mysql:
    image: mysql:8.0
    ...
  app:
    build: .
    depends_on:
      mysql:
        condition: service_healthy
    ...
```

우리 프로젝트는 `app`(우리 Spring Boot 앱)과 `mysql`(DB), 최소 두 개의 컨테이너가 항상 함께 있어야 동작합니다. 이걸 매번 `docker run`을 여러 번 따로 쳐서 관리하는 대신, `docker-compose.yml` 파일 하나에 **"이 서비스들이 어떻게 구성되고 서로 어떤 관계인지"**를 선언해두고 `docker compose up` 한 번으로 전부 띄웁니다.

---

## 7. 컨테이너 간 통신 — 서비스 이름이 곧 주소

```yaml
environment:
  SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/orderdb...
```

- 로컬(컨테이너 없이) 개발할 땐 `localhost:3306`이었는데, 컨테이너 안에서는 **`mysql`이라는 서비스 이름 자체가 그 컨테이너를 가리키는 주소(내부 DNS처럼)**가 됩니다.
- 컨테이너는 기본적으로 서로 격리되어 있어서, `docker-compose`가 같은 네트워크로 묶어줘야 서로 이름으로 찾아갈 수 있습니다. **같은 `docker-compose.yml`의 `services:` 아래 정의된 것들은 자동으로 하나의 네트워크에 묶입니다** — 별도 네트워크 설정을 안 해도 서비스 이름으로 서로를 찾을 수 있는 이유.

> 💡 **`localhost`가 안 통하는 이유**: 컨테이너 안에서 `localhost`는 "그 컨테이너 자기 자신"을 가리킵니다. `mysql` 컨테이너 안의 MySQL을 `app` 컨테이너에서 `localhost`로 접속하려 하면, `app` 컨테이너 자기 자신에게 접속을 시도하는 셈이라 실패합니다. 그래서 반드시 **상대방의 서비스 이름**으로 접속해야 합니다.

---

## 8. 환경변수로 설정 주입 — 12-Factor App

```yaml
environment:
  SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/orderdb?useSSL=false&serverTimezone=Asia/Seoul&characterEncoding=UTF-8
  SPRING_DATASOURCE_USERNAME: root
  SPRING_DATASOURCE_PASSWORD: 1234
  SPRING_JPA_HIBERNATE_DDL_AUTO: create
```

Spring Boot는 `application.yaml`의 설정값(`spring.datasource.url` 등)을 **환경변수로 덮어쓸 수 있게** 설계되어 있습니다. 변환 규칙은 대략 "점(`.`)과 하이픈(`-`)을 밑줄(`_`)로 바꾸고 전부 대문자로" — 이걸 **relaxed binding**이라 부릅니다.

- **로컬 개발**: `application.yaml`의 `localhost:3306` 그대로 사용
- **도커 실행**: `application.yaml` 파일은 안 건드리고, `docker-compose.yml`의 `environment:`에서 `mysql:3306`으로 덮어씀

→ **"같은 빌드 결과물(jar)을 환경마다 다른 설정으로 재사용한다"**는 원칙입니다. 이게 유명한 **[12-Factor App](https://12factor.net/)** 방법론의 세 번째 항목 **"Config"** — *"설정은 코드가 아니라 환경(environment)에 저장하라"*는 원칙을 그대로 실천한 것입니다.

> 💡 **왜 이게 중요한가**: 만약 환경마다 다른 `application.yaml` 파일을 따로 만들어 매번 다시 빌드해야 한다면, "로컬에서 빌드 테스트한 jar"와 "운영에 배포하는 jar"가 서로 다른 결과물이 되어버립니다. **"빌드는 한 번, 배포는 여러 환경에"**가 안전한 배포의 기본 원칙이고, 환경변수로 설정을 분리하면 이게 가능해집니다.

---

## 9. Healthcheck와 시작 순서 제어

```yaml
mysql:
  healthcheck:
    test: ["CMD", "mysqladmin", "ping", "-h", "localhost", "-uroot", "-p1234"]
    interval: 5s
    timeout: 5s
    retries: 10

app:
  depends_on:
    mysql:
      condition: service_healthy
```

- `depends_on: mysql`만 쓰면, "mysql **컨테이너가 시작되긴 했다**"까지만 보장합니다. **컨테이너가 시작된 것과 그 안의 MySQL 프로세스가 "접속 받을 준비"가 된 것은 다른 이야기**입니다 (MySQL은 초기화에 몇 초씩 걸릴 수 있음).
- `healthcheck`는 "이 컨테이너가 진짜로 정상 동작 중인지"를 주기적으로 확인하는 절차를 정의합니다. `interval: 5s`마다 `test`에 적힌 명령을 실행해서, 성공하면 "healthy" 상태로 표시합니다.
- `condition: service_healthy`로 **그 healthcheck를 통과할 때까지 app 컨테이너 시작을 미룹니다.**

> ⚠️ **이게 없으면 생기는 문제**: `app`이 `mysql` 컨테이너가 뜨자마자(아직 내부 초기화 중인데) DB 접속을 시도하면 연결 실패로 앱이 죽어버릴 수 있습니다. `restart: on-failure`를 같이 걸어두면 이런 타이밍 문제로 한 번 실패해도 자동으로 재시도합니다.

---

## 10. Volume — 컨테이너를 지워도 남는 데이터

```yaml
volumes:
  - mysql_data:/var/lib/mysql
```

컨테이너는 기본적으로 **"멈추고 지우면 그 안의 데이터도 다 사라지는" 임시적인 존재**입니다(컨테이너의 파일시스템은 이미지 위에 얇게 덧씌워진 "쓰기 가능한 레이어"일 뿐이라, 컨테이너를 지우면 그 레이어도 같이 사라짐).

`volumes`는 컨테이너 내부의 특정 경로(`/var/lib/mysql`, MySQL이 실제 데이터 파일을 저장하는 곳)를 **컨테이너의 생명주기와 무관하게 호스트 쪽에 별도로 보존**해두는 장치입니다.

| 명령어 | 결과 |
|---|---|
| `docker compose down` | 컨테이너만 삭제, `mysql_data` 볼륨은 그대로 남음 → 다시 `up` 하면 이전 데이터 그대로 |
| `docker compose down -v` | 컨테이너 + 볼륨까지 전부 삭제 → 완전 초기화 |

---

## 11. 이 프로젝트에 실제 적용한 전체 구성

### `Dockerfile` 전체

```dockerfile
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY gradlew .
COPY gradle gradle
COPY build.gradle settings.gradle ./
RUN chmod +x gradlew
RUN ./gradlew dependencies --no-daemon || true
COPY src src
RUN ./gradlew bootJar --no-daemon -x test

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/build/libs/*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
```

- `chmod +x gradlew` : 리눅스 컨테이너 안에서 `gradlew` 스크립트를 실행 가능하게 권한을 부여 (git으로 복사되어 온 파일이 실행 권한을 안 가지고 있을 수 있어서)
- `-x test` : 이미지를 빌드할 때는 테스트를 생략 (테스트는 `./gradlew test`로 별도 실행하는 게 정석 — 이미지 빌드와 테스트 실행은 다른 관심사)

### `docker-compose.yml` 전체

```yaml
services:
  mysql:
    image: mysql:8.0
    environment:
      MYSQL_ROOT_PASSWORD: 1234
      MYSQL_DATABASE: orderdb
    ports:
      - "3307:3306"   # 호스트 3307 -> 컨테이너 3306 (로컬 MySQL과 포트 충돌 방지)
    volumes:
      - mysql_data:/var/lib/mysql
    healthcheck:
      test: ["CMD", "mysqladmin", "ping", "-h", "localhost", "-uroot", "-p1234"]
      interval: 5s
      timeout: 5s
      retries: 10

  app:
    build: .
    depends_on:
      mysql:
        condition: service_healthy
    ports:
      - "8082:8082"
    environment:
      SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/orderdb?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8
      SPRING_DATASOURCE_USERNAME: root
      SPRING_DATASOURCE_PASSWORD: 1234
      SPRING_JPA_HIBERNATE_DDL_AUTO: create
    restart: on-failure

volumes:
  mysql_data:
```

### `ports`의 두 숫자가 헷갈릴 때

```yaml
ports:
  - "3307:3306"
  #  ↑     ↑
  # 호스트  컨테이너
```

**"호스트:컨테이너"** 순서입니다. `mysql` 서비스 정의 안에서 컨테이너 쪽은 항상 `3306`(MySQL 기본 포트) 그대로 두고, 호스트(내 컴퓨터) 쪽만 `3307`로 바꿔서 로컬에 이미 떠 있을 수 있는 MySQL(3306)과의 충돌을 피했습니다. **컨테이너 사이의 통신(`app` → `mysql`)은 이 포트 매핑과 무관하게 항상 컨테이너 내부 포트(`3306`)를 씁니다** — `SPRING_DATASOURCE_URL`에 `mysql:3306`이라고 쓴 이유가 이것.

### `.dockerignore`

```
.git
.gradle
build
*.md
.idea
*.iml
loadtest
*.log
```

`.gitignore`와 똑같은 문법으로, **`docker build` 시 이미지 빌드 컨텍스트로 전송하지 않을 파일**을 지정합니다. 이게 없으면 `.git` 폴더 전체나 이전 빌드 산출물(`build/`)까지 매번 Docker 데몬으로 전송되어 빌드가 느려지고, 최악의 경우 불필요한 파일이 이미지에 섞여 들어갈 수도 있습니다.

---

## 12. MySQL 8 "Public Key Retrieval is not allowed" 에러

### 배경/문제

로컬에서 `./gradlew bootRun`으로 앱을 띄우면 다음과 같은 에러로 DB 커넥션 자체가 실패할 수 있습니다.

```
org.hibernate.exception.JDBCConnectionException: Unable to obtain isolated JDBC connection [Public Key Retrieval is not allowed]
Caused by: java.sql.SQLNonTransientConnectionException: Public Key Retrieval is not allowed
    at com.mysql.cj.jdbc.exceptions.SQLError.createSQLException(...)
    ...
```

### 원인

MySQL 8부터 기본 인증 방식이 `caching_sha2_password`로 바뀌었습니다. 이 방식은 클라이언트가 보낸 비밀번호를 서버가 검증할 때, **서버의 RSA 공개키로 암호화해서 보내야** 합니다. 그런데 우리 연결 문자열은 `useSSL=false`(암호화 안 된 연결)를 쓰고 있어서, 드라이버가 "암호화되지 않은 채널로 공개키를 주고받는 건 위험할 수 있다"고 보고 **기본적으로 이 요청을 차단**합니다. 그 결과 커넥션 자체가 맺어지지 못하고 위 예외가 발생합니다.

> 💡 **왜 Docker에서는 안 겪었나**: `docker-compose.yml`의 `app` 서비스는 처음부터 `SPRING_DATASOURCE_URL` 환경변수에 `allowPublicKeyRetrieval=true`를 포함해서 만들었기 때문입니다(8장 "환경변수로 설정 주입" 참고). 반면 로컬 실행(`./gradlew bootRun`)은 `src/main/resources/application.yaml`의 값을 그대로 쓰는데, 거기엔 이 옵션이 빠져 있어서 **같은 원인의 에러가 로컬에서만 뒤늦게 재발**했습니다.

### 해결 방법

JDBC URL에 `allowPublicKeyRetrieval=true`를 추가해서, 드라이버가 서버의 RSA 공개키를 요청하는 것을 명시적으로 허용합니다.

```yaml
# src/main/resources/application.yaml
url: jdbc:mysql://localhost:3306/orderdb?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8
```

> ⚠️ **운영 환경이라면 다른 선택을 해야 함**: `allowPublicKeyRetrieval=true` + `useSSL=false` 조합은 "암호화되지 않은 채널로 공개키 요청을 허용한다"는 뜻이라, 로컬/사내망처럼 네트워크를 신뢰할 수 있는 개발 환경에서만 쓰는 게 적절합니다. 운영 환경에서는 `useSSL=true`(또는 `sslMode=REQUIRED`)로 연결 자체를 암호화하는 게 정석입니다 — 그러면 공개키 교환도 이미 암호화된 채널 안에서 이뤄지므로 이 옵션이 따로 필요 없습니다.

### 테스트로 검증

이 설정은 "로컬 MySQL(비-SSL, `caching_sha2_password`)로의 JDBC 커넥션 성립 여부"에 관한 인프라 설정값이라, `./gradlew test`가 쓰는 테스트 환경(H2 인메모리, `src/test/resources/application.yaml`)에는 영향이 없고 자동화된 회귀 테스트로 재현하기도 어렵습니다(CI에 비-SSL MySQL 8 컨테이너를 별도로 띄워야 함). 대신 `./gradlew bootRun`으로 로컬 MySQL에 실제 접속해 `HikariPool-1 - Start completed` 로그가 뜨는지로 수동 검증했습니다.

---

## 13. ✅ 이해도 점검 체크리스트

- [ ] 컨테이너가 "내 컴퓨터에서만 되는" 문제를 어떻게 해결하는지 설명할 수 있는가?
- [ ] 이미지와 컨테이너의 관계를 클래스/인스턴스에 비유해서 설명할 수 있는가?
- [ ] `RUN`과 `ENTRYPOINT`의 실행 시점 차이를 설명할 수 있는가? (빌드 타임 vs 런타임)
- [ ] 멀티스테이지 빌드에서 왜 `FROM`이 두 번 나오는지, 최종 이미지에 무엇이 남고 무엇이 버려지는지 설명할 수 있는가?
- [ ] `build.gradle`을 소스코드보다 먼저 `COPY`하는 이유(레이어 캐싱)를 설명할 수 있는가?
- [ ] 컨테이너 안에서 `localhost` 대신 서비스 이름(`mysql`)으로 접속해야 하는 이유를 설명할 수 있는가?
- [ ] `SPRING_DATASOURCE_URL` 같은 환경변수가 `application.yaml`의 어떤 설정을 덮어쓰는지, 왜 파일을 직접 안 고치고 이렇게 하는지 설명할 수 있는가? (12-Factor App)
- [ ] `depends_on`만으로는 부족하고 `healthcheck` + `condition: service_healthy`가 왜 추가로 필요한지 설명할 수 있는가?
- [ ] `docker compose down`과 `docker compose down -v`의 차이를 설명할 수 있는가?
- [ ] `ports`의 `"3307:3306"`에서 어느 쪽이 호스트고 어느 쪽이 컨테이너인지, 컨테이너 간 통신엔 왜 이 매핑이 안 쓰이는지 설명할 수 있는가?
- [ ] `allowPublicKeyRetrieval=true`가 왜 필요한지(`caching_sha2_password` + 비-SSL 연결), 운영 환경에서는 왜 대신 `useSSL=true`를 써야 하는지 설명할 수 있는가?

---

*(실제 파일: 프로젝트 루트의 `Dockerfile`, `docker-compose.yml`, `.dockerignore` 참고.)*
