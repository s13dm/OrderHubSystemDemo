# ─────────────────────────────────────────────────────────────
# 1단계(build stage): 소스코드를 빌드해서 실행 가능한 jar를 만듦
# ─────────────────────────────────────────────────────────────
# eclipse-temurin: OpenJDK 배포판 중 하나 (build.gradle의 toolchain 17과 맞춤)
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app

# 소스코드보다 먼저 "의존성 정의 파일"만 복사하는 이유:
#   Docker는 레이어(layer) 단위로 캐시를 씀 - build.gradle이 안 바뀌면
#   "의존성 다운로드" 레이어를 재사용하고, 자바 소스만 바뀐 재빌드에서
#   매번 전체 의존성을 다시 받지 않아도 됨 (빌드 속도 최적화)
COPY gradlew .
COPY gradle gradle
COPY build.gradle settings.gradle ./
RUN chmod +x gradlew
RUN ./gradlew dependencies --no-daemon || true

# 그 다음 실제 소스코드 복사 + 빌드
COPY src src
RUN ./gradlew bootJar --no-daemon -x test
# -x test : 이미지 빌드 시에는 테스트를 생략 (테스트는 별도로 ./gradlew test로 돌리는 게 정석)

# ─────────────────────────────────────────────────────────────
# 2단계(runtime stage): 빌드 결과물(jar)만 가져와서 실행
# ─────────────────────────────────────────────────────────────
# JDK가 아니라 JRE(실행 전용, 더 가벼움) 이미지를 씀
#   - 빌드에 필요한 컴파일러 등은 최종 이미지에 필요 없음
#   - 이렇게 "빌드용 이미지"와 "실행용 이미지"를 분리하는 걸 멀티스테이지 빌드라고 부름
#   - 최종 이미지 용량이 훨씬 작아짐 (Gradle, 소스코드, 중간 산출물이 전부 안 들어감)
FROM eclipse-temurin:17-jre
WORKDIR /app

# build stage에서 만든 jar만 복사해옴 (다른 건 전부 버려짐)
COPY --from=build /app/build/libs/*.jar app.jar

EXPOSE 8082

ENTRYPOINT ["java", "-jar", "app.jar"]
