# verifactu-java

Java client for the verifactu.com API. Java 11+, `java.net.http.HttpClient`, Jackson as the only runtime dependency.

Not yet published to Maven Central; install from GitHub.

## Install

With JitPack:

```xml
<repositories>
  <repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
  </repository>
</repositories>

<dependency>
  <groupId>com.github.verifactu</groupId>
  <artifactId>verifactu-java</artifactId>
  <version>v0.1.0</version>
</dependency>
```

Or from a clone:

```sh
git clone https://github.com/verifactu/verifactu-java
cd verifactu-java && mvn install
```

then depend on `com.verifactu:verifactu-java:0.1.0`.

## Quick start

JSON values are plain `Map<String, Object>` and `List<Object>`, with the API's `snake_case` field names unchanged.
Unknown fields and new enum values pass through untouched.

```java
import com.verifactu.Client;
import com.verifactu.Webhook;
import java.util.List;
import java.util.Map;

Client client = new Client();   // reads VERIFACTU_API_KEY; or new Client("vf_test_...")

Map<String, Object> issuer = client.createIssuer(Map.of(
    "nif", "89890001K",
    "legal_name", "Tienda Ejemplo SL",
    "issuance_model", "own"));

Map<String, Object> result = client.createRecords((String) issuer.get("id"), Map.of(
    "records", List.of(Map.of(
        "operation", "registration",
        "invoice_number", "A-2026-0001",
        "issue_date", "2026-11-27",
        "invoice_type", "F1",
        "description", "Venta de material de oficina",
        "recipients", List.of(Map.of("name", "Cliente Ejemplo SL", "nif", "89890002E")),
        "lines", List.of(Map.of("regime_key", "01", "qualification", "S1", "tax_rate", "21", "base", "100.00")),
        "total_tax_amount", "21.00",
        "total_amount", "121.00"))));

Map<String, Object> record = (Map<String, Object>) ((List<Object>) result.get("records")).get(0);
System.out.println(record.get("hash"));
System.out.println(((Map<String, Object>) record.get("qr")).get("url"));
```

Keys starting with `vf_test_` work against the AEAT test environment.

Configuration: `new Client(apiKey, baseUrl, timeout, maxRetries)` (defaults: `https://api.verifactu.com`, 30 s, 2 retries).
The client appends `/v1/...` to the base URL.

Methods: `createIssuer`, `listIssuers`, `getIssuer`, `updateIssuer`, `createRecords`, `listRecords`, `getRecord`,
`createWebhook`, `listWebhooks`, `deleteWebhook`, `listDeliveries`, `redeliver`, `getUsage`.
List methods and `getUsage` take a `Map` of query parameters (or `null`).

### Verify a webhook

Pass the raw request body, exactly as received:

```java
Map<String, Object> event = Webhook.verify(rawBody, request.getHeader("Verifactu-Signature"), "whsec_...");
```

`verify(body, header, secret, toleranceSeconds, nowUnixSeconds)` takes an explicit tolerance (default 300 s) and
clock. It throws `VerifactuException.SignatureException` if the signature is missing, malformed, too old or wrong.

## Errors

Every non-2xx response throws an `ApiException` (unchecked) with `getStatus()`, `getCode()` (`vf.…`), `getTitle()`,
`getDetail()`, `getErrors()` (list of `field`/`code`/`message` maps, may be empty), `getRequestId()`,
`getRetryAfter()` and `getRawBody()`. Subclasses: `ApiException.AuthenticationException` (401),
`PermissionException` (403), `NotFoundException` (404), `ConflictException` (409), `ValidationException` (400, 422),
`RateLimitException` (429), `ServerException` (5xx). A body that is not Problem JSON still produces the error, with an
empty code. Network failures after the last retry throw `VerifactuException.ConnectionException`.

```java
try {
    client.getRecord("rec_doesnotexist");
} catch (ApiException.NotFoundException e) {
    System.out.println(e.getCode() + " " + e.getRequestId());
}
```

## Retries and idempotency

The client retries on 429, 503, 409 with code `vf.idempotency.in_progress` (the first attempt with that key is still
running; the retry reuses the key) and on network errors, at most `maxRetries` times. It waits `Retry-After` seconds
(at most 60) if the header is present, else 0.5 s, 1 s, 2 s... with jitter. Other 4xx and 500 are never retried. If a `deleteWebhook` attempt fails at the network level and a retry gets
404, the delete is treated as done and the call returns normally.

Path ids are percent-encoded as one segment; an empty id, `.` or `..` throws `IllegalArgumentException` before any
request.

Every POST sends an `Idempotency-Key`. Pass your own as the last argument (`createRecords(id, body, "order-5531")`),
or the client generates a UUID once per call and reuses it on every retry. After a call,
`client.lastResponse()` gives the `Response` of the current thread: `getStatus()`, `getRequestId()` and
`isReplayed()` (the `Idempotent-Replayed` header).

## Pagination

`listX` methods return one page, `{data, next}`, and take `cursor` and `limit`. `iterIssuers`, `iterRecords`,
`iterWebhooks` and `iterDeliveries` return an `Iterable` that follows `next` until it is null:

```java
for (Map<String, Object> r : client.iterRecords(issuerId, Map.of("limit", 100))) {
    System.out.println(r.get("id"));
}
```

## Tests

```sh
mvn test
```

The integration test runs only when `VERIFACTU_API_KEY`, `VERIFACTU_BASE_URL` and `VERIFACTU_TEST_NIF` are set.

## Links

- Docs: https://www.verifactu.com/api/
- Contract: https://github.com/verifactu/api
- Questions: https://github.com/verifactu/api/discussions

MIT license.
