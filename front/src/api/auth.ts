// 인증 API 호출 (명세: result/api-spec.md 5-1)
import { api } from './client'
import type { UserResponse } from './types'

export function fetchCurrentUser(): Promise<UserResponse> {
  return api.get<UserResponse>('/api/auth/me')
}

export function login(username: string, password: string): Promise<UserResponse> {
  return api.post<UserResponse>('/api/auth/login', { username, password })
}

export function logout(): Promise<void> {
  return api.post<void>('/api/auth/logout')
}
