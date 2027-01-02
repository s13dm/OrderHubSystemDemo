package demo.order_hub_system.payment.service;

import demo.order_hub_system.common.metrics.BusinessMetrics;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.order.entity.Order;
import demo.order_hub_system.order.entity.OrderStatus;
import demo.order_hub_system.order.service.OrderService;
import demo.order_hub_system.payment.entity.Payment;
import demo.order_hub_system.payment.entity.PaymentStatus;
import demo.order_hub_system.payment.gateway.PaymentGateway;
import demo.order_hub_system.payment.repository.PaymentRepository;
import demo.order_hub_system.user.entity.User;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 결제 승인(가짜 PG)을 담당하는 서비스 클래스
 *
 * 핵심 역할: "같은 요청이 중복으로 들어와도(네트워크 재시도, 더블클릭) 결제가 한 번만
 * 처리되어야 한다"는 멱등성(Idempotency)을 보장하면서 주문을 결제 승인 처리한다.
 *
 * 멱등성을 지키는 2단계 방어:
 *   1) 애플리케이션 체크 - approve() 시작 시 같은 idempotencyKey로 이미 처리된 Payment가
 *      있으면 그 결과를 그대로 반환한다 (대부분의 경우 이것만으로 충분히 빠르게 끝난다)
 *   2) DB unique 제약 - 1)의 조회와 실제 저장(INSERT) 사이에는 틈이 있어서, 두 요청이
 *      동시에 들어오면 둘 다 "없음"을 보고 둘 다 저장을 시도할 수 있다(TOCTOU 레이스 컨디션).
 *      Payment.idempotencyKey/Payment.order에 걸린 DB unique 제약이 그 중 하나만 통과시키고,
 *      나머지 하나는 PaymentWriter.reserve()에서 DataIntegrityViolationException으로 실패한다.
 *      그 실패를 여기서 catch해 "진짜 재시도(같은 키)"인지 "진짜 충돌(다른 키)"인지 구분해서
 *      각각 다르게 응답한다.
 * (참고: study/study_payment-approval-idempotency.md)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    // payment-concurrency-hardening-20261226: 화면이 발급하는 UUID를 포함하는 안전한 문자만, 컬럼 길이(100) 이내
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{1,100}");

    private final PaymentRepository paymentRepository;
    private final PaymentWriter paymentWriter; // 트랜잭션 두 구간(예약/확정)을 맡는 전용 빈
    private final PaymentGateway paymentGateway;
    private final OrderService orderService;   // 주문 조회(접근 제어 포함)/완료 처리 위임
    private final UserRepository userRepository;
    private final BusinessMetrics businessMetrics;

    /**
     * 주문 결제를 승인 처리한다: PENDING 저장 → PG 호출(트랜잭션 밖) → 결과 확정
     *
     * @param orderId        결제할 주문 id
     * @param idempotencyKey 요청을 식별하는 멱등성 키 - 같은 키로 다시 들어오면 재시도로 간주
     * @param username       요청자 (본인 주문이거나 ADMIN이어야 함 - OrderService.getOrder()가 검사)
     * @return 결제. status가 APPROVED(승인)/FAILED(거절)/PENDING(결과 모름) 중 하나이므로 호출자가 확인해야 한다
     * @throws org.springframework.security.access.AccessDeniedException 타인의 주문인 경우 (OrderService.getOrder()) - 같은 키 재요청이어도 가장 먼저 검사한다
     * @throws IllegalStateException 이미 결제된 주문/취소된 주문/완료된 주문에 결제를 시도했거나, 키를 다른 주문에 재사용한 경우
     */
    // payment-concurrency-hardening-20261226: @Transactional을 뺐다. 바깥 트랜잭션이 커넥션을 쥔 채
    //   저장 트랜잭션이 하나를 더 요청해, 풀 크기만큼 동시 결제가 오면 모두 멈출 수 있었다.
    //   원자성이 필요한 구간(저장+완료)은 PaymentWriter의 트랜잭션 하나에 모여 있다.
    public Payment approve(Long orderId, String idempotencyKey, String username) {
        // observability-metrics-20261226: 업무 규칙으로 거부된 요청을 한곳에서 센다
        try {
            return process(orderId, idempotencyKey, username);
        } catch (IllegalStateException e) {
            businessMetrics.paymentRejected();
            throw e;
        }
    }

    private Payment process(Long orderId, String idempotencyKey, String username) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new IllegalStateException("잘못된 결제 요청입니다. 페이지를 새로고침한 뒤 다시 시도해 주세요");
        }

        // 본인 주문이거나 ADMIN인지는 기존 OrderService의 접근 제어를 그대로 재사용
        // bind-idempotency-key-to-order-20261109: 키 조회보다 먼저 검사한다. 예전에는 키 조회가 앞서서,
        //   접근 권한이 없는 주문 요청에도 같은 키의 결제를 돌려줬다 (남의 결제 정보 노출)
        Order order = orderService.getOrder(orderId, username);

        // 0. 같은 키로 이미 처리된 요청이면 그대로 반환 - 재시도/더블클릭에 안전(멱등)
        //    단, 키는 "처음 쓴 주문"에만 유효하다. 다른 주문에 쓰면 거부한다 (성공처럼 보이는데 결제가 없는 상황 방지)
        Optional<Payment> alreadyProcessed = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (alreadyProcessed.isPresent()) {
            if (!alreadyProcessed.get().isForOrder(orderId)) {
                throw new IllegalStateException(PaymentWriter.KEY_USED_FOR_OTHER_ORDER);
            }
            businessMetrics.paymentReplayed();
            return alreadyProcessed.get();
        }

        User approvedBy = findUser(username);

        // 이미 이 주문에 승인됐거나 확인 중인 결제가 있는데 "다른" 키로 또 요청한 경우 - 진짜 충돌
        paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED).ifPresent(active -> {
            throw new IllegalStateException(PaymentWriter.blockedBy(active));
        });
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new IllegalStateException("취소된 주문은 결제할 수 없습니다");
        }
        if (order.getStatus() == OrderStatus.COMPLETED) {
            throw new IllegalStateException("이미 완료된 주문입니다");
        }

        PaymentWriter.Reservation reservation;
        try {
            reservation = paymentWriter.reserve(order.getId(), idempotencyKey, approvedBy);
        } catch (DataIntegrityViolationException e) {
            // 위의 애플리케이션 체크를 통과한 뒤, 저장 직전에 다른 요청이 먼저 커밋한 경우.
            // 같은 idempotencyKey로 재조회되면 "나와 동일한 요청이 먼저 끝남" = 멱등하게 그 결과를 반환.
            // 못 찾았고 주문에 결제가 있으면 "다른 요청(다른 키)이 이 주문을 먼저 결제함" = 진짜 충돌.
            // payment-concurrency-hardening-20261226: 둘 다 아니면 다른 제약 오류이므로 숨기지 않고 그대로 올린다
            Optional<Payment> sameKey = paymentWriter.findByIdempotencyKey(idempotencyKey, orderId);
            if (sameKey.isPresent()) {
                businessMetrics.paymentReplayed();
                return sameKey.get();
            }
            paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED).ifPresent(active -> {
                throw new IllegalStateException(PaymentWriter.blockedBy(active));
            });
            throw e;
        }
        if (!reservation.created()) {
            businessMetrics.paymentReplayed();
            return reservation.payment();
        }
        return chargeAndSettle(order.getId(), reservation.payment());
    }

    // payment-gateway-failure-20261227: 여기서 예외가 나면 결과를 모르는 것이므로 PENDING으로 두고,
    //   PaymentReconciliationService가 PG에 물어 확정한다. "실패"로 처리하면 돈만 빠질 수 있다.
    private Payment chargeAndSettle(Long orderId, Payment pending) {
        try {
            PaymentGateway.Result result = paymentGateway.charge(pending.getIdempotencyKey(), pending.getAmount());
            return paymentWriter.settle(orderId, pending.getId(), result);
        } catch (RuntimeException e) {
            log.warn("결제 결과를 확정하지 못함 (paymentId={}): {}", pending.getId(), e.toString());
            businessMetrics.paymentUnknown();
            return pending;
        }
    }

    /**
     * 주문의 승인됐거나 확인 중인 결제 (화면에서 "결제 정보" 카드 표시/"결제" 버튼 숨김에 사용)
     * payment-gateway-failure-20261227: 실패한 결제는 빼서 다시 결제할 수 있게 한다
     */
    public Optional<Payment> findActivePayment(Order order) {
        return paymentRepository.findByOrderAndStatusNot(order, PaymentStatus.FAILED);
    }

    /**
     * username으로 User 엔티티를 조회하는 내부 헬퍼
     *
     * OrderService.findUser()와 내용이 같지만 의도적으로 중복했다: PaymentService가
     * OrderService의 private 헬퍼를 가져다 쓰려고 OrderService의 public API를 넓히는 것보다,
     * 이 정도의 3줄짜리 조회 로직은 각 서비스가 자기 책임 범위 안에서 직접 하는 편이
     * 서비스 간 결합을 늘리지 않는다 (참고: study/study_payment-approval-idempotency.md).
     */
    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("사용자를 찾을 수 없습니다"));
    }
}
