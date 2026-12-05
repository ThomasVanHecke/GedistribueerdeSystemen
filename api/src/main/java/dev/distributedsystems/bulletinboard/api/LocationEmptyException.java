package dev.distributedsystems.bulletinboard.api;

public class LocationEmptyException extends RuntimeException {
    public LocationEmptyException() {}

    public LocationEmptyException(String message) {
        super(message);
    }

    public LocationEmptyException(String message, Throwable cause) {
        super(message, cause);
    }
}
