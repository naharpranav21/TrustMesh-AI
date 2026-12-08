package com.trustmesh.dataset.repository;

import com.trustmesh.dataset.entity.DatasetVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DatasetVersionRepository extends JpaRepository<DatasetVersion, Long> {

    List<DatasetVersion> findByDatasetIdOrderByVersionNumberDesc(Long datasetId);

    Optional<DatasetVersion> findTopByDatasetIdOrderByVersionNumberDesc(Long datasetId);

    Optional<DatasetVersion> findByDatasetNameIgnoreCaseAndVersionTagIgnoreCase(String datasetName, String versionTag);
}
