package com.haazy.org.backend.notification.repository;

import com.haazy.org.backend.notification.entity.PushDevice;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.*;

public interface PushDeviceRepository extends JpaRepository<PushDevice, Long> {
    Optional<PushDevice> findByInstallationId(String installation);

    Optional<PushDevice> findByTokenHash(String hash);

    long countByUser_Id(Long user);

    List<PushDevice> findByUser_IdOrderByUpdatedAtDescIdDesc(Long user);

    @Modifying
    @Query(
            "update PushDevice d set"
                + " d.token=null,d.tokenHash=null,d.bindingVersion=d.bindingVersion+1,d.rowVersion=d.rowVersion+1"
                + " where d.id=:id and d.bindingVersion=:version and d.tokenHash=:hash")
    int invalidate(
            @Param("id") Long id, @Param("version") long version, @Param("hash") String hash);

    @Modifying
    @Query("delete from PushDevice d where d.updatedAt < :cutoff")
    int deleteStale(@Param("cutoff") Instant cutoff);
}
