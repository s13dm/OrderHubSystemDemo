package demo.order_hub_system.order.entity;

/**
 * 주문 상태를 나타내는 열거형(Enum)
 *
 * Enum을 사용하는 이유:
 *   - 허용된 상태값만 사용 가능 → 타입 안전성 보장
 *   - DB에 문자열로 저장되어 가독성 좋음
 *   - 상태별 한글 라벨을 함께 관리 가능
 *
 * 주문 상태 흐름:
 *   PENDING(대기중) → PROCESSING(처리중) → COMPLETED(완료)
 *                  ↘ CANCELLED(취소)    ↗ CANCELLED(불가)
 *
 * [상태 변경 규칙 - OrderService에서 적용]
 *   - 관리자만 상태 변경 가능
 *   - COMPLETED 상태에서는 취소 불가
 */
public enum OrderStatus {

    PENDING("대기중"),      // 주문 접수됨, 처리 전
    PROCESSING("처리중"),   // 관리자가 처리 시작
    COMPLETED("완료"),      // 배송/처리 완료
    CANCELLED("취소");      // 주문 취소됨

    // 화면에 표시할 한글 라벨
    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    /**
     * Thymeleaf 템플릿에서 ${status.label} 로 한글 상태명 접근
     */
    public String getLabel() {
        return label;
    }
}
