package com.spotix.inventoryservice;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.UUID;

/** Each test class owns one disposable schema, never an existing application schema. */
final class PostgresTestDatabase implements AutoCloseable {
    final String schema = "inventory_test_" + UUID.randomUUID().toString().replace("-", "");
    final String username = System.getenv().getOrDefault("INVENTORY_TEST_DB_USERNAME", "postgres");
    final String password = System.getenv().getOrDefault("INVENTORY_TEST_DB_PASSWORD", "");
    final String url;
    final JdbcTemplate jdbc;
    final Flyway flyway;

    PostgresTestDatabase() {
        String baseUrl = System.getenv("INVENTORY_TEST_DB_URL");
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("Set INVENTORY_TEST_DB_URL to an isolated PostgreSQL test database");
        }
        var admin = new JdbcTemplate(new DriverManagerDataSource(baseUrl, username, password));
        admin.execute("CREATE SCHEMA " + schema);
        url = baseUrl + (baseUrl.contains("?") ? "&" : "?") + "currentSchema=" + schema;
        var source = new DriverManagerDataSource(url, username, password);
        jdbc = new JdbcTemplate(source);
        flyway = Flyway.configure().dataSource(source).defaultSchema(schema).schemas(schema).load();
        try {
            flyway.migrate();
        } catch (RuntimeException ex) {
            close();
            throw ex;
        }
    }

    @Override
    public void close() {
        jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
    }
}
