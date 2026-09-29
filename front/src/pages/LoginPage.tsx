import { useState, type FormEvent } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'

/**
 * 로그인 화면 — 3단계 골격 시점의 최소 구현
 *
 * 이 화면의 목적은 "예쁜 로그인 폼"이 아니라, fetch 래퍼(CSRF 헤더 자동 첨부) + 세션 인증이
 * 실제 백엔드와 끝까지 연결되는지 확인하는 것이다. 검증 실패 메시지 표시, 회원가입 링크 등
 * 완성된 화면은 4단계(화면 구현)에서 다시 만든다.
 */
export function LoginPage() {
  const { user, isLoading, login, loginError, isLoggingIn } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  // RegisterPage가 가입 성공 후 navigate(state: { registered: true })로 넘겨준 값 - 새로고침하면 사라진다
  const justRegistered = Boolean((location.state as { registered?: boolean } | null)?.registered)

  // 이미 로그인되어 있는데 /login에 들어오면 홈으로 보낸다
  if (!isLoading && user) {
    return <Navigate to="/" replace />
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    try {
      await login(username, password)
      navigate('/')
    } catch {
      // 실패 메시지는 loginError로 화면에 표시하므로 여기서는 별도 처리하지 않는다
    }
  }

  return (
    <main className="page page-narrow">
      <h1>로그인</h1>
      {justRegistered && <p className="success-text">회원가입이 완료되었습니다! 로그인해주세요</p>}
      <form onSubmit={handleSubmit} className="form">
        <label>
          아이디
          <input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" />
        </label>
        <label>
          비밀번호
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete="current-password"
          />
        </label>
        {loginError && <p className="error-text">{loginError}</p>}
        <button type="submit" disabled={isLoggingIn}>
          {isLoggingIn ? '로그인 중...' : '로그인'}
        </button>
      </form>
      <p className="hint">초기 계정: admin / admin123 (ADMIN), user1 / user123 (USER)</p>
      <p className="hint">
        계정이 없으신가요? <Link to="/register">회원가입</Link>
      </p>
    </main>
  )
}
