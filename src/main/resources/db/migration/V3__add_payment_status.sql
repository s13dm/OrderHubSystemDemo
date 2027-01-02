-- payment-gateway-failure-20261227: 결제에 상태를 둔다. 기존 결제는 모두 승인된 것이다.
ALTER TABLE payments ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'APPROVED';
-- 결과를 모르는 결제는 승인 시각이 없다
ALTER TABLE payments MODIFY approved_at DATETIME(6) NULL;

-- "주문당 결제 1건"을 "주문당 실패가 아닌 결제 1건"으로 바꾼다.
-- 실패한 행은 active_order_id가 NULL이라 unique에 걸리지 않고 이력으로 남는다.
ALTER TABLE payments ADD COLUMN active_order_id BIGINT
    GENERATED ALWAYS AS (CASE WHEN status <> 'FAILED' THEN order_id END);
ALTER TABLE payments ADD CONSTRAINT uk_payments_active_order UNIQUE (active_order_id);
-- uk_payments_order를 FK가 같이 쓰고 있어서 FK를 잠시 떼었다가 일반 인덱스 위에 다시 건다.
-- (H2는 제약만 지우면 FK가 쓰던 unique 인덱스가 남아 계속 중복을 거부한다)
ALTER TABLE payments DROP CONSTRAINT fk_payments_order;
ALTER TABLE payments DROP CONSTRAINT uk_payments_order;
CREATE INDEX idx_payments_order_id ON payments (order_id);
ALTER TABLE payments ADD CONSTRAINT fk_payments_order FOREIGN KEY (order_id) REFERENCES orders (id);

-- 결과 확인 작업이 주기마다 "오래된 PENDING"을 찾는다
CREATE INDEX idx_payments_status_created_at ON payments (status, created_at);
