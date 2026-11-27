package com.verifactu;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Runs against a real API; skipped unless VERIFACTU_API_KEY, VERIFACTU_BASE_URL and VERIFACTU_TEST_NIF are set. */
class IntegrationTest {
    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Object o) { return (Map<String, Object>) o; }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object o) { return (List<Object>) o; }

    @Test
    void fullFlow() throws Exception {
        String key = System.getenv("VERIFACTU_API_KEY");
        String base = System.getenv("VERIFACTU_BASE_URL");
        String nif = System.getenv("VERIFACTU_TEST_NIF");
        assumeTrue(key != null && base != null && nif != null, "integration env not set");

        Client c = new Client(key, base, null, 2);

        // 1-2. create issuer, then replay with the same key
        String idem = "java-issuer-" + UUID.randomUUID();
        Map<String, Object> body = map("nif", nif, "legal_name", "Tienda Ejemplo SL", "reference", "customer-1042",
            "user_ref", "user-77", "issuance_model", "own");
        Map<String, Object> issuer = c.createIssuer(body, idem);
        String issuerId = (String) issuer.get("id");
        assertNotNull(issuerId);
        assertFalse(c.lastResponse().isReplayed());
        Map<String, Object> again = c.createIssuer(body, idem);
        assertEquals(issuerId, again.get("id"));
        assertTrue(c.lastResponse().isReplayed());

        // 3. list, get, update
        Map<String, Object> page = c.listIssuers(map("limit", 5));
        assertTrue(page.containsKey("data") && page.containsKey("next"));
        assertEquals(issuerId, c.getIssuer(issuerId).get("id"));
        Map<String, Object> updated = c.updateIssuer(issuerId, map("representation", map("status", "registered",
            "type", "direct", "document_ref", "REP-2026-118", "date", "2026-11-02")));
        assertEquals(issuerId, updated.get("id"));

        // 4. webhook
        Map<String, Object> hook = c.createWebhook(map("url", "https://example.com/hooks/verifactu",
            "events", List.of("record.accepted", "record.rejected")));
        String hookId = (String) hook.get("id");
        assertNotNull(hook.get("secret"));

        // 5. records
        Map<String, Object> rec = map("operation", "registration", "reference", "order-5531",
            "invoice_number", "A-2026-" + (System.currentTimeMillis() % 100000), "issue_date", LocalDate.now().toString(),
            "invoice_type", "F1", "description", "Venta de material de oficina",
            "recipients", List.of(map("name", "Cliente Ejemplo SL", "nif", "89890002E")),
            "lines", List.of(map("regime_key", "01", "qualification", "S1", "tax_rate", "21", "base", "100.00")),
            "total_tax_amount", "21.00", "total_amount", "121.00");
        Map<String, Object> created = c.createRecords(issuerId, map("records", List.of(rec)));
        Map<String, Object> first = obj(list(created.get("records")).get(0));
        assertNotNull(first.get("hash"));
        assertNotNull(first.get("qr"));
        String recId = (String) first.get("id");

        // 6. poll until final
        String status = "pending";
        long deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline) {
            status = (String) c.getRecord(recId).get("status");
            if (!status.equals("pending") && !status.equals("sent")) break;
            Thread.sleep(1000);
        }
        assertNotEquals("pending", status);
        assertNotEquals("sent", status);

        // 7. list with limit=1 and walk all pages
        Map<String, Object> one = c.listRecords(issuerId, map("limit", 1));
        assertEquals(1, list(one.get("data")).size());
        List<Object> ids = new ArrayList<>();
        for (Map<String, Object> r : c.iterRecords(issuerId, map("limit", 1))) ids.add(r.get("id"));
        assertTrue(ids.contains(recId));

        // 8. usage, webhooks, deliveries, delete
        String today = LocalDate.now().toString();
        assertNotNull(c.getUsage(map("from", today, "to", today)));
        boolean found = false;
        for (Map<String, Object> w : c.iterWebhooks(null)) found |= hookId.equals(w.get("id"));
        assertTrue(found);
        assertTrue(c.listDeliveries(hookId, null).containsKey("data"));
        c.deleteWebhook(hookId);
        assertEquals(204, c.lastResponse().getStatus());

        // 9. errors
        ApiException.AuthenticationException auth = assertThrows(ApiException.AuthenticationException.class,
            () -> new Client("vf_test_wrong", base, null, 0).listIssuers(null));
        assertEquals("vf.authentication.invalid_key", auth.getCode());
        ApiException.ValidationException val = assertThrows(ApiException.ValidationException.class,
            () -> c.createIssuer(map("nif", nif, "legal_name", "X", "unknown_field", "x")));
        assertFalse(val.getErrors().isEmpty());
        assertThrows(ApiException.NotFoundException.class, () -> c.getRecord("rec_doesnotexist"));
    }
}
