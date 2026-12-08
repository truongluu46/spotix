CREATE TABLE inbox_messages (
    consumer_name varchar(80) NOT NULL,
    event_id uuid NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (consumer_name, event_id)
);

CREATE TABLE outbox_events (
    event_id uuid PRIMARY KEY,
    booking_id uuid NOT NULL,
    event_type varchar(80) NOT NULL,
    exchange_name varchar(80) NOT NULL,
    routing_key varchar(100) NOT NULL,
    payload jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    published_at timestamptz,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    lease_until timestamptz,
    lease_token uuid,
    last_error varchar(500)
);

CREATE INDEX ix_outbox_pending ON outbox_events(next_attempt_at, created_at)
    WHERE published_at IS NULL;
