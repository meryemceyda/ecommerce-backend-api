package com.meryem.ecommerce.repository;

import com.meryem.ecommerce.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    long countByUserId(Long userId);

    @Query("select o.id from Order o")
    Page<Long> findOrderIds(Pageable pageable);

    @Query("select o.id from Order o where o.user.id = :userId")
    Page<Long> findOrderIdsByUserId(@Param("userId") Long userId, Pageable pageable);

    // Fetch lines only after selecting the requested page of ids.
    @EntityGraph(attributePaths = {"user", "items", "items.product"})
    @Query("select distinct o from Order o where o.id in :ids")
    List<Order> findForResponseByIds(@Param("ids") Collection<Long> ids);

    @EntityGraph(attributePaths = {"user", "items", "items.product"})
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findForResponseById(@Param("id") Long id);
}
