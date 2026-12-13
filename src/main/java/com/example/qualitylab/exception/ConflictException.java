package com.example.qualitylab.exception;

import org.springframework.http.HttpStatus;

/**
 * The request is well-formed but conflicts with the current state of the
 * resource (409). The same request might succeed later, e.g. after stock is
 * replenished.
 */
public class ConflictException extends ApiException {

    private ConflictException(String code, String message) {
        super(HttpStatus.CONFLICT, code, message);
    }

    public static ConflictException insufficientStock(Long itemId, int requested, int available) {
        return new ConflictException("INSUFFICIENT_STOCK",
                "Requested " + requested + " unit(s) of item " + itemId
                        + " but only " + available + " available");
    }

    public static ConflictException alreadyReleased(Long reservationId) {
        return new ConflictException("ALREADY_RELEASED",
                "Reservation " + reservationId + " is already released");
    }

    public static ConflictException requestKeyReused(String requestKey) {
        return new ConflictException("REQUEST_KEY_REUSED",
                "requestKey '" + requestKey + "' was already used for a different reservation");
    }

    public static ConflictException generic(String message) {
        return new ConflictException("CONFLICT", message);
    }
}
