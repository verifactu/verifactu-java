package com.verifactu;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** A non-2xx response from the API. Subclasses exist for the common status families. */
public class ApiException extends VerifactuException {
    private static final long serialVersionUID = 1L;

    private final int status;
    private final String code;
    private final String title;
    private final String detail;
    private final List<Map<String, Object>> errors;
    private final String requestId;
    private final Double retryAfter;
    private final String rawBody;

    public ApiException(int status, String code, String title, String detail, List<Map<String, Object>> errors,
                        String requestId, Double retryAfter, String rawBody) {
        super(message(status, code, title, detail));
        this.status = status;
        this.code = code == null ? "" : code;
        this.title = title == null ? "" : title;
        this.detail = detail == null ? "" : detail;
        this.errors = errors == null ? Collections.<Map<String, Object>>emptyList() : errors;
        this.requestId = requestId == null ? "" : requestId;
        this.retryAfter = retryAfter;
        this.rawBody = rawBody == null ? "" : rawBody;
    }

    private static String message(int status, String code, String title, String detail) {
        StringBuilder sb = new StringBuilder("HTTP ").append(status);
        if (code != null && !code.isEmpty()) sb.append(' ').append(code);
        if (title != null && !title.isEmpty()) sb.append(": ").append(title);
        if (detail != null && !detail.isEmpty()) sb.append(" (").append(detail).append(')');
        return sb.toString();
    }

    public int getStatus() { return status; }
    /** Stable error code such as {@code vf.authentication.invalid_key}; empty if the body was not Problem JSON. */
    public String getCode() { return code; }
    public String getTitle() { return title; }
    public String getDetail() { return detail; }
    /** Field errors, each a map with {@code field}, {@code code} and {@code message}; may be empty. */
    public List<Map<String, Object>> getErrors() { return errors; }
    public String getRequestId() { return requestId; }
    /** Seconds from the {@code Retry-After} header, or null. */
    public Double getRetryAfter() { return retryAfter; }
    public String getRawBody() { return rawBody; }

    /** 401. */
    public static class AuthenticationException extends ApiException {
        private static final long serialVersionUID = 1L;
        public AuthenticationException(int s, String c, String t, String d, List<Map<String, Object>> e, String r, Double ra, String b) { super(s, c, t, d, e, r, ra, b); }
    }

    /** 403. */
    public static class PermissionException extends ApiException {
        private static final long serialVersionUID = 1L;
        public PermissionException(int s, String c, String t, String d, List<Map<String, Object>> e, String r, Double ra, String b) { super(s, c, t, d, e, r, ra, b); }
    }

    /** 404. */
    public static class NotFoundException extends ApiException {
        private static final long serialVersionUID = 1L;
        public NotFoundException(int s, String c, String t, String d, List<Map<String, Object>> e, String r, Double ra, String b) { super(s, c, t, d, e, r, ra, b); }
    }

    /** 409. */
    public static class ConflictException extends ApiException {
        private static final long serialVersionUID = 1L;
        public ConflictException(int s, String c, String t, String d, List<Map<String, Object>> e, String r, Double ra, String b) { super(s, c, t, d, e, r, ra, b); }
    }

    /** 400 and 422. */
    public static class ValidationException extends ApiException {
        private static final long serialVersionUID = 1L;
        public ValidationException(int s, String c, String t, String d, List<Map<String, Object>> e, String r, Double ra, String b) { super(s, c, t, d, e, r, ra, b); }
    }

    /** 429. */
    public static class RateLimitException extends ApiException {
        private static final long serialVersionUID = 1L;
        public RateLimitException(int s, String c, String t, String d, List<Map<String, Object>> e, String r, Double ra, String b) { super(s, c, t, d, e, r, ra, b); }
    }

    /** 5xx. */
    public static class ServerException extends ApiException {
        private static final long serialVersionUID = 1L;
        public ServerException(int s, String c, String t, String d, List<Map<String, Object>> e, String r, Double ra, String b) { super(s, c, t, d, e, r, ra, b); }
    }
}
