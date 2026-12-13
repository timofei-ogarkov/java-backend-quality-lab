package com.example.qualitylab.controller;

import com.example.qualitylab.controller.dto.ItemResponse;
import com.example.qualitylab.service.ReservationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/items")
public class ItemController {

    private final ReservationService service;

    public ItemController(ReservationService service) {
        this.service = service;
    }

    @GetMapping("/{id}")
    public ItemResponse get(@PathVariable Long id) {
        return ItemResponse.from(service.getItem(id));
    }
}
