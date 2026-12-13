package com.example.qualitylab.controller.dto;

import com.example.qualitylab.model.Item;

public record ItemResponse(Long id, String sku, String name, int availableStock) {

    public static ItemResponse from(Item item) {
        return new ItemResponse(item.getId(), item.getSku(), item.getName(), item.getStock());
    }
}
