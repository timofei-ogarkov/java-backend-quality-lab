package com.example.qualitylab.controller;

import com.example.qualitylab.controller.dto.ReservationResponse;
import com.example.qualitylab.controller.dto.ReserveRequest;
import com.example.qualitylab.service.ReservationResult;
import com.example.qualitylab.service.ReservationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    /**
     * 201 Created for a new reservation, 200 OK when the same requestKey was
     * already processed (the original reservation is returned unchanged).
     */
    @PostMapping
    public ResponseEntity<ReservationResponse> reserve(@Valid @RequestBody ReserveRequest request) {
        ReservationResult result = service.reserve(request.itemId(), request.qty(), request.requestKey());
        ReservationResponse body = ReservationResponse.from(result.reservation());
        if (result.created()) {
            return ResponseEntity.created(URI.create("/api/reservations/" + body.id())).body(body);
        }
        return ResponseEntity.ok(body);
    }

    @DeleteMapping("/{id}")
    public ReservationResponse release(@PathVariable Long id) {
        return ReservationResponse.from(service.release(id));
    }

    @GetMapping
    public List<ReservationResponse> list(@RequestParam Long itemId) {
        return service.listForItem(itemId).stream().map(ReservationResponse::from).toList();
    }
}
