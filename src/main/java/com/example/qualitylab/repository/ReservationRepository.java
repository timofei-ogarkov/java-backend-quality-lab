package com.example.qualitylab.repository;

import com.example.qualitylab.model.Reservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    Optional<Reservation> findByRequestKey(String requestKey);

    List<Reservation> findByItemIdOrderByIdAsc(Long itemId);
}
