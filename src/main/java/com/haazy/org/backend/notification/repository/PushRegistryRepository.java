package com.haazy.org.backend.notification.repository;

import com.haazy.org.backend.notification.entity.PushRegistryLock;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;

public interface PushRegistryRepository extends JpaRepository<PushRegistryLock, Long> {
    @Modifying
    @Query(value = "INSERT IGNORE INTO push_registry_lock(id) VALUES (1)", nativeQuery = true)
    void initialize();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from PushRegistryLock r where r.id=1")
    PushRegistryLock acquire();
}
