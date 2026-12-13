package com.example.qualitylab.controller.dto;

import com.example.qualitylab.model.Reservation;
import com.example.qualitylab.model.ReservationStatus;

import java.time.Instant;

public record ReservationResponse(
        Long id,
        Long itemId,
        int qty,
        String requestKey,
        ReservationStatus status,
        Instant createdAt) {

    public static ReservationResponse from(Reservation r) {
        return new ReservationResponse(r.getId(), r.getItemId(), r.getQty(),
                r.getRequestKey(), r.getStatus(), r.getCreatedAt());
    }
}
