package com.example.qualitylab.exception;

import org.springframework.http.HttpStatus;

/** The request itself is malformed (400). Retrying it unchanged will never work. */
public class ValidationException extends ApiException {

    public ValidationException(String message) {
        super(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }
}
