package io.github.onyx133.reconciliation.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReconciliationHttpIT {
    private static final String DATE = "2026-04-30";
    private static final String CSV = """
            order_reference,amount_minor,currency
            ORD-1,1000,USD
            ORD-2,900,USD
            """;
    private static final String TEST_SCHEMA = "reconciliation_it_" + UUID.randomUUID().toString().replace("-", "");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    private JdbcTemplate jdbc;

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void configureSchema(DynamicPropertyRegistry properties) {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("Set SPRING_DATASOURCE_URL to a PostgreSQL test database.");
        }
        String delimiter = url.contains("?") ? "&" : "?";
        properties.add("spring.datasource.url", () -> url + delimiter + "currentSchema=" + TEST_SCHEMA);
        properties.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
    }

    @BeforeEach
    void seedOrders() {
        jdbc.execute("TRUNCATE reconciliation_line, reconciliation_run, payment_order");
        jdbc.update("""
                INSERT INTO payment_order (order_reference, settlement_date, amount_minor, currency) VALUES
                ('ORD-1', '2026-04-30', 1000, 'USD'),
                ('ORD-2', '2026-04-30', 1000, 'USD'),
                ('ORD-3', '2026-04-30', 1000, 'USD')
                """);
    }

    @Test
    void createsReplaysAndReadsTheSameStoredReport() throws Exception {
        var created = send(post(DATE, CSV));
        assertThat(created.statusCode()).isEqualTo(201);
        var original = json.readTree(created.body());
        assertThat(original.get("settlementDate").asText()).isEqualTo(DATE);
        assertThat(original.get("lines").get(0).get("outcome").asText()).isEqualTo("MATCHED");
        assertThat(original.get("lines").get(1).get("outcome").asText()).isEqualTo("AMOUNT_MISMATCH");
        assertThat(original.get("lines").get(2).get("outcome").asText()).isEqualTo("MISSING_SETTLEMENT");

        jdbc.update("UPDATE payment_order SET amount_minor = 900 WHERE order_reference = 'ORD-2'");
        var replayed = send(post(DATE, CSV));
        assertThat(replayed.statusCode()).isEqualTo(200);
        assertThat(json.readTree(replayed.body())).isEqualTo(original);

        var get = send(request(created.headers().firstValue("Location").orElseThrow()).GET().build());
        assertThat(get.statusCode()).isEqualTo(200);
        assertThat(json.readTree(get.body())).isEqualTo(original);
        assertThat(count("reconciliation_run")).isEqualTo(1);
        assertThat(count("reconciliation_line")).isEqualTo(3);
    }

    @Test
    void simultaneousUploadsCreateExactlyOneRunAndReturnItsCompleteReport() throws Exception {
        int requests = 8;
        var ready = new CountDownLatch(requests);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(requests)) {
            var responses = new ArrayList<Future<HttpResponse<String>>>();
            for (int index = 0; index < requests; index++) {
                responses.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrent requests did not start.");
                    }
                    return send(post(DATE, CSV));
                }));
            }
            boolean allReady = ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            assertThat(allReady).isTrue();

            var returned = new ArrayList<HttpResponse<String>>();
            for (var response : responses) {
                returned.add(response.get(15, TimeUnit.SECONDS));
            }
            assertThat(returned).filteredOn(item -> item.statusCode() == 201).hasSize(1);
            assertThat(returned).filteredOn(item -> item.statusCode() == 200).hasSize(requests - 1);

            var report = json.readTree(returned.getFirst().body());
            assertThat(report.get("lines").size()).isEqualTo(3);
            for (var item : returned) {
                assertThat(json.readTree(item.body())).isEqualTo(report);
            }
        }
        assertThat(count("reconciliation_run")).isEqualTo(1);
        assertThat(count("reconciliation_line")).isEqualTo(3);
    }

    @Test
    void rejectsBadInputWithoutPersistingAReport() throws Exception {
        assertThat(send(post(DATE, "bad,header\n")).statusCode()).isEqualTo(400);
        assertThat(send(post("not-a-date", CSV)).statusCode()).isEqualTo(400);
        assertThat(send(post(DATE, "a".repeat(256 * 1024 + 1))).statusCode()).isEqualTo(413);
        assertThat(send(request("/reconciliations/" + UUID.randomUUID()).GET().build()).statusCode()).isEqualTo(404);
        assertThat(count("reconciliation_run")).isZero();
    }

    @Test
    void sameBytesOnAnotherDateProduceASeparateReport() throws Exception {
        var first = send(post(DATE, CSV));
        var second = send(post("2026-05-01", CSV));

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(json.readTree(first.body()).get("id")).isNotEqualTo(json.readTree(second.body()).get("id"));
        assertThat(json.readTree(second.body()).get("lines").get(0).get("outcome").asText())
                .isEqualTo("ORPHAN_SETTLEMENT");
        assertThat(count("reconciliation_run")).isEqualTo(2);
    }

    private HttpRequest post(String date, String csv) {
        return request("/reconciliations?settlementDate=" + date)
                .header("Content-Type", "text/csv")
                .POST(HttpRequest.BodyPublishers.ofString(csv))
                .build();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
