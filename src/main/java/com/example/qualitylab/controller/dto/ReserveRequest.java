package com.example.qualitylab.controller.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReserveRequest(
        @NotNull Long itemId,
        @NotNull @Min(1) Integer qty,
        @NotBlank @Size(max = 128) String requestKey) {
}
