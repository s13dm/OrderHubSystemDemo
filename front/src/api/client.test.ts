// @vitest-environment jsdom
//
// api 클라이언트(fetch 래퍼)에 대한 테스트
//
// 검증하는 것:
//   1. POST 등 상태를 바꾸는 요청에는 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 그대로 복사해 보낸다
//   2. GET 요청에는 CSRF 헤더를 붙이지 않는다 (서버도 GET은 CSRF 검사를 하지 않음)
//   3. 실패 응답({code, message, fieldErrors})을 ApiError로 변환한다
//   4. 401 응답을 받으면 등록된 unauthorized 콜백을 호출한다
//   5. 204 응답은 본문이 없어도 JSON 파싱 오류 없이 undefined를 반환한다
//
// document.cookie를 직접 조작하는 이유: readCookie()가 실제 브라우저에서 하는 것과 동일하게
// document.cookie 문자열을 파싱하므로, jsdom 환경에서 쿠키를 심어 두고 그 동작을 그대로 검증한다.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, api, setUnauthorizedHandler } from './client'

function mockFetchOnce(response: { status: number; body?: unknown }) {
  const body = response.body !== undefined ? JSON.stringify(response.body) : ''
  return vi.fn().mockResolvedValue(
    new Response(body, { status: response.status }),
  )
}

describe('api client', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 UTC; path=/'
  })

  afterEach(() => {
    setUnauthorizedHandler(null)
    vi.restoreAllMocks()
  })

  it('POST 요청에는 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 그대로 실어 보낸다', async () => {
    document.cookie = 'XSRF-TOKEN=abc123'
    const fetchMock = mockFetchOnce({ status: 200, body: { ok: true } })
    vi.stubGlobal('fetch', fetchMock)

    await api.post('/api/orders/1/cancel')

    const [, init] = fetchMock.mock.calls[0]
    const headers = init.headers as Headers
    expect(headers.get('X-XSRF-TOKEN')).toBe('abc123')
  })

  it('GET 요청에는 CSRF 헤더를 붙이지 않는다', async () => {
    document.cookie = 'XSRF-TOKEN=abc123'
    const fetchMock = mockFetchOnce({ status: 200, body: {} })
    vi.stubGlobal('fetch', fetchMock)

    await api.get('/api/auth/me')

    const [, init] = fetchMock.mock.calls[0]
    const headers = init.headers as Headers
    expect(headers.has('X-XSRF-TOKEN')).toBe(false)
  })

  it('실패 응답을 ApiError(status/code/message/fieldErrors)로 변환한다', async () => {
    const fetchMock = mockFetchOnce({
      status: 409,
      body: { code: 'INVALID_STATE', message: '재고가 부족합니다' },
    })
    vi.stubGlobal('fetch', fetchMock)

    await expect(api.post('/api/orders', { productId: 1, quantity: 1 })).rejects.toMatchObject({
      status: 409,
      code: 'INVALID_STATE',
      message: '재고가 부족합니다',
    })
  })

  it('검증 실패(400) 응답의 fieldErrors를 그대로 전달한다', async () => {
    const fieldErrors = [{ field: 'quantity', message: '수량은 1 이상이어야 합니다' }]
    const fetchMock = mockFetchOnce({ status: 400, body: { code: 'VALIDATION_FAILED', message: '입력값이 올바르지 않습니다', fieldErrors } })
    vi.stubGlobal('fetch', fetchMock)

    try {
      await api.post('/api/orders', { quantity: 0 })
      expect.unreachable('예외가 발생해야 한다')
    } catch (e) {
      expect(e).toBeInstanceOf(ApiError)
      expect((e as ApiError).fieldErrors).toEqual(fieldErrors)
    }
  })

  it('401 응답을 받으면 등록된 unauthorized 콜백을 호출한다', async () => {
    const handler = vi.fn()
    setUnauthorizedHandler(handler)
    const fetchMock = mockFetchOnce({ status: 401, body: { code: 'UNAUTHENTICATED', message: '로그인이 필요합니다' } })
    vi.stubGlobal('fetch', fetchMock)

    await expect(api.get('/api/orders')).rejects.toThrow()
    expect(handler).toHaveBeenCalledTimes(1)
  })

  it('204 응답은 본문 파싱 없이 undefined를 반환한다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(api.post('/api/orders/1/cancel')).resolves.toBeUndefined()
  })
})
