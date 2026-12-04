package com.meryem.ecommerce.dto;

import java.math.BigDecimal;

public record CartItemResponseDto(Long productId, String productName, int quantity, BigDecimal unitPrice,
                                  BigDecimal lineTotal) {
}
