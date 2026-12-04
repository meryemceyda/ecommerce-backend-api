package com.meryem.ecommerce.controller;

import com.meryem.ecommerce.dto.ChangePasswordRequestDto;
import com.meryem.ecommerce.dto.OrderResponseDto;
import com.meryem.ecommerce.dto.RegisterRequestDto;
import com.meryem.ecommerce.dto.UserRequestDto;
import com.meryem.ecommerce.dto.UserResponseDto;
import com.meryem.ecommerce.service.OrderService;
import com.meryem.ecommerce.service.UserService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/users")
@Tag(name = "Users", description = "Personal profile and administrative user management")
public class UserController {

    private final UserService userService;
    private final OrderService orderService;

    public UserController(UserService userService, OrderService orderService) {
        this.userService = userService;
        this.orderService = orderService;
    }

    @GetMapping("/me")
    public UserResponseDto getMyProfile(@AuthenticationPrincipal Jwt jwt) {
        return userService.getUserById(Long.valueOf(jwt.getSubject()));
    }

    @PutMapping("/me")
    public UserResponseDto updateMyProfile(@AuthenticationPrincipal Jwt jwt,
                                           @Valid @RequestBody UserRequestDto dto) {
        return userService.updateUser(Long.valueOf(jwt.getSubject()), dto);
    }

    @PutMapping("/me/password")
    public ResponseEntity<Void> changeMyPassword(@AuthenticationPrincipal Jwt jwt,
                                                 @Valid @RequestBody ChangePasswordRequestDto dto) {
        userService.changePassword(Long.valueOf(jwt.getSubject()), dto);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public List<UserResponseDto> getAllUsers() {
        return userService.getAllUsers();
    }

    @GetMapping("/{id}")
    public UserResponseDto getUserById(@PathVariable Long id) {
        return userService.getUserById(id);
    }

    @PostMapping
    public UserResponseDto createUser(@Valid @RequestBody RegisterRequestDto dto) {
        return userService.createUser(dto);
    }

    @PutMapping("/{id}")
    public UserResponseDto updateUser(@PathVariable Long id, @Valid @RequestBody UserRequestDto dto) {
        return userService.updateUser(id, dto);
    }

    @DeleteMapping("/{id}")
    public void deleteUser(@PathVariable Long id) {
        userService.deleteUser(id);
    }

    @GetMapping("/{id}/orders")
    public ResponseEntity<List<OrderResponseDto>> getUserOrders(@PathVariable Long id) {
        return ResponseEntity.ok(orderService.getOrdersByUserId(id));
    }
}
