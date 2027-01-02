-- coupon-lock-contention-20261229: 선착순 쿠폰 발급(락 장기 점유 재현/개선 과제)용 테이블
-- 주의: 적용된 뒤에는 수정하지 않는다. 바꾸려면 V4__...sql을 새로 추가한다.

CREATE TABLE coupons (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    name           VARCHAR(100) NOT NULL,
    total_quantity INT          NOT NULL,                -- 발급 가능한 총 수량
    issued_count   INT          NOT NULL DEFAULT 0,      -- 지금까지 발급된 수량 (총 수량을 넘지 않아야 함)
    created_at     DATETIME(6)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_coupons_name UNIQUE (name)
);

CREATE TABLE coupon_issues (
    id        BIGINT      NOT NULL AUTO_INCREMENT,
    coupon_id BIGINT      NOT NULL,
    user_id   BIGINT      NOT NULL,
    issued_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_coupon_issues_coupon FOREIGN KEY (coupon_id) REFERENCES coupons (id),
    CONSTRAINT fk_coupon_issues_user   FOREIGN KEY (user_id)   REFERENCES users (id),
    -- 1인 1매는 애플리케이션 검사가 아니라 DB 제약으로 최종 방어한다
    CONSTRAINT uk_coupon_issues_coupon_user UNIQUE (coupon_id, user_id)
);
