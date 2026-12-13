package com.example.qualitylab.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "reservations")
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(nullable = false)
    private int qty;

    @Column(name = "request_key", nullable = false, unique = true)
    private String requestKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReservationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Reservation() {
        // for JPA
    }

    public Reservation(Long itemId, int qty, String requestKey, Instant createdAt) {
        this.itemId = itemId;
        this.qty = qty;
        this.requestKey = requestKey;
        this.status = ReservationStatus.ACTIVE;
        this.createdAt = createdAt;
    }

    public boolean isActive() {
        return status == ReservationStatus.ACTIVE;
    }

    public void markReleased() {
        this.status = ReservationStatus.RELEASED;
    }

    public Long getId() {
        return id;
    }

    /** Only for tests that build reservations without a database. */
    public void setId(Long id) {
        this.id = id;
    }

    public Long getItemId() {
        return itemId;
    }

    public int getQty() {
        return qty;
    }

    public String getRequestKey() {
        return requestKey;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
