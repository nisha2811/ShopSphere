ALTER TABLE payments
    ADD COLUMN provider varchar(30) NOT NULL DEFAULT 'RAZORPAY',
    ADD COLUMN provider_order_id varchar(100),
    ADD COLUMN provider_payment_id varchar(100),
    ADD COLUMN payment_method varchar(30),
    ADD COLUMN updated_at timestamptz;

CREATE UNIQUE INDEX uq_payment_provider_order_id
    ON payments(provider_order_id)
    WHERE provider_order_id IS NOT NULL;

CREATE UNIQUE INDEX uq_payment_provider_payment_id
    ON payments(provider_payment_id)
    WHERE provider_payment_id IS NOT NULL;
