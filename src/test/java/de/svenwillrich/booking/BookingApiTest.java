package de.svenwillrich.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Runs against a real PostgreSQL, because the guarantee under test lives in the database. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class BookingApiTest {

    /** Uses the database in TEST_DATABASE_URL if set, otherwise starts a container. */
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DATABASE_URL");
        if (url != null) {
            registry.add("spring.datasource.url", () -> url);
            return;
        }
        var postgres = new PostgreSQLContainer("postgres:17-alpine");
        postgres.start();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcClient jdbc;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void emptyCalendar() {
        jdbc.sql("DELETE FROM booking").update();
    }

    @Test
    void bookedSlotDisappearsAndReturnsAfterCancellation() throws Exception {
        assertThat(freeSlots()).hasSize(16).contains("2030-01-15T08:00:00Z");

        var booked = book("Ada", "08:00", "08:30", newKey());
        assertThat(booked.statusCode()).isEqualTo(201);
        assertThat(freeSlots()).hasSize(15).doesNotContain("2030-01-15T08:00:00Z");

        String id = JsonPath.read(booked.body(), "$.id");
        for (int i = 0; i < 2; i++) {
            var cancelled = send(request("/api/bookings/" + id).DELETE());
            assertThat(cancelled.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(cancelled.body(), "$.status")).isEqualTo("CANCELLED");
        }
        assertThat(book("Grace", "08:00", "08:30", newKey()).statusCode()).isEqualTo(201);
    }

    @Test
    void oneOfFiftyConcurrentRequestsWins() throws Exception {
        var statuses = concurrently(50, i -> book("Customer " + i, "10:00", "10:30", newKey())).stream()
                .map(HttpResponse::statusCode).toList();
        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(49);
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void repeatedRequestIsAnsweredButNotBookedTwice() throws Exception {
        String key = newKey();
        var responses = concurrently(20, i -> book("Ada", "11:00", "11:30", key));
        assertThat(responses).extracting(HttpResponse::statusCode).containsOnly(200, 201)
                .filteredOn(s -> s.equals(201)).hasSize(1);
        assertThat(responses).extracting(r -> JsonPath.<String>read(r.body(), "$.id")).containsOnly(
                JsonPath.<String>read(responses.getFirst().body(), "$.id"));
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void sameKeyForAnotherRequestIsAnError() throws Exception {
        String key = newKey();
        book("Ada", "08:00", "08:30", key);
        assertProblem(book("Ada", "09:00", "09:30", key), 422, "Idempotency key reused");
    }

    @Test
    void explainsWhatIsWrong() throws Exception {
        assertProblem(book("Ada", "08:10", "08:40", newKey()), 422, "Slot not offered");
        assertProblem(post("/api/resources/1/bookings", newKey(),
                body("Ada", "2020-01-15T08:00:00Z", "2020-01-15T08:30:00Z")), 422, "Slot not offered");
        assertProblem(post("/api/resources/99/bookings", newKey(),
                body("Ada", "2030-01-15T08:00:00Z", "2030-01-15T08:30:00Z")), 404, "Not found");
        assertThat(book("", "08:00", "08:30", newKey()).statusCode()).isEqualTo(400);
        assertThat(book("Ada", "08:00", "08:30", null).statusCode()).isEqualTo(400);
        assertThat(count()).isZero();
    }

    private static void assertProblem(HttpResponse<String> response, int status, String title) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(response.body(), "$.title")).isEqualTo(title);
    }

    @FunctionalInterface
    private interface Call {
        HttpResponse<String> run(int number) throws Exception;
    }

    /** Fires all calls at the same moment. */
    private static List<HttpResponse<String>> concurrently(int n, Call call) throws Exception {
        var start = new CountDownLatch(1);
        var responses = new ArrayList<HttpResponse<String>>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = IntStream.range(0, n).mapToObj(i -> pool.submit(() -> {
                start.await();
                return call.run(i);
            })).toList();
            start.countDown();
            for (var future : futures) {
                responses.add(future.get());
            }
        }
        return responses;
    }

    private long count() {
        return jdbc.sql("SELECT count(*) FROM booking").query(Long.class).single();
    }

    private List<String> freeSlots() throws Exception {
        return JsonPath.read(send(request("/api/resources/1/slots?day=2030-01-15").GET()).body(), "$[*].start");
    }

    private HttpResponse<String> book(String customer, String start, String end, String key) throws Exception {
        return post("/api/resources/1/bookings", key,
                body(customer, "2030-01-15T" + start + ":00Z", "2030-01-15T" + end + ":00Z"));
    }

    private static String body(String customer, String start, String end) {
        return """
                {"customer": "%s", "start": "%s", "end": "%s"}""".formatted(customer, start, end);
    }

    private HttpResponse<String> post(String path, String key, String json) throws Exception {
        var request = request(path).header("Content-Type", "application/json").POST(BodyPublishers.ofString(json));
        return send(key == null ? request : request.header("Idempotency-Key", key));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), BodyHandlers.ofString());
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }
}
