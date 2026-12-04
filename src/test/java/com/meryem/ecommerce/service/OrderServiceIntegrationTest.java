package com.meryem.ecommerce.service;

import com.meryem.ecommerce.PostgresTestConfiguration;
import com.meryem.ecommerce.dto.OrderItemRequestDto;
import com.meryem.ecommerce.dto.OrderRequestDto;
import com.meryem.ecommerce.dto.OrderResponseDto;
import com.meryem.ecommerce.dto.OrderStatusUpdateRequestDto;
import com.meryem.ecommerce.entity.Category;
import com.meryem.ecommerce.entity.Product;
import com.meryem.ecommerce.entity.user;
import com.meryem.ecommerce.enums.OrderStatus;
import com.meryem.ecommerce.exception.InsufficientStockException;
import com.meryem.ecommerce.exception.InvalidOrderStatusException;
import com.meryem.ecommerce.exception.OrderLimitExceededException;
import com.meryem.ecommerce.repository.OrderRepository;
import com.meryem.ecommerce.repository.CategoryRepository;
import com.meryem.ecommerce.repository.ProductRepository;
import com.meryem.ecommerce.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@TestPropertySource("/ecommerce-test.properties")
class OrderServiceIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PostgreSQLContainer<?> postgres;

    @Autowired
    private OrderService orderService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void shouldConnectToTestcontainersPostgreSQL() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertTrue(connection.isValid(2));
            assertEquals("PostgreSQL", connection.getMetaData().getDatabaseProductName());
            assertEquals(postgres.getJdbcUrl(), connection.getMetaData().getURL());
        }
    }

    @Test
    void createOrder_shouldRollbackStockChanges_whenSecondProductHasInsufficientStock() {
        Long userId = saveUser();
        Long laptopId = saveProduct("Laptop", "1000.00", 10);
        Long mouseId = saveProduct("Mouse", "200.00", 2);
        OrderRequestDto request = orderRequest(item(laptopId, 3), item(mouseId, 5));

        InsufficientStockException failure = assertThrows(
                InsufficientStockException.class,
                () -> orderService.createOrder(request, userId)
        );

        assertEquals("Insufficient stock for product id: " + mouseId, failure.getMessage());
        assertEquals(10, productRepository.findById(laptopId).orElseThrow().getStock());
        assertEquals(2, productRepository.findById(mouseId).orElseThrow().getStock());
        assertTrue(orderRepository.findByUserId(userId).isEmpty());
    }

    @Test
    void shouldPreventLostUpdate_whenTwoTransactionsModifySameProduct() {
        Long productId = saveProduct("Concurrent Test Product", "500.00", 5);

        try (EntityManager emA = entityManagerFactory.createEntityManager();
             EntityManager emB = entityManagerFactory.createEntityManager()) {
            try {
                emA.getTransaction().begin();
                emB.getTransaction().begin();

                Product productA = emA.find(Product.class, productId);
                Product productB = emB.find(Product.class, productId);
                assertEquals(productA.getVersion(), productB.getVersion());

                productA.setStock(4);
                emA.getTransaction().commit();

                productB.setStock(3);
                assertThrows(OptimisticLockException.class, emB::flush);
            } finally {
                try {
                    if (emA.getTransaction().isActive()) {
                        emA.getTransaction().rollback();
                    }
                } finally {
                    if (emB.getTransaction().isActive()) {
                        emB.getTransaction().rollback();
                    }
                }
            }
        }

        assertEquals(4, productRepository.findById(productId).orElseThrow().getStock());
    }

    @Test
    void shouldNotOversellProduct_whenTwoOrdersAreCreatedConcurrently() throws Exception {
        Long userAId = saveUser();
        Long userBId = saveUser();
        Long productId = saveProduct("Concurrent Order Laptop", "1000.00", 5);

        CountDownLatch readyGate = new CountDownLatch(2);
        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        int successfulOrders = 0;
        int rejectedOrders = 0;
        try {
            Future<OrderResponseDto> orderA = executor.submit(
                    () -> createConcurrentOrder(userAId, productId, readyGate, startGate)
            );
            Future<OrderResponseDto> orderB = executor.submit(
                    () -> createConcurrentOrder(userBId, productId, readyGate, startGate)
            );
            assertTrue(readyGate.await(10, TimeUnit.SECONDS), "Both workers must reach the start gate");
            startGate.countDown();

            for (Future<OrderResponseDto> order : List.of(orderA, orderB)) {
                try {
                    OrderResponseDto response = order.get(30, TimeUnit.SECONDS);
                    assertNotNull(response.getId());
                    successfulOrders++;
                } catch (ExecutionException failure) {
                    Throwable cause = failure.getCause();
                    if (!(cause instanceof InsufficientStockException
                            || cause instanceof OptimisticLockingFailureException
                            || cause instanceof OptimisticLockException)) {
                        throw failure;
                    }
                    rejectedOrders++;
                }
            }
        } finally {
            startGate.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "Order workers must terminate");
        }

        assertEquals(1, successfulOrders);
        assertEquals(1, rejectedOrders);
        assertEquals(1, productRepository.findById(productId).orElseThrow().getStock());
        assertEquals(1, orderRepository.findByUserId(userAId).size()
                + orderRepository.findByUserId(userBId).size());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void concurrentStatusUpdatesUseOneVersionAndRestoreStockAtMostOnce(boolean bothCancel) throws Exception {
        Long productId = saveProduct("Cancellation fixture", "100.00", 5);
        Long orderId = orderService.createOrder(orderRequest(item(productId, 2)), saveUser()).getId();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        CountDownLatch snapshotsLoaded = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        OrderStatus secondStatus = bothCancel ? OrderStatus.CANCELLED : OrderStatus.CONFIRMED;

        int staleUpdates = 0;
        OrderStatus committedStatus = null;
        try {
            var results = List.of(OrderStatus.CANCELLED, secondStatus).stream().map(target ->
                    executor.submit(() -> transaction.execute(ignored -> {
                        assertEquals(OrderStatus.CREATED, orderRepository.findById(orderId).orElseThrow().getStatus());
                        snapshotsLoaded.countDown();
                        try {
                            assertTrue(start.await(10, TimeUnit.SECONDS));
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError("Interrupted while waiting for both snapshots", interrupted);
                        }
                        return orderService.updateOrderStatus(orderId, status(target)).getStatus();
                    }))).toList();
            assertTrue(snapshotsLoaded.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (var result : results) {
                try {
                    OrderStatus updated = result.get(20, TimeUnit.SECONDS);
                    assertNull(committedStatus, "Only one stale-snapshot writer may commit");
                    committedStatus = updated;
                } catch (ExecutionException failure) {
                    assertInstanceOf(OptimisticLockingFailureException.class, failure.getCause());
                    staleUpdates++;
                }
            }
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }

        assertEquals(1, staleUpdates);
        assertNotNull(committedStatus);
        assertEquals(committedStatus, orderRepository.findById(orderId).orElseThrow().getStatus());
        assertEquals(committedStatus == OrderStatus.CANCELLED ? 5 : 3,
                productRepository.findById(productId).orElseThrow().getStock());
        if (committedStatus == OrderStatus.CANCELLED) {
            assertThrows(InvalidOrderStatusException.class,
                    () -> orderService.updateOrderStatus(orderId, status(OrderStatus.CANCELLED)));
            assertEquals(5, productRepository.findById(productId).orElseThrow().getStock());
        }
    }

    @Test
    void shippedOrderCannotBeCancelledAndDeliveredTransitionStillWorks() {
        Long productId = saveProduct("Shipped fixture", "100.00", 5);
        Long orderId = orderService.createOrder(orderRequest(item(productId, 2)), saveUser()).getId();
        orderService.updateOrderStatus(orderId, status(OrderStatus.CONFIRMED));
        orderService.updateOrderStatus(orderId, status(OrderStatus.SHIPPED));

        assertThrows(InvalidOrderStatusException.class,
                () -> orderService.updateOrderStatus(orderId, status(OrderStatus.CANCELLED)));
        assertEquals(OrderStatus.SHIPPED, orderRepository.findById(orderId).orElseThrow().getStatus());
        assertEquals(3, productRepository.findById(productId).orElseThrow().getStock());
        assertEquals(OrderStatus.DELIVERED,
                orderService.updateOrderStatus(orderId, status(OrderStatus.DELIVERED)).getStatus());
    }

    @Test
    void confirmedCancellationRollsBackEarlierRestorationWhenOtherStockWouldOverflow() {
        Long first = saveProduct("Safe stock", "100.00", 5);
        Long second = saveProduct("Full stock", "100.00", 5);
        Long orderId = orderService.createOrder(orderRequest(item(first, 2), item(second, 2)), saveUser()).getId();
        orderService.updateOrderStatus(orderId, status(OrderStatus.CONFIRMED));
        Product replenished = productRepository.findById(second).orElseThrow();
        replenished.setStock(Integer.MAX_VALUE);
        productRepository.saveAndFlush(replenished);

        assertThrows(OrderLimitExceededException.class,
                () -> orderService.updateOrderStatus(orderId, status(OrderStatus.CANCELLED)));
        assertEquals(OrderStatus.CONFIRMED, orderRepository.findById(orderId).orElseThrow().getStatus());
        assertEquals(3, productRepository.findById(first).orElseThrow().getStock());
        assertEquals(Integer.MAX_VALUE, productRepository.findById(second).orElseThrow().getStock());

        Product reduced = productRepository.findById(second).orElseThrow();
        reduced.setStock(3);
        productRepository.saveAndFlush(reduced);
        assertEquals(OrderStatus.CANCELLED,
                orderService.updateOrderStatus(orderId, status(OrderStatus.CANCELLED)).getStatus());
        assertEquals(5, productRepository.findById(first).orElseThrow().getStock());
        assertEquals(5, productRepository.findById(second).orElseThrow().getStock());
    }

    private OrderStatusUpdateRequestDto status(OrderStatus value) {
        OrderStatusUpdateRequestDto request = new OrderStatusUpdateRequestDto();
        request.setStatus(value);
        return request;
    }

    private OrderResponseDto createConcurrentOrder(
            Long userId, Long productId, CountDownLatch readyGate, CountDownLatch startGate
    ) throws InterruptedException {
        OrderRequestDto request = orderRequest(item(productId, 4));
        readyGate.countDown();
        assertTrue(startGate.await(10, TimeUnit.SECONDS), "Start gate must open");
        return orderService.createOrder(request, userId);
    }

    private Long saveUser() {
        user testUser = new user();
        testUser.setFirstName("Test");
        testUser.setLastName("User");
        testUser.setEmail(UUID.randomUUID() + "@example.test");
        testUser.setPassword("test-password");
        return userRepository.save(testUser).getId();
    }

    private Long saveProduct(String name, String price, int stock) {
        Category category = new Category();
        category.setName("Order integration fixtures");
        Product product = new Product();
        product.setCategory(categoryRepository.save(category));
        product.setName(name);
        product.setPrice(new BigDecimal(price));
        product.setStock(stock);
        return productRepository.save(product).getId();
    }

    private OrderItemRequestDto item(Long productId, int quantity) {
        OrderItemRequestDto item = new OrderItemRequestDto();
        item.setProductId(productId);
        item.setQuantity(quantity);
        return item;
    }

    private OrderRequestDto orderRequest(OrderItemRequestDto... items) {
        OrderRequestDto request = new OrderRequestDto();
        request.setItems(List.of(items));
        return request;
    }
}
