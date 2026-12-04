package com.meryem.ecommerce.controller;

import com.meryem.ecommerce.config.JwtConfig;
import com.meryem.ecommerce.config.SecurityConfig;
import com.meryem.ecommerce.dto.OrderRequestDto;
import com.meryem.ecommerce.dto.OrderResponseDto;
import com.meryem.ecommerce.entity.Role;
import com.meryem.ecommerce.repository.UserRepository;
import com.meryem.ecommerce.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
@Import({SecurityConfig.class, JwtConfig.class})
@TestPropertySource("/ecommerce-test.properties")
class OrderControllerTest {

    private static final long CURRENT_USER_ID = 42L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private UserRepository users;

    @BeforeEach
    void existingTokenSubject() {
        when(users.existsByIdAndRole(CURRENT_USER_ID, Role.USER)).thenReturn(true);
    }

    @Test
    void createOrder_shouldPassJwtSubjectAsCurrentUserId() throws Exception {
        OrderResponseDto response = new OrderResponseDto();
        response.setUserId(CURRENT_USER_ID);
        when(orderService.createOrder(any(OrderRequestDto.class), eq(CURRENT_USER_ID)))
                .thenReturn(response);

        mockMvc.perform(orderRequest())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(CURRENT_USER_ID));

        ArgumentCaptor<OrderRequestDto> request = ArgumentCaptor.forClass(OrderRequestDto.class);
        verify(orderService).createOrder(request.capture(), eq(CURRENT_USER_ID));
        assertEquals(1, request.getValue().getItems().size());
        assertEquals(1L, request.getValue().getItems().get(0).getProductId());
        assertEquals(4, request.getValue().getItems().get(0).getQuantity());
    }

    @Test
    void createOrder_shouldReturn409_whenOptimisticLockingFails() throws Exception {
        when(orderService.createOrder(any(OrderRequestDto.class), eq(CURRENT_USER_ID)))
                .thenThrow(new ObjectOptimisticLockingFailureException("Product", 1L));

        mockMvc.perform(orderRequest())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value(
                        "Veri başka bir işlem tarafından güncellendi. Lütfen tekrar deneyin."
                ))
                .andExpect(jsonPath("$.path").value("/orders"));

        verify(orderService).createOrder(any(OrderRequestDto.class), eq(CURRENT_USER_ID));
    }

    private MockHttpServletRequestBuilder orderRequest() {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .subject(Long.toString(CURRENT_USER_ID))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .claim("role", "USER")
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims
        )).getTokenValue();

        return post("/orders")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "items": [
                            {"productId": 1, "quantity": 4}
                          ]
                        }
                        """);
    }
}
