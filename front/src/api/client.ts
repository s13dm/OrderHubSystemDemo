/**
 * 모든 API 호출이 거치는 공용 fetch 래퍼
 *
 * 왜 fetch를 직접 쓰지 않고 이 래퍼를 거치는가:
 *   1. 세션 쿠키 전송     - credentials: 'include' 를 매번 손으로 넣지 않아도 되게 한다.
 *   2. CSRF 토큰 자동 첨부 - 서버가 내려준 XSRF-TOKEN 쿠키 값을 읽어 X-XSRF-TOKEN 헤더로 복사해 보낸다
 *      (Double Submit Cookie 방식. 참고: study/study_20260927_2.md "세션 + CSRF + CORS").
 *      GET/HEAD는 서버가 CSRF 검사를 하지 않으므로 헤더를 붙이지 않는다.
 *   3. 에러 응답을 공통 형식으로 변환 - result/api-spec.md 3장의 {code, message, fieldErrors}를
 *      그대로 파싱해 ApiError로 던진다. 화면마다 응답 형식을 해석하는 코드를 반복하지 않는다.
 *   4. 401 공통 처리 - 어떤 요청이든 401을 받으면 "로그인이 필요하다"는 신호이므로,
 *      AuthProvider가 등록해 둔 콜백(로그인 화면 이동)을 호출한다.
 */

export interface FieldError {
  field: string
  message: string
}

/** 서버의 공통 에러 응답(result/api-spec.md 3장)을 그대로 담는 예외 - 화면은 code로 분기, message는 그대로 표시 */
export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly fieldErrors?: FieldError[],
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

// 401을 받았을 때 실행할 콜백. AuthProvider가 앱 시작 시 등록한다.
// client.ts가 react-router를 직접 import하지 않는 이유: 이 파일은 프레임워크에 의존하지 않는
// 순수 함수로 유지해야 vitest에서 DOM/라우터 없이도 쉽게 테스트할 수 있다.
let unauthorizedHandler: (() => void) | null = null

export function setUnauthorizedHandler(handler: (() => void) | null): void {
  unauthorizedHandler = handler
}

function readCookie(name: string): string | null {
  const match = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'))
  return match ? decodeURIComponent(match[1]) : null
}

const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS'])

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase()
  const headers = new Headers(init.headers)

  if (init.body !== undefined && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  if (!SAFE_METHODS.has(method)) {
    const token = readCookie('XSRF-TOKEN')
    if (token) headers.set('X-XSRF-TOKEN', token)
  }

  // credentials: 'include' - 프록시(개발) / nginx(배포) 덕분에 항상 같은 origin이라 'same-origin'으로도
  // 충분하지만, 'include'로 둬도 동작은 같고 배포 경로가 달라져도 안전하게 동작한다.
  const response = await fetch(path, { ...init, method, headers, credentials: 'include' })

  // 204 No Content(로그아웃/상태변경/취소)는 본문이 없으므로 JSON 파싱을 시도하지 않는다.
  if (response.status === 204) {
    return undefined as T
  }

  const text = await response.text()
  const body = text ? JSON.parse(text) : undefined

  if (!response.ok) {
    if (response.status === 401) {
      unauthorizedHandler?.()
    }
    throw new ApiError(
      response.status,
      body?.code ?? 'UNKNOWN',
      body?.message ?? '알 수 없는 오류가 발생했습니다',
      body?.fieldErrors,
    )
  }

  return body as T
}

export const api = {
  get: <T>(path: string): Promise<T> => request<T>(path),
  post: <T>(path: string, body?: unknown): Promise<T> =>
    request<T>(path, { method: 'POST', body: body !== undefined ? JSON.stringify(body) : undefined }),
  patch: <T>(path: string, body?: unknown): Promise<T> =>
    request<T>(path, { method: 'PATCH', body: body !== undefined ? JSON.stringify(body) : undefined }),
}
