package com.trustmesh.model.repository;

import com.trustmesh.model.entity.ModelVerificationRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ModelVerificationRecordRepository extends JpaRepository<ModelVerificationRecord, Long> {

    List<ModelVerificationRecord> findByOrgIdAndModelVersionIdOrderByVerificationTimestampDesc(
            Long orgId,
            Long modelVersionId
    );

    List<ModelVerificationRecord> findByOrgIdOrderByVerificationTimestampDesc(Long orgId);

    long countByOrgId(Long orgId);
}
