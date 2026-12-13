package com.example.qualitylab.exception;

import org.springframework.http.HttpStatus;

/** A referenced resource does not exist (404). */
public class NotFoundException extends ApiException {

    private NotFoundException(String code, String message) {
        super(HttpStatus.NOT_FOUND, code, message);
    }

    public static NotFoundException item(Long itemId) {
        return new NotFoundException("ITEM_NOT_FOUND", "Item " + itemId + " does not exist");
    }

    public static NotFoundException reservation(Long reservationId) {
        return new NotFoundException("RESERVATION_NOT_FOUND",
                "Reservation " + reservationId + " does not exist");
    }
}
