import type { ReactNode } from 'react'
import { Navigate } from 'react-router-dom'
import { useAuth } from './context/AuthContext'

/**
 * 로그인이 필요한 라우트를 감싸는 가드
 *
 * 401 응답은 client.ts의 unauthorizedHandler를 거쳐 AuthContext의 user를 null로 만들 뿐,
 * 화면 이동은 여기서 담당한다. api 클라이언트가 라우터를 직접 다루지 않게 역할을 나눈 이유는
 * client.ts 주석 참고.
 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { user, isLoading } = useAuth()

  if (isLoading) return <p className="page">확인 중...</p>
  if (!user) return <Navigate to="/login" replace />

  return <>{children}</>
}
