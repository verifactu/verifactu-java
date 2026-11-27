package com.verifactu;

/** Base class of every exception thrown by this library. */
public class VerifactuException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public VerifactuException(String message) { super(message); }

    public VerifactuException(String message, Throwable cause) { super(message, cause); }

    /** The request failed at the network level after the last retry. */
    public static class ConnectionException extends VerifactuException {
        private static final long serialVersionUID = 1L;
        public ConnectionException(String message, Throwable cause) { super(message, cause); }
    }

    /** A webhook signature did not verify. */
    public static class SignatureException extends VerifactuException {
        private static final long serialVersionUID = 1L;
        public SignatureException(String message) { super(message); }
    }
}
