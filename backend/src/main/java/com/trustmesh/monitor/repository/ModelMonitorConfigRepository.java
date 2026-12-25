package com.trustmesh.monitor.repository;

import com.trustmesh.monitor.entity.ModelMonitorConfig;
import com.trustmesh.monitor.entity.MonitorStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ModelMonitorConfigRepository extends JpaRepository<ModelMonitorConfig, Long> {

    List<ModelMonitorConfig> findByOrgIdOrderByUpdatedAtDesc(Long orgId);

    Optional<ModelMonitorConfig> findByIdAndOrgId(Long id, Long orgId);

    long countByOrgIdAndStatus(Long orgId, MonitorStatus status);

    Optional<ModelMonitorConfig> findByOrgIdAndModelVersionIdAndDirectoryPath(
            Long orgId,
            Long modelVersionId,
            String directoryPath
    );
}
