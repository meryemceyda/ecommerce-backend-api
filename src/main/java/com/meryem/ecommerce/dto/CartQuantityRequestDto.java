package com.meryem.ecommerce.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CartQuantityRequestDto(@NotNull @Positive Integer quantity) {
}
