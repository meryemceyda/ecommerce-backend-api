package com.meryem.ecommerce;

import com.meryem.ecommerce.entity.Role;
import com.meryem.ecommerce.entity.user;
import com.meryem.ecommerce.service.JwtService;
import com.meryem.ecommerce.service.ProductService;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestConfiguration.class)
@TestPropertySource("/ecommerce-test.properties")
class DatabaseIntegrationTest {

    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999999999.99");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ProductService productService;

    @Test
    void migratesAndValidatesTheSchemaWithExpectedHistory() {
        assertEquals("validate", entityManagerFactory.getProperties().get("hibernate.hbm2ddl.auto"));
        assertTrue(flyway.getConfiguration().isCleanDisabled());
        assertFalse(flyway.getConfiguration().isBaselineOnMigrate());
        assertArrayEquals(new String[]{"1", "2", "3"}, Arrays.stream(flyway.info().applied())
                .map(MigrationInfo::getVersion)
                .map(Object::toString)
                .toArray(String[]::new));
        assertEquals(1L, count("SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success"));
        assertEquals(1L, count("SELECT count(*) FROM flyway_schema_history WHERE version = '2' AND success"));
        assertEquals(1L, count("SELECT count(*) FROM flyway_schema_history WHERE version = '3' AND success"));
        assertEquals(7L, count("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema = current_schema() AND column_name = 'id' AND is_identity = 'YES'
                  AND table_name IN ('users', 'categories', 'products', 'orders', 'order_items', 'carts', 'cart_items')
                """));
    }

    @Test
    void rerunningFlywayPreservesIndexesHistoryAndData() {
        long category = createCategory();
        List<String> before = jdbc.queryForList("""
                SELECT indexname FROM pg_indexes WHERE schemaname = current_schema() ORDER BY indexname
                """, String.class);
        assertTrue(before.containsAll(List.of("products_category_id_idx", "orders_user_id_idx",
                "order_items_order_id_idx", "order_items_product_id_idx", "cart_items_product_id_idx",
                "carts_user_key", "cart_items_cart_product_key", "users_email_key")));

        flyway.validate();
        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertEquals(before, jdbc.queryForList("""
                SELECT indexname FROM pg_indexes WHERE schemaname = current_schema() ORDER BY indexname
                """, String.class));
        assertEquals(3L, count("SELECT count(*) FROM flyway_schema_history WHERE success"));
        assertEquals(1L, count("SELECT count(*) FROM categories WHERE id = ?", category));
    }

    @Test
    void rejectsNonEmptySchemaWithoutHistory() {
        String schema = "legacy_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE SCHEMA " + schema);
        jdbc.execute("CREATE TABLE " + schema + ".users (id bigint PRIMARY KEY)");
        jdbc.update("INSERT INTO " + schema + ".users (id) VALUES (1)");
        var legacyFlyway = Flyway.configure().dataSource(flyway.getConfiguration().getDataSource())
                .schemas(schema).baselineOnMigrate(false).cleanDisabled(true).load();

        FlywayException failure = assertThrows(FlywayException.class, legacyFlyway::migrate);
        assertTrue(failure.getMessage().contains("non-empty schema"));
        assertEquals(0L, count("""
                SELECT count(*) FROM information_schema.tables
                WHERE table_schema = ? AND table_name = 'flyway_schema_history'
                """, schema));
        assertEquals(1L, count("SELECT count(*) FROM " + schema + ".users WHERE id = 1"));
    }

    @Test
    void addingVersionToAnExistingV1OrderPreservesItsState() {
        String schema = "order_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        var v1 = Flyway.configure().dataSource(flyway.getConfiguration().getDataSource())
                .schemas(schema).target("1").load();
        assertEquals(1, v1.migrate().migrationsExecuted);
        jdbc.update("INSERT INTO " + schema + ".users (id, first_name, last_name, email, password, role) "
                + "VALUES (1, 'Test', 'Buyer', 'v1@example.test', ?, 'USER')",
                passwordEncoder.encode("migration-fixture-password"));
        jdbc.update("INSERT INTO " + schema + ".orders (id, user_id, status, total_price, created_at) "
                + "VALUES (5, 1, 'CONFIRMED', 12.50, now())");

        var v2 = Flyway.configure().dataSource(flyway.getConfiguration().getDataSource()).schemas(schema).target("2").load();
        assertEquals(1, v2.migrate().migrationsExecuted);
        assertEquals(0L, jdbc.queryForObject("SELECT version FROM " + schema + ".orders WHERE id = 5", Long.class));
        assertEquals("CONFIRMED", jdbc.queryForObject("SELECT status FROM " + schema + ".orders WHERE id = 5", String.class));
        assertEquals(new BigDecimal("12.50"),
                jdbc.queryForObject("SELECT total_price FROM " + schema + ".orders WHERE id = 5", BigDecimal.class));

        jdbc.update("INSERT INTO " + schema + ".categories (id, name) VALUES (1, 'Legacy')");
        jdbc.update("INSERT INTO " + schema + ".products (id, name, category_id, price, stock, version)"
                + " VALUES (1, 'Legacy named product', 1, 15.00, 10, 0)");
        jdbc.update("INSERT INTO " + schema + ".order_items (id, order_id, product_id, quantity, unit_price)"
                + " VALUES (1, 5, 1, 1, 12.50)");
        var latest = Flyway.configure().dataSource(flyway.getConfiguration().getDataSource()).schemas(schema).load();
        assertEquals(1, latest.migrate().migrationsExecuted);
        assertEquals("Legacy named product",
                jdbc.queryForObject("SELECT product_name FROM " + schema + ".order_items WHERE id = 1", String.class));
        assertEquals(new BigDecimal("12.50"),
                jdbc.queryForObject("SELECT unit_price FROM " + schema + ".order_items WHERE id = 1", BigDecimal.class));
    }

    @Test
    void readsProductCategoriesOutsideAWebRequest() {
        long category = createCategory();
        long product = createProduct(category, BigDecimal.ONE, 0);
        assertEquals("Database fixture", productService.getProductById(product).getCategoryName());
        assertEquals(category, productService.findProducts(null, category, null, null,
                        org.springframework.data.domain.PageRequest.of(0, 20)).stream()
                .filter(response -> response.getId().equals(product))
                .findFirst().orElseThrow().getCategoryId());
    }

    @Test
    void rejectsNegativeStockAndNonPositivePrice() {
        long category = createCategory();
        assertConstraint("23514", "products_stock_check", """
                INSERT INTO products (name, price, stock, category_id, version) VALUES ('Invalid', 1, -1, ?, 0)
                """, category);
        for (String price : List.of("0.00", "-0.01", "NaN", "Infinity")) {
            assertConstraint("23514", "products_price_check", """
                    INSERT INTO products (name, price, stock, category_id, version)
                    VALUES ('Invalid', CAST(? AS numeric), 0, ?, 0)
                    """, price, category);
        }
    }

    @Test
    void rejectsInvalidLineQuantitiesAndAllowsRepeatedProductInAnOrder() {
        long product = createProduct(createCategory(), new BigDecimal("2.25"), 5);
        long owner = createUser(Role.USER, email());
        long cart = createCart(owner);
        long order = createOrder(owner);
        assertConstraint("23514", "order_items_quantity_check",
                "INSERT INTO order_items (order_id, product_id, quantity, unit_price, product_name) VALUES (?, ?, 0, 2.25, 'Database fixture')",
                order, product);
        assertConstraint("23514", "cart_items_quantity_check",
                "INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (?, ?, -1)", cart, product);
        addOrderItem(order, product);
        addOrderItem(order, product);
        assertEquals(2L, count("SELECT count(*) FROM order_items WHERE order_id = ? AND product_id = ?", order, product));
    }

    @Test
    void enforcesRequiredAndValidForeignKeys() {
        long product = createProduct(createCategory(), new BigDecimal("2.25"), 1);
        long owner = createUser(Role.USER, email());
        long cart = createCart(owner);
        long order = createOrder(owner);
        assertColumnNotNull("category_id", "UPDATE products SET category_id = NULL WHERE id = ?", product);
        assertColumnNotNull("user_id", """
                INSERT INTO orders (user_id, status, total_price, created_at) VALUES (NULL, 'CREATED', 0, now())
                """);
        assertColumnNotNull("user_id", "INSERT INTO carts (user_id) VALUES (NULL)");
        assertColumnNotNull("cart_id", "INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (NULL, ?, 1)", product);
        assertColumnNotNull("product_id", "INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (?, NULL, 1)", cart);
        assertColumnNotNull("order_id", """
                INSERT INTO order_items (order_id, product_id, quantity, unit_price, product_name) VALUES (NULL, ?, 1, 2.25, 'Database fixture')
                """, product);
        assertColumnNotNull("product_id", """
                INSERT INTO order_items (order_id, product_id, quantity, unit_price, product_name) VALUES (?, NULL, 1, 2.25, 'Database fixture')
                """, order);
        assertConstraint("23503", "products_category_fk", "UPDATE products SET category_id = -1 WHERE id = ?", product);
        assertConstraint("23503", "orders_user_fk", "UPDATE orders SET user_id = -1 WHERE id = ?", order);
        assertConstraint("23503", "carts_user_fk", "INSERT INTO carts (user_id) VALUES (-1)");
        assertConstraint("23503", "cart_items_cart_fk",
                "INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (-1, ?, 1)", product);
        assertConstraint("23503", "cart_items_product_fk",
                "INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (?, -1, 1)", cart);
        assertConstraint("23503", "order_items_order_fk",
                "INSERT INTO order_items (order_id, product_id, quantity, unit_price, product_name) VALUES (-1, ?, 1, 2.25, 'Database fixture')", product);
        assertConstraint("23503", "order_items_product_fk",
                "INSERT INTO order_items (order_id, product_id, quantity, unit_price, product_name) VALUES (?, -1, 1, 2.25, 'Database fixture')", order);
    }

    @Test
    void enforcesOneCartPerUserAndOneLinePerProductInEachCart() {
        long owner = createUser(Role.USER, email());
        long cart = createCart(owner);
        long product = createProduct(createCategory(), BigDecimal.ONE, 0);
        addCartItem(cart, product);
        assertConstraint("23505", "carts_user_key", "INSERT INTO carts (user_id) VALUES (?)", owner);
        assertConstraint("23505", "cart_items_cart_product_key",
                "INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (?, ?, 2)", cart, product);
        long otherCart = createCart(createUser(Role.USER, email()));
        addCartItem(otherCart, product);
        assertEquals(2L, count("SELECT count(*) FROM cart_items WHERE product_id = ?", product));
    }

    @Test
    void preservesCaseSensitiveEmailUniquenessAndRejectsUnsupportedEnums() {
        String local = UUID.randomUUID().toString();
        long owner = createUser(Role.USER, "test-" + local + "@example.test");
        long differentCase = createUser(Role.USER, "Test-" + local + "@example.test");
        assertNotEquals(owner, differentCase);
        assertConstraint("23505", "users_email_key",
                "UPDATE users SET email = ? WHERE id = ?", "test-" + local + "@example.test", differentCase);
        assertConstraint("23514", "users_role_check", "UPDATE users SET role = 'OWNER' WHERE id = ?", owner);
        assertConstraint("23514", "orders_status_check",
                "UPDATE orders SET status = 'PENDING' WHERE id = ?", createOrder(owner));
    }

    @Test
    void deletingAggregatesCascadesOnlyToTheirOwnLines() {
        long user = createUser(Role.USER, email());
        long product = createProduct(createCategory(), BigDecimal.ONE, 2);
        long cart = createCart(user);
        long order = createOrder(user);
        addCartItem(cart, product);
        addOrderItem(order, product);

        assertConstraint("23503", "carts_user_fk", "DELETE FROM users WHERE id = ?",
                createCartOwnerWithoutOrders());
        jdbc.update("DELETE FROM carts WHERE id = ?", cart);
        assertEquals(0L, count("SELECT count(*) FROM cart_items WHERE cart_id = ?", cart));
        assertEquals(1L, count("SELECT count(*) FROM order_items WHERE order_id = ?", order));
        jdbc.update("DELETE FROM orders WHERE id = ?", order);
        assertEquals(0L, count("SELECT count(*) FROM order_items WHERE order_id = ?", order));
        assertEquals(1L, count("SELECT count(*) FROM users WHERE id = ?", user));
        assertEquals(1L, count("SELECT count(*) FROM products WHERE id = ?", product));
    }

    @Test
    void adminCannotDeleteReferencedUserProductOrCategory() throws Exception {
        long category = createCategory();
        long product = createProduct(category, new BigDecimal("2.25"), 3);
        long owner = createUser(Role.USER, email());
        long order = createOrder(owner);
        addOrderItem(order, product);
        String admin = bearer(createUser(Role.ADMIN, email()), Role.ADMIN);

        assertConstraint("23503", "orders_user_fk", "DELETE FROM users WHERE id = ?", owner);
        assertConstraint("23503", "order_items_product_fk", "DELETE FROM products WHERE id = ?", product);
        assertConstraint("23503", "products_category_fk", "DELETE FROM categories WHERE id = ?", category);
        for (String path : List.of("/users/" + owner, "/products/" + product, "/categories/" + category)) {
            mvc.perform(delete(path).header(HttpHeaders.AUTHORIZATION, admin))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Related records prevent this operation"));
        }
        assertEquals(1L, count("SELECT count(*) FROM users WHERE id = ?", owner));
        assertEquals(1L, count("SELECT count(*) FROM products WHERE id = ?", product));
        assertEquals(1L, count("SELECT count(*) FROM categories WHERE id = ?", category));
        assertEquals(1L, count("SELECT count(*) FROM orders WHERE id = ?", order));
        assertEquals(1L, count("SELECT count(*) FROM order_items WHERE order_id = ?", order));
    }

    @Test
    void numericChecksEnforceRangeAndScaleBeforeRounding() {
        long product = createProduct(createCategory(), MAX_AMOUNT, 2);
        long order = createOrder(createUser(Role.USER, email()));
        addOrderItem(order, product);
        for (String amount : List.of("1.001", "1.230", "100000000000000000.00")) {
            assertConstraint("23514", "products_price_check",
                    "UPDATE products SET price = ? WHERE id = ?", new BigDecimal(amount), product);
            assertConstraint("23514", "orders_total_price_check",
                    "UPDATE orders SET total_price = ? WHERE id = ?", new BigDecimal(amount), order);
            assertConstraint("23514", "order_items_unit_price_check",
                    "UPDATE order_items SET unit_price = ? WHERE order_id = ?", new BigDecimal(amount), order);
        }
        assertConstraint("23514", "orders_total_price_check", "UPDATE orders SET total_price = -0.01 WHERE id = ?", order);
        assertConstraint("23514", "order_items_unit_price_check", "UPDATE order_items SET unit_price = 0 WHERE order_id = ?", order);
        jdbc.update("UPDATE orders SET total_price = ? WHERE id = ?", MAX_AMOUNT, order);
        jdbc.update("UPDATE order_items SET unit_price = ? WHERE order_id = ?", MAX_AMOUNT, order);
        assertEquals(MAX_AMOUNT, jdbc.queryForObject("SELECT price FROM products WHERE id = ?", BigDecimal.class, product));
        assertEquals(MAX_AMOUNT, jdbc.queryForObject("SELECT total_price FROM orders WHERE id = ?", BigDecimal.class, order));
        assertEquals(MAX_AMOUNT, jdbc.queryForObject("SELECT unit_price FROM order_items WHERE order_id = ?", BigDecimal.class, order));
    }

    @Test
    void productApiRejectsExcessFractionAndIntegerDigits() throws Exception {
        long category = createCategory();
        String admin = bearer(createUser(Role.ADMIN, email()), Role.ADMIN);
        String name = "invalid-price-" + UUID.randomUUID();
        for (String price : List.of("10.001", "1.230", "100000000000000000.00")) {
            mvc.perform(post("/products").header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content("""
                                    {"name":"%s","price":%s,"stock":1,"categoryId":%d}
                                    """.formatted(name, price, category)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.price").exists());
        }
        assertEquals(0L, count("SELECT count(*) FROM products WHERE name = ?", name));
    }

    @Test
    void orderTotalOverflowProducesConflictAndRollsBackStock() throws Exception {
        long product = createProduct(createCategory(), MAX_AMOUNT, 2);
        long owner = createUser(Role.USER, email());

        mvc.perform(post("/orders").header(HttpHeaders.AUTHORIZATION, bearer(owner, Role.USER))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"items":[{"productId":%d,"quantity":2}]}
                                """.formatted(product)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Order total is outside the supported range"));
        assertEquals(0L, count("SELECT count(*) FROM orders WHERE user_id = ?", owner));
        assertEquals(2, jdbc.queryForObject("SELECT stock FROM products WHERE id = ?", Integer.class, product));
    }

    private void assertConstraint(String state, String constraint, String sql, Object... parameters) {
        PSQLException cause = assertPostgresRejection(state, sql, parameters);
        assertEquals(constraint, cause.getServerErrorMessage().getConstraint());
    }

    private void assertColumnNotNull(String column, String sql, Object... parameters) {
        PSQLException cause = assertPostgresRejection("23502", sql, parameters);
        assertEquals(column, cause.getServerErrorMessage().getColumn());
    }

    private PSQLException assertPostgresRejection(String state, String sql, Object... parameters) {
        // With no test transaction, each statement has an independent transaction boundary.
        var failure = assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(sql, parameters));
        PSQLException cause = assertInstanceOf(PSQLException.class, failure.getMostSpecificCause());
        assertEquals(state, cause.getSQLState());
        return cause;
    }

    private long createCategory() {
        return id("INSERT INTO categories (name) VALUES ('Database fixture') RETURNING id");
    }

    private long createUser(Role role, String email) {
        return id("""
                INSERT INTO users (first_name, last_name, email, password, role)
                VALUES ('Database', 'Fixture', ?, ?, ?) RETURNING id
                """, email, passwordEncoder.encode("test-only-fixture-password"), role.name());
    }

    private long createProduct(long category, BigDecimal price, int stock) {
        return id("""
                INSERT INTO products (name, price, stock, category_id, version)
                VALUES ('Database fixture', ?, ?, ?, 0) RETURNING id
                """, price, stock, category);
    }

    private long createOrder(long owner) {
        return id("""
                INSERT INTO orders (user_id, status, total_price, created_at)
                VALUES (?, 'CREATED', 0.00, now()) RETURNING id
                """, owner);
    }

    private long createCart(long owner) {
        return id("INSERT INTO carts (user_id) VALUES (?) RETURNING id", owner);
    }

    private long createCartOwnerWithoutOrders() {
        long owner = createUser(Role.USER, email());
        createCart(owner);
        return owner;
    }

    private void addCartItem(long cart, long product) {
        jdbc.update("INSERT INTO cart_items (cart_id, product_id, quantity) VALUES (?, ?, 1)", cart, product);
    }

    private void addOrderItem(long order, long product) {
        jdbc.update("INSERT INTO order_items (order_id, product_id, quantity, unit_price, product_name) VALUES (?, ?, 1, 2.25, 'Database fixture')",
                order, product);
    }

    private String bearer(long id, Role role) {
        user subject = new user();
        subject.setId(id);
        subject.setRole(role);
        return "Bearer " + jwtService.generateToken(subject);
    }

    private long id(String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Long.class, parameters);
    }

    private long count(String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Long.class, parameters);
    }

    private String email() {
        return UUID.randomUUID() + "@example.test";
    }
}
