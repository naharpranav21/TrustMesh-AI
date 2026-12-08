package com.trustmesh.model.repository;

import com.trustmesh.model.entity.ApprovalStatus;
import com.trustmesh.model.entity.ModelVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ModelVersionRepository extends JpaRepository<ModelVersion, Long> {

    List<ModelVersion> findByOrgIdOrderByCreatedAtDesc(Long orgId);

    Optional<ModelVersion> findByIdAndOrgId(Long id, Long orgId);

    Optional<ModelVersion> findByOrgIdAndModelNameIgnoreCaseAndVersionTagIgnoreCase(
            Long orgId,
            String modelName,
            String versionTag
    );

    long countByOrgIdAndApprovalStatus(Long orgId, ApprovalStatus approvalStatus);
}
