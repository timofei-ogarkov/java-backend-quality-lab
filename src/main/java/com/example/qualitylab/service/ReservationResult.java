package com.example.qualitylab.service;

import com.example.qualitylab.model.Reservation;

/**
 * Outcome of a reserve call.
 *
 * @param reservation the reservation (new or the original one)
 * @param created     true if this call created it, false if it was an
 *                    idempotent replay of an earlier request with the same key
 */
public record ReservationResult(Reservation reservation, boolean created) {
}
