CREATE TABLE email_notification_outbox (
    id uuid PRIMARY KEY,
    event_key varchar(200) NOT NULL UNIQUE,
    recipient varchar(320) NOT NULL,
    subject varchar(200) NOT NULL,
    heading varchar(200) NOT NULL,
    message varchar(2000) NOT NULL,
    details varchar(4000),
    status varchar(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'SENT')),
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    last_error varchar(1000),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    sent_at timestamptz
);

CREATE INDEX idx_email_notification_outbox_pending
    ON email_notification_outbox(status, next_attempt_at, created_at);
