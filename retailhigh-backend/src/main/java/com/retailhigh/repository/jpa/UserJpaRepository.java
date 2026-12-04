package com.retailhigh.repository.jpa;

import com.retailhigh.entity.UserEntity;
import com.retailhigh.entity.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserJpaRepository extends JpaRepository<UserEntity, UUID> {

    Optional<UserEntity> findByEmailIgnoreCase(String email);

    boolean existsByRole(UserRole role);
}
