package com.verifactu;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WebhookTest {
    static JsonNode v;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in = WebhookTest.class.getResourceAsStream("/webhook-signature-vector.json")) {
            v = new ObjectMapper().readTree(in);
        }
    }

    private byte[] bytes(String field) { return v.get(field).asText().getBytes(StandardCharsets.UTF_8); }

    @Test
    void validSignatureReturnsTheEvent() {
        Map<String, Object> ev = Webhook.verify(bytes("body"), v.get("header").asText(), v.get("secret").asText(),
            v.get("tolerance_seconds").asLong(), v.get("t").asLong());
        assertEquals("record.accepted", ev.get("type"));
        @SuppressWarnings("unchecked") Map<String, Object> data = (Map<String, Object>) ev.get("data");
        assertEquals("Pago en efectivo \u2014 \u00f1", data.get("note"));
    }

    @Test
    void tamperedBodyIsRejected() {
        assertThrows(VerifactuException.SignatureException.class, () -> Webhook.verify(bytes("tampered_body"),
            v.get("header").asText(), v.get("secret").asText(), 300, v.get("t").asLong()));
    }

    @Test
    void staleTimestampIsRejected() {
        assertThrows(VerifactuException.SignatureException.class, () -> Webhook.verify(bytes("body"),
            v.get("header").asText(), v.get("secret").asText(), 300, v.get("t").asLong() + 301));
    }

    @Test
    void wrongSecretIsRejected() {
        assertThrows(VerifactuException.SignatureException.class, () -> Webhook.verify(bytes("body"),
            v.get("header").asText(), "whsec_wrong", 300, v.get("t").asLong()));
    }

    @Test
    void malformedHeaderIsRejected() {
        for (String h : new String[] {"", "garbage", "t=abc,v1=00", "v1=00", "t=1795776000"}) {
            assertThrows(VerifactuException.SignatureException.class, () -> Webhook.verify(bytes("body"), h,
                v.get("secret").asText(), 300, v.get("t").asLong()), h);
        }
    }

    @Test
    void anyOfSeveralV1ValuesMayMatch() {
        String h = v.get("header").asText() + ",v1=deadbeef";
        assertNotNull(Webhook.verify(bytes("body"), h, v.get("secret").asText(), 300, v.get("t").asLong()));
    }

    @Test
    void missingOrEmptySecretIsRejected() {
        for (String secret : new String[] {null, ""}) {
            assertThrows(VerifactuException.SignatureException.class, () -> Webhook.verify(bytes("body"),
                v.get("header").asText(), secret, 300, v.get("t").asLong()));
        }
    }
}
