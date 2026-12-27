package demo.order_hub_system.payment.service;

import demo.order_hub_system.common.metrics.BusinessMetrics;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.entity.PaymentStatus;
import demo.order_hub_system.payment.gateway.PaymentGateway;
import demo.order_hub_system.payment.repository.PaymentRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * PaymentService의 "같은 주문/다른 주문, 같은 키/다른 키"에 따른 분기 로직을 검증하는
 * 순수 단위 테스트 (OrderServiceTest와 동일한 스타일 - Mockito로 DB 없이 빠르게 검증)
 *
 * 여기서는 동시성(DB unique 제약 위반 시 재조회) 분기는 다루지 않는다 - 그 부분은
 * 실제 스레드와 실제 DB가 필요하므로 PaymentIdempotencyConcurrencyTest에서 검증한다.
 */
@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private PaymentWriter paymentWriter;
    @Mock
    private OrderService orderService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private PaymentGateway paymentGateway;

    @Mock
    private BusinessMetrics businessMetrics;

    @InjectMocks
    private PaymentService paymentService;

    @Test
    void sameIdempotencyKey_returnsExistingPayment_afterAccessCheck_withoutWriting() {
        // given: 이 키로 이미 승인 처리가 끝난 Payment가 있음 (주문 1번의 결제)
        User user = user(1L, "user1");
        Order order = order(1L, user, OrderStatus.COMPLETED);
        Payment existing = Payment.builder().id(100L).idempotencyKey("key-1").order(order).build();
        when(orderService.getOrder(1L, "user1")).thenReturn(order);
        when(paymentRepository.findByIdempotencyKey("key-1")).thenReturn(Optional.of(existing));

        // when
        Payment result = paymentService.approve(1L, "key-1", "user1");

        // then: 그대로 반환하고 저장/완료 처리는 하지 않는다(진짜 멱등 재생).
        //   bind-idempotency-key-to-order-20261109: 접근 권한 검사(getOrder)는 이제 재생 전에도 수행된다
        assertThat(result).isSameAs(existing);
        verify(orderService, never()).completeAfterPayment(any(), any());
        verifyNoInteractions(paymentWriter, userRepository);
    }

    @Test
    void alreadyPaidOrder_withDifferentKey_throwsConflict() {
        User user = user(1L, "user1");
        Order order = order(10L, user, OrderStatus.PENDING);

        when(paymentRepository.findByIdempotencyKey("key-2")).thenReturn(Optional.empty());
        when(orderService.getOrder(10L, "user1")).thenReturn(order);
        when(userRepository.findByUsername("user1")).thenReturn(Optional.of(user));
        when(paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED))
                .thenReturn(Optional.of(Payment.builder().id(999L).build())); // 다른 키로 이미 결제됨

        assertThatThrownBy(() -> paymentService.approve(10L, "key-2", "user1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("이미 결제된 주문입니다");

        verify(paymentWriter, never()).reserve(any(), any(), any());
        verify(orderService, never()).completeAfterPayment(any(), any());
    }

    @Test
    void cancelledOrder_rejectsPayment() {
        User user = user(1L, "user1");
        Order order = order(10L, user, OrderStatus.CANCELLED);

        when(paymentRepository.findByIdempotencyKey("key-3")).thenReturn(Optional.empty());
        when(orderService.getOrder(10L, "user1")).thenReturn(order);
        when(userRepository.findByUsername("user1")).thenReturn(Optional.of(user));
        when(paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> paymentService.approve(10L, "key-3", "user1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("취소된 주문은 결제할 수 없습니다");

        verify(paymentWriter, never()).reserve(any(), any(), any());
    }

    @Test
    void completedOrder_rejectsPayment() {
        User user = user(1L, "user1");
        Order order = order(10L, user, OrderStatus.COMPLETED);

        when(paymentRepository.findByIdempotencyKey("key-4")).thenReturn(Optional.empty());
        when(orderService.getOrder(10L, "user1")).thenReturn(order);
        when(userRepository.findByUsername("user1")).thenReturn(Optional.of(user));
        when(paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> paymentService.approve(10L, "key-4", "user1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("이미 완료된 주문입니다");
    }

    @Test
    void newPayment_reservesThenChargesThenSettles() {
        User user = user(1L, "user1");
        Order order = order(10L, user, OrderStatus.PENDING);
        BigDecimal amount = BigDecimal.valueOf(1000);
        Payment pending = Payment.builder().id(200L).idempotencyKey("key-5").amount(amount).build();
        Payment settled = Payment.builder().id(200L).idempotencyKey("key-5").build();

        when(paymentRepository.findByIdempotencyKey("key-5")).thenReturn(Optional.empty());
        when(orderService.getOrder(10L, "user1")).thenReturn(order);
        when(userRepository.findByUsername("user1")).thenReturn(Optional.of(user));
        when(paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED)).thenReturn(Optional.empty());
        when(paymentWriter.reserve(eq(10L), eq("key-5"), eq(user)))
                .thenReturn(new PaymentWriter.Reservation(pending, true));
        when(paymentGateway.charge("key-5", amount)).thenReturn(PaymentGateway.Result.APPROVED);
        when(paymentWriter.settle(10L, 200L, PaymentGateway.Result.APPROVED)).thenReturn(settled);

        Payment result = paymentService.approve(10L, "key-5", "user1");

        // fix-payment-order-consistency-20261109: 주문 완료는 PaymentWriter의 트랜잭션 안에서만 한다
        assertThat(result).isSameAs(settled);
        verify(orderService, never()).completeAfterPayment(any(), any());
    }

    /**
     * payment-concurrency-hardening-20261226: 형식이 틀린 키는 DB에 가기 전에 거부한다
     * (수정 전엔 빈 값도 저장됐고, 100자를 넘기면 DB 오류가 "이미 결제된 주문"으로 둔갑했다)
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "has space", "<script>", "한글키"})
    void malformedIdempotencyKey_isRejectedBeforeTouchingDatabase(String key) {
        assertThatThrownBy(() -> paymentService.approve(1L, key, "user1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("잘못된 결제 요청입니다. 페이지를 새로고침한 뒤 다시 시도해 주세요");
        verifyNoInteractions(orderService, paymentRepository, paymentWriter);
    }

    @Test
    void tooLongIdempotencyKey_isRejected() {
        assertThatThrownBy(() -> paymentService.approve(1L, "a".repeat(101), "user1"))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(orderService, paymentRepository, paymentWriter);
    }

    /** 중복 키/중복 주문이 아닌 DB 제약 오류는 "이미 결제됨"으로 바꾸지 않고 그대로 올린다 */
    @Test
    void unrelatedIntegrityViolation_isNotReportedAsAlreadyPaid() {
        User user = user(1L, "user1");
        Order order = order(10L, user, OrderStatus.PENDING);
        DataIntegrityViolationException failure = new DataIntegrityViolationException("다른 제약 위반");

        when(orderService.getOrder(10L, "user1")).thenReturn(order);
        when(userRepository.findByUsername("user1")).thenReturn(Optional.of(user));
        when(paymentRepository.findByIdempotencyKey("key-6")).thenReturn(Optional.empty());
        when(paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED)).thenReturn(Optional.empty());
        when(paymentWriter.reserve(10L, "key-6", user)).thenThrow(failure);
        when(paymentWriter.findByIdempotencyKey("key-6", 10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> paymentService.approve(10L, "key-6", "user1")).isSameAs(failure);
    }

    private User user(Long id, String username) {
        return User.builder().id(id).username(username).role(User.Role.USER).build();
    }

    private Order order(Long id, User user, OrderStatus status) {
        return Order.builder()
                .id(id)
                .user(user)
                .quantity(1)
                .price(BigDecimal.valueOf(1000))
                .status(status)
                .build();
    }
}
