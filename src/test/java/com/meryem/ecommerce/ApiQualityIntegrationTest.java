package com.meryem.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meryem.ecommerce.entity.Role;
import com.meryem.ecommerce.entity.user;
import com.meryem.ecommerce.service.JwtService;
import com.meryem.ecommerce.service.OrderService;
import com.meryem.ecommerce.service.ProductService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestConfiguration.class)
@TestPropertySource("/ecommerce-test.properties")
class ApiQualityIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private PasswordEncoder passwords;
    @Autowired private JwtService jwtService;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private ProductService productService;
    @Autowired private OrderService orderService;

    @Test
    void combinesCatalogFiltersPaginatesAndBreaksSortTiesById() throws Exception {
        long category = category();
        long first = product(category, "Rocket keyboard", "15.00", 4);
        long second = product(category, "ROCKET mouse", "15.00", 2);
        long high = product(category, "Rocket monitor", "20.00", 7);
        product(category, "Rocket cable", "8.00", 5);
        product(category, "Plain cable", "17.50", 5);
        product(category(), "Rocket from another category", "17.50", 5);

        mvc.perform(filtered(category, 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(high))
                .andExpect(jsonPath("$.items[1].id").value(first))
                .andExpect(jsonPath("$.items[0].categoryId").value(category))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(filtered(category, 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(second))
                .andExpect(jsonPath("$.totalItems").value(3));
        mvc.perform(filtered(category, 4)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalItems").value(3));
    }

    @Test
    void catalogTreatsLikeWildcardsLiterallyAndAppliesWhitelistedSorts() throws Exception {
        long category = category();
        long first = product(category, "Pattern %_ marker", "15.00", 8);
        long second = product(category, "Better %_ marker", "10.00", 2);
        product(category, "Decoy XX marker", "12.00", 9);

        var search = get("/products").param("categoryId", Long.toString(category)).param("keyword", "%_");
        mvc.perform(search.param("sort", "name,asc")).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].id").value(second))
                .andExpect(jsonPath("$.items[1].id").value(first));
        mvc.perform(get("/products").param("categoryId", Long.toString(category)).param("sort", "stock,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].stock").value(9))
                .andExpect(jsonPath("$.items[2].id").value(second));
    }

    @ParameterizedTest
    @MethodSource("invalidProductParameters")
    void reportsInvalidCatalogInputsByField(String parameter, String value, String other, String otherValue)
            throws Exception {
        var request = get("/products").param(parameter, value);
        if (other != null) {
            request.param(other, otherValue);
        }
        mvc.perform(request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value("/products"))
                .andExpect(jsonPath("$.fieldErrors." + parameter).isNotEmpty());
    }

    private static Stream<Arguments> invalidProductParameters() {
        return Stream.of(
                Arguments.of("page", "-1", null, null),
                Arguments.of("page", "2147483647", "size", "100"),
                Arguments.of("size", "0", null, null),
                Arguments.of("size", "101", null, null),
                Arguments.of("size", "not-a-number", null, null),
                Arguments.of("sort", "category.name,asc", null, null),
                Arguments.of("sort", "price,sideways", null, null),
                Arguments.of("categoryId", "0", null, null),
                Arguments.of("minPrice", "-1", null, null),
                Arguments.of("maxPrice", "5", "minPrice", "10"),
                Arguments.of("maxPrice", "10.001", null, null));
    }

    @Test
    void pagesUserAndOrderListsWithoutChangingAccessOrOwnership() throws Exception {
        user member = account(Role.USER);
        user other = account(Role.USER);
        user admin = account(Role.ADMIN);
        long product = product(category(), "Page fixture", "3.50", 50);
        long first = placeOrder(member, product);
        long second = placeOrder(member, product);
        long someoneElses = placeOrder(other, product);

        perform(get("/orders/me").param("size", "1").param("page", "1"), member)
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.items[0].id").value(first))
                .andExpect(jsonPath("$.items[0].userId").value(member.getId()));
        perform(get("/users/{id}/orders", member.getId()).param("size", "1"), admin)
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(second));
        perform(get("/users/{id}/orders", Long.MAX_VALUE), admin).andExpect(status().isNotFound());
        perform(get("/users/{id}/orders", other.getId()), member).andExpect(status().isForbidden());
        perform(get("/orders").param("size", "1"), member).andExpect(status().isForbidden());
        perform(get("/orders").param("size", "1"), admin)
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(someoneElses));
        perform(get("/users"), member).andExpect(status().isForbidden());
        perform(get("/users").param("size", "1").param("page", "1"), admin)
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].password").doesNotExist())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(1));
        perform(get("/orders/me").param("size", "101"), member)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.size").exists());
    }

    @Test
    void orderHistoryKeepsOriginalNameAndUnitPriceAfterCatalogChanges() throws Exception {
        user owner = account(Role.USER);
        user admin = account(Role.ADMIN);
        long category = category();
        long product = product(category, "Original name", "3.50", 20);
        long original = placeOrder(owner, product);

        perform(put("/products/{id}", product).contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Renamed product","price":8.25,"stock":18,"categoryId":%d}
                """.formatted(category)), admin).andExpect(status().isOk());
        long recent = placeOrder(owner, product);

        perform(get("/orders/{id}", original), owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productName").value("Original name"))
                .andExpect(jsonPath("$.items[0].unitPrice").value(3.5))
                .andExpect(jsonPath("$.totalPrice").value(7));
        perform(get("/orders/me").param("size", "2"), owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(recent))
                .andExpect(jsonPath("$.items[0].items[0].productName").value("Renamed product"))
                .andExpect(jsonPath("$.items[0].items[0].unitPrice").value(8.25))
                .andExpect(jsonPath("$.items[1].items[0].productName").value("Original name"))
                .andExpect(jsonPath("$.items[1].items[0].unitPrice").value(3.5));
    }

    @Test
    void reportsSafeErrorBodiesForMalformedJsonInvalidEnumAndUnknownId() throws Exception {
        user admin = account(Role.ADMIN);
        perform(put("/orders/{id}/status", 1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"hidden-test-value\"}"), admin)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.status").value("Invalid value"))
                .andExpect(content().string(not(containsString("hidden-test-value"))));
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"hidden-test-value\","))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid request"))
                .andExpect(content().string(not(containsString("hidden-test-value"))));
        mvc.perform(get("/products/{id}", "invalid")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.id").value("Invalid value"));
        mvc.perform(get("/products/{id}", Long.MAX_VALUE)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void productAndOrderPagesUseBoundedQueryCountsWithAssociatedData() throws Exception {
        user owner = account(Role.USER);
        for (int index = 0; index < 3; index++) {
            long product = product(category(), "Query fixture " + index, "2.50", 10);
            placeOrder(owner, product);
        }

        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            var page = PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "id"));
            var products = productService.findProducts("Query fixture", null, null, null, page);
            assertEquals(2, products.getNumberOfElements());
            assertEquals(2, statistics.getPrepareStatementCount(), "Product page plus count");

            statistics.clear();
            var orders = orderService.getAllOrders(page);
            assertEquals(2, orders.getNumberOfElements());
            assertEquals(1, orders.getContent().get(0).getItems().size());
            assertEquals(3, statistics.getPrepareStatementCount(), "ID page, count and joined order lines");
        } finally {
            statistics.clear();
            statistics.setStatisticsEnabled(enabled);
        }
    }

    private MockHttpServletRequestBuilder filtered(long category, int page) {
        return get("/products").param("keyword", "rOcKeT").param("categoryId", Long.toString(category))
                .param("minPrice", "15.00").param("maxPrice", "20.00").param("sort", "price,desc")
                .param("page", Integer.toString(page)).param("size", "2");
    }

    private long placeOrder(user owner, long product) throws Exception {
        var response = perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content("""
                {"items":[{"productId":%d,"quantity":2}]}
                """.formatted(product)), owner).andExpect(status().isCreated()).andReturn();
        return json.readTree(response.getResponse().getContentAsByteArray()).get("id").asLong();
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, user subject) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtService.generateToken(subject)));
    }

    private user account(Role role) {
        Long id = jdbc.queryForObject("""
                INSERT INTO users (first_name, last_name, email, password, role)
                VALUES ('API', 'Fixture', ?, ?, ?) RETURNING id
                """, Long.class, UUID.randomUUID() + "@example.test", passwords.encode("api-only-fixture-password"),
                role.name());
        user subject = new user();
        subject.setId(id);
        subject.setRole(role);
        return subject;
    }

    private long category() {
        return jdbc.queryForObject("INSERT INTO categories (name) VALUES ('API fixture') RETURNING id", Long.class);
    }

    private long product(long category, String name, String price, int stock) {
        return jdbc.queryForObject("""
                INSERT INTO products (name, price, stock, category_id, version)
                VALUES (?, ?, ?, ?, 0) RETURNING id
                """, Long.class, name, new BigDecimal(price), stock, category);
    }
}
