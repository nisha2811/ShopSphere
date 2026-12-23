ALTER TABLE orders
    ADD COLUMN delivered_at timestamptz,
    ADD COLUMN shipping_carrier varchar(100),
    ADD COLUMN tracking_number varchar(150),
    ADD COLUMN tracking_url varchar(1000),
    ADD COLUMN coupon_code varchar(40),
    ADD COLUMN loyalty_points_redeemed integer NOT NULL DEFAULT 0;

CREATE TABLE return_requests (
    id uuid PRIMARY KEY,
    order_id uuid NOT NULL UNIQUE REFERENCES orders(id),
    user_id uuid NOT NULL REFERENCES users(id),
    reason varchar(1000) NOT NULL,
    status varchar(40) NOT NULL DEFAULT 'PENDING',
    customer_note varchar(1000),
    admin_note varchar(1000),
    refund_reference varchar(150),
    requested_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_return_requests_status ON return_requests(status, requested_at);

CREATE TABLE support_tickets (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    subject varchar(160) NOT NULL,
    message varchar(4000) NOT NULL,
    status varchar(30) NOT NULL DEFAULT 'OPEN',
    admin_reply varchar(4000),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_support_tickets_user ON support_tickets(user_id, created_at DESC);
CREATE INDEX idx_support_tickets_status ON support_tickets(status, created_at);

CREATE TABLE coupons (
    id uuid PRIMARY KEY,
    code varchar(40) NOT NULL UNIQUE,
    discount_percent numeric(5,2) NOT NULL CHECK (discount_percent > 0 AND discount_percent <= 100),
    max_discount numeric(12,2) NOT NULL CHECK (max_discount > 0),
    active boolean NOT NULL DEFAULT true,
    valid_until timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE coupon_redemptions (
    id uuid PRIMARY KEY,
    coupon_id uuid NOT NULL REFERENCES coupons(id),
    user_id uuid NOT NULL REFERENCES users(id),
    order_id uuid NOT NULL UNIQUE REFERENCES orders(id),
    redeemed_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(coupon_id, user_id)
);

CREATE TABLE loyalty_entries (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    order_id uuid NOT NULL REFERENCES orders(id),
    entry_type varchar(30) NOT NULL,
    points integer NOT NULL CHECK (points <> 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(order_id, entry_type)
);

CREATE INDEX idx_loyalty_entries_user ON loyalty_entries(user_id, created_at);

INSERT INTO coupons (id, code, discount_percent, max_discount, valid_until)
VALUES (gen_random_uuid(), 'WELCOME10', 10, 500, now() + interval '30 days')
ON CONFLICT (code) DO NOTHING;
