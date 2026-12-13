package com.example.qualitylab.integration;

import com.example.qualitylab.exception.ConflictException;
import com.example.qualitylab.model.ReservationStatus;
import com.example.qualitylab.repository.ItemRepository;
import com.example.qualitylab.repository.ReservationRepository;
import com.example.qualitylab.service.ReservationResult;
import com.example.qualitylab.service.ReservationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.jdbc.Sql;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Races many threads against the real service + H2 database.
 *
 * <p>All threads are created first and then released at the same moment by a
 * {@link CountDownLatch}, so their transactions genuinely overlap. Each thread
 * records whether its call succeeded or failed with a 409 conflict; any other
 * exception fails the test.
 *
 * <p>The test is deliberately NOT {@code @Transactional}: every thread must run
 * its own committed transaction, exactly as concurrent HTTP requests would.
 */
@SpringBootTest
@Sql(scripts = "/reset-data.sql")
class ConcurrentReservationIntegrationTest {

    private static final int THREADS = 10;
    private static final long LAST_UNIT_ITEM_ID = 5L; // seeded with stock = 1

    @Autowired
    private ReservationService service;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Test
    void tenThreadsReservingTheLastUnit_exactlyOneSucceeds_nineGet409_stockEndsAtZero() throws Exception {
        List<Outcome> outcomes = race(THREADS, i ->
                () -> service.reserve(LAST_UNIT_ITEM_ID, 1, "last-unit-" + i));

        assertThat(count(outcomes, Outcome.SUCCESS)).isEqualTo(1);
        assertThat(count(outcomes, Outcome.CONFLICT)).isEqualTo(9);
        assertThat(itemRepository.findById(LAST_UNIT_ITEM_ID).orElseThrow().getStock()).isZero();
        assertThat(reservationRepository.findByItemIdOrderByIdAsc(LAST_UNIT_ITEM_ID)).hasSize(1);
    }

    @Test
    void twentyThreadsOnTenUnits_exactlyTenSucceed_andStockNeverGoesNegative() throws Exception {
        long itemId = 4L; // seeded with stock = 10

        List<Outcome> outcomes = race(20, i -> () -> service.reserve(itemId, 1, "ten-units-" + i));

        assertThat(count(outcomes, Outcome.SUCCESS)).isEqualTo(10);
        assertThat(count(outcomes, Outcome.CONFLICT)).isEqualTo(10);
        assertThat(itemRepository.findById(itemId).orElseThrow().getStock()).isZero();
    }

    @Test
    void tenThreadsWithSameRequestKey_createOneReservation_andReserveStockOnce() throws Exception {
        long itemId = 1L; // seeded with stock = 100

        List<Callable<ReservationResult>> calls = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            calls.add(() -> service.reserve(itemId, 3, "shared-key"));
        }
        List<ReservationResult> results = runTogether(calls);

        assertThat(results).filteredOn(ReservationResult::created).hasSize(1);
        assertThat(results).extracting(r -> r.reservation().getId()).containsOnly(results.get(0).reservation().getId());
        assertThat(itemRepository.findById(itemId).orElseThrow().getStock()).isEqualTo(97);
        assertThat(reservationRepository.count()).isEqualTo(1);
    }

    @Test
    void tenThreadsReleasingSameReservation_exactlyOneSucceeds_andStockIsRestoredOnce() throws Exception {
        Long reservationId = service.reserve(LAST_UNIT_ITEM_ID, 1, "to-release").reservation().getId();

        List<Outcome> outcomes = race(THREADS, i -> () -> service.release(reservationId));

        assertThat(count(outcomes, Outcome.SUCCESS)).isEqualTo(1);
        assertThat(count(outcomes, Outcome.CONFLICT)).isEqualTo(9);
        assertThat(itemRepository.findById(LAST_UNIT_ITEM_ID).orElseThrow().getStock()).isEqualTo(1);
        assertThat(reservationRepository.findById(reservationId).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.RELEASED);
    }

    // ---------- helpers ----------

    private enum Outcome { SUCCESS, CONFLICT }

    @FunctionalInterface
    private interface TaskFactory {
        Callable<?> create(int index);
    }

    private List<Outcome> race(int threads, TaskFactory factory) throws Exception {
        List<Callable<Outcome>> calls = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<?> task = factory.create(i);
            calls.add(() -> {
                try {
                    task.call();
                    return Outcome.SUCCESS;
                } catch (ConflictException e) {
                    return Outcome.CONFLICT;
                }
            });
        }
        return runTogether(calls);
    }

    /**
     * Gives every task its own thread, waits until all of them are ready, then
     * opens the start gate so they hit the service at the same moment.
     */
    private <T> List<T> runTogether(List<Callable<T>> calls) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(calls.size());
        try {
            return runTogether(executor, calls);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private <T> List<T> runTogether(ExecutorService executor, List<Callable<T>> calls) throws Exception {
        CountDownLatch ready = new CountDownLatch(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (Callable<T> call : calls) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                return call.call();
            }));
        }
        assertThat(ready.await(10, TimeUnit.SECONDS)).as("all threads ready").isTrue();
        start.countDown();

        List<T> results = new ArrayList<>();
        for (Future<T> f : futures) {
            try {
                results.add(f.get(30, TimeUnit.SECONDS));
            } catch (ExecutionException e) {
                throw new AssertionError("Unexpected exception in worker thread", e.getCause());
            }
        }
        return results;
    }

    private static long count(List<Outcome> outcomes, Outcome kind) {
        return outcomes.stream().filter(o -> o == kind).count();
    }
}
