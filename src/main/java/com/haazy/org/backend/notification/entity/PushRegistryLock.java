package com.haazy.org.backend.notification.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "push_registry_lock")
public class PushRegistryLock {
    @Id private Long id;
}
