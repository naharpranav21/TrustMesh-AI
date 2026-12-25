package com.trustmesh.dataset.repository;

import com.trustmesh.dataset.entity.DatasetVerificationRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DatasetVerificationRecordRepository extends JpaRepository<DatasetVerificationRecord, Long> {

    List<DatasetVerificationRecord> findByOrgIdAndDatasetIdOrderByVerifiedAtDesc(Long orgId, Long datasetId);

    long countByOrgId(Long orgId);
}
