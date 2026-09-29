// 인증 API 호출 (명세: result/api-spec.md 5-1)
import { api } from './client'
import type { RegisterPayload, UserResponse } from './types'

export function fetchCurrentUser(): Promise<UserResponse> {
  return api.get<UserResponse>('/api/auth/me')
}

// role은 요청에 없다 - 백엔드 RegisterRequest에도 필드 자체가 없어서 항상 USER로 가입된다
// (study/study_20260927_3.md §5 "권한 상승 방지"). 자동 로그인은 하지 않는다(기존 동작 유지).
export function register(payload: RegisterPayload): Promise<UserResponse> {
  return api.post<UserResponse>('/api/auth/register', payload)
}

export function login(username: string, password: string): Promise<UserResponse> {
  return api.post<UserResponse>('/api/auth/login', { username, password })
}

export function logout(): Promise<void> {
  return api.post<void>('/api/auth/logout')
}
