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

Public catalog reads and health are available without a token. Other routes and
all writes are denied. Admin JWT authorization and writes belong to the next phase.

## Build

```powershell
.\mvnw.cmd verify
```

No private JWT signing key is needed by Inventory.

## Schema and domain

`V1__business.sql` owns `events`, `shows`, `show_seats` and `reservations`.
Seats are unique within a show, prices are positive integer VND amounts, and
seat status determines whether an owner and hold expiry must be present.
Reservations intentionally have no foreign keys to shows/seats: rejected
commands and release-before-reserve tombstones may refer to missing resources.
No Auth/Booking tables are queried or referenced by foreign keys.

The `core.domain` records/enums and `core.ports` interfaces have no Spring,
HTTP or JDBC dependencies. The initial ports are read contracts; write/locking
operations will be added with the reservation use cases.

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
`clock_timestamp()`. Reads never release expired holds: stored `HELD` remains
`HELD` until the future expiry use case changes it. Internal ownership, expiry
and version fields are excluded from the public view.

Bad UUIDs or pagination return `400 INVALID_INPUT`; database failures return
sanitized `503 SERVICE_UNAVAILABLE`. Errors use `{code, message, requestId,
fieldErrors}`; valid `X-Request-Id` values are echoed, otherwise a UUID is generated.

`CatalogIntegrationTests` exercises the real Spring Boot configuration, Security,
Flyway and JDBC on PostgreSQL, including visibility, pagination, money above
32-bit range, null reservation snapshots, error responses and denied writes.
There is no production/demo seed yet, so a fresh database correctly returns an
empty catalog. Catalog administration is the next implementation step.
