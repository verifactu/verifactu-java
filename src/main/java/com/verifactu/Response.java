package com.verifactu;

/** Metadata of the last successful response, see {@link Client#lastResponse()}. */
public final class Response {
    private final int status;
    private final String requestId;
    private final boolean replayed;

    Response(int status, String requestId, boolean replayed) {
        this.status = status;
        this.requestId = requestId;
        this.replayed = replayed;
    }

    public int getStatus() { return status; }
    /** Value of {@code X-Request-Id}, or empty. */
    public String getRequestId() { return requestId; }
    /** True if the response is the stored one of an earlier request with the same {@code Idempotency-Key}. */
    public boolean isReplayed() { return replayed; }
}
