package com.trustmesh.inference.repository;

import com.trustmesh.inference.entity.ModelDriftBaseline;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ModelDriftBaselineRepository extends JpaRepository<ModelDriftBaseline, Long> {

    Optional<ModelDriftBaseline> findByOrgIdAndModelVersionId(Long orgId, Long modelVersionId);

    List<ModelDriftBaseline> findByOrgIdOrderByUpdatedAtDesc(Long orgId);
}
