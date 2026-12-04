package com.meryem.ecommerce.controller;

import com.meryem.ecommerce.dto.CartItemRequestDto;
import com.meryem.ecommerce.dto.CartQuantityRequestDto;
import com.meryem.ecommerce.dto.CartResponseDto;
import com.meryem.ecommerce.dto.OrderResponseDto;
import com.meryem.ecommerce.service.CartService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/cart")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public CartResponseDto getCart(@AuthenticationPrincipal Jwt jwt) {
        return cartService.getCart(userId(jwt));
    }

    @PostMapping("/items")
    public CartResponseDto addItem(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CartItemRequestDto request) {
        return cartService.addItem(userId(jwt), request.productId(), request.quantity());
    }

    @PutMapping("/items/{productId}")
    public CartResponseDto updateItem(@AuthenticationPrincipal Jwt jwt, @PathVariable Long productId,
                                      @Valid @RequestBody CartQuantityRequestDto request) {
        return cartService.updateItem(userId(jwt), productId, request.quantity());
    }

    @DeleteMapping("/items/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeItem(@AuthenticationPrincipal Jwt jwt, @PathVariable Long productId) {
        cartService.removeItem(userId(jwt), productId);
    }

    @DeleteMapping("/items")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@AuthenticationPrincipal Jwt jwt) {
        cartService.clear(userId(jwt));
    }

    @PostMapping("/checkout")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponseDto checkout(@AuthenticationPrincipal Jwt jwt) {
        return cartService.checkout(userId(jwt));
    }

    private Long userId(Jwt jwt) {
        return Long.valueOf(jwt.getSubject());
    }
}
