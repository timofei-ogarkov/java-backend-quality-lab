package com.example.qualitylab.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "items")
public class Item {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String sku;

    @Column(nullable = false)
    private String name;

    /** Units currently available for reservation. */
    @Column(nullable = false)
    private int stock;

    protected Item() {
        // for JPA
    }

    public Item(Long id, String sku, String name, int stock) {
        this.id = id;
        this.sku = sku;
        this.name = name;
        this.stock = stock;
    }

    public void decreaseStock(int qty) {
        if (qty > stock) {
            throw new IllegalStateException("stock would become negative");
        }
        stock -= qty;
    }

    public void increaseStock(int qty) {
        stock += qty;
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public int getStock() {
        return stock;
    }
}
