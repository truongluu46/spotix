\set ON_ERROR_STOP on
\getenv inventory_password INVENTORY_DB_PASSWORD
SELECT length(:'inventory_password') > 0 AS has_password \gset
\if :has_password
\else
  \echo 'Set INVENTORY_DB_PASSWORD before creating the Inventory database.'
  \quit 1
\endif

-- Re-runnable against an existing volume. Existing role passwords are not changed.
SELECT format('CREATE ROLE inventory_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD %L', :'inventory_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'inventory_app') \gexec

SELECT 'CREATE DATABASE inventory_db OWNER inventory_app'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'inventory_db') \gexec

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT FROM pg_database d JOIN pg_roles r ON r.oid = d.datdba
        WHERE d.datname = 'inventory_db' AND r.rolname = 'inventory_app'
    ) THEN
        RAISE EXCEPTION 'inventory_db already has another owner; inspect it before changing ownership';
    END IF;
    IF EXISTS (SELECT FROM pg_roles WHERE rolname = 'inventory_app' AND (rolsuper OR rolcreatedb OR rolcreaterole)) THEN
        RAISE EXCEPTION 'inventory_app already has elevated privileges; inspect it before continuing';
    END IF;
END $$;

REVOKE CONNECT ON DATABASE inventory_db FROM PUBLIC;
GRANT CONNECT ON DATABASE inventory_db TO inventory_app;
