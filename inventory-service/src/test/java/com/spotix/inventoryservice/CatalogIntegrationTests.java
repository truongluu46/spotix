package com.spotix.inventoryservice;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.spotix.inventoryservice.core.domain.ReservationStatus;
import com.spotix.inventoryservice.core.ports.DatabaseClock;
import com.spotix.inventoryservice.core.ports.ReservationStore;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real Boot configuration, Security, Flyway and JDBC against PostgreSQL, not memory doubles. */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named = "INVENTORY_TEST_DB_URL", matches = ".+")
class CatalogIntegrationTests {
    static PostgresTestDatabase database;
    static Path publicKey;
    static JwtEncoder encoder;
    static final UUID EVENT = id(1);
    static final UUID NEWER_EVENT = id(2);
    static final UUID DRAFT_EVENT = id(3);
    static final UUID CLOSED_EVENT = id(4);
    static final UUID EMPTY_EVENT = id(5);
    static final UUID SHOW = id(11);
    static final UUID EARLIER_SHOW = id(12);
    static final UUID DRAFT_SHOW = id(13);
    static final UUID CLOSED_SHOW = id(14);
    static final UUID BOOKING = id(100);

    @Autowired MockMvc http;
    @Autowired ReservationStore reservations;
    @Autowired DatabaseClock clock;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var keys = generator.generateKeyPair();
        var rsa = new RSAKey.Builder((RSAPublicKey) keys.getPublic()).privateKey(keys.getPrivate()).build();
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsa)));
        publicKey = Files.createTempFile("inventory-test-public", ".pem");
        var pem = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(keys.getPublic().getEncoded());
        Files.writeString(publicKey, "-----BEGIN PUBLIC KEY-----\n" + pem + "\n-----END PUBLIC KEY-----\n");
        database = new PostgresTestDatabase();
        registry.add("spring.datasource.url", () -> database.url);
        registry.add("spring.datasource.username", () -> database.username);
        registry.add("spring.datasource.password", () -> database.password);
        registry.add("spring.flyway.default-schema", () -> database.schema);
        registry.add("spring.flyway.schemas", () -> database.schema);
        registry.add("inventory.jwt.public-key", () -> publicKey.toUri().toString());
        registry.add("inventory.expiry.enabled", () -> false);
    }

    @AfterAll
    static void cleanup() throws Exception {
        if (database != null) database.close();
        if (publicKey != null) Files.deleteIfExists(publicKey);
    }

    @BeforeEach
    void seed() {
        database.jdbc.execute("TRUNCATE reservations, show_seats, shows, events");
        event(EVENT, "Concert", "2026-01-01T00:00:00Z");
        event(NEWER_EVENT, "Newer concert", "2026-01-02T00:00:00Z");
        event(DRAFT_EVENT, "Hidden draft", "2026-01-05T00:00:00Z");
        event(CLOSED_EVENT, "Hidden closed", "2026-01-04T00:00:00Z");
        event(EMPTY_EVENT, "No shows", "2026-01-03T00:00:00Z");
        show(SHOW, EVENT, "PUBLISHED", "2030-01-02T12:00:00Z");
        show(EARLIER_SHOW, EVENT, "PUBLISHED", "2030-01-01T12:00:00Z");
        show(DRAFT_SHOW, EVENT, "DRAFT", "2030-01-01T12:00:00Z");
        show(CLOSED_SHOW, EVENT, "CLOSED", "2030-01-01T12:00:00Z");
        show(id(15), NEWER_EVENT, "PUBLISHED", "2030-01-01T12:00:00Z");
        show(id(16), DRAFT_EVENT, "DRAFT", "2030-01-01T12:00:00Z");
        show(id(17), CLOSED_EVENT, "CLOSED", "2030-01-01T12:00:00Z");
        seat(id(21), SHOW, "A3", 3000000000L, "SOLD", BOOKING, null);
        seat(id(22), SHOW, "A1", 100000, "AVAILABLE", null, null);
        // Expired holds are still HELD until an explicit expiry transaction changes the row.
        seat(id(23), SHOW, "A2", 200000, "HELD", BOOKING, "2020-01-01T00:00:00Z");
        seat(id(24), DRAFT_SHOW, "SECRET", 100000, "AVAILABLE", null, null);
        seat(id(25), CLOSED_SHOW, "SECRET", 100000, "AVAILABLE", null, null);
    }

    @Test
    void eventListOnlyContainsPublicEventsOnceEvenWithMultiplePublishedShows() throws Exception {
        http.perform(get("/api/events")).andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(NEWER_EVENT.toString()))
                .andExpect(jsonPath("$.items[1].id").value(EVENT.toString()));
    }

    @Test
    void paginationIsStableAndAnOutOfRangePageRetainsTotalCount() throws Exception {
        http.perform(get("/api/events?page=0&size=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(NEWER_EVENT.toString()));
        http.perform(get("/api/events?page=1&size=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(EVENT.toString()));
        http.perform(get("/api/events?page=2147483647&size=100")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void emptyCatalogIsAnEmptyPage() throws Exception {
        database.jdbc.update("UPDATE shows SET status = 'DRAFT'");
        http.perform(get("/api/events")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void eventDetailsOnlyIncludePublishedShowsInChronologicalOrder() throws Exception {
        http.perform(get("/api/events/" + EVENT)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Concert"))
                .andExpect(jsonPath("$.description").value("Live music"))
                .andExpect(jsonPath("$.venue").value("Hall"))
                .andExpect(jsonPath("$.createdAt").value("2026-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.shows.length()").value(2))
                .andExpect(jsonPath("$.shows[0].id").value(EARLIER_SHOW.toString()))
                .andExpect(jsonPath("$.shows[1].id").value(SHOW.toString()))
                .andExpect(jsonPath("$.shows[0].status").value("PUBLISHED"));
    }

    @Test
    void unpublishedAndMissingEventsAreIndistinguishable() throws Exception {
        for (var eventId : new UUID[]{DRAFT_EVENT, CLOSED_EVENT, EMPTY_EVENT, UUID.randomUUID()}) {
            http.perform(get("/api/events/" + eventId)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.message").value("Event not found"));
        }
    }

    @Test
    void seatMapIsOrderedPreservesStoredStatusAndDoesNotExposeOwnership() throws Exception {
        Instant before = clock.now();
        var result = http.perform(get("/api/shows/" + SHOW + "/seats"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.showId").value(SHOW.toString()))
                .andExpect(jsonPath("$.serverTime").isString())
                .andExpect(jsonPath("$.seats.length()").value(3))
                .andExpect(jsonPath("$.seats[0].seatCode").value("A1"))
                .andExpect(jsonPath("$.seats[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$.seats[1].seatCode").value("A2"))
                .andExpect(jsonPath("$.seats[1].status").value("HELD"))
                .andExpect(jsonPath("$.seats[2].status").value("SOLD"))
                .andExpect(jsonPath("$.seats[2].price").value(3000000000L))
                .andExpect(jsonPath("$.seats[2].currency").value("VND")).andReturn();
        String json = result.getResponse().getContentAsString();
        assertThat(json).doesNotContain("ownerBookingId", "holdExpiresAt", "version", BOOKING.toString());
        var mapper = new tools.jackson.databind.json.JsonMapper();
        var serverTime = Instant.parse(mapper.readTree(json).get("serverTime").asText());
        assertThat(serverTime).isBetween(before, clock.now());
        assertThat(database.jdbc.queryForObject("SELECT status FROM show_seats WHERE id = ?", String.class, id(23)))
                .isEqualTo("HELD");
    }

    @Test
    void missingOrUnpublishedShowsDoNotExposeSeatsButPublicEmptyShowReturnsEmptyList() throws Exception {
        for (var showId : new UUID[]{DRAFT_SHOW, CLOSED_SHOW, UUID.randomUUID()}) {
            http.perform(get("/api/shows/" + showId + "/seats")).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
        http.perform(get("/api/shows/" + EARLIER_SHOW + "/seats")).andExpect(status().isOk())
                .andExpect(jsonPath("$.seats").isEmpty());
    }

    @Test
    void invalidParametersReturn400AndRequestIdIsConsistent() throws Exception {
        for (var path : new String[]{"/api/events?page=-1", "/api/events?size=0", "/api/events?size=101",
                "/api/events?page=abc", "/api/events?page=2147483648", "/api/events/invalid-uuid",
                "/api/shows/invalid-uuid/seats"}) {
            http.perform(get(path).header("X-Request-Id", "catalog-test"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(header().string("X-Request-Id", "catalog-test"))
                    .andExpect(jsonPath("$.requestId").value("catalog-test"));
        }
        var response = http.perform(get("/api/events").header("X-Request-Id", "invalid id!"))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThatCode(() -> UUID.fromString(response.getHeader("X-Request-Id"))).doesNotThrowAnyException();
    }

    @Test
    void healthIsPublicButWritesAndUnknownRoutesRemainForbidden() throws Exception {
        http.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        for (var path : new String[]{"/api/events", "/api/shows/" + SHOW + "/seats"}) {
            http.perform(post(path).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        http.perform(get("/api/private")).andExpect(status().isForbidden());
    }

    @Test
    void adminWritesRequireValidAdminToken() throws Exception {
        var path = "/api/admin/events";
        http.perform(post(path).header("X-Request-Id", "admin-test"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.requestId").value("admin-test"));
        http.perform(post(path).header("Authorization", bearer("USER", "spotix-api")))
                .andExpect(status().isForbidden());
        http.perform(post(path).header("Authorization", bearer("ADMIN", "other-api")))
                .andExpect(status().isUnauthorized());
        http.perform(post(path).header("Authorization", bearer("ADMIN", "spotix-api"))
                        .contentType("application/json").content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
    }

    @Test
    void adminCanCreateCatalogAndPublishOnlyAfterAddingSeats() throws Exception {
        var authorization = bearer("ADMIN", "spotix-api");
        var event = http.perform(post("/api/admin/events").header("Authorization", authorization)
                        .contentType("application/json").content("""
                                {"title":"New concert","venue":"Hall"}
                                """))
                .andExpect(status().isCreated()).andReturn();
        var eventId = json.readTree(event.getResponse().getContentAsString()).get("id").asText();
        var now = clock.now();
        var showBody = """
                {"startsAt":"%s","saleOpensAt":"%s","saleClosesAt":"%s"}
                """.formatted(now.plusSeconds(7200), now.plusSeconds(3600), now.plusSeconds(7100));
        var show = http.perform(post("/api/admin/events/{id}/shows", eventId).header("Authorization", authorization)
                        .contentType("application/json").content(showBody))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")).andReturn();
        var showId = json.readTree(show.getResponse().getContentAsString()).get("id").asText();
        var adminShowPath = "/api/admin/shows/" + showId;

        http.perform(get("/api/events/{id}", eventId)).andExpect(status().isNotFound());
        http.perform(post(adminShowPath + "/publish").header("Authorization", authorization))
                .andExpect(status().isConflict());
        http.perform(post(adminShowPath + "/seats").header("Authorization", authorization)
                        .contentType("application/json").content("""
                                {"seats":[{"seatCode":"A3","price":150000.5}]}
                                """))
                .andExpect(status().isBadRequest());
        http.perform(post(adminShowPath + "/seats").header("Authorization", authorization)
                        .contentType("application/json").content("""
                                {"seats":[{"seatCode":"A1","price":150000}]}
                                """))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.count").value(1));
        http.perform(post(adminShowPath + "/seats").header("Authorization", authorization)
                        .contentType("application/json").content("""
                                {"seats":[{"seatCode":"A2","price":150000},{"seatCode":"A1","price":150000}]}
                                """))
                .andExpect(status().isConflict());
        for (int attempt = 0; attempt < 2; attempt++) {
            http.perform(post(adminShowPath + "/publish").header("Authorization", authorization))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        }
        http.perform(post(adminShowPath + "/seats").header("Authorization", authorization)
                        .contentType("application/json").content("""
                                {"seats":[{"seatCode":"A3","price":150000}]}
                                """))
                .andExpect(status().isConflict());
        http.perform(get("/api/events/{id}", eventId)).andExpect(status().isOk());
        http.perform(get("/api/shows/{id}/seats", showId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.seats.length()").value(1))
                .andExpect(jsonPath("$.seats[0].seatCode").value("A1"));
    }

    private String bearer(String role, String audience) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer("spotix-auth").audience(List.of(audience))
                .subject(UUID.randomUUID().toString()).issuedAt(now).expiresAt(now.plusSeconds(900))
                .claim("roles", List.of(role)).build();
        return "Bearer " + encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(org.springframework.security.oauth2.jose.jws.SignatureAlgorithm.RS256).build(),
                claims)).getTokenValue();
    }

    @Test
    void reservationAdapterPreservesNullableTombstonesAndHistoricalSnapshot() {
        UUID tombstone = id(101);
        database.jdbc.update("""
                INSERT INTO reservations(booking_id, show_id, show_seat_id, status, reason)
                VALUES (?, ?, ?, 'RELEASED', 'RELEASE_BEFORE_RESERVE')
                """, tombstone, SHOW, id(22));
        var released = reservations.findByBookingId(tombstone).orElseThrow();
        assertThat(released.amount()).isNull();
        assertThat(released.expiresAt()).isNull();
        assertThat(released.status()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(released.reason()).isEqualTo("RELEASE_BEFORE_RESERVE");
        database.jdbc.update("""
                INSERT INTO reservations(booking_id, show_id, show_seat_id, status, amount, currency, expires_at)
                VALUES (?, ?, ?, 'SOLD', 3000000000, 'VND', '2020-01-01T00:00:00Z')
                """, BOOKING, SHOW, id(21));
        var sold = reservations.findByBookingId(BOOKING).orElseThrow();
        assertThat(sold.amount()).isEqualTo(3000000000L);
        assertThat(sold.expiresAt()).isEqualTo(Instant.parse("2020-01-01T00:00:00Z"));
        assertThat(reservations.findByBookingId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void storageFailureReturnsSanitized503WithRequestId() throws Exception {
        database.jdbc.execute("ALTER TABLE events RENAME TO unavailable_events");
        try {
            var result = http.perform(get("/api/events").header("X-Request-Id", "storage-test"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                    .andExpect(jsonPath("$.requestId").value("storage-test")).andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain("SELECT", "SQLException", "stackTrace");
        } finally {
            database.jdbc.execute("ALTER TABLE unavailable_events RENAME TO events");
        }
    }

    private void event(UUID id, String title, String createdAt) {
        database.jdbc.update("INSERT INTO events(id, title, description, venue, created_at) VALUES (?, ?, 'Live music', 'Hall', ?)",
                id, title, Timestamp.from(Instant.parse(createdAt)));
    }

    private void show(UUID id, UUID eventId, String status, String startsAt) {
        database.jdbc.update("""
                INSERT INTO shows(id, event_id, starts_at, sale_opens_at, sale_closes_at, status)
                VALUES (?, ?, ?, '2029-01-01T00:00:00Z', '2029-12-31T00:00:00Z', ?)
                """, id, eventId, Timestamp.from(Instant.parse(startsAt)), status);
    }

    private void seat(UUID id, UUID showId, String code, long price, String status, UUID owner, String expiry) {
        database.jdbc.update("""
                INSERT INTO show_seats(id, show_id, seat_code, price, status, owner_booking_id, hold_expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, showId, code, price, status, owner,
                expiry == null ? null : Timestamp.from(Instant.parse(expiry)));
    }

    private static UUID id(int value) {
        return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(value));
    }
}
