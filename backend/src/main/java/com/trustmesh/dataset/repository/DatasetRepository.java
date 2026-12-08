package com.trustmesh.dataset.repository;

import com.trustmesh.dataset.entity.Dataset;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DatasetRepository extends JpaRepository<Dataset, Long> {

    Optional<Dataset> findByOrgIdAndNameIgnoreCase(Long orgId, String name);

    Optional<Dataset> findByIdAndOrgId(Long id, Long orgId);

    List<Dataset> findByOrgIdOrderByUpdatedAtDesc(Long orgId);
}
