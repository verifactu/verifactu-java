package com.verifactu;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Verification of the {@code Verifactu-Signature} header of webhook deliveries. */
public final class Webhook {
    private Webhook() {}

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Verify with a 300 s tolerance and the current time. */
    public static Map<String, Object> verify(byte[] body, String header, String secret) {
        return verify(body, header, secret, 300, System.currentTimeMillis() / 1000);
    }

    /** Same as {@link #verify(byte[], String, String)} for a body already held as a UTF-8 string. */
    public static Map<String, Object> verify(String body, String header, String secret) {
        return verify(body.getBytes(StandardCharsets.UTF_8), header, secret);
    }

    /**
     * Verify a delivery and return the parsed event.
     *
     * @param body      the raw request body, exactly as received
     * @param header    the {@code Verifactu-Signature} value, {@code t=<unix>,v1=<hex>}
     * @param secret    the webhook secret ({@code whsec_...})
     * @param tolerance maximum accepted age or skew in seconds
     * @param now       current time in unix seconds
     * @throws VerifactuException.SignatureException if the signature is missing, malformed, stale or wrong
     */
    public static Map<String, Object> verify(byte[] body, String header, String secret, long tolerance, long now) {
        if (secret == null || secret.isEmpty()) throw new VerifactuException.SignatureException("missing webhook secret");
        if (header == null || header.isEmpty()) throw new VerifactuException.SignatureException("missing signature header");
        Long t = null;
        List<String> sigs = new ArrayList<>();
        for (String part : header.split(",")) {
            int i = part.indexOf('=');
            if (i < 0) continue;
            String k = part.substring(0, i).trim();
            String v = part.substring(i + 1).trim();
            if (k.equals("t")) {
                try { t = Long.parseLong(v); } catch (NumberFormatException e) { throw new VerifactuException.SignatureException("malformed signature header"); }
            } else if (k.equals("v1")) {
                sigs.add(v);
            }
        }
        if (t == null || sigs.isEmpty()) throw new VerifactuException.SignatureException("malformed signature header");
        if (Math.abs(now - t) > tolerance) throw new VerifactuException.SignatureException("timestamp outside tolerance");

        byte[] prefix = (t + ".").getBytes(StandardCharsets.UTF_8);
        byte[] signed = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, signed, 0, prefix.length);
        System.arraycopy(body, 0, signed, prefix.length, body.length);
        byte[] expected;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            expected = mac.doFinal(signed);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
        byte[] expectedHex = hex(expected).getBytes(StandardCharsets.UTF_8);
        boolean ok = false;
        for (String s : sigs) {
            // MessageDigest.isEqual is constant time for equal lengths; do not short-circuit.
            ok |= MessageDigest.isEqual(expectedHex, s.toLowerCase().getBytes(StandardCharsets.UTF_8));
        }
        if (!ok) throw new VerifactuException.SignatureException("signature mismatch");
        try {
            return MAPPER.readValue(body, new TypeReference<Map<String, Object>>() {});
        } catch (java.io.IOException e) {
            throw new VerifactuException.SignatureException("body is not valid JSON");
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
