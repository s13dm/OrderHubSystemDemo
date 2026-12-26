-- order-expiry-20261226: 시스템(주문 만료)이 남기는 이력은 변경한 사용자가 없어 NULL 허용
ALTER TABLE order_status_history MODIFY changed_by BIGINT NULL;
-- order-expiry-20261226: 만료 작업이 주기마다 "대기중이면서 오래된 주문"을 찾는다
CREATE INDEX idx_orders_status_created_at ON orders (status, created_at);
