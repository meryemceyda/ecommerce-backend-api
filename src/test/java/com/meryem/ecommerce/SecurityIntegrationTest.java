package com.meryem.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meryem.ecommerce.config.AdminBootstrap;
import com.meryem.ecommerce.config.JwtConfig;
import com.meryem.ecommerce.entity.Role;
import com.meryem.ecommerce.entity.user;
import com.meryem.ecommerce.enums.OrderStatus;
import com.meryem.ecommerce.repository.CategoryRepository;
import com.meryem.ecommerce.repository.OrderRepository;
import com.meryem.ecommerce.repository.ProductRepository;
import com.meryem.ecommerce.repository.UserRepository;
import com.meryem.ecommerce.service.UserService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestConfiguration.class)
@TestPropertySource("/ecommerce-test.properties")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SecurityIntegrationTest {

    private static final String PASSWORD = "test-account-password";
    private static final String NEW_PASSWORD = "new-test-account-password";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private CategoryRepository categories;
    @Autowired private ProductRepository products;
    @Autowired private OrderRepository orders;
    @Autowired private PasswordEncoder passwords;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private UserService userService;
    @Autowired private ApplicationContext context;

    private user member;
    private user otherMember;
    private String memberToken;
    private String otherToken;
    private String adminToken;
    private long categoryId;
    private long productId;

    @BeforeAll
    void createFixtures() throws Exception {
        member = registerUser();
        otherMember = registerUser();
        memberToken = login(member.getEmail(), PASSWORD);
        otherToken = login(otherMember.getEmail(), PASSWORD);

        String adminEmail = email();
        new AdminBootstrap(userService, bootstrapEnvironment(adminEmail, PASSWORD))
                .run(mock(ApplicationArguments.class));
        adminToken = login(adminEmail, PASSWORD);

        categoryId = createCategory("Catalog fixtures");
        productId = createProduct(categoryId, "Product fixtures");
    }

    @Test
    void registrationStoresBcryptAndIgnoresRequestedRole() throws Exception {
        String email = email();
        mvc.perform(body(post("/auth/register"), Map.of(
                        "firstName", "New", "lastName", "Member", "email", email,
                        "password", PASSWORD, "role", "ADMIN")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(PASSWORD))));
        user registered = users.findByEmail(email).orElseThrow();
        assertEquals(Role.USER, registered.getRole());
        assertNotEquals(PASSWORD, registered.getPassword());
        assertTrue(passwords.matches(PASSWORD, registered.getPassword()));

        mvc.perform(body(post("/auth/register"), registration(email, PASSWORD)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email address is already registered"));
        String token = login(email, PASSWORD);
        mvc.perform(bearer(get("/users/me"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(registered.getId()))
                .andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(bearer(get("/users"), token)).andExpect(status().isForbidden());
    }

    @Test
    void wrongPasswordAndUnknownEmailReturnSameError() throws Exception {
        for (String address : new String[]{member.getEmail(), email()}) {
            mvc.perform(body(post("/auth/login"), Map.of("email", address, "password", "incorrect-password")))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Invalid email or password"))
                    .andExpect(jsonPath("$.accessToken").doesNotExist());
        }
    }

    @Test
    void refusesLegacyPlaintextCredentialsWithoutRewritingTheRecord() throws Exception {
        user legacy = new user();
        legacy.setFirstName("Legacy");
        legacy.setLastName("Fixture");
        legacy.setEmail(email());
        legacy.setPassword(PASSWORD);
        Long id = users.saveAndFlush(legacy).getId();

        mvc.perform(body(post("/auth/login"), Map.of("email", legacy.getEmail(), "password", PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
        assertEquals(PASSWORD, users.findById(id).orElseThrow().getPassword());
    }

    @Test
    void credentialPolicyRejectsOversizeUtf8AndAlreadyEncodedPasswords() throws Exception {
        String encoded = passwords.encode(PASSWORD);
        for (String invalid : new String[]{"ş".repeat(37), encoded, "short"}) {
            String address = email();
            mvc.perform(body(post("/auth/register"), registration(address, invalid)))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(invalid))));
            assertFalse(users.existsByEmail(address));
        }
        String address = email();
        String boundaryPassword = "ş".repeat(36);
        mvc.perform(body(post("/auth/register"), registration(address, boundaryPassword)))
                .andExpect(status().isCreated());
        assertTrue(passwords.matches(boundaryPassword, users.findByEmail(address).orElseThrow().getPassword()));
    }

    @Test
    void oversizedProfileFieldsAndMalformedLoginReturn400() throws Exception {
        mvc.perform(body(post("/auth/register"), Map.of("firstName", "A".repeat(101),
                        "lastName", "B".repeat(101), "email", "a".repeat(62) + "@" + "b".repeat(40) + ".test",
                        "password", PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.firstName").exists())
                .andExpect(jsonPath("$.fieldErrors.lastName").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists());

        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"test-malformed-password\","))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid request"));
    }

    @Test
    void rejectsLargeJsonBeforeAccountCreation() throws Exception {
        String email = "large-request-" + UUID.randomUUID() + "@example.test";
        String prefix = """
                {"firstName":"Audit","lastName":"Fixture","email":"%s","password":"%s","ignored":
                """.formatted(email, PASSWORD);
        String longValue = "{\"firstName\":\"" + "x".repeat(4097) + "\"}";
        String longDocument = prefix + "[" + "\"value\",".repeat(20000) + "null]}";

        for (String payload : List.of(longValue, longDocument)) {
            mvc.perform(post("/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.message").value("Invalid request"));
            assertFalse(users.existsByEmail(email));
        }
    }

    @Test
    void missingBearerTokenReturnsApiError() throws Exception {
        mvc.perform(get("/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.status").value(401));
    }

    @ParameterizedTest
    @ValueSource(strings = {"signature", "expired", "missingExpiration", "issuer",
            "missingIssuer", "missingSubject", "negativeSubject", "zeroSubject", "malformedSubject",
            "overflowSubject", "missingRole", "invalidRole", "roleArray"})
    void rejectsInvalidSignedTokens(String condition) throws Exception {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().issuedAt(now.minusSeconds(30));
        if (!condition.equals("missingExpiration")) {
            claims.expiresAt(condition.equals("expired") ? now.minusSeconds(1) : now.plusSeconds(120));
        }
        if (!condition.equals("missingIssuer")) {
            claims.issuer(condition.equals("issuer") ? "other-issuer" : JwtConfig.ISSUER);
        }
        switch (condition) {
            case "missingSubject" -> { }
            case "negativeSubject" -> claims.subject("-1");
            case "zeroSubject" -> claims.subject("0");
            case "malformedSubject" -> claims.subject("invalid");
            case "overflowSubject" -> claims.subject("9223372036854775808");
            default -> claims.subject(member.getId().toString());
        }
        switch (condition) {
            case "missingRole" -> { }
            case "invalidRole" -> claims.claim("role", "OWNER");
            case "roleArray" -> claims.claim("role", java.util.List.of("USER", "ADMIN"));
            default -> claims.claim("role", "USER");
        }

        JwtEncoder signer = jwtEncoder;
        if (condition.equals("signature")) {
            byte[] unrelatedKey = new byte[48];
            new SecureRandom().nextBytes(unrelatedKey);
            signer = new NimbusJwtEncoder(new ImmutableSecret<>(unrelatedKey));
        }
        String token = signer.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();

        mvc.perform(bearer(get("/users/me"), token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    @Test
    void roleChangesAndDeletionInvalidatePreviouslyIssuedTokens() throws Exception {
        user account = registerUser();
        String oldToken = login(account.getEmail(), PASSWORD);
        account.setRole(Role.ADMIN);
        users.saveAndFlush(account);

        mvc.perform(bearer(get("/users/me"), oldToken)).andExpect(status().isUnauthorized());
        String currentToken = login(account.getEmail(), PASSWORD);
        mvc.perform(bearer(get("/users"), currentToken)).andExpect(status().isOk());
        users.deleteById(account.getId());
        mvc.perform(bearer(get("/users"), currentToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousCatalogReadsAndDocsArePublic() throws Exception {
        mvc.perform(get("/products")).andExpect(status().isOk());
        mvc.perform(get("/products/{id}", productId)).andExpect(status().isOk());
        mvc.perform(get("/categories")).andExpect(status().isOk());
        mvc.perform(get("/categories/{id}", categoryId)).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mvc.perform(post("/products")).andExpect(status().isUnauthorized());
    }

    @Test
    void userCannotMutateCatalogEvenWithValidRequests() throws Exception {
        var product = products.findById(productId).orElseThrow();
        var category = categories.findById(categoryId).orElseThrow();
        long productCount = products.count();
        long categoryCount = categories.count();

        forbidden(body(post("/products"), productBody(categoryId, "Unauthorized product")));
        forbidden(body(put("/products/{id}", productId), productBody(categoryId, "Changed")));
        forbidden(delete("/products/{id}", productId));
        forbidden(body(post("/categories"), Map.of("name", "Unauthorized category")));
        forbidden(body(put("/categories/{id}", categoryId), Map.of("name", "Changed")));
        forbidden(delete("/categories/{id}", categoryId));

        var persisted = products.findById(productId).orElseThrow();
        assertEquals(productCount, products.count());
        assertEquals(categoryCount, categories.count());
        assertEquals(product.getPrice(), persisted.getPrice());
        assertEquals(product.getStock(), persisted.getStock());
        assertEquals(category.getName(), categories.findById(categoryId).orElseThrow().getName());
    }

    @Test
    void adminCanCreateUpdateAndDeleteCatalogResources() throws Exception {
        long category = createCategory("Admin category");
        long product = createProduct(category, "Admin product");
        mvc.perform(bearer(body(put("/categories/{id}", category), Map.of("name", "Renamed")), adminToken))
                .andExpect(status().isOk());
        mvc.perform(bearer(body(put("/products/{id}", product), Map.of(
                        "name", "Updated", "stock", 12, "price", 15, "categoryId", category)), adminToken))
                .andExpect(status().isOk());
        assertEquals("Renamed", categories.findById(category).orElseThrow().getName());
        assertEquals(12, products.findById(product).orElseThrow().getStock());
        assertEquals(0, BigDecimal.valueOf(15).compareTo(products.findById(product).orElseThrow().getPrice()));

        mvc.perform(bearer(delete("/products/{id}", product), adminToken)).andExpect(status().isNoContent());
        mvc.perform(bearer(delete("/categories/{id}", category), adminToken)).andExpect(status().isNoContent());
        assertFalse(products.existsById(product));
        assertFalse(categories.existsById(category));
    }

    @Test
    void userCannotManageOtherAccountsAndUnknownRoutesAreDenied() throws Exception {
        user before = users.findById(otherMember.getId()).orElseThrow();
        forbidden(get("/users"));
        forbidden(get("/users/{id}", before.getId()));
        forbidden(body(put("/users/{id}", before.getId()), profile(email())));
        forbidden(delete("/users/{id}", before.getId()));
        forbidden(body(post("/users"), registration(email(), PASSWORD)));
        forbidden(get("/unknown-route"));
        user after = users.findById(before.getId()).orElseThrow();
        assertEquals(before.getEmail(), after.getEmail());
        assertEquals(before.getPassword(), after.getPassword());
        assertEquals(before.getFirstName(), after.getFirstName());
    }

    @Test
    void adminAccountManagementUsesSamePasswordPolicyAndCannotReplacePasswordViaProfile() throws Exception {
        String email = email();
        mvc.perform(bearer(body(post("/users"), registration(email, "short")), adminToken))
                .andExpect(status().isBadRequest());
        long id = id(mvc.perform(bearer(body(post("/users"), registration(email, PASSWORD)), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn());
        user created = users.findById(id).orElseThrow();
        assertEquals(Role.USER, created.getRole());
        assertTrue(passwords.matches(PASSWORD, created.getPassword()));

        mvc.perform(bearer(get("/users"), adminToken)).andExpect(status().isOk());
        mvc.perform(bearer(get("/users/{id}", id), adminToken)).andExpect(status().isOk());
        mvc.perform(bearer(body(put("/users/{id}", id), Map.of(
                        "firstName", "Updated", "lastName", "Profile", "email", email,
                        "password", NEW_PASSWORD, "role", "ADMIN")), adminToken))
                .andExpect(status().isOk());
        user updated = users.findById(id).orElseThrow();
        assertEquals("Updated", updated.getFirstName());
        assertEquals(created.getPassword(), updated.getPassword());
        assertEquals(Role.USER, updated.getRole());

        mvc.perform(bearer(delete("/users/{id}", id), adminToken)).andExpect(status().isOk());
        assertFalse(users.existsById(id));
    }

    @Test
    void personalProfileAndPasswordChangesUseAuthenticatedAccountAndKeepPasswordsPrivate() throws Exception {
        user account = registerUser();
        String token = login(account.getEmail(), PASSWORD);
        String email = email();

        mvc.perform(bearer(body(put("/users/me"), profile(otherMember.getEmail())), token))
                .andExpect(status().isConflict());
        mvc.perform(bearer(body(put("/users/me"), Map.of("firstName", "Updated", "lastName", "Profile",
                        "email", email, "id", otherMember.getId(), "password", NEW_PASSWORD)), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(account.getId()))
                .andExpect(jsonPath("$.password").doesNotExist());
        assertEquals(account.getPassword(), users.findById(account.getId()).orElseThrow().getPassword());
        assertEquals(otherMember.getEmail(), users.findById(otherMember.getId()).orElseThrow().getEmail());

        mvc.perform(bearer(body(put("/users/me/password"), Map.of(
                        "currentPassword", "incorrect-password", "newPassword", NEW_PASSWORD)), token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is incorrect"));
        assertEquals(account.getPassword(), users.findById(account.getId()).orElseThrow().getPassword());

        mvc.perform(bearer(body(put("/users/me/password"), Map.of(
                        "currentPassword", PASSWORD, "newPassword", NEW_PASSWORD)), token))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        String hash = users.findById(account.getId()).orElseThrow().getPassword();
        assertNotEquals(NEW_PASSWORD, hash);
        assertTrue(passwords.matches(NEW_PASSWORD, hash));
        assertFalse(passwords.matches(PASSWORD, hash));
        login(email, NEW_PASSWORD);
        mvc.perform(body(post("/auth/login"), Map.of("email", email, "password", PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ordersEnforceOwnershipAndPermitExplicitAdminOperations() throws Exception {
        long orderProduct = createProduct(categoryId, "Order ownership fixture");
        long order = id(mvc.perform(bearer(body(post("/orders"), Map.of(
                        "userId", member.getId(),
                        "items", java.util.List.of(Map.of("productId", orderProduct, "quantity", 1)))), otherToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(otherMember.getId()))
                .andReturn());

        mvc.perform(bearer(get("/orders/me"), otherToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(order));
        mvc.perform(bearer(get("/orders/{id}", order), otherToken)).andExpect(status().isOk());
        mvc.perform(bearer(get("/orders/{id}", order), memberToken)).andExpect(status().isNotFound());
        forbidden(get("/users/{id}/orders", otherMember.getId()));
        forbidden(get("/orders/user/{id}", otherMember.getId()));
        forbidden(get("/orders"));
        forbidden(body(put("/orders/{id}/status", order), Map.of("status", "CONFIRMED")));
        assertEquals(OrderStatus.CREATED, orders.findById(order).orElseThrow().getStatus());

        mvc.perform(bearer(get("/orders"), adminToken)).andExpect(status().isOk());
        mvc.perform(bearer(get("/orders/{id}", order), adminToken)).andExpect(status().isOk());
        mvc.perform(bearer(get("/users/{id}/orders", otherMember.getId()), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(order));
        mvc.perform(bearer(body(put("/orders/{id}/status", order), Map.of("status", "CONFIRMED")), adminToken))
                .andExpect(status().isOk());
        assertEquals(OrderStatus.CONFIRMED, orders.findById(order).orElseThrow().getStatus());
    }

    @Test
    void adminBootstrapIsOptInAndDoesNotReplaceCredentialsOrPromoteExistingUsers() {
        assertTrue(context.getBeansOfType(AdminBootstrap.class).isEmpty());
        new ApplicationContextRunner().withUserConfiguration(AdminBootstrap.class)
                .withBean(UserService.class, () -> mock(UserService.class))
                .run(app -> assertFalse(app.containsBean("adminBootstrap")));

        ApplicationArguments arguments = mock(ApplicationArguments.class);
        assertThrows(IllegalArgumentException.class,
                () -> new AdminBootstrap(userService, new MockEnvironment()).run(arguments));

        String email = email();
        new ApplicationContextRunner().withUserConfiguration(AdminBootstrap.class)
                .withBean(UserService.class, () -> userService)
                .withInitializer(app -> app.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("bootstrap-test-environment", Map.of(
                                "APP_ADMIN_BOOTSTRAP_ENABLED", "true",
                                "APP_ADMIN_BOOTSTRAP_FIRST_NAME", "Test",
                                "APP_ADMIN_BOOTSTRAP_LAST_NAME", "Administrator",
                                "APP_ADMIN_BOOTSTRAP_EMAIL", email,
                                "APP_ADMIN_BOOTSTRAP_PASSWORD", PASSWORD))))
                .run(app -> app.getBean(AdminBootstrap.class).run(arguments));
        user admin = users.findByEmail(email).orElseThrow();
        assertEquals(Role.ADMIN, admin.getRole());
        assertTrue(passwords.matches(PASSWORD, admin.getPassword()));

        new AdminBootstrap(userService, bootstrapEnvironment(email, NEW_PASSWORD)).run(arguments);
        assertEquals(admin.getPassword(), users.findByEmail(email).orElseThrow().getPassword());

        assertThrows(IllegalStateException.class, () ->
                new AdminBootstrap(userService, bootstrapEnvironment(member.getEmail(), NEW_PASSWORD)).run(arguments));
        user existing = users.findById(member.getId()).orElseThrow();
        assertEquals(Role.USER, existing.getRole());
        assertEquals(member.getPassword(), existing.getPassword());
    }

    @Test
    void simultaneousRegistrationsLeaveOneAccountAndReturnConflictToTheOther() throws Exception {
        String email = email();
        Callable<MvcResult> register = () ->
                mvc.perform(body(post("/auth/register"), registration(email, PASSWORD))).andReturn();

        assertConcurrentEmailConflict(register, register, 201);
        assertTrue(passwords.matches(PASSWORD, users.findByEmail(email).orElseThrow().getPassword()));
    }

    @Test
    void simultaneousProfileUpdatesCannotClaimTheSameEmail() throws Exception {
        user first = registerUser();
        user second = registerUser();
        String firstToken = login(first.getEmail(), PASSWORD);
        String secondToken = login(second.getEmail(), PASSWORD);
        String email = email();

        assertConcurrentEmailConflict(
                () -> mvc.perform(bearer(body(put("/users/me"), profile(email)), firstToken)).andReturn(),
                () -> mvc.perform(bearer(body(put("/users/me"), profile(email)), secondToken)).andReturn(),
                200);
        user firstAfter = users.findById(first.getId()).orElseThrow();
        user secondAfter = users.findById(second.getId()).orElseThrow();
        assertEquals(1, List.of(firstAfter, secondAfter).stream().filter(u -> u.getEmail().equals(email)).count());
        assertEquals(first.getPassword(), firstAfter.getPassword());
        assertEquals(second.getPassword(), secondAfter.getPassword());
    }

    private void assertConcurrentEmailConflict(Callable<MvcResult> first, Callable<MvcResult> second,
                                               int successStatus) throws Exception {
        var workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var futures = List.of(first, second).stream().map(request -> workers.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return request.call();
            })).toList();
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            var a = futures.get(0).get(20, TimeUnit.SECONDS).getResponse();
            var b = futures.get(1).get(20, TimeUnit.SECONDS).getResponse();
            assertEquals(List.of(successStatus, 409), List.of(a.getStatus(), b.getStatus()).stream().sorted().toList());
            var conflict = a.getStatus() == 409 ? a : b;
            assertEquals("Email address is already registered",
                    json.readTree(conflict.getContentAsByteArray()).get("message").asText());
        } finally {
            start.countDown();
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private user registerUser() throws Exception {
        String email = email();
        return users.findById(id(mvc.perform(body(post("/auth/register"), registration(email, PASSWORD)))
                .andExpect(status().isCreated()).andReturn())).orElseThrow();
    }

    private String login(String email, String password) throws Exception {
        MvcResult response = mvc.perform(body(post("/auth/login"), Map.of("email", email, "password", password)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();
        return json.readTree(response.getResponse().getContentAsByteArray()).get("accessToken").asText();
    }

    private long createCategory(String name) throws Exception {
        return id(mvc.perform(bearer(body(post("/categories"), Map.of("name", name)), adminToken))
                .andExpect(status().isCreated()).andReturn());
    }

    private long createProduct(long category, String name) throws Exception {
        return id(mvc.perform(bearer(body(post("/products"), productBody(category, name)), adminToken))
                .andExpect(status().isCreated()).andReturn());
    }

    private void forbidden(MockHttpServletRequestBuilder request) throws Exception {
        mvc.perform(bearer(request, memberToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    private MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request, String token) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Map<String, ?> fields)
            throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(fields));
    }

    private long id(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsByteArray()).get("id").asLong();
    }

    private Map<String, ?> registration(String email, String password) {
        return Map.of("firstName", "Test", "lastName", "Account", "email", email, "password", password);
    }

    private Map<String, ?> profile(String email) {
        return Map.of("firstName", "Updated", "lastName", "Profile", "email", email);
    }

    private Map<String, ?> productBody(long category, String name) {
        return Map.of("name", name, "stock", 20, "price", 100, "categoryId", category);
    }

    private MockEnvironment bootstrapEnvironment(String email, String password) {
        return new MockEnvironment().withProperty("app.admin-bootstrap.first-name", "Test")
                .withProperty("app.admin-bootstrap.last-name", "Administrator")
                .withProperty("app.admin-bootstrap.email", email)
                .withProperty("app.admin-bootstrap.password", password);
    }

    private String email() {
        return UUID.randomUUID() + "@example.test";
    }
}
