package com.trustmesh.inference.repository;

import com.trustmesh.inference.entity.InferenceLog;
import com.trustmesh.inference.entity.VerificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InferenceLogRepository extends JpaRepository<InferenceLog, Long> {

    List<InferenceLog> findByOrgIdOrderByTimestampDesc(Long orgId);

    Optional<InferenceLog> findByIdAndOrgId(Long id, Long orgId);

    List<InferenceLog> findByOrgIdAndVerificationStatusOrderByTimestampDesc(
            Long orgId,
            VerificationStatus verificationStatus
    );

    List<InferenceLog> findTop30ByOrgIdAndModelVersionIdAndVerificationStatusOrderByTimestampDesc(
            Long orgId,
            Long modelVersionId,
            VerificationStatus verificationStatus
    );

    List<InferenceLog> findByOrgIdAndModelVersionIdOrderByTimestampDesc(
            Long orgId,
            Long modelVersionId
    );

    long countByOrgId(Long orgId);

    long countByOrgIdAndVerificationStatus(Long orgId, VerificationStatus verificationStatus);
}
