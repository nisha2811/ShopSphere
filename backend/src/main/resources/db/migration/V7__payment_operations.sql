-- Payment reliability, reservations, refunds, reconciliation and COD collection.
ALTER TABLE products ADD COLUMN reserved_quantity integer NOT NULL DEFAULT 0 CHECK (reserved_quantity >= 0);
ALTER TABLE products ADD CONSTRAINT chk_reserved_not_over_stock CHECK (reserved_quantity <= stock_quantity);
ALTER TABLE orders ADD COLUMN expires_at timestamptz;
ALTER TABLE orders ADD COLUMN checkout_idempotency_key varchar(100);
ALTER TABLE orders ADD COLUMN cod_collected boolean NOT NULL DEFAULT false;
ALTER TABLE orders ADD COLUMN cod_collected_at timestamptz;
ALTER TABLE payments ADD COLUMN refund_amount numeric(12,2) NOT NULL DEFAULT 0;
ALTER TABLE payments ADD COLUMN last_reconciled_at timestamptz;
ALTER TABLE payments ADD COLUMN failure_reason varchar(500);
CREATE UNIQUE INDEX uq_order_checkout_idempotency ON orders(user_id, checkout_idempotency_key) WHERE checkout_idempotency_key IS NOT NULL;
CREATE TABLE inventory_reservations (
 id uuid PRIMARY KEY, order_id uuid NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
 product_id uuid NOT NULL REFERENCES products(id), quantity integer NOT NULL CHECK(quantity > 0),
 status varchar(20) NOT NULL DEFAULT 'ACTIVE', expires_at timestamptz NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(), released_at timestamptz,
 UNIQUE(order_id, product_id)
);
CREATE INDEX idx_inventory_reservation_expiry ON inventory_reservations(status, expires_at);
CREATE TABLE payment_events (
 id uuid PRIMARY KEY, provider varchar(30) NOT NULL, provider_event_id varchar(150) NOT NULL,
 event_type varchar(100) NOT NULL, provider_payment_id varchar(100), provider_order_id varchar(100),
 payload jsonb NOT NULL, signature_valid boolean NOT NULL, processed boolean NOT NULL DEFAULT false,
 processing_error varchar(1000), received_at timestamptz NOT NULL DEFAULT now(), processed_at timestamptz,
 UNIQUE(provider, provider_event_id)
);
CREATE INDEX idx_payment_events_unprocessed ON payment_events(processed, received_at);
CREATE TABLE payment_refunds (
 id uuid PRIMARY KEY, payment_id uuid NOT NULL REFERENCES payments(id), provider_refund_id varchar(100) UNIQUE,
 amount numeric(12,2) NOT NULL, status varchar(30) NOT NULL, reason varchar(500),
 idempotency_key varchar(100) NOT NULL UNIQUE, created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz
);
CREATE TABLE payment_reconciliation_runs (
 id uuid PRIMARY KEY, run_type varchar(30) NOT NULL, status varchar(30) NOT NULL,
 total_checked integer NOT NULL DEFAULT 0, matched integer NOT NULL DEFAULT 0,
 mismatched integer NOT NULL DEFAULT 0, details jsonb, started_at timestamptz NOT NULL DEFAULT now(), completed_at timestamptz
);
CREATE TABLE settlement_reconciliation (
 id uuid PRIMARY KEY, provider_settlement_id varchar(100) NOT NULL UNIQUE,
 settlement_amount numeric(12,2) NOT NULL, currency varchar(3) NOT NULL DEFAULT 'INR',
 settlement_date date NOT NULL, status varchar(30) NOT NULL DEFAULT 'IMPORTED',
 imported_at timestamptz NOT NULL DEFAULT now(), notes varchar(1000)
);
CREATE INDEX idx_payment_provider_status ON payments(provider, status, updated_at);
