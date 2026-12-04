package com.meryem.ecommerce.service;

import com.meryem.ecommerce.dto.CartItemResponseDto;
import com.meryem.ecommerce.dto.CartResponseDto;
import com.meryem.ecommerce.dto.OrderItemRequestDto;
import com.meryem.ecommerce.dto.OrderRequestDto;
import com.meryem.ecommerce.dto.OrderResponseDto;
import com.meryem.ecommerce.entity.Cart;
import com.meryem.ecommerce.entity.CartItem;
import com.meryem.ecommerce.entity.Product;
import com.meryem.ecommerce.entity.user;
import com.meryem.ecommerce.exception.EmptyCartException;
import com.meryem.ecommerce.exception.InsufficientStockException;
import com.meryem.ecommerce.exception.InvalidRequestException;
import com.meryem.ecommerce.exception.ResourceNotFoundException;
import com.meryem.ecommerce.repository.CartItemRepository;
import com.meryem.ecommerce.repository.CartRepository;
import com.meryem.ecommerce.repository.ProductRepository;
import com.meryem.ecommerce.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@Transactional
public class CartService {

    private final CartRepository carts;
    private final CartItemRepository items;
    private final UserRepository users;
    private final ProductRepository products;
    private final OrderService orders;

    public CartService(CartRepository carts, CartItemRepository items, UserRepository users,
                       ProductRepository products, OrderService orders) {
        this.carts = carts;
        this.items = items;
        this.users = users;
        this.products = products;
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public CartResponseDto getCart(Long userId) {
        return carts.findByUserId(userId)
                .map(this::toResponse)
                .orElseGet(() -> new CartResponseDto(List.of(), BigDecimal.ZERO));
    }

    public CartResponseDto addItem(Long userId, Long productId, int quantity) {
        requirePositiveQuantity(quantity);
        user owner = lockOwner(userId);
        Product product = products.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + productId));
        Cart cart = carts.findByUserId(userId).orElseGet(() -> createCart(owner));
        CartItem item = items.findByCartIdAndProductId(cart.getId(), productId).orElseGet(() -> {
            CartItem newItem = new CartItem();
            newItem.setCart(cart);
            newItem.setProduct(product);
            return newItem;
        });

        long newQuantity = (long) item.getQuantity() + quantity;
        checkStock(product, newQuantity);
        item.setQuantity((int) newQuantity);
        items.save(item);
        return toResponse(cart);
    }

    public CartResponseDto updateItem(Long userId, Long productId, int quantity) {
        requirePositiveQuantity(quantity);
        lockOwner(userId);
        Cart cart = carts.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Cart item not found"));
        CartItem item = items.findByCartIdAndProductId(cart.getId(), productId)
                .orElseThrow(() -> new ResourceNotFoundException("Cart item not found"));
        checkStock(item.getProduct(), quantity);
        item.setQuantity(quantity);
        return toResponse(cart);
    }

    public void removeItem(Long userId, Long productId) {
        lockOwner(userId);
        carts.findByUserId(userId)
                .flatMap(cart -> items.findByCartIdAndProductId(cart.getId(), productId))
                .ifPresent(items::delete);
    }

    public void clear(Long userId) {
        lockOwner(userId);
        carts.findByUserId(userId).ifPresent(cart -> items.deleteAllByCartId(cart.getId()));
    }

    public OrderResponseDto checkout(Long userId) {
        lockOwner(userId);
        List<CartItem> cartItems = carts.findByUserId(userId)
                .map(cart -> items.findAllByCartIdOrderById(cart.getId()))
                .orElseGet(List::of);
        if (cartItems.isEmpty()) {
            throw new EmptyCartException("Cart is empty");
        }

        OrderRequestDto request = new OrderRequestDto();
        request.setItems(cartItems.stream().map(this::toOrderItem).toList());
        OrderResponseDto order = orders.createOrder(request, userId);
        items.deleteAll(cartItems);
        return order;
    }

    private user lockOwner(Long userId) {
        // A stable row exists even before the first cart is created.
        return users.findForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private Cart createCart(user owner) {
        Cart cart = new Cart();
        cart.setUser(owner);
        return carts.save(cart);
    }

    private void requirePositiveQuantity(int quantity) {
        if (quantity <= 0) {
            throw new InvalidRequestException("Quantity must be greater than zero");
        }
    }

    private void checkStock(Product product, long quantity) {
        if (quantity > product.getStock()) {
            throw new InsufficientStockException("Insufficient stock for product id: " + product.getId());
        }
    }

    private CartResponseDto toResponse(Cart cart) {
        List<CartItemResponseDto> lines = items.findAllByCartIdOrderById(cart.getId()).stream()
                .map(item -> {
                    Product product = item.getProduct();
                    BigDecimal lineTotal = product.getPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
                    return new CartItemResponseDto(product.getId(), product.getName(), item.getQuantity(),
                            product.getPrice(), lineTotal);
                })
                .toList();
        BigDecimal totalPrice = lines.stream().map(CartItemResponseDto::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartResponseDto(lines, totalPrice);
    }

    private OrderItemRequestDto toOrderItem(CartItem item) {
        OrderItemRequestDto request = new OrderItemRequestDto();
        request.setProductId(item.getProduct().getId());
        request.setQuantity(item.getQuantity());
        return request;
    }
}
