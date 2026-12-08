package com.trustmesh.dataset.repository;

import com.trustmesh.dataset.entity.DatasetAsset;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DatasetAssetRepository extends JpaRepository<DatasetAsset, Long> {

    List<DatasetAsset> findByDatasetVersionId(Long datasetVersionId);
}
