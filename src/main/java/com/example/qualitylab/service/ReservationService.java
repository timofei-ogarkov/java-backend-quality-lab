package com.example.qualitylab.service;

import com.example.qualitylab.exception.ConflictException;
import com.example.qualitylab.exception.NotFoundException;
import com.example.qualitylab.exception.ValidationException;
import com.example.qualitylab.model.Item;
import com.example.qualitylab.model.Reservation;
import com.example.qualitylab.repository.ItemRepository;
import com.example.qualitylab.repository.ReservationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class ReservationService {

    static final int MAX_REQUEST_KEY_LENGTH = 128;

    private final ItemRepository items;
    private final ReservationRepository reservations;
    private final Clock clock;

    public ReservationService(ItemRepository items, ReservationRepository reservations, Clock clock) {
        this.items = items;
        this.reservations = reservations;
        this.clock = clock;
    }

    /**
     * Reserves {@code qty} units of an item.
     *
     * <p>Order of checks matters:
     * <ol>
     *   <li>Input validation (400) - nothing touches the database yet.</li>
     *   <li>Lock the item row (404 if missing). From here on, every other
     *       reserve/release for the same item waits for this transaction.</li>
     *   <li>Idempotency: if the requestKey was seen before, return the original
     *       reservation instead of creating a new one. This runs before the
     *       stock check so a retry still gets 200 even if stock ran out since.</li>
     *   <li>Stock check (409) and decrement.</li>
     * </ol>
     */
    @Transactional
    public ReservationResult reserve(Long itemId, Integer qty, String requestKey) {
        validateReserveInput(itemId, qty, requestKey);

        Item item = items.findByIdForUpdate(itemId)
                .orElseThrow(() -> NotFoundException.item(itemId));

        Optional<Reservation> previous = reservations.findByRequestKey(requestKey);
        if (previous.isPresent()) {
            Reservation original = previous.get();
            if (!Objects.equals(original.getItemId(), itemId) || original.getQty() != qty) {
                throw ConflictException.requestKeyReused(requestKey);
            }
            return new ReservationResult(original, false);
        }

        if (qty > item.getStock()) {
            throw ConflictException.insufficientStock(itemId, qty, item.getStock());
        }

        item.decreaseStock(qty);
        Reservation saved = reservations.save(new Reservation(itemId, qty, requestKey, now()));
        return new ReservationResult(saved, true);
    }

    /**
     * Releases an active reservation and returns its units to stock.
     * Releasing an already released reservation is a 409, never a silent no-op:
     * a silent no-op would hide client bugs, and releasing twice must never
     * add the units back twice.
     */
    @Transactional
    public Reservation release(Long reservationId) {
        Reservation reservation = reservations.findByIdForUpdate(reservationId)
                .orElseThrow(() -> NotFoundException.reservation(reservationId));

        if (!reservation.isActive()) {
            throw ConflictException.alreadyReleased(reservationId);
        }

        Item item = items.findByIdForUpdate(reservation.getItemId())
                .orElseThrow(() -> NotFoundException.item(reservation.getItemId()));

        item.increaseStock(reservation.getQty());
        reservation.markReleased();
        return reservation;
    }

    @Transactional(readOnly = true)
    public Item getItem(Long itemId) {
        return items.findById(itemId).orElseThrow(() -> NotFoundException.item(itemId));
    }

    @Transactional(readOnly = true)
    public List<Reservation> listForItem(Long itemId) {
        if (!items.existsById(itemId)) {
            throw NotFoundException.item(itemId);
        }
        return reservations.findByItemIdOrderByIdAsc(itemId);
    }

    /**
     * Current time truncated to microseconds, the precision of the TIMESTAMP
     * column. Without truncation the 201 response would carry nanoseconds while
     * a later replay (read back from the database) would not, so the "same"
     * reservation would serialise differently (BUG-004).
     */
    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static void validateReserveInput(Long itemId, Integer qty, String requestKey) {
        if (itemId == null) {
            throw new ValidationException("itemId: must not be null");
        }
        if (qty == null || qty < 1) {
            throw new ValidationException("qty: must be greater than or equal to 1");
        }
        if (requestKey == null || requestKey.isBlank()) {
            throw new ValidationException("requestKey: must not be blank");
        }
        if (requestKey.length() > MAX_REQUEST_KEY_LENGTH) {
            throw new ValidationException("requestKey: size must be between 1 and " + MAX_REQUEST_KEY_LENGTH);
        }
    }
}
