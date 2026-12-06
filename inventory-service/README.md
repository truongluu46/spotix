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

The bootstrap exposes only the health endpoint. Catalog endpoints are added in
the catalog commit; admin JWT authorization and writes belong to the next phase.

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
