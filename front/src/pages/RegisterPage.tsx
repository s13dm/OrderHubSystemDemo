import { useState, type FormEvent } from 'react'
import { Link, Navigate, useNavigate } from 'react-router-dom'
import { register } from '../api/auth'
import { ApiError } from '../api/client'
import { getFieldError } from '../api/fieldErrors'
import { useAuth } from '../context/AuthContext'

/**
 * 회원가입 화면
 *
 * 가입 후 자동 로그인은 하지 않는다 (기존 Thymeleaf 화면과 동일한 동작 - study/study_20260927_3.md §3).
 * 로그인 화면으로 보내면서 "회원가입이 완료되었습니다" 안내를 함께 넘긴다.
 *
 * 클라이언트에서 비밀번호 형식(길이 등)을 미리 검증하지 않는 이유:
 *   서버(RegisterRequest)가 이미 형식 검증을 하고, 실패하면 fieldErrors로 필드별 메시지를 내려준다.
 *   같은 규칙을 프론트에도 중복으로 적어두면 두 곳의 규칙이 어긋날 위험이 생긴다
 *   ("서버가 유일한 진실" 원칙 - study/study_4.md). 대신 서버 응답의 fieldErrors를
 *   getFieldError()로 찾아 각 입력칸 아래에 그대로 보여준다.
 */
export function RegisterPage() {
  const { user, isLoading: authLoading } = useAuth()
  const navigate = useNavigate()

  const [username, setUsername] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [apiError, setApiError] = useState<ApiError | null>(null)

  // 로그인 상태에서 회원가입 화면에 들어오면 홈으로 보낸다 (LoginPage와 같은 패턴)
  if (!authLoading && user) {
    return <Navigate to="/" replace />
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    setApiError(null)
    setIsSubmitting(true)
    try {
      await register({ username, email, password, confirmPassword })
      navigate('/login', { state: { registered: true } })
    } catch (e) {
      if (e instanceof ApiError) setApiError(e)
    } finally {
      setIsSubmitting(false)
    }
  }

  // 필드별 오류(검증 실패, 400 VALIDATION_FAILED)와 그 외 오류(중복 409, 비밀번호 불일치 400)를 구분해 보여준다
  const fieldErrors = apiError?.fieldErrors
  const generalError = apiError && !fieldErrors ? apiError.message : undefined

  return (
    <main className="page page-narrow">
      <h1>회원가입</h1>
      <form onSubmit={handleSubmit} className="form">
        <label>
          아이디
          <input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" />
          {getFieldError(fieldErrors, 'username') && (
            <span className="field-error">{getFieldError(fieldErrors, 'username')}</span>
          )}
        </label>
        <label>
          이메일
          <input value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" />
          {getFieldError(fieldErrors, 'email') && (
            <span className="field-error">{getFieldError(fieldErrors, 'email')}</span>
          )}
        </label>
        <label>
          비밀번호
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete="new-password"
          />
          {getFieldError(fieldErrors, 'password') && (
            <span className="field-error">{getFieldError(fieldErrors, 'password')}</span>
          )}
        </label>
        <label>
          비밀번호 확인
          <input
            type="password"
            value={confirmPassword}
            onChange={(e) => setConfirmPassword(e.target.value)}
            autoComplete="new-password"
          />
          {getFieldError(fieldErrors, 'confirmPassword') && (
            <span className="field-error">{getFieldError(fieldErrors, 'confirmPassword')}</span>
          )}
        </label>
        {generalError && <p className="error-text">{generalError}</p>}
        <button type="submit" disabled={isSubmitting}>
          {isSubmitting ? '가입 중...' : '회원가입'}
        </button>
      </form>
      <p className="hint">
        이미 계정이 있으신가요? <Link to="/login">로그인</Link>
      </p>
    </main>
  )
}
