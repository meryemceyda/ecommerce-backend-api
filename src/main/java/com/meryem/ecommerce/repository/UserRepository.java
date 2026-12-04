package com.meryem.ecommerce.repository;

import com.meryem.ecommerce.entity.Role;
import com.meryem.ecommerce.entity.user;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends JpaRepository<user, Long> {

    boolean existsByEmail(String email);

    boolean existsByIdAndRole(Long id, Role role);

    Optional<user> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select account from user account where account.id = :id")
    Optional<user> findForUpdate(@Param("id") Long id);
}
