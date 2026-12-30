CREATE TABLE in_app_notifications (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    event_key varchar(220) NOT NULL,
    type varchar(40) NOT NULL,
    title varchar(160) NOT NULL,
    message varchar(1000) NOT NULL,
    target_url varchar(500),
    read_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_in_app_notifications_user_event UNIQUE (user_id, event_key)
);

CREATE INDEX idx_in_app_notifications_user_unread_created
    ON in_app_notifications(user_id, read_at, created_at DESC);
