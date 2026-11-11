package com.haazy.org.backend.errand.repository;

import com.haazy.org.backend.errand.entity.ErrandOperationKey;
import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.Operation;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ErrandOperationKeyRepository extends JpaRepository<ErrandOperationKey,Long> {
    Optional<ErrandOperationKey> findByErrand_IdAndActorIdAndOperationAndRequestKey(Long errandId,Long actorId,Operation operation,String key);
}
