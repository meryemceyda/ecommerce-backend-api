package com.meryem.ecommerce;

import com.meryem.ecommerce.entity.Role;
import com.meryem.ecommerce.entity.user;
import com.meryem.ecommerce.service.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import java.sql.SQLException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestConfiguration.class)
@TestPropertySource("/ecommerce-test.properties")
class CartCheckoutIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtService jwtService;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    void cartLifecycleMergesLinesAndUsesCurrentPricesWithoutReservingStock() throws Exception {
        user owner = account(Role.USER);
        long first = product("2.25", 10);
        long second = product("1.15", 6);

        perform(get("/cart"), owner).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        assertEquals(0L, count("SELECT count(*) FROM carts WHERE user_id = ?", owner.getId()));
        perform(add(first, 2), owner).andExpect(status().isOk()).andExpect(jsonPath("$.totalPrice").value(4.5));
        perform(add(first, 1), owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(first))
                .andExpect(jsonPath("$.items[0].productName").value("Cart integration product"))
                .andExpect(jsonPath("$.items[0].quantity").value(3))
                .andExpect(jsonPath("$.items[0].unitPrice").value(2.25))
                .andExpect(jsonPath("$.items[0].lineTotal").value(6.75));
        perform(put("/cart/items/{id}", first).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":4}"),
                owner).andExpect(status().isOk()).andExpect(jsonPath("$.totalPrice").value(9));
        perform(add(second, 2), owner).andExpect(status().isOk()).andExpect(jsonPath("$.totalPrice").value(11.3));

        jdbc.update("UPDATE products SET price = 2.50, version = version + 1 WHERE id = ?", first);
        perform(get("/cart"), owner).andExpect(status().isOk()).andExpect(jsonPath("$.totalPrice").value(12.3));
        perform(delete("/cart/items/{id}", first), owner).andExpect(status().isNoContent());
        perform(get("/cart"), owner).andExpect(status().isOk()).andExpect(jsonPath("$.totalPrice").value(2.3));
        perform(delete("/cart/items"), owner).andExpect(status().isNoContent());
        perform(get("/cart"), owner).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        assertEquals(10, stock(first));
        assertEquals(6, stock(second));
    }

    @Test
    void requiresJwtOnEveryCartRouteAndScopesBothRolesToTheirOwnCart() throws Exception {
        long product = product("3.00", 10);
        for (var query : List.of(get("/cart"), add(product, 1), put("/cart/items/{id}", product),
                delete("/cart/items/{id}", product), delete("/cart/items"), post("/cart/checkout"))) {
            mvc.perform(query).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        }
        mvc.perform(get("/cart").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());

        user member = account(Role.USER);
        user admin = account(Role.ADMIN);
        perform(post("/cart/items").contentType(MediaType.APPLICATION_JSON).content("""
                {"productId":%d,"quantity":2,"userId":%d}
                """.formatted(product, admin.getId())), member).andExpect(status().isOk());

        perform(get("/cart"), admin).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        perform(post("/cart/checkout"), admin).andExpect(status().isConflict());
        perform(add(product, 1), admin).andExpect(status().isOk());
        perform(delete("/cart/items/{id}", product), admin).andExpect(status().isNoContent());
        perform(get("/cart"), member).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].quantity").value(2));
        assertEquals(10, stock(product));
    }

    @Test
    void rejectsMissingProductsInvalidQuantitiesAndExcessStockWithoutChangingTheCart() throws Exception {
        user owner = account(Role.USER);
        long product = product("4.00", 5);
        perform(add(Long.MAX_VALUE, 1), owner).andExpect(status().isNotFound());
        perform(add(product, 0), owner).andExpect(status().isBadRequest());
        perform(add(product, 6), owner).andExpect(status().isConflict());
        assertEquals(0L, count("SELECT count(*) FROM carts WHERE user_id = ?", owner.getId()));
        perform(add(product, 2), owner).andExpect(status().isOk());
        perform(add(product, Integer.MAX_VALUE), owner).andExpect(status().isConflict());
        perform(put("/cart/items/{id}", product).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":6}"),
                owner).andExpect(status().isConflict());
        perform(put("/cart/items/{id}", product).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":-1}"),
                owner).andExpect(status().isBadRequest());
        perform(get("/cart"), owner).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].quantity").value(2));
        assertEquals(5, stock(product));
    }

    @Test
    void checkoutUsesCurrentPricesCreatesOrderDecrementsStockAndClearsCart() throws Exception {
        user owner = account(Role.USER);
        long product = product("4.00", 6);
        perform(add(product, 3), owner).andExpect(status().isOk());
        jdbc.update("UPDATE products SET price = 5.75, version = version + 1 WHERE id = ?", product);

        perform(post("/cart/checkout"), owner).andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(owner.getId()))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.totalPrice").value(17.25))
                .andExpect(jsonPath("$.items[0].unitPrice").value(5.75))
                .andExpect(jsonPath("$.items[0].quantity").value(3));
        perform(get("/cart"), owner).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        perform(post("/cart/checkout"), owner).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Cart is empty"));
        assertEquals(1L, orderCount(owner));
        assertEquals(3, stock(product));
    }

    @Test
    void checkoutWithStaleStockPreservesAllLinesAndDoesNotCreateAnOrder() throws Exception {
        user owner = account(Role.USER);
        long first = product("3.00", 6);
        long second = product("4.00", 5);
        perform(add(first, 2), owner).andExpect(status().isOk());
        perform(add(second, 4), owner).andExpect(status().isOk());
        jdbc.update("UPDATE products SET stock = 1, version = version + 1 WHERE id = ?", second);

        perform(post("/cart/checkout"), owner).andExpect(status().isConflict());
        assertEquals(0L, orderCount(owner));
        assertEquals(6, stock(first));
        assertEquals(1, stock(second));
        perform(get("/cart"), owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.items[1].quantity").value(4));
    }

    @Test
    void failureWhileClearingCartRollsBackAnAlreadyCreatedOrder() throws Exception {
        user owner = account(Role.USER);
        long product = product("4.00", 6);
        perform(add(product, 2), owner).andExpect(status().isOk());
        long cart = jdbc.queryForObject("SELECT id FROM carts WHERE user_id = ?", Long.class, owner.getId());

        jdbc.execute("""
                CREATE FUNCTION fail_test_cart_delete() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM orders WHERE user_id = %d) THEN
                        RAISE EXCEPTION 'Order was not persisted before cart cleanup';
                    END IF;
                    RAISE SQLSTATE 'P0004' USING MESSAGE = 'Injected cart deletion failure';
                END;
                $$
                """.formatted(owner.getId()));
        try {
            jdbc.execute("""
                    CREATE TRIGGER fail_test_cart_delete BEFORE DELETE ON cart_items
                    FOR EACH ROW WHEN (OLD.cart_id = %d) EXECUTE FUNCTION fail_test_cart_delete()
                    """.formatted(cart));
            try {
                var result = perform(post("/cart/checkout"), owner).andExpect(status().isInternalServerError())
                        .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                        .andExpect(jsonPath("$.trace").doesNotExist())
                        .andReturn();
                var failure = assertInstanceOf(SQLException.class,
                        NestedExceptionUtils.getMostSpecificCause(result.getResolvedException()));
                assertEquals("P0004", failure.getSQLState());
                assertEquals(0L, orderCount(owner));
                assertEquals(6, stock(product));
                assertEquals(1L, count("SELECT count(*) FROM cart_items WHERE cart_id = ?", cart));
            } finally {
                jdbc.execute("DROP TRIGGER fail_test_cart_delete ON cart_items");
            }
        } finally {
            jdbc.execute("DROP FUNCTION fail_test_cart_delete()");
        }
    }

    @Test
    void simultaneousFirstAddsCreateOneCartAndOneLineWithBothQuantities() throws Exception {
        user owner = account(Role.USER);
        long product = product("4.00", 10);
        assertEquals(List.of(200, 200), concurrently(
                () -> statusOf(add(product, 2), owner), () -> statusOf(add(product, 3), owner)));
        assertEquals(1L, count("SELECT count(*) FROM carts WHERE user_id = ?", owner.getId()));
        perform(get("/cart"), owner).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].quantity").value(5));

        assertEquals(List.of(200, 200), concurrently(
                () -> statusOf(put("/cart/items/{id}", product).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":4}"), owner),
                () -> statusOf(add(product, 2), owner)));
        int quantity = jdbc.queryForObject("""
                SELECT i.quantity FROM cart_items i JOIN carts c ON c.id = i.cart_id WHERE c.user_id = ?
                """, Integer.class, owner.getId());
        assertTrue(quantity == 4 || quantity == 6);
        assertEquals(10, stock(product));
    }

    @Test
    void simultaneousCheckoutCreatesExactlyOneOrderForTheCart() throws Exception {
        user owner = account(Role.USER);
        long product = product("4.00", 6);
        perform(add(product, 2), owner).andExpect(status().isOk());

        assertEquals(List.of(201, 409), concurrently(
                () -> statusOf(post("/cart/checkout"), owner),
                () -> statusOf(post("/cart/checkout"), owner)));
        assertEquals(1L, orderCount(owner));
        assertEquals(4, stock(product));
        perform(get("/cart"), owner).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }

    private List<Integer> concurrently(Callable<Integer> first, Callable<Integer> second) throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            var futures = List.of(first, second).stream().map(action -> executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return action.call();
            })).toList();
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            return List.of(futures.get(0).get(20, TimeUnit.SECONDS),
                    futures.get(1).get(20, TimeUnit.SECONDS)).stream().sorted().toList();
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private MockHttpServletRequestBuilder add(long product, int quantity) {
        return post("/cart/items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":%d,\"quantity\":%d}".formatted(product, quantity));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, user subject) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtService.generateToken(subject)));
    }

    private int statusOf(MockHttpServletRequestBuilder request, user owner) throws Exception {
        return perform(request, owner).andReturn().getResponse().getStatus();
    }

    private long orderCount(user owner) {
        return count("SELECT count(*) FROM orders WHERE user_id = ?", owner.getId());
    }

    private long count(String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Long.class, parameters);
    }

    private int stock(long product) {
        return jdbc.queryForObject("SELECT stock FROM products WHERE id = ?", Integer.class, product);
    }

    private user account(Role role) {
        Long id = jdbc.queryForObject("""
                INSERT INTO users (first_name, last_name, email, password, role)
                VALUES ('Cart', 'Fixture', ?, ?, ?) RETURNING id
                """, Long.class, UUID.randomUUID() + "@example.test",
                passwordEncoder.encode("checkout-fixture-password"), role.name());
        user subject = new user();
        subject.setId(id);
        subject.setRole(role);
        return subject;
    }

    private long product(String price, int stock) {
        Long category = jdbc.queryForObject("INSERT INTO categories (name) VALUES ('Cart fixture') RETURNING id", Long.class);
        return jdbc.queryForObject("""
                INSERT INTO products (name, price, stock, category_id, version)
                VALUES ('Cart integration product', ?, ?, ?, 0) RETURNING id
                """, Long.class, new BigDecimal(price), stock, category);
    }
}
