// getFieldError()가 실제로 필드를 정확히 찾아내는지, 없는 필드/undefined 입력을 안전하게 다루는지 검증한다
import { describe, expect, it } from 'vitest'
import { getFieldError } from './fieldErrors'

describe('getFieldError', () => {
  const fieldErrors = [
    { field: 'quantity', message: '수량은 1 이상이어야 합니다' },
    { field: 'productId', message: '상품을 선택해주세요' },
  ]

  it('해당 필드의 메시지를 찾아 반환한다', () => {
    expect(getFieldError(fieldErrors, 'quantity')).toBe('수량은 1 이상이어야 합니다')
  })

  it('없는 필드는 undefined를 반환한다', () => {
    expect(getFieldError(fieldErrors, 'orderNote')).toBeUndefined()
  })

  it('fieldErrors 자체가 undefined여도(검증 실패가 아닌 경우) 예외 없이 undefined를 반환한다', () => {
    expect(getFieldError(undefined, 'quantity')).toBeUndefined()
  })
})
