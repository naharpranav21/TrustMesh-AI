package com.trustmesh.model.repository;

import com.trustmesh.model.entity.AiModel;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AiModelRepository extends JpaRepository<AiModel, Long> {

    Optional<AiModel> findByOrgIdAndModelNameIgnoreCase(Long orgId, String modelName);
}
