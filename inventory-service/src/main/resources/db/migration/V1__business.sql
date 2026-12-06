CREATE TABLE events (
    id uuid PRIMARY KEY,
    title varchar(200) NOT NULL,
    description text NOT NULL DEFAULT '',
    venue varchar(200) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_events_created ON events(created_at DESC, id DESC);

CREATE TABLE shows (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL REFERENCES events(id),
    starts_at timestamptz NOT NULL,
    sale_opens_at timestamptz NOT NULL,
    sale_closes_at timestamptz NOT NULL,
    status varchar(20) NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED', 'CLOSED')),
    CHECK (sale_opens_at < sale_closes_at),
    CHECK (sale_closes_at <= starts_at)
);
CREATE INDEX ix_shows_event ON shows(event_id, starts_at, id);

CREATE TABLE show_seats (
    id uuid PRIMARY KEY,
    show_id uuid NOT NULL REFERENCES shows(id),
    seat_code varchar(20) NOT NULL,
    price bigint NOT NULL CHECK (price > 0),
    currency varchar(3) NOT NULL DEFAULT 'VND' CHECK (currency = 'VND'),
    status varchar(20) NOT NULL DEFAULT 'AVAILABLE'
        CHECK (status IN ('AVAILABLE', 'HELD', 'SOLD')),
    owner_booking_id uuid,
    hold_expires_at timestamptz,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT uq_show_seats_show_code UNIQUE (show_id, seat_code),
    CHECK (
        (status = 'AVAILABLE' AND owner_booking_id IS NULL AND hold_expires_at IS NULL)
        OR (status = 'HELD' AND owner_booking_id IS NOT NULL AND hold_expires_at IS NOT NULL)
        OR (status = 'SOLD' AND owner_booking_id IS NOT NULL AND hold_expires_at IS NULL)
    )
);
CREATE INDEX ix_held_seat_expiry ON show_seats(hold_expires_at, id) WHERE status = 'HELD';

-- Deliberately no FK to a show or seat: rejected commands and release-before-reserve
-- tombstones must be recorded even when the requested catalog resource is absent.
CREATE TABLE reservations (
    booking_id uuid PRIMARY KEY,
    show_id uuid NOT NULL,
    show_seat_id uuid NOT NULL,
    status varchar(20) NOT NULL
        CHECK (status IN ('HELD', 'SOLD', 'RELEASED', 'EXPIRED', 'REJECTED')),
    amount bigint,
    currency varchar(3),
    expires_at timestamptz,
    reason varchar(60),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CHECK (amount IS NULL OR amount > 0),
    CHECK (currency IS NULL OR currency = 'VND'),
    CHECK (status NOT IN ('HELD', 'SOLD') OR
        (amount IS NOT NULL AND currency IS NOT NULL AND expires_at IS NOT NULL))
);
CREATE INDEX ix_reservation_expiry ON reservations(expires_at, booking_id) WHERE status = 'HELD';
