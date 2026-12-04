package com.meryem.ecommerce.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CartItemRequestDto(
        @NotNull @Positive Long productId,
        @NotNull @Positive Integer quantity
) {
}
