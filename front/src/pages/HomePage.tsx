import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { fetchDashboard } from '../api/dashboard'
import { useAuth } from '../context/AuthContext'

/**
 * 로그인 후 첫 화면 — 3단계 골격 시점의 최소 구현
 *
 * 실제 대시보드 화면(그래프, 최근 주문 등)은 4단계에서 새로 만든다. 지금은 로그인 세션이 유지되는지,
 * 실제 GET API(대시보드) 응답을 받아 화면에 그릴 수 있는지를 확인하는 용도다.
 */
export function HomePage() {
  const { user, logout } = useAuth()
  const { data: dashboard, isLoading, error } = useQuery({
    queryKey: ['dashboard'],
    queryFn: fetchDashboard,
  })

  return (
    <main className="page">
      <header className="page-header">
        <h1>Order Hub</h1>
        <div>
          <span>
            {user?.username} ({user?.role})
          </span>
          <button onClick={() => logout()}>로그아웃</button>
        </div>
      </header>

      <nav className="nav-links">
        <Link to="/orders">주문 관리</Link>
        <Link to="/products">상품 관리</Link>
      </nav>

      <section>
        <h2>주문 통계</h2>
        {isLoading && <p>불러오는 중...</p>}
        {error && <p className="error-text">통계를 불러오지 못했습니다</p>}
        {dashboard && (
          <ul className="stats-list">
            <li>전체 {dashboard.stats.total}</li>
            <li>대기중 {dashboard.stats.pending}</li>
            <li>처리중 {dashboard.stats.processing}</li>
            <li>완료 {dashboard.stats.completed}</li>
            <li>취소 {dashboard.stats.cancelled}</li>
          </ul>
        )}
      </section>
    </main>
  )
}
