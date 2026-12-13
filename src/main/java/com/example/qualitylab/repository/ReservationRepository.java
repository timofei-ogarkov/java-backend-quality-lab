package com.example.qualitylab.repository;

import com.example.qualitylab.model.Reservation;
import com.example.qualitylab.model.ReservationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    /** Row lock so two concurrent releases of the same reservation cannot both see ACTIVE. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    Optional<Reservation> findByRequestKey(String requestKey);

    Optional<Reservation> findFirstByItemIdAndQtyAndStatus(Long itemId, int qty, ReservationStatus status);

    List<Reservation> findByItemIdOrderByIdAsc(Long itemId);
}
