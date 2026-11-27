package com.verifactu;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ClientTest {
    /** One recorded request. */
    static class Seen {
        String method, uri, body;
        com.sun.net.httpserver.Headers headers;
    }

    /** A stub reply: status, headers, body. */
    static class Reply {
        final int status; final String body; final Map<String, String> headers = new LinkedHashMap<>();
        Reply(int status, String body) { this.status = status; this.body = body; }
        Reply header(String k, String v) { headers.put(k, v); return this; }
    }

    HttpServer server;
    final List<Seen> seen = new CopyOnWriteArrayList<>();

    @AfterEach
    void stop() { if (server != null) server.stop(0); }

    Client start(Function<Integer, Reply> handler, int maxRetries) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            Seen s = new Seen();
            s.method = ex.getRequestMethod();
            s.uri = ex.getRequestURI().toString();
            s.headers = ex.getRequestHeaders();
            s.body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            seen.add(s);
            Reply r = handler.apply(seen.size());
            byte[] b = r.body.getBytes(StandardCharsets.UTF_8);
            for (Map.Entry<String, String> h : r.headers.entrySet()) ex.getResponseHeaders().add(h.getKey(), h.getValue());
            ex.sendResponseHeaders(r.status, b.length == 0 ? -1 : b.length);
            if (b.length > 0) ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        return new Client("vf_test_key", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(5), maxRetries);
    }

    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void sendsHeadersAndPassesUnknownFieldsThrough() throws Exception {
        Client c = start(n -> new Reply(201, "{\"id\":\"iss_1\",\"brand_new_field\":{\"x\":1}}")
            .header("X-Request-Id", "req_9").header("Idempotent-Replayed", "true"), 2);
        Map<String, Object> out = c.createIssuer(map("nif", "89890001K"), "k-1");
        assertEquals("iss_1", out.get("id"));
        assertTrue(out.containsKey("brand_new_field"));
        Seen s = seen.get(0);
        assertEquals("/v1/issuers", s.uri);
        assertEquals("Bearer vf_test_key", s.headers.getFirst("Authorization"));
        assertEquals("application/json", s.headers.getFirst("Accept"));
        assertEquals("application/json", s.headers.getFirst("Content-Type"));
        assertEquals("verifactu-java/" + Client.VERSION, s.headers.getFirst("User-Agent"));
        assertEquals("k-1", s.headers.getFirst("Idempotency-Key"));
        assertEquals("{\"nif\":\"89890001K\"}", s.body);
        assertEquals("req_9", c.lastResponse().getRequestId());
        assertTrue(c.lastResponse().isReplayed());
    }

    @Test
    void problemJsonMapsToTypedError() throws Exception {
        String body = "{\"type\":\"https://x\",\"title\":\"Invalid\",\"status\":422,\"detail\":\"bad\","
            + "\"instance\":\"/requests/req_77\",\"code\":\"vf.request.invalid_field\","
            + "\"errors\":[{\"field\":\"/nif\",\"code\":\"vf.field.invalid\",\"message\":\"no\"}]}";
        Client c = start(n -> new Reply(422, body), 2);
        ApiException.ValidationException e = assertThrows(ApiException.ValidationException.class,
            () -> c.createIssuer(map("a", 1)));
        assertEquals(422, e.getStatus());
        assertEquals("vf.request.invalid_field", e.getCode());
        assertEquals("Invalid", e.getTitle());
        assertEquals("bad", e.getDetail());
        assertEquals("req_77", e.getRequestId());
        assertEquals(1, e.getErrors().size());
        assertEquals("/nif", e.getErrors().get(0).get("field"));
        assertEquals(body, e.getRawBody());
        assertEquals(1, seen.size(), "422 is not retried");
    }

    @Test
    void statusFamiliesAndNonProblemBodies() throws Exception {
        assertTrue(Client.toException(401, "", null, null) instanceof ApiException.AuthenticationException);
        assertTrue(Client.toException(403, "", null, null) instanceof ApiException.PermissionException);
        assertTrue(Client.toException(404, "", null, null) instanceof ApiException.NotFoundException);
        assertTrue(Client.toException(409, "", null, null) instanceof ApiException.ConflictException);
        assertTrue(Client.toException(400, "", null, null) instanceof ApiException.ValidationException);
        assertTrue(Client.toException(429, "", null, 3.0) instanceof ApiException.RateLimitException);
        assertTrue(Client.toException(500, "", null, null) instanceof ApiException.ServerException);
        ApiException e = Client.toException(502, "<html>bad gateway</html>", "req_1", null);
        assertEquals("", e.getCode());
        assertTrue(e.getErrors().isEmpty());
        assertEquals("req_1", e.getRequestId());
        assertEquals("<html>bad gateway</html>", e.getRawBody());
    }

    @Test
    void retryDecisionAndRetryAfterParsing() {
        assertTrue(Client.shouldRetry(429, ""));
        assertTrue(Client.shouldRetry(503, ""));
        assertTrue(Client.shouldRetry(409, "vf.idempotency.in_progress"));
        assertFalse(Client.shouldRetry(409, "vf.record.already_exists"));
        assertFalse(Client.shouldRetry(500, ""));
        assertFalse(Client.shouldRetry(400, ""));
        assertFalse(Client.shouldRetry(404, ""));
        assertEquals(2.0, Client.parseRetryAfter("2"));
        assertEquals(0.0, Client.parseRetryAfter("0"));
        assertNull(Client.parseRetryAfter(null));
        assertNull(Client.parseRetryAfter("Wed, 21 Oct 2026 07:28:00 GMT"));
        assertTrue(Client.backoff(0) >= 0.5 && Client.backoff(0) <= 0.625);
        assertTrue(Client.backoff(2) >= 2.0 && Client.backoff(2) <= 2.5);
    }

    @Test
    void retriesOn429And503ButNotOn500() throws Exception {
        Client c = start(n -> n < 3 ? new Reply(n == 1 ? 429 : 503, "{\"code\":\"vf.rate.limited\"}").header("Retry-After", "0")
            : new Reply(200, "{\"data\":[],\"next\":null}"), 2);
        assertNotNull(c.listIssuers(null));
        assertEquals(3, seen.size());
        seen.clear();
        server.stop(0);
        Client c2 = start(n -> new Reply(500, "{\"code\":\"vf.server.error\"}"), 2);
        assertThrows(ApiException.ServerException.class, () -> c2.listIssuers(null));
        assertEquals(1, seen.size());
    }

    @Test
    void givesUpAfterMaxRetries() throws Exception {
        Client c = start(n -> new Reply(429, "{\"code\":\"vf.rate.limited\"}").header("Retry-After", "0"), 2);
        ApiException.RateLimitException e = assertThrows(ApiException.RateLimitException.class, () -> c.listIssuers(null));
        assertEquals(0.0, e.getRetryAfter());
        assertEquals(3, seen.size());
    }

    @Test
    void idempotencyKeyIsGeneratedOnceAndReusedAcrossRetries() throws Exception {
        Client c = start(n -> n == 1 ? new Reply(503, "{}").header("Retry-After", "0") : new Reply(201, "{\"id\":\"iss_1\"}"), 2);
        c.createIssuer(map("nif", "1"));
        assertEquals(2, seen.size());
        String k1 = seen.get(0).headers.getFirst("Idempotency-Key");
        assertNotNull(k1);
        assertEquals(k1, seen.get(1).headers.getFirst("Idempotency-Key"));
        c.createIssuer(map("nif", "1"));
        assertNotEquals(k1, seen.get(2).headers.getFirst("Idempotency-Key"), "a new call gets a new key");
    }

    @Test
    void networkErrorIsRetriedThenRaisedAsConnectionError() throws Exception {
        HttpServer tmp = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = tmp.getAddress().getPort();
        tmp.stop(0); // nothing listens on this port any more
        Client c = new Client("k", "http://127.0.0.1:" + port, Duration.ofSeconds(2), 0);
        assertThrows(VerifactuException.ConnectionException.class, () -> c.listIssuers(null));
    }

    @Test
    void paginationFollowsNextAndQueryIsEncoded() throws Exception {
        Client c = start(n -> n == 1 ? new Reply(200, "{\"data\":[{\"id\":\"a\"},{\"id\":\"b\"}],\"next\":\"cur 2\"}")
            : new Reply(200, "{\"data\":[{\"id\":\"c\"}],\"next\":null}"), 2);
        List<String> ids = new ArrayList<>();
        for (Map<String, Object> m : c.iterIssuers(map("limit", 2, "nif", "89890001K"))) ids.add((String) m.get("id"));
        assertEquals(List.of("a", "b", "c"), ids);
        assertEquals("/v1/issuers?limit=2&nif=89890001K", seen.get(0).uri);
        assertEquals("/v1/issuers?limit=2&nif=89890001K&cursor=cur%202", seen.get(1).uri);
    }

    @Test
    void deleteReturnsOn204AndNoIdempotencyKeyOnNonPost() throws Exception {
        Client c = start(n -> new Reply(204, ""), 2);
        c.deleteWebhook("whk_1");
        assertEquals("DELETE", seen.get(0).method);
        assertNull(seen.get(0).headers.getFirst("Idempotency-Key"));
        assertNull(seen.get(0).headers.getFirst("Content-Type"));
    }

    @Test
    void missingKeyIsRejected() {
        // Only meaningful when the variable is not set in the environment.
        if (System.getenv("VERIFACTU_API_KEY") == null) assertThrows(IllegalArgumentException.class, Client::new);
    }

    @Test
    void invalidPathIdsAreRejectedBeforeAnyRequest() throws Exception {
        Client c = start(n -> new Reply(200, "{}"), 2);
        for (String bad : new String[] {null, "", ".", ".."}) {
            assertThrows(IllegalArgumentException.class, () -> c.getIssuer(bad));
            assertThrows(IllegalArgumentException.class, () -> c.updateIssuer(bad, map()));
            assertThrows(IllegalArgumentException.class, () -> c.createRecords(bad, map()));
            assertThrows(IllegalArgumentException.class, () -> c.listRecords(bad, null));
            assertThrows(IllegalArgumentException.class, () -> c.iterRecords(bad, null));
            assertThrows(IllegalArgumentException.class, () -> c.getRecord(bad));
            assertThrows(IllegalArgumentException.class, () -> c.deleteWebhook(bad));
            assertThrows(IllegalArgumentException.class, () -> c.listDeliveries(bad, null));
            assertThrows(IllegalArgumentException.class, () -> c.iterDeliveries(bad, null));
            assertThrows(IllegalArgumentException.class, () -> c.redeliver(bad));
        }
        assertEquals(0, seen.size());
    }

    @Test
    void pathIdIsPercentEncodedAsOneSegment() throws Exception {
        Client c = start(n -> new Reply(200, "{}"), 0);
        c.getIssuer("a/b c?d#e%f+g");
        assertEquals("/v1/issuers/a%2Fb%20c%3Fd%23e%25f%2Bg", seen.get(0).uri);
    }

    @Test
    void idempotencyInProgressIsRetriedWithTheSameKey() throws Exception {
        Client c = start(n -> n == 1 ? new Reply(409, "{\"code\":\"vf.idempotency.in_progress\"}").header("Retry-After", "0")
            : new Reply(201, "{\"id\":\"iss_1\"}"), 2);
        assertEquals("iss_1", c.createIssuer(map("nif", "1")).get("id"));
        assertEquals(2, seen.size());
        assertEquals(seen.get(0).headers.getFirst("Idempotency-Key"), seen.get(1).headers.getFirst("Idempotency-Key"));
    }

    @Test
    void otherConflictsAreNotRetried() throws Exception {
        Client c = start(n -> new Reply(409, "{\"code\":\"vf.record.already_exists\"}"), 2);
        assertThrows(ApiException.ConflictException.class, () -> c.createIssuer(map("nif", "1")));
        assertEquals(1, seen.size());
    }

    @Test
    void requestsDoNotAskForAnH2cUpgrade() throws Exception {
        Client c = start(n -> new Reply(201, "{}"), 0);
        c.createIssuer(map("nif", "1"));
        assertNull(seen.get(0).headers.getFirst("Upgrade"));
        assertNull(seen.get(0).headers.getFirst("HTTP2-Settings"));
    }

    @Test
    void deleteNotFoundAfterATimedOutAttemptCountsAsDeleted() throws Exception {
        Client slow = start(n -> {
            if (n == 1) { try { Thread.sleep(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
            return new Reply(404, "{\"code\":\"vf.resource.not_found\"}");
        }, 2);
        Client c = new Client("k", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(300), 2);
        c.deleteWebhook("whk_1");
        assertEquals(2, seen.size());
    }

    @Test
    void deleteNotFoundWithoutANetworkFailureStillRaises() throws Exception {
        Client c = start(n -> new Reply(404, "{\"code\":\"vf.resource.not_found\"}"), 2);
        assertThrows(ApiException.NotFoundException.class, () -> c.deleteWebhook("whk_1"));
    }

    @Test
    void redirectsAreNotFollowedAndToStringHidesTheKey() throws Exception {
        HttpServer other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> hits = new CopyOnWriteArrayList<>();
        other.createContext("/", ex -> { hits.add(ex.getRequestHeaders().getFirst("Authorization")); ex.sendResponseHeaders(200, -1); ex.close(); });
        other.start();
        try {
            Client c = start(n -> new Reply(302, "").header("Location", "http://127.0.0.1:" + other.getAddress().getPort() + "/x"), 2);
            ApiException e = assertThrows(ApiException.class, () -> c.listIssuers(null));
            assertEquals(302, e.getStatus());
            assertEquals(1, seen.size());
            assertTrue(hits.isEmpty(), "the key must not reach another host");
            assertFalse(c.toString().contains("vf_test_key"));
        } finally {
            other.stop(0);
        }
    }
}
