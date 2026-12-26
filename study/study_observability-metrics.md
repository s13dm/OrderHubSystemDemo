# 📕 Study — 관측성: Actuator · Micrometer · Prometheus · Grafana

> 앱 안에서 무슨 일이 일어나는지 로그를 뒤지지 않고 숫자로 볼 수 있게 한다.

## 📑 목차
1. 배경/문제 · 2. 원인 · 3. 해결 방법 · 4. 테스트로 검증 · 5. 수정 전/후 비교 · 6. 남은 것 · 7. 체크리스트

## 1. 배경/문제
"결제가 얼마나 거부되는가", "커넥션 풀이 차는가", "낙관적 락 충돌이 실제로 있는가"에 답할 수 없었다. 측정 없이는 최적화 판단(재시도 vs 비관적 락)을 할 수 없다.

## 2. 원인
앱이 상태를 밖으로 내보내는 통로가 없었다. SQL 로그는 사건의 나열이라 추세를 볼 수 없다.

## 3. 해결 방법
```
앱 (Micrometer 카운터) → :9091/actuator/prometheus ← Prometheus가 5초마다 수집 ← Grafana가 그래프
```

| 결정 | 이유 |
|---|---|
| 관리 포트 9091 분리, 기본 127.0.0.1 | 지표에는 내부 정보가 담긴다. 서비스 포트로는 내보내지 않는다 |
| health·prometheus만 허용, 나머지 거부 | 나중에 노출 설정을 넓혀도 인증 없이 열리지 않게 |
| 커밋 뒤에 카운트 | 롤백된 주문이 지표에 남으면 안 된다 |
| 태그는 상태·결과만 | 주문 id 같은 값은 시계열을 폭증시킨다 |
| `orders.placed` (`.created` 아님) | Prometheus 예약 접미사라 이름이 바뀐다 |

**업무 지표**: `orders_placed_total`, `orders_status_changes_total{from,to}`, `payments_requests_total{outcome}`, `orders_lock_conflicts_total`
**기본 제공**: HikariCP, JVM, HTTP 응답 시간(히스토그램)

### 실행
```bash
docker compose --profile monitoring up --build
```
- Grafana http://localhost:3000 (admin / `GRAFANA_ADMIN_PASSWORD`, 기본 admin) → OrderHub 대시보드
- Prometheus http://localhost:9090
- 카운터는 첫 사건이 생긴 뒤에 나타난다. 처음에는 그래프가 비어 있는 것이 정상이다.

## 4. 테스트로 검증
- `BusinessMetricsRecordingTest`: 롤백된 주문은 안 센다, 상태 변경 태그, 결제 결과 3종
- `ActuatorEndpointTest`: 관리 포트 허용/거부, 서비스 포트 비노출
- `ManagementConfigTest`: 포트 분리·바인딩 주소·노출 목록
- 변이: 보안 체인 제거 → 2건 실패, 커밋 전 카운트 → 1건 실패
- 겪은 것: 거부 응답이 302였다. `sendError(403)`이 `/error`로 재디스패치되어 화면용 체인이 로그인으로 보냈다 → `HttpStatusEntryPoint`로 상태 코드만 작성

## 5. 수정 전/후 비교
| | 전 | 후 |
|---|---|---|
| 업무 현황 | SQL 조회·로그 | 지표 |
| 풀 포화 | 추측 | `hikaricp_connections_pending` |
| 상태 확인 | 없음 | `/actuator/health` |

## 6. 남은 것
- **Prometheus·Grafana 컨테이너는 실행해 보지 않았다** (설정 문법과 지표 이름만 확인)
- 알림 규칙 없음, 지표 보존 볼륨 없음(컨테이너를 지우면 사라짐), 이미지 태그가 `latest`
- 다음: 낙관적 락 부하 테스트를 돌리며 충돌률·풀 대기를 관찰

## 7. 체크리스트
- [ ] counter와 gauge의 차이를 이 프로젝트의 예로 설명할 수 있다
- [ ] 태그에 주문 id를 넣으면 안 되는 이유를 설명할 수 있다
- [ ] 커밋 전에 세면 어떤 거짓 지표가 생기는지 설명할 수 있다
- [ ] 관리 포트를 분리한 이유를 설명할 수 있다
