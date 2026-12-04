package com.meryem.ecommerce.service;

import com.meryem.ecommerce.dto.ProductRequestDto;
import com.meryem.ecommerce.dto.ProductResponseDto;
import com.meryem.ecommerce.entity.Category;
import com.meryem.ecommerce.entity.Product;
import com.meryem.ecommerce.exception.InvalidRequestException;
import com.meryem.ecommerce.exception.ResourceNotFoundException;
import com.meryem.ecommerce.repository.CategoryRepository;
import com.meryem.ecommerce.repository.ProductRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Service
public class ProductService {

    private static final BigDecimal PRICE_LIMIT = new BigDecimal("100000000000000000");

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    public ProductService(
            ProductRepository productRepository,
            CategoryRepository categoryRepository
    ) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
    }

    @Transactional(readOnly = true)
    public Page<ProductResponseDto> findProducts(String keyword, Long categoryId, BigDecimal minPrice,
                                                 BigDecimal maxPrice, Pageable pageable) {
        String term = keyword == null ? "" : keyword.strip();
        if (term.length() > 100) {
            throw new InvalidRequestException("keyword", "Keyword cannot exceed 100 characters");
        }
        if (categoryId != null && categoryId <= 0) {
            throw new InvalidRequestException("categoryId", "Category id must be positive");
        }
        validatePrice("minPrice", minPrice);
        validatePrice("maxPrice", maxPrice);
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new InvalidRequestException("maxPrice", "Maximum price must be at least the minimum price");
        }

        String pattern = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        Specification<Product> filters = (product, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!term.isEmpty()) {
                predicates.add(cb.like(cb.lower(product.get("name")), cb.lower(cb.literal(pattern)), '!'));
            }
            if (categoryId != null) {
                predicates.add(cb.equal(product.get("category").get("id"), categoryId));
            }
            if (minPrice != null) {
                predicates.add(cb.greaterThanOrEqualTo(product.get("price"), minPrice));
            }
            if (maxPrice != null) {
                predicates.add(cb.lessThanOrEqualTo(product.get("price"), maxPrice));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return productRepository.findAll(filters, pageable).map(this::mapToResponseDto);
    }

    private void validatePrice(String field, BigDecimal value) {
        if (value != null && (value.signum() < 0 || value.scale() > 2 || value.compareTo(PRICE_LIMIT) >= 0)) {
            throw new InvalidRequestException(field, "Price must be nonnegative with at most 17 integer and 2 fractional digits");
        }
    }

    @Transactional(readOnly = true)
    public ProductResponseDto getProductById(Long id) {

        Product product = productRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        return mapToResponseDto(product);
    }

    @Transactional
    public ProductResponseDto createProduct(
            ProductRequestDto productRequestDto
    ) {

        Category category = categoryRepository
                .findById(productRequestDto.getCategoryId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Category not found with id: "
                                        + productRequestDto.getCategoryId()
                        )
                );

        Product product = new Product();

        product.setName(productRequestDto.getName());
        product.setDescription(productRequestDto.getDescription());
        product.setPrice(productRequestDto.getPrice());
        product.setStock(productRequestDto.getStock());
        product.setCategory(category);

        Product savedProduct = productRepository.save(product);

        return mapToResponseDto(savedProduct);
    }

    @Transactional
    public ProductResponseDto updateProduct(
            Long id,
            ProductRequestDto productRequestDto
    ) {

        Product product = productRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        Category category = categoryRepository
                .findById(productRequestDto.getCategoryId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Category not found with id: "
                                        + productRequestDto.getCategoryId()
                        )
                );

        product.setName(productRequestDto.getName());
        product.setDescription(productRequestDto.getDescription());
        product.setPrice(productRequestDto.getPrice());
        product.setStock(productRequestDto.getStock());
        product.setCategory(category);

        Product updatedProduct = productRepository.save(product);

        return mapToResponseDto(updatedProduct);
    }

    @Transactional
    public void deleteProduct(Long id) {

        Product product = productRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + id
                        )
                );

        productRepository.delete(product);
    }

    private ProductResponseDto mapToResponseDto(Product product) {

        ProductResponseDto responseDto = new ProductResponseDto();

        responseDto.setId(product.getId());
        responseDto.setName(product.getName());
        responseDto.setDescription(product.getDescription());
        responseDto.setPrice(product.getPrice());
        responseDto.setStock(product.getStock());

        if (product.getCategory() != null) {
            responseDto.setCategoryId(
                    product.getCategory().getId()
            );

            responseDto.setCategoryName(
                    product.getCategory().getName()
            );
        }

        return responseDto;
    }
}
