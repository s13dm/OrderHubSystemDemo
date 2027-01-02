package demo.order_hub_system.coupon.service;

import demo.order_hub_system.common.exception.DuplicateResourceException;
import demo.order_hub_system.common.exception.ResourceNotFoundException;
import demo.order_hub_system.coupon.entity.Coupon;
import demo.order_hub_system.coupon.entity.CouponIssue;
import demo.order_hub_system.coupon.repository.CouponIssueRepository;
import demo.order_hub_system.coupon.repository.CouponRepository;
import demo.order_hub_system.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * coupon-lock-contention-20261229: 선착순 쿠폰 발급. 같은 일을 세 가지 방식으로 구현해 비교한다.
 * (과정: process/process_coupon-lock-contention-improvement.md, 개념: study/study_coupon-issue-lock-hold-time-and-atomic-update.md)
 *
 *   issueLegacy : 락을 쥔 채 인덱스를 못 타는 느린 중복 검사   → 장애 재현용 (운영에서 쓰지 않음)
 *   issueScoped : 같은 구조, 중복 검사만 인덱스를 타게 수정      → 당시 수준의 수정
 *   issue       : 명시적 락 없이 조건부 UPDATE + 유니크 제약    → 한 단계 더 (운영용)
 */
@Service
@RequiredArgsConstructor
public class CouponService {

    private final CouponRepository couponRepository;
    private final CouponIssueRepository couponIssueRepository;
    private final UserRepository userRepository;

    /** 장애 재현용: FOR UPDATE를 잡은 채 풀스캔 중복 검사. 락 점유 시간 = 풀스캔 시간 */
    @Transactional
    public void issueLegacy(Long couponId, Long userId) {
        Coupon coupon = couponRepository.findByIdForUpdate(couponId)
                .orElseThrow(() -> new ResourceNotFoundException("쿠폰을 찾을 수 없습니다: " + couponId));
        if (couponIssueRepository.countByFullScan(couponId, userId) > 0) {
            throw new DuplicateResourceException("이미 발급받은 쿠폰입니다");
        }
        saveIssueUnderLock(coupon, userId);
    }

    /** 쿼리만 고친 버전: 락 구조는 그대로지만 중복 검사가 인덱스를 탄다 */
    @Transactional
    public void issueScoped(Long couponId, Long userId) {
        Coupon coupon = couponRepository.findByIdForUpdate(couponId)
                .orElseThrow(() -> new ResourceNotFoundException("쿠폰을 찾을 수 없습니다: " + couponId));
        if (couponIssueRepository.existsByCouponIdAndUserId(couponId, userId)) {
            throw new DuplicateResourceException("이미 발급받은 쿠폰입니다");
        }
        saveIssueUnderLock(coupon, userId);
    }

    private void saveIssueUnderLock(Coupon coupon, Long userId) {
        if (!coupon.hasRemaining()) {
            throw new IllegalStateException("쿠폰이 모두 소진되었습니다");
        }
        coupon.setIssuedCount(coupon.getIssuedCount() + 1);
        couponIssueRepository.save(newIssue(coupon.getId(), userId));
    }

    /**
     * 운영용. 순서가 중요하다: ① 조건부 UPDATE(수량 확보) → ② 발급 기록 INSERT.
     *  - ①이 "확인 + 증가"를 한 문장으로 처리하므로 별도 SELECT ... FOR UPDATE가 필요 없다
     *  - 1인 1매는 유니크 제약이 판단한다 (②에서 위반 → 트랜잭션 전체 롤백 → ①의 증가도 취소)
     *  - 인기 행(coupons)의 쓰기 락을 가장 먼저 잡고 끝나는 즉시 놓도록 트랜잭션에 INSERT 한 건만 남긴다.
     *    (MySQL InnoDB는 자식 행 INSERT 시 부모 행에 공유 락을 걸기 때문에, INSERT를 먼저 하면 두 요청이
     *     서로의 공유 락 때문에 UPDATE를 못 하는 교착이 날 수 있다 — 그래서 UPDATE가 먼저다. MySQL 실검증은 못 함)
     */
    @Transactional
    public void issue(Long couponId, Long userId) {
        if (couponRepository.increaseIssuedIfRemaining(couponId) == 0) {
            // 0건 갱신: 없는 쿠폰이거나 소진. 어느 쪽인지만 구분해서 알려 준다
            if (!couponRepository.existsById(couponId)) {
                throw new ResourceNotFoundException("쿠폰을 찾을 수 없습니다: " + couponId);
            }
            throw new IllegalStateException("쿠폰이 모두 소진되었습니다");
        }
        try {
            couponIssueRepository.saveAndFlush(newIssue(couponId, userId));
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateResourceException("이미 발급받은 쿠폰입니다");
        }
    }

    // getReferenceById: SELECT 없이 id만 가진 참조를 만든다 (FK 값만 필요하므로)
    private CouponIssue newIssue(Long couponId, Long userId) {
        return CouponIssue.builder()
                .coupon(couponRepository.getReferenceById(couponId))
                .user(userRepository.getReferenceById(userId))
                .issuedAt(LocalDateTime.now())
                .build();
    }
}
