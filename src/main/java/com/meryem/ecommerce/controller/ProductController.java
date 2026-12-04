package com.meryem.ecommerce.controller;

import com.meryem.ecommerce.dto.PageResponse;
import com.meryem.ecommerce.dto.ProductRequestDto;
import com.meryem.ecommerce.dto.ProductResponseDto;
import com.meryem.ecommerce.exception.InvalidRequestException;
import com.meryem.ecommerce.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;

@RestController
@RequestMapping("/products")
@Tag(
        name = "Products",
        description = "Product management endpoints"
)
public class ProductController {

    private static final Set<String> SORT_FIELDS = Set.of("id", "name", "price", "stock");

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    @Operation(summary = "List products", description = "Zero-based pagination. Sort syntax: field,asc or field,desc.")
    public PageResponse<ProductResponseDto> getAllProducts(
            @RequestParam(defaultValue = Paging.DEFAULT_PAGE) int page,
            @RequestParam(defaultValue = Paging.DEFAULT_SIZE) int size,
            @RequestParam(defaultValue = "id,asc") String sort,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice) {
        return PageResponse.from(productService.findProducts(keyword, categoryId, minPrice, maxPrice,
                Paging.request(page, size, productSort(sort))));
    }

    private Sort productSort(String value) {
        String[] parts = value.split(",", -1);
        String direction = parts.length == 1 ? "asc" : parts[1].toLowerCase(Locale.ROOT);
        if (parts.length > 2 || !SORT_FIELDS.contains(parts[0])
                || !("asc".equals(direction) || "desc".equals(direction))) {
            throw new InvalidRequestException("sort", "Use id, name, price or stock with asc or desc");
        }
        Sort order = Sort.by(Sort.Direction.fromString(direction), parts[0]);
        return "id".equals(parts[0]) ? order : order.and(Paging.ID_ASC);
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get product by id",
            description = "Returns the product with the specified id."
    )
    public ResponseEntity<ProductResponseDto> getProductById(
            @PathVariable Long id
    ) {

        return ResponseEntity.ok(
                productService.getProductById(id)
        );
    }

    @PostMapping
    @Operation(
            summary = "Create product",
            description = "Creates a new product in the specified category."
    )
    public ResponseEntity<ProductResponseDto> createProduct(
            @Valid @RequestBody ProductRequestDto dto
    ) {

        ProductResponseDto response =
                productService.createProduct(dto);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @PutMapping("/{id}")
    @Operation(
            summary = "Update product",
            description = "Updates an existing product."
    )
    public ResponseEntity<ProductResponseDto> updateProduct(
            @PathVariable Long id,
            @Valid @RequestBody ProductRequestDto dto
    ) {

        return ResponseEntity.ok(
                productService.updateProduct(id, dto)
        );
    }

    @DeleteMapping("/{id}")
    @Operation(
            summary = "Delete product",
            description = "Deletes the product with the specified id."
    )
    public ResponseEntity<Void> deleteProduct(
            @PathVariable Long id
    ) {

        productService.deleteProduct(id);

        return ResponseEntity.noContent().build();
    }
}