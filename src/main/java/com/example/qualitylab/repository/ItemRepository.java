package com.example.qualitylab.repository;

import com.example.qualitylab.model.Item;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ItemRepository extends JpaRepository<Item, Long> {

    /**
     * Loads the item with a row-level write lock (SELECT ... FOR UPDATE).
     * Any other transaction that asks for the same row waits until this
     * transaction commits or rolls back. This is what serialises competing
     * reservations for the same item.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Item i where i.id = :id")
    Optional<Item> findByIdForUpdate(@Param("id") Long id);
}
