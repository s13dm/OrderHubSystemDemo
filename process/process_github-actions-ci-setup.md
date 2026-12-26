# 📗 Process — GitHub Actions CI 도입

> 브랜치 `ci-github-actions-20261226`. 개념은 `study/study_github-actions-ci.md`.

## 진행한 것
- `.github/workflows/ci.yml` 추가 (JDK 17 temurin, `./gradlew test`, 실패 시 리포트 업로드)
- 서드파티 캐시 액션 없이 `setup-java`의 `cache: gradle` 사용

## 결정 사항
- MySQL 서비스 컨테이너는 넣지 않음(테스트가 H2 사용). Testcontainers는 별도 과제.
- 브랜치 보호 규칙은 저장소 설정이라 사용자 몫.

## 검증
- PR에서 워크플로가 실제로 실행된 결과를 PR 체크로 확인한다.
