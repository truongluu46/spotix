# Inventory Service

Java 21 / Spring Boot 4.1.1. Runs on port **8082** with its own PostgreSQL database
`inventory_db` and non-superuser role `inventory_app`. Persistence uses JDBC and
Flyway; schema changes are versioned migrations, never Hibernate auto-update.

## Run locally

1. Add `INVENTORY_DB_PASSWORD=<your local password>` to the existing root `.env`.
   Keep `DB_PASSWORD` as the password of the existing PostgreSQL administrator.
2. From the repository root, run:

   ```powershell
   docker compose --profile inventory run --rm inventory-db-init
   ```

   This starts PostgreSQL if needed and creates only the missing Inventory role
   and database. It works with existing volumes and does not reset passwords or
   remove data. On repeat runs, use the password originally chosen for
   `inventory_app`; changing `.env` does not change its database password.
3. Set `JAVA_HOME` to a JDK 21 installation, then:

   ```powershell
   Set-Location inventory-service
   .\mvnw.cmd spring-boot:run
   ```

   The working directory must be `inventory-service` so Spring can load `../.env`.
   IDE runs should use the same working directory and JDK. Environment variables
   override `.env`; optional overrides are `INVENTORY_DB_URL` and
   `INVENTORY_DB_USERNAME`.
4. Check `GET http://localhost:8082/actuator/health` returns `{"status":"UP"}`.

Public catalog reads and health are available without a token. To use the admin
API, set `INVENTORY_JWT_PUBLIC_KEY=file:../auth-service/secrets/public.pem` or
point it at the corresponding Auth public PEM. The service also supports
catalog-only startup with the key unset.

## Build

```powershell
.\mvnw.cmd verify
```

No private JWT signing key is needed by Inventory.

## Schema and domain

`V1__business.sql` owns `events`, `shows`, `show_seats` and `reservations`.
`V2__messaging.sql` adds the transactional inbox and outbox.
Seats are unique within a show, prices are positive integer VND amounts, and
seat status determines whether an owner and hold expiry must be present.
Reservations intentionally have no foreign keys to shows/seats: rejected
commands and release-before-reserve tombstones may refer to missing resources.
No Auth/Booking tables are queried or referenced by foreign keys.

The `core.domain` records/enums and `core.ports` interfaces have no Spring,
HTTP or JDBC dependencies.

### PostgreSQL tests

Use an **isolated test database**, with a user allowed to create schemas:

```powershell
$env:INVENTORY_TEST_DB_URL = 'jdbc:postgresql://localhost:5433/inventory_test_db'
$env:INVENTORY_TEST_DB_USERNAME = 'inventory_app'
$env:INVENTORY_TEST_DB_PASSWORD = '<test database password>'
.\mvnw.cmd verify
```

Each test class creates, migrates and drops its own randomly named schema.
Without `INVENTORY_TEST_DB_URL`, PostgreSQL tests are skipped; domain tests
still run. A skipped test is not evidence of database compatibility.

## Public catalog API

| Method | Path | Response |
|---|---|---|
| GET | `/api/events?page=0&size=20` | `{items, page, size, totalElements}` |
| GET | `/api/events/{eventId}` | `{id, title, description, venue, createdAt, shows}` |
| GET | `/api/shows/{showId}/seats` | `{showId, serverTime, seats}` |

Only events with at least one `PUBLISHED` show are visible. Event details include
only published shows. Missing resources, draft-only/closed-only events and
unpublished shows return the same `404 NOT_FOUND` behavior.

Event pages are zero-based, default size 20, maximum 100, sorted by
`createdAt DESC, id DESC`. Shows are sorted by `startsAt ASC, id ASC`; seats by
`seatCode ASC, id ASC` (lexicographic, so A10 precedes A2). List counts and items,
event/show details and seat maps each use a read-only repeatable-read transaction.

Each public seat contains only `id`, `seatCode`, `price`, `currency`, `status`.
Prices are integer VND amounts. `serverTime` is UTC from PostgreSQL's
`clock_timestamp()`. Reads never release expired holds. A seat remains `HELD`
until a command or the expiry job changes it. Internal ownership, expiry and version
fields are excluded from the public view.

Bad UUIDs or pagination return `400 INVALID_INPUT`; database failures return
sanitized `503 SERVICE_UNAVAILABLE`. Errors use `{code, message, requestId,
fieldErrors}`; valid `X-Request-Id` values are echoed, otherwise a UUID is generated.

`CatalogIntegrationTests` exercises the real Spring Boot configuration, Security,
Flyway and JDBC on PostgreSQL, including visibility, pagination, money above
32-bit range, null reservation snapshots and error responses.

## Admin catalog API

Use a bearer token issued by Auth with role `ADMIN`, issuer `spotix-auth`, and
audience `spotix-api`. Missing or invalid tokens return 401. A valid `USER`
token returns 403.

| Method | Path | Request body / result |
|---|---|---|
| POST | `/api/admin/events` | `{title,description,venue}` → 201 event |
| POST | `/api/admin/events/{eventId}/shows` | `{startsAt,saleOpensAt,saleClosesAt,status}` → 201 show |
| POST | `/api/admin/shows/{showId}/seats` | `{seats:[{seatCode,price}]}` → 201 `{count}` |
| POST | `/api/admin/shows/{showId}/publish` | Empty body → 200 show |

Shows default to `DRAFT`. A show can be created `CLOSED`; publishing is a
separate operation. Add up to 1,000 seats per batch while the show is a draft
and before sales open. A conflicting seat code rolls back the entire batch.
Publish a draft with seats before sales close. Repeat publish returns the same
published show.

A fresh database starts with an empty catalog. For a local demo, run from the
`inventory-service` directory after startup (enter the local Inventory
password at the prompt):

```powershell
psql -h localhost -p 5433 -U inventory_app -d inventory_db -v ON_ERROR_STOP=1 -f demo/seed-catalog.sql
```

## Seat commands

`ReserveSeatUseCase` handles a version 1 command envelope. It checks the
command deadline and active sale window against PostgreSQL time, locks the
reservation, show, and seat, then records the seat change, price snapshot,
inbox and outbox in one transaction. Set `INVENTORY_HOLD_DURATION_SECONDS`
to override the 300-second hold. Repeat delivery of the same event ID is a
no-op. A new event ID for the same booking re-emits its stored outcome.

`ConfirmSeatUseCase` confirms a matching hold before the PostgreSQL deadline.
It keeps the booking owner and price snapshot, changes the seat and reservation
to `SOLD`, and writes `SeatSold` to the outbox. Confirming a sold reservation
with a new event ID replays `SeatSold` from the stored snapshot. If confirmation
finds an expired hold, it returns the seat to `AVAILABLE`, records `EXPIRED`,
and writes both `SeatExpired` and `SeatConfirmationRejected`.

`ReleaseSeatUseCase` accepts a version 1 `ReleaseSeat` envelope with
`{showId, showSeatId}`. It locks the reservation before the seat and checks the
booking owner and deadline. A matching hold becomes `RELEASED`, retaining its
price and deadline, and the seat becomes `AVAILABLE`. A release that arrives
first records a `RELEASED` reservation even if the show or seat does not exist.
This prevents a delayed reserve for the same booking from taking the seat.

Each distinct release command writes `SeatReleased` on `seat.released` with
`reservationStatus` and `outcome`. The possible outcomes are `RELEASED`,
`RELEASE_BEFORE_RESERVE`, `ALREADY_RELEASED`, `ALREADY_EXPIRED`, `ALREADY_REJECTED`
and `ALREADY_SOLD`. An `ALREADY_*` outcome leaves the reservation and seat
unchanged. A duplicate event ID produces no additional message.

The command use cases can be called directly by integration tests. Public HTTP
exposes catalog reads and admin writes.

### Automatic expiry

By default, `SeatExpiryJob` waits 5 seconds between batches of up to 100 due
holds. PostgreSQL determines which holds are due, ordered by deadline then
booking ID. Each candidate runs in its own transaction. The worker skips
locked or stale reservations, checks seat ownership, releases the seat,
records `EXPIRED` and writes `SeatExpired` on `seat.expired` with no command
causation ID. A failed transaction rolls back only that hold. The next pass
revisits skipped and failed rows.

| Variable | Default | Purpose |
|---|---|---|
| `INVENTORY_EXPIRY_ENABLED` | `true` | Enable scheduled expiry |
| `INVENTORY_EXPIRY_DELAY_MS` | `5000` | Delay after a batch finishes, in milliseconds |
| `INVENTORY_EXPIRY_BATCH_SIZE` | `100` | Maximum reservations per batch, at least 1 |

## Implementation checkpoint

| Commit | Scope | Status |
|---|---|---|
| 1–3 | Bootstrap, PostgreSQL schema and domain, public catalog reads | Done |
| 4 | Admin JWT, create events/shows/seats, publish, demo seed | Done |
| 5 | Atomic reserve, price snapshot, transactional inbox/outbox | Done |
| 6 | Confirm seat, sold replay, expiry on late confirmation | Done |
| 7 | Release command and scheduled expiry | Done |
| 8 | PostgreSQL concurrency and recovery test suite | Next |
| 9 | RabbitMQ command consumer and outbox publisher | Planned |

1. **Commit 8.** Verify 50–100 concurrent bookings for one seat, duplicate and
   out-of-order commands, late release against a new owner, confirm versus
   expiry, and durable outbox state after restart on PostgreSQL.
2. **Commit 9.** Consume version 1 reserve/confirm/release envelopes from
   RabbitMQ. ACK after the use case commits. Publish persisted envelopes using
   confirms, leased claims, bounded retries and a dead-letter queue. Verify
   redelivery and publishing after a restart.
