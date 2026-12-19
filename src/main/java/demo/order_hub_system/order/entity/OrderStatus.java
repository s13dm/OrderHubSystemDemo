package demo.order_hub_system.order.entity;

import java.util.EnumSet;
import java.util.Set;

/**
 * 주문 상태를 나타내는 열거형(Enum)
 *
 * Enum을 사용하는 이유:
 *   - 허용된 상태값만 사용 가능 → 타입 안전성 보장
 *   - DB에 문자열로 저장되어 가독성 좋음
 *   - 상태별 한글 라벨을 함께 관리 가능
 *
 * 주문 상태 머신 — 허용 전이표 (브랜치: order-status-state-machine-20261219)
 *   PENDING    → PROCESSING, COMPLETED(결제 승인), CANCELLED
 *   PROCESSING → COMPLETED, CANCELLED          (PENDING으로 되돌리기 불가)
 *   COMPLETED  → (없음, 종료 상태)
 *   CANCELLED  → (없음, 종료 상태)
 *   같은 상태로의 "전이"는 아무 일도 하지 않는 no-op이라 항상 허용한다.
 *
 * 이유: 전이 규칙이 OrderService의 if문 여러 곳(cancel/updateStatus/결제 완료)에 흩어져 있으면
 *   한 곳만 고치고 다른 곳을 놓치기 쉽다(실제로 updateStatus만 종료 상태 가드가 빠져 있었다).
 *   "어디서 어디로 갈 수 있는가"는 상태 자신이 아는 규칙이므로 enum에 두고, 모든 경로가 이 표를 본다.
 *
 * [상태 변경 규칙 - OrderService에서 적용]
 *   - 관리자만 상태 변경 가능 (권한은 전이표와 별개로 서비스가 검사)
 *   - 전이표에 없는 변경은 IllegalStateException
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

    /**
     * 현재 상태에서 next 상태로 바꿀 수 있는가 (허용 전이표 — 클래스 주석 참고)
     */
    public boolean canTransitionTo(OrderStatus next) {
        return this == next || allowedNext().contains(next);
    }

    /**
     * 더 이상 다른 상태로 갈 수 없는 종료 상태인가 (COMPLETED, CANCELLED)
     */
    public boolean isTerminal() {
        return allowedNext().isEmpty();
    }

    /**
     * 화면 select에 보여줄 상태 목록 — 현재 상태 자신 + 갈 수 있는 상태 (선언 순서대로).
     * 갈 수 없는 선택지를 아예 보여주지 않아 관리자가 실패할 요청을 만들지 않게 한다.
     * (서버 검사가 최종 방어선이고, 이것은 UX용)
     */
    public Set<OrderStatus> selectableStatuses() {
        Set<OrderStatus> result = EnumSet.of(this);
        result.addAll(allowedNext());
        return result;
    }

    // 자기 자신을 제외한, 이 상태에서 갈 수 있는 상태들. 전이표의 실체는 이 switch 한 곳뿐이다.
    private Set<OrderStatus> allowedNext() {
        return switch (this) {
            case PENDING -> EnumSet.of(PROCESSING, COMPLETED, CANCELLED);
            case PROCESSING -> EnumSet.of(COMPLETED, CANCELLED);
            case COMPLETED, CANCELLED -> EnumSet.noneOf(OrderStatus.class);
        };
    }
}
