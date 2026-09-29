import type { FieldError } from './client'

/**
 * 서버가 내려준 fieldErrors 배열에서 특정 필드의 메시지 하나를 찾는다.
 *
 * 여러 화면(회원가입, 주문 생성, 상품 등록)이 모두 같은 형태의 검증 실패 응답(400 VALIDATION_FAILED
 * + fieldErrors, result/api-spec.md 3장)을 받으므로, "이 필드에 붙일 오류 메시지가 있는가"를
 * 찾는 로직을 한곳에 모았다. 폼마다 이 로직을 반복해서 짜면 필드명 오타 같은 실수가 나기 쉽다.
 */
export function getFieldError(fieldErrors: FieldError[] | undefined, field: string): string | undefined {
  return fieldErrors?.find((e) => e.field === field)?.message
}
