/** 4단계(화면 구현)에서 실제 내용으로 채울 자리 — 지금은 라우팅 골격만 보여준다 */
export function PlaceholderPage({ title }: { title: string }) {
  return (
    <main className="page">
      <h1>{title}</h1>
      <p>4단계에서 구현 예정입니다.</p>
    </main>
  )
}
