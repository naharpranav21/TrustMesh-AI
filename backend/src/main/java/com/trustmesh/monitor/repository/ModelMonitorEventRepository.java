package com.trustmesh.monitor.repository;

import com.trustmesh.monitor.entity.ModelMonitorEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ModelMonitorEventRepository extends JpaRepository<ModelMonitorEvent, Long> {

    List<ModelMonitorEvent> findTop50ByOrgIdOrderByDetectedAtDesc(Long orgId);

    List<ModelMonitorEvent> findByOrgIdAndMonitorIdOrderByDetectedAtDesc(Long orgId, Long monitorId);
}
