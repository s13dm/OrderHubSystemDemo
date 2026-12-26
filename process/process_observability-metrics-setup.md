# 📗 Process — 관측성 도입

> 브랜치 `observability-metrics-20261226`. 개념은 `study/study_observability-metrics.md`.

## 진행한 것
1. Actuator·Prometheus 레지스트리 의존성, 관리 포트 분리, 전용 보안 체인
2. `BusinessMetrics`로 업무 지표 정의, 상태 이력 저장 지점과 결제 경로에 연결
3. docker compose `monitoring` 프로필과 Grafana 대시보드(패널 8개)

## 검증
- 전체 테스트 통과, 변이 2종 확인
- 확인용 MySQL 스키마로 앱을 띄워 주문 생성·취소·결제(재전송 포함)를 일으키고 지표 이름과 값을 확인한 뒤 스키마 삭제
- `docker compose --profile monitoring config` 통과. 컨테이너 실행은 이미지 내려받기가 필요해 하지 않음

## 남은 것
- 사용자 PC에서 `docker compose --profile monitoring up --build`로 대시보드 확인
