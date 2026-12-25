package com.trustmesh.provenance.repository;

import com.trustmesh.provenance.entity.IncidentStatus;
import com.trustmesh.provenance.entity.SecurityIncident;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SecurityIncidentRepository extends JpaRepository<SecurityIncident, Long> {

    List<SecurityIncident> findByOrgIdOrderByTimestampDesc(Long orgId);

    List<SecurityIncident> findTop20ByOrgIdOrderByTimestampDesc(Long orgId);

    Optional<SecurityIncident> findByIdAndOrgId(Long id, Long orgId);

    Optional<SecurityIncident> findFirstByOrgIdAndTargetEntityTypeAndTargetEntityIdAndMismatchFingerprintAndStatusNot(
            Long orgId,
            String targetEntityType,
            Long targetEntityId,
            String mismatchFingerprint,
            IncidentStatus status
    );

    long countByOrgIdAndIncidentTypeAndResolvedFalse(Long orgId, String incidentType);

    long countByOrgIdAndStatusNot(Long orgId, IncidentStatus status);

    List<SecurityIncident> findByOrgIdAndStatusNot(Long orgId, IncidentStatus status);
}
