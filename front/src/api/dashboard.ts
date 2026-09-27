// 대시보드 API 호출 (명세: result/api-spec.md 5-4)
//
// 3단계(골격) 시점에 이 호출을 넣은 이유: 로그인 화면(POST)뿐 아니라 로그인 후의 일반 GET 요청까지
// 실제 백엔드와 끝까지 연결되는지("쿠키가 유지되는가", "프록시가 정상 동작하는가") 확인할 최소한의
// 실제 화면이 필요했다. 완성된 대시보드 화면(그래프, 스타일 등)은 4단계에서 새로 만든다.
import { api } from './client'
import type { DashboardResponse } from './types'

export function fetchDashboard(): Promise<DashboardResponse> {
  return api.get<DashboardResponse>('/api/dashboard')
}
