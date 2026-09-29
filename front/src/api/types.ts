// 백엔드 API 응답 타입 — result/api-spec.md 6장(공통 DTO)과 1:1로 대응한다.
// 실제 도메인(상품/주문) 응답 타입은 4단계(화면 구현)에서 각 화면을 만들며 추가한다.

export type Role = 'USER' | 'ADMIN'

export interface UserResponse {
  username: string
  email: string
  role: Role
}

// POST /api/auth/register 요청 본문 - 백엔드 RegisterRequest와 필드를 맞춘다 (role 없음)
export interface RegisterPayload {
  username: string
  email: string
  password: string
  confirmPassword: string
}

export interface OrderStats {
  total: number
  pending: number
  processing: number
  completed: number
  cancelled: number
}

export interface DashboardResponse {
  username: string
  role: Role
  stats: OrderStats
}
