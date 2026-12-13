package com.example.qualitylab.exception;

/** The JSON body of every error response: {"code": "...", "message": "..."}. */
public record ErrorResponse(String code, String message) {
}
