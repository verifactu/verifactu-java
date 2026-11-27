package com.verifactu;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The README quick start, with the same request bodies. Skipped unless the integration env is set. */
class ReadmeTest {
    @Test
    @SuppressWarnings("unchecked")
    void quickStartBodiesRunAgainstTheApi() throws Exception {
        String readme = new String(Files.readAllBytes(Paths.get("README.md")), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(readme.contains("\"recipients\", List.of(Map.of(\"name\", \"Cliente Ejemplo SL\", \"nif\", \"89890002E\"))"));
        String key = System.getenv("VERIFACTU_API_KEY");
        String base = System.getenv("VERIFACTU_BASE_URL");
        assumeTrue(key != null && base != null, "integration env not set");

        Client client = new Client(key, base, null, 2);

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
        assertNotNull(record.get("hash"));
        assertNotNull(((Map<String, Object>) record.get("qr")).get("url"));
    }
}
