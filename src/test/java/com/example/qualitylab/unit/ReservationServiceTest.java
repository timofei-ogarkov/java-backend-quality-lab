package com.example.qualitylab.unit;

import com.example.qualitylab.exception.ApiException;
import com.example.qualitylab.exception.ConflictException;
import com.example.qualitylab.exception.NotFoundException;
import com.example.qualitylab.exception.ValidationException;
import com.example.qualitylab.model.Item;
import com.example.qualitylab.model.Reservation;
import com.example.qualitylab.model.ReservationStatus;
import com.example.qualitylab.repository.ItemRepository;
import com.example.qualitylab.repository.ReservationRepository;
import com.example.qualitylab.service.ReservationResult;
import com.example.qualitylab.service.ReservationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pure unit tests for {@link ReservationService}. Repositories are Mockito
 * mocks backed by small in-memory maps, so no Spring context or database is
 * started and every test runs in milliseconds.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReservationServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-15T10:00:00Z");

    @Mock
    private ItemRepository itemRepository;

    @Mock
    private ReservationRepository reservationRepository;

    private ReservationService service;

    private final Map<Long, Item> items = new HashMap<>();
    private final Map<Long, Reservation> reservationsById = new HashMap<>();
    private final AtomicLong reservationIds = new AtomicLong(1);

    @BeforeEach
    void setUp() {
        service = new ReservationService(itemRepository, reservationRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));

        items.put(1L, new Item(1L, "SKU-T1", "Test item", 10));
        items.put(2L, new Item(2L, "SKU-T2", "Last unit item", 1));

        when(itemRepository.findByIdForUpdate(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(items.get(inv.<Long>getArgument(0))));
        when(itemRepository.findById(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(items.get(inv.<Long>getArgument(0))));
        when(itemRepository.existsById(anyLong()))
                .thenAnswer(inv -> items.containsKey(inv.<Long>getArgument(0)));

        when(reservationRepository.save(any(Reservation.class))).thenAnswer(inv -> {
            Reservation r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(reservationIds.getAndIncrement());
            }
            reservationsById.put(r.getId(), r);
            return r;
        });
        when(reservationRepository.findByIdForUpdate(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(reservationsById.get(inv.<Long>getArgument(0))));
        when(reservationRepository.findByRequestKey(anyString()))
                .thenAnswer(inv -> reservationsById.values().stream()
                        .filter(r -> r.getRequestKey().equals(inv.getArgument(0)))
                        .findFirst());
    }

    // ---------- reserve: validation ----------

    @ParameterizedTest(name = "qty = {0}")
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void reserve_rejectsQtyBelowOne_withValidationError(int qty) {
        assertThatThrownBy(() -> service.reserve(1L, qty, "key-1"))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("qty");

        assertThat(items.get(1L).getStock()).isEqualTo(10);
        verify(reservationRepository, never()).save(any());
    }

    @Test
    void reserve_rejectsNullQty_withValidationError() {
        assertThatThrownBy(() -> service.reserve(1L, null, "key-1"))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void reserve_rejectsNullItemId_withoutTouchingRepositories() {
        assertThatThrownBy(() -> service.reserve(null, 1, "key-1"))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("itemId");

        verifyNoInteractions(itemRepository, reservationRepository);
    }

    @Test
    void reserve_rejectsBlankRequestKey_withValidationError() {
        assertThatThrownBy(() -> service.reserve(1L, 1, "   "))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("requestKey");
    }

    @Test
    void reserve_rejectsUnknownItem_with404() {
        assertThatThrownBy(() -> service.reserve(999L, 1, "key-1"))
                .isInstanceOf(NotFoundException.class)
                .extracting(e -> ((ApiException) e).getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);

        verify(reservationRepository, never()).save(any());
    }

    // ---------- reserve: stock ----------

    @Test
    void reserve_decreasesAvailableStockByQty() {
        ReservationResult result = service.reserve(1L, 3, "key-1");

        assertThat(result.created()).isTrue();
        assertThat(result.reservation().getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(result.reservation().getCreatedAt()).isEqualTo(NOW);
        assertThat(items.get(1L).getStock()).isEqualTo(7);
    }

    @Test
    void reserve_allowsReservingExactlyAllAvailableStock() {
        service.reserve(1L, 10, "key-all");

        assertThat(items.get(1L).getStock()).isZero();
    }

    @Test
    void reserve_rejectsQtyExceedingAvailableStock_with409() {
        assertThatThrownBy(() -> service.reserve(1L, 11, "key-1"))
                .isInstanceOf(ConflictException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("INSUFFICIENT_STOCK"));

        assertThat(items.get(1L).getStock()).isEqualTo(10);
        verify(reservationRepository, never()).save(any());
    }

    @Test
    void reserve_rejectsAnyQtyWhenStockIsZero_with409() {
        service.reserve(2L, 1, "key-last");

        assertThatThrownBy(() -> service.reserve(2L, 1, "key-other"))
                .isInstanceOf(ConflictException.class);
        assertThat(items.get(2L).getStock()).isZero();
    }

    // ---------- reserve: idempotency ----------

    @Test
    void reserve_withSameRequestKey_returnsOriginalReservationAndDoesNotReserveTwice() {
        ReservationResult first = service.reserve(1L, 2, "same-key");
        ReservationResult second = service.reserve(1L, 2, "same-key");

        assertThat(second.created()).isFalse();
        assertThat(second.reservation().getId()).isEqualTo(first.reservation().getId());
        assertThat(items.get(1L).getStock()).isEqualTo(8);
        assertThat(reservationsById).hasSize(1);
    }

    @Test
    void reserve_withSameRequestKey_returnsOriginalEvenAfterStockRanOut() {
        ReservationResult first = service.reserve(2L, 1, "retry-key");

        ReservationResult retry = service.reserve(2L, 1, "retry-key");

        assertThat(retry.created()).isFalse();
        assertThat(retry.reservation().getId()).isEqualTo(first.reservation().getId());
    }

    @Test
    void reserve_withSameRequestKeyButDifferentPayload_isRejectedWith409() {
        service.reserve(1L, 2, "reused-key");

        assertThatThrownBy(() -> service.reserve(1L, 5, "reused-key"))
                .isInstanceOf(ConflictException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("REQUEST_KEY_REUSED"));
        assertThat(items.get(1L).getStock()).isEqualTo(8);
    }

    @Test
    void reserve_withDifferentRequestKeysButSamePayload_createsTwoSeparateReservations() {
        ReservationResult a = service.reserve(1L, 2, "order-A");
        ReservationResult b = service.reserve(1L, 2, "order-B");

        assertThat(a.created()).isTrue();
        assertThat(b.created()).isTrue();
        assertThat(b.reservation().getId()).isNotEqualTo(a.reservation().getId());
        assertThat(items.get(1L).getStock()).isEqualTo(6);
    }

    // ---------- release ----------

    @Test
    void release_returnsUnitsToStockAndMarksReleased() {
        Long id = service.reserve(1L, 4, "key-1").reservation().getId();

        Reservation released = service.release(id);

        assertThat(released.getStatus()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(items.get(1L).getStock()).isEqualTo(10);
    }

    @Test
    void release_twice_isRejectedWith409_andStockIsReturnedOnlyOnce() {
        Long id = service.reserve(1L, 4, "key-1").reservation().getId();
        service.release(id);

        assertThatThrownBy(() -> service.release(id))
                .isInstanceOf(ConflictException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("ALREADY_RELEASED"));
        assertThat(items.get(1L).getStock()).isEqualTo(10);
    }

    @Test
    void release_unknownReservation_with404() {
        assertThatThrownBy(() -> service.release(12345L))
                .isInstanceOf(NotFoundException.class);
    }

    // ---------- chains ----------

    @Test
    void availableStock_isCorrectAfterChainOfReservesAndReleases() {
        Long a = service.reserve(1L, 3, "chain-a").reservation().getId();   // 10 -> 7
        service.reserve(1L, 5, "chain-b");                                  // 7 -> 2
        service.release(a);                                                 // 2 -> 5
        service.reserve(1L, 5, "chain-c");                                  // 5 -> 0
        assertThatThrownBy(() -> service.reserve(1L, 1, "chain-d"))         // 0 -> 409
                .isInstanceOf(ConflictException.class);
        service.reserve(1L, 3, "chain-a");                                  // replay, no change

        assertThat(items.get(1L).getStock()).isZero();
        assertThat(reservationsById).hasSize(3);
    }

    @Test
    void listForItem_unknownItem_with404() {
        assertThatThrownBy(() -> service.listForItem(999L))
                .isInstanceOf(NotFoundException.class);
    }
}
