CREATE TABLE actors (
    id VARCHAR(64) PRIMARY KEY,
    role VARCHAR(20) NOT NULL,
    capacity INT NOT NULL DEFAULT 2,
    active_orders INT NOT NULL DEFAULT 0,
    lat DOUBLE PRECISION,
    lng DOUBLE PRECISION,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE orders (
    id VARCHAR(64) PRIMARY KEY,
    customer_id VARCHAR(64) NOT NULL REFERENCES actors(id),
    restaurant_id VARCHAR(64) NOT NULL REFERENCES actors(id),
    rider_id VARCHAR(64) REFERENCES actors(id),
    status VARCHAR(20) NOT NULL,
    payment_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    total NUMERIC(10, 2) NOT NULL,
    delivery_lat DOUBLE PRECISION NOT NULL,
    delivery_lng DOUBLE PRECISION NOT NULL,
    delay_reason VARCHAR(50),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE dispatch_offers (
    id VARCHAR(64) PRIMARY KEY,
    order_id VARCHAR(64) NOT NULL REFERENCES orders(id),
    rider_id VARCHAR(64) NOT NULL REFERENCES actors(id),
    status VARCHAR(20) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE idempotency_keys (
    idempotency_key VARCHAR(128) PRIMARY KEY,
    response_status INT NOT NULL,
    response_body TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE webhook_events (
    event_id VARCHAR(128) PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_offers_rider_status ON dispatch_offers(rider_id, status);
CREATE INDEX idx_offers_order_status ON dispatch_offers(order_id, status);
CREATE INDEX idx_offers_status_expires ON dispatch_offers(status, expires_at);
CREATE INDEX idx_orders_rider_status ON orders(rider_id, status);
