-- flyway-schema-migration-20261215: 최초 스키마. 그동안 Hibernate(ddl-auto)가 만들던 테이블을 SQL로 고정
-- 기준: 2026-12-15 엔티티(User/Product/Order/OrderStatusHistory/Payment)에서 Hibernate가 생성한 DDL
-- 주의: 이 파일은 적용된 뒤 절대 수정하지 않는다(체크섬 불일치). 바꾸려면 V2__...sql을 새로 추가한다.
-- enum 컬럼은 Hibernate가 만드는 네이티브 ENUM과 맞춤 (기존 DB가 이미 ENUM이라 baseline 후에도 구조가 같음)

CREATE TABLE users (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    username              VARCHAR(50)  NOT NULL,
    password              VARCHAR(255) NOT NULL,
    email                 VARCHAR(100) NOT NULL,
    role                  ENUM ('ADMIN', 'USER') NOT NULL,
    created_at            DATETIME(6)  NULL,
    failed_login_attempts INT          NOT NULL DEFAULT 0,
    locked_until          DATETIME(6)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_username UNIQUE (username),
    CONSTRAINT uk_users_email    UNIQUE (email)
);

CREATE TABLE products (
    product_id     BIGINT        NOT NULL AUTO_INCREMENT,
    name           VARCHAR(200)  NOT NULL,
    price          DECIMAL(12,2) NOT NULL,
    stock_quantity INT           NOT NULL,
    version        BIGINT        NOT NULL,  -- @Version (낙관적 락)
    created_at     DATETIME(6)   NULL,
    updated_at     DATETIME(6)   NULL,
    PRIMARY KEY (product_id),
    CONSTRAINT uk_products_name UNIQUE (name)
);

CREATE TABLE orders (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    user_id      BIGINT        NOT NULL,
    product_id   BIGINT        NOT NULL,
    product_name VARCHAR(200)  NOT NULL,  -- 주문 시점 스냅샷
    quantity     INT           NOT NULL,
    price        DECIMAL(12,2) NOT NULL,  -- 주문 시점 단가 스냅샷
    status       ENUM ('CANCELLED', 'COMPLETED', 'PENDING', 'PROCESSING') NOT NULL,
    order_note   VARCHAR(500)  NULL,
    created_at   DATETIME(6)   NULL,
    updated_at   DATETIME(6)   NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_orders_user    FOREIGN KEY (user_id)    REFERENCES users (id),
    CONSTRAINT fk_orders_product FOREIGN KEY (product_id) REFERENCES products (product_id)
);

CREATE TABLE order_status_history (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    order_id    BIGINT      NOT NULL,
    from_status ENUM ('CANCELLED', 'COMPLETED', 'PENDING', 'PROCESSING') NULL,
    to_status   ENUM ('CANCELLED', 'COMPLETED', 'PENDING', 'PROCESSING') NOT NULL,
    changed_by  BIGINT      NOT NULL,
    changed_at  DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_osh_order      FOREIGN KEY (order_id)   REFERENCES orders (id),
    CONSTRAINT fk_osh_changed_by FOREIGN KEY (changed_by) REFERENCES users (id)
);

CREATE TABLE payments (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    order_id        BIGINT        NOT NULL,
    idempotency_key VARCHAR(100)  NOT NULL,
    amount          DECIMAL(12,2) NOT NULL,
    approved_by     BIGINT        NOT NULL,
    approved_at     DATETIME(6)   NOT NULL,
    created_at      DATETIME(6)   NULL,
    PRIMARY KEY (id),
    -- 결제 멱등성의 최종 방어선: DB unique 제약 (study/study_payment-approval-idempotency.md)
    CONSTRAINT uk_payments_order           UNIQUE (order_id),
    CONSTRAINT uk_payments_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT fk_payments_order       FOREIGN KEY (order_id)    REFERENCES orders (id),
    CONSTRAINT fk_payments_approved_by FOREIGN KEY (approved_by) REFERENCES users (id)
);
