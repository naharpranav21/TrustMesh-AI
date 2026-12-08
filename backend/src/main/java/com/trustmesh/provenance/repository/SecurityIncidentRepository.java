package com.trustmesh.provenance.repository;

import com.trustmesh.provenance.entity.SecurityIncident;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SecurityIncidentRepository extends JpaRepository<SecurityIncident, Long> {

    List<SecurityIncident> findByOrgIdOrderByTimestampDesc(Long orgId);

    List<SecurityIncident> findTop20ByOrgIdOrderByTimestampDesc(Long orgId);

    long countByOrgIdAndIncidentTypeAndResolvedFalse(Long orgId, String incidentType);
}
