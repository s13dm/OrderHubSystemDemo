import { createContext, useContext, useEffect, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { fetchCurrentUser, login as loginRequest, logout as logoutRequest } from '../api/auth'
import { ApiError, setUnauthorizedHandler } from '../api/client'
import type { UserResponse } from '../api/types'

/**
 * 로그인 상태를 앱 전체에서 공유하는 컨텍스트
 *
 * 앱 시작 시 GET /api/auth/me를 한 번 호출해 로그인 여부를 확인한다. 이 호출은 두 가지 역할을 겸한다
 * (result/api-spec.md 2장):
 *   1. "지금 로그인되어 있는가"를 알아낸다 (200 → 로그인됨, 401 → 비로그인)
 *   2. 401 응답에도 XSRF-TOKEN 쿠키가 실려 오므로, 이후 로그인/주문 등 POST 요청에 필요한
 *      CSRF 토큰을 앱을 켜자마자 미리 확보해 둔다.
 *
 * 401은 "에러"가 아니라 "비로그인 상태"라는 정상적인 결과이므로, React Query의 에러로 흘려보내지 않고
 * queryFn 안에서 잡아 user: null로 바꿔 반환한다. (그 외 예외는 그대로 던져 React Query가 에러로 다룬다)
 */

interface AuthContextValue {
  user: UserResponse | null
  isLoading: boolean
  login: (username: string, password: string) => Promise<void>
  loginError: string | null
  isLoggingIn: boolean
  logout: () => Promise<void>
}

const AuthContext = createContext<AuthContextValue | null>(null)

async function fetchCurrentUserOrNull(): Promise<UserResponse | null> {
  try {
    return await fetchCurrentUser()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return null
    throw e
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()

  const { data: user, isLoading } = useQuery({
    queryKey: ['currentUser'],
    queryFn: fetchCurrentUserOrNull,
    retry: false, // 401은 재시도해도 결과가 같으므로 불필요한 재요청을 막는다
  })

  // api 클라이언트가 "프레임워크를 모르는" 순수 함수로 남아 있어야 하므로(client.ts 주석 참고),
  // 401을 받았을 때 할 일(로그인 상태 초기화)은 여기서 콜백으로 등록해 둔다.
  // 세션이 도중에 만료된 경우(예: 다른 탭에서 로그아웃) 어떤 API 호출에서든 이 콜백이 호출된다.
  useEffect(() => {
    setUnauthorizedHandler(() => {
      queryClient.setQueryData(['currentUser'], null)
    })
    return () => setUnauthorizedHandler(null)
  }, [queryClient])

  const loginMutation = useMutation({
    mutationFn: ({ username, password }: { username: string; password: string }) =>
      loginRequest(username, password),
    onSuccess: (loggedInUser) => {
      queryClient.setQueryData(['currentUser'], loggedInUser)
    },
  })

  const logoutMutation = useMutation({
    mutationFn: logoutRequest,
    onSuccess: () => {
      queryClient.setQueryData(['currentUser'], null)
    },
  })

  const value: AuthContextValue = {
    user: user ?? null,
    isLoading,
    login: async (username, password) => {
      await loginMutation.mutateAsync({ username, password })
    },
    loginError: loginMutation.error instanceof ApiError ? loginMutation.error.message : null,
    isLoggingIn: loginMutation.isPending,
    logout: async () => {
      await logoutMutation.mutateAsync()
    },
  }

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth는 AuthProvider 안에서만 쓸 수 있습니다')
  return ctx
}
