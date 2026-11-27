package com.verifactu;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Thin client of the verifactu.com API. JSON values are plain {@code Map<String, Object>} and {@code List<Object>}
 * (Jackson's untyped mapping), with the API's snake_case field names unchanged.
 *
 * <p>The client is safe to share between threads. {@link #lastResponse()} is per thread.
 */
public class Client {
    public static final String VERSION = "0.1.0";
    public static final String DEFAULT_BASE_URL = "https://api.verifactu.com";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<Map<String, Object>>() {};

    private final String apiKey;
    private final String baseUrl;
    private final Duration timeout;
    private final int maxRetries;
    private final HttpClient http;
    private final ThreadLocal<Response> last = new ThreadLocal<>();

    /** API key from the {@code VERIFACTU_API_KEY} environment variable. */
    public Client() { this(null); }

    public Client(String apiKey) { this(apiKey, DEFAULT_BASE_URL, Duration.ofSeconds(30), 2); }

    /**
     * @param apiKey     the key; if null or empty, {@code VERIFACTU_API_KEY} is read
     * @param baseUrl    without {@code /v1}; null for the default
     * @param timeout    per attempt; null for 30 s
     * @param maxRetries retries after the first attempt, on 429, 503, 409 {@code vf.idempotency.in_progress} and network errors
     */
    public Client(String apiKey, String baseUrl, Duration timeout, int maxRetries) {
        if (apiKey == null || apiKey.isEmpty()) apiKey = System.getenv("VERIFACTU_API_KEY");
        if (apiKey == null || apiKey.isEmpty()) {
            throw new IllegalArgumentException("no API key: pass one or set VERIFACTU_API_KEY");
        }
        this.apiKey = apiKey;
        String b = baseUrl == null || baseUrl.isEmpty() ? DEFAULT_BASE_URL : baseUrl;
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.baseUrl = b;
        this.timeout = timeout == null ? Duration.ofSeconds(30) : timeout;
        this.maxRetries = Math.max(0, maxRetries);
        this.http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER).connectTimeout(this.timeout).build();
    }

    /** Never includes the API key. */
    @Override public String toString() { return "Client{baseUrl=" + baseUrl + "}"; }

    /** Metadata (status, request id, replayed flag) of the last successful call made by the current thread. */
    public Response lastResponse() { return last.get(); }

    // ---- issuers

    public Map<String, Object> createIssuer(Map<String, Object> body) { return createIssuer(body, null); }

    public Map<String, Object> createIssuer(Map<String, Object> body, String idempotencyKey) {
        return request("POST", "/v1/issuers", null, body, idempotencyKey);
    }

    /** One page {@code {data, next}}. Query keys: {@code nif}, {@code cursor}, {@code limit}. */
    public Map<String, Object> listIssuers(Map<String, Object> params) {
        return request("GET", "/v1/issuers", params, null, null);
    }

    public Iterable<Map<String, Object>> iterIssuers(Map<String, Object> params) {
        return paginate("/v1/issuers", params);
    }

    public Map<String, Object> getIssuer(String id) {
        return request("GET", "/v1/issuers/" + pathId(id), null, null, null);
    }

    public Map<String, Object> updateIssuer(String id, Map<String, Object> body) {
        return request("PATCH", "/v1/issuers/" + pathId(id), null, body, null);
    }

    // ---- records

    public Map<String, Object> createRecords(String issuerId, Map<String, Object> body) {
        return createRecords(issuerId, body, null);
    }

    public Map<String, Object> createRecords(String issuerId, Map<String, Object> body, String idempotencyKey) {
        return request("POST", "/v1/issuers/" + pathId(issuerId) + "/records", null, body, idempotencyKey);
    }

    /** One page. Query keys: invoice_number, issue_date, status, reference, from, to, cursor, limit. */
    public Map<String, Object> listRecords(String issuerId, Map<String, Object> params) {
        return request("GET", "/v1/issuers/" + pathId(issuerId) + "/records", params, null, null);
    }

    public Iterable<Map<String, Object>> iterRecords(String issuerId, Map<String, Object> params) {
        return paginate("/v1/issuers/" + pathId(issuerId) + "/records", params);
    }

    public Map<String, Object> getRecord(String id) {
        return request("GET", "/v1/records/" + pathId(id), null, null, null);
    }

    // ---- webhooks

    public Map<String, Object> createWebhook(Map<String, Object> body) { return createWebhook(body, null); }

    public Map<String, Object> createWebhook(Map<String, Object> body, String idempotencyKey) {
        return request("POST", "/v1/webhooks", null, body, idempotencyKey);
    }

    public Map<String, Object> listWebhooks(Map<String, Object> params) {
        return request("GET", "/v1/webhooks", params, null, null);
    }

    public Iterable<Map<String, Object>> iterWebhooks(Map<String, Object> params) {
        return paginate("/v1/webhooks", params);
    }

    public void deleteWebhook(String id) {
        request("DELETE", "/v1/webhooks/" + pathId(id), null, null, null);
    }

    public Map<String, Object> listDeliveries(String webhookId, Map<String, Object> params) {
        return request("GET", "/v1/webhooks/" + pathId(webhookId) + "/deliveries", params, null, null);
    }

    public Iterable<Map<String, Object>> iterDeliveries(String webhookId, Map<String, Object> params) {
        return paginate("/v1/webhooks/" + pathId(webhookId) + "/deliveries", params);
    }

    public Map<String, Object> redeliver(String deliveryId) { return redeliver(deliveryId, null); }

    public Map<String, Object> redeliver(String deliveryId, String idempotencyKey) {
        return request("POST", "/v1/webhooks/deliveries/" + pathId(deliveryId) + "/redeliver", null, null, idempotencyKey);
    }

    // ---- usage

    /** Query keys: {@code from} and {@code to} (required, YYYY-MM-DD), {@code issuer_id}. */
    public Map<String, Object> getUsage(Map<String, Object> params) {
        return request("GET", "/v1/usage", params, null, null);
    }

    // ---- pagination

    /** Follows {@code next} until it is null. Pages are fetched lazily. */
    @SuppressWarnings("unchecked")
    private Iterable<Map<String, Object>> paginate(final String path, final Map<String, Object> params) {
        return () -> new Iterator<Map<String, Object>>() {
            private final Map<String, Object> q = params == null ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(params);
            private Iterator<Object> page = Collections.emptyIterator();
            private boolean more = true;

            private void fill() {
                while (!page.hasNext() && more) {
                    Map<String, Object> res = request("GET", path, q, null, null);
                    Object data = res.get("data");
                    page = data instanceof List ? ((List<Object>) data).iterator() : Collections.emptyIterator();
                    Object next = res.get("next");
                    if (next == null) {
                        more = false;
                    } else {
                        q.put("cursor", next);
                    }
                }
            }

            @Override public boolean hasNext() { fill(); return page.hasNext(); }

            @Override public Map<String, Object> next() {
                fill();
                if (!page.hasNext()) throw new NoSuchElementException();
                return (Map<String, Object>) page.next();
            }
        };
    }

    // ---- transport

    /** A path id: percent-encoded as one segment; empty, "." and ".." are rejected before any request. */
    private static String pathId(String s) {
        if (s == null || s.isEmpty() || s.equals(".") || s.equals("..")) {
            throw new IllegalArgumentException("invalid id: must be non-empty and not \".\" or \"..\"");
        }
        return enc(s);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String query(Map<String, Object> params) {
        if (params == null || params.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : params.entrySet()) {
            if (e.getValue() == null) continue;
            sb.append(sb.length() == 0 ? '?' : '&').append(enc(e.getKey())).append('=').append(enc(String.valueOf(e.getValue())));
        }
        return sb.toString();
    }

    Map<String, Object> request(String method, String path, Map<String, Object> params, Object body, String idempotencyKey) {
        String json;
        try {
            json = body == null ? null : MAPPER.writeValueAsString(body);
        } catch (IOException e) {
            throw new IllegalArgumentException("body is not serializable to JSON", e);
        }
        String key = null;
        if (method.equals("POST")) key = idempotencyKey != null && !idempotencyKey.isEmpty() ? idempotencyKey : UUID.randomUUID().toString();

        URI uri = URI.create(baseUrl + path + query(params));
        boolean networkFailure = false;
        for (int attempt = 0; ; attempt++) {
            HttpRequest.Builder rb = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("Authorization", "Bearer " + apiKey)
                .header("Accept", "application/json")
                .header("User-Agent", "verifactu-java/" + VERSION);
            if (key != null) rb.header("Idempotency-Key", key);
            if (json != null) rb.header("Content-Type", "application/json");
            rb.method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));

            HttpResponse<String> res;
            try {
                res = http.send(rb.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new VerifactuException.ConnectionException("interrupted", e);
            } catch (IOException e) {
                networkFailure = true;
                if (attempt < maxRetries) { sleep(backoff(attempt)); continue; }
                throw new VerifactuException.ConnectionException("network error: " + e, e);
            }

            int status = res.statusCode();
            Double retryAfter = parseRetryAfter(res.headers().firstValue("Retry-After").orElse(null));
            if (status >= 200 && status < 300) {
                String requestId = res.headers().firstValue("X-Request-Id").orElse("");
                boolean replayed = "true".equalsIgnoreCase(res.headers().firstValue("Idempotent-Replayed").orElse(""));
                last.set(new Response(status, requestId, replayed));
                String text = res.body();
                if (text == null || text.trim().isEmpty()) return new java.util.LinkedHashMap<>();
                try {
                    return MAPPER.readValue(text, MAP);
                } catch (IOException e) {
                    throw new VerifactuException("invalid JSON in response (HTTP " + status + ")", e);
                }
            }
            ApiException err = toException(status, res.body(), res.headers().firstValue("X-Request-Id").orElse(null), retryAfter);
            if (shouldRetry(status, err.getCode()) && attempt < maxRetries) {
                sleep(retryAfter != null ? Math.min(retryAfter, 60.0) : backoff(attempt));
                continue;
            }
            if (method.equals("DELETE") && status == 404 && networkFailure) {
                // An earlier attempt failed at the network level and may have deleted the resource: the 404 means it worked.
                last.set(new Response(status, res.headers().firstValue("X-Request-Id").orElse(""), false));
                return new java.util.LinkedHashMap<>();
            }
            throw err;
        }
    }

    // ---- helpers (package-private for tests)

    /** 429, 503, and 409 {@code vf.idempotency.in_progress} (same key: the first attempt is still running). */
    static boolean shouldRetry(int status, String code) {
        return status == 429 || status == 503 || (status == 409 && "vf.idempotency.in_progress".equals(code));
    }

    /** Seconds from a {@code Retry-After} header given as delta-seconds; null if absent or not a number. */
    static Double parseRetryAfter(String value) {
        if (value == null) return null;
        try {
            double d = Double.parseDouble(value.trim());
            return d < 0 ? null : d;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 0.5 s, 1 s, 2 s... plus up to 25 percent jitter. */
    static double backoff(int attempt) {
        double base = 0.5 * Math.pow(2, attempt);
        return base + base * 0.25 * ThreadLocalRandom.current().nextDouble();
    }

    private static void sleep(double seconds) {
        try {
            Thread.sleep((long) (seconds * 1000));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VerifactuException.ConnectionException("interrupted", e);
        }
    }

    @SuppressWarnings("unchecked")
    static ApiException toException(int status, String raw, String requestIdHeader, Double retryAfter) {
        String code = "", title = "", detail = "", requestId = requestIdHeader;
        List<Map<String, Object>> errors = new ArrayList<>();
        try {
            Object parsed = raw == null || raw.isEmpty() ? null : MAPPER.readValue(raw, Object.class);
            if (parsed instanceof Map) {
                Map<String, Object> p = (Map<String, Object>) parsed;
                code = str(p.get("code"));
                title = str(p.get("title"));
                detail = str(p.get("detail"));
                if ((requestId == null || requestId.isEmpty()) && p.get("instance") != null) {
                    requestId = str(p.get("instance"));
                    if (requestId.startsWith("/requests/")) requestId = requestId.substring("/requests/".length());
                }
                if (p.get("errors") instanceof List) {
                    for (Object o : (List<Object>) p.get("errors")) if (o instanceof Map) errors.add((Map<String, Object>) o);
                }
            }
        } catch (IOException ignored) {
            // not JSON: keep the empty fields, the raw body is still carried
        }
        if (status == 401) return new ApiException.AuthenticationException(status, code, title, detail, errors, requestId, retryAfter, raw);
        if (status == 403) return new ApiException.PermissionException(status, code, title, detail, errors, requestId, retryAfter, raw);
        if (status == 404) return new ApiException.NotFoundException(status, code, title, detail, errors, requestId, retryAfter, raw);
        if (status == 409) return new ApiException.ConflictException(status, code, title, detail, errors, requestId, retryAfter, raw);
        if (status == 400 || status == 422) return new ApiException.ValidationException(status, code, title, detail, errors, requestId, retryAfter, raw);
        if (status == 429) return new ApiException.RateLimitException(status, code, title, detail, errors, requestId, retryAfter, raw);
        if (status >= 500) return new ApiException.ServerException(status, code, title, detail, errors, requestId, retryAfter, raw);
        return new ApiException(status, code, title, detail, errors, requestId, retryAfter, raw);
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
