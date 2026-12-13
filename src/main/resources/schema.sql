CREATE TABLE items (
    id    BIGINT AUTO_INCREMENT PRIMARY KEY,
    sku   VARCHAR(64)  NOT NULL UNIQUE,
    name  VARCHAR(255) NOT NULL,
    -- Units currently available for reservation. Reserving decrements it,
    -- releasing increments it back.
    stock INT          NOT NULL CHECK (stock >= 0)
);

CREATE TABLE reservations (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    item_id     BIGINT       NOT NULL REFERENCES items (id),
    qty         INT          NOT NULL CHECK (qty >= 1),
    request_key VARCHAR(128) NOT NULL UNIQUE,
    status      VARCHAR(16)  NOT NULL CHECK (status IN ('ACTIVE', 'RELEASED')),
    created_at  TIMESTAMP    NOT NULL
);

CREATE INDEX idx_reservations_item_id ON reservations (item_id);
