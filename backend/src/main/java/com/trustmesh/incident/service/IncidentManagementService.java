package com.trustmesh.incident.service;

import com.trustmesh.auth.entity.Role;
import com.trustmesh.auth.security.AuthenticatedUser;
import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.dataset.repository.DatasetRepository;
import com.trustmesh.incident.dto.IncidentResponse;
import com.trustmesh.incident.dto.UpdateIncidentStatusRequest;
import com.trustmesh.model.repository.ModelVersionRepository;
import com.trustmesh.provenance.entity.IncidentStatus;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class IncidentManagementService {

    private final SecurityIncidentRepository incidentRepository;
    private final ModelVersionRepository modelVersionRepository;
    private final DatasetRepository datasetRepository;

    @Transactional(readOnly = true)
    public List<IncidentResponse> listIncidents(
            String statusFilter,
            String categoryFilter,
            String severityFilter,
            String searchQuery
    ) {
        Long orgId = TenantContext.requireOrgId();
        List<SecurityIncident> all = incidentRepository.findByOrgIdOrderByTimestampDesc(orgId);

        String normStatus = normalizeFilter(statusFilter);
        String normCategory = normalizeFilter(categoryFilter);
        String normSeverity = normalizeFilter(severityFilter);
        String normQuery = (searchQuery != null && !searchQuery.isBlank())
                ? searchQuery.trim().toLowerCase(Locale.ROOT)
                : null;

        return all.stream()
                .map(inc -> toResponse(orgId, inc))
                .filter(item -> normStatus == null || normStatus.equalsIgnoreCase(item.status()))
                .filter(item -> normCategory == null || normCategory.equalsIgnoreCase(item.category()))
                .filter(item -> normSeverity == null || normSeverity.equalsIgnoreCase(item.severity()))
                .filter(item -> normQuery == null || matchesQuery(item, normQuery))
                .toList();
    }

    @Transactional(readOnly = true)
    public IncidentResponse getIncident(Long incidentId) {
        Long orgId = TenantContext.requireOrgId();
        SecurityIncident incident = incidentRepository.findByIdAndOrgId(incidentId, orgId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Incident not found: " + incidentId
                ));
        return toResponse(orgId, incident);
    }

    @Transactional
    public IncidentResponse updateStatus(Long incidentId, UpdateIncidentStatusRequest request) {
        TenantContext.requireRole(Role.ORG_ADMIN, Role.SECURITY_APPROVER);
        AuthenticatedUser actor = TenantContext.require();

        if (request == null || request.status() == null || request.status().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status is required (OPEN, INVESTIGATING, RESOLVED)");
        }

        IncidentStatus targetStatus;
        try {
            targetStatus = IncidentStatus.valueOf(request.status().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported incident status: " + request.status() + ". Allowed: OPEN, INVESTIGATING, RESOLVED"
            );
        }

        SecurityIncident incident = incidentRepository.findByIdAndOrgId(incidentId, actor.orgId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Incident not found: " + incidentId
                ));

        incident.setStatus(targetStatus);
        if (targetStatus == IncidentStatus.RESOLVED) {
            incident.setResolved(true);
            incident.setResolutionTimestamp(Instant.now());
            incident.setResolvedBy(actor.email());
        } else {
            incident.setResolved(false);
            incident.setResolutionTimestamp(null);
            incident.setResolvedBy(null);
        }

        if (request.notes() != null && !request.notes().isBlank()) {
            String trimmedNotes = request.notes().trim();
            incident.setResolutionNotes(trimmedNotes.length() > 1000 ? trimmedNotes.substring(0, 1000) : trimmedNotes);
        }

        SecurityIncident saved = incidentRepository.save(incident);
        return toResponse(actor.orgId(), saved);
    }

    private IncidentResponse toResponse(Long orgId, SecurityIncident inc) {
        String entityName = resolveEntityName(orgId, inc.getTargetEntityType(), inc.getTargetEntityId());
        String statusStr = inc.getStatus() != null
                ? inc.getStatus().name()
                : (inc.isResolved() ? IncidentStatus.RESOLVED.name() : IncidentStatus.OPEN.name());
        String recAction = (inc.getRecommendedAction() != null && !inc.getRecommendedAction().isBlank())
                ? inc.getRecommendedAction()
                : "Audit event details and verify affected pipeline artifacts.";

        return new IncidentResponse(
                inc.getId(),
                inc.getIncidentType(),
                inc.getSeverity(),
                inc.getTargetEntityType(),
                inc.getTargetEntityId(),
                entityName,
                inc.getTimestamp(),
                inc.getTitle(),
                inc.getDescription(),
                recAction,
                statusStr,
                inc.getResolutionTimestamp(),
                inc.getResolvedBy(),
                inc.getResolutionNotes(),
                inc.getActor(),
                inc.isResolved(),
                inc.getDatasetName(),
                inc.getDatasetVersion(),
                inc.getExpectedMerkleRoot(),
                inc.getObservedMerkleRoot(),
                inc.getAffectedFilenames(),
                inc.getExpectedSha256List(),
                inc.getObservedSha256List(),
                inc.getModifiedCount(),
                inc.getAddedCount(),
                inc.getDeletedCount(),
                inc.getRenamedCount()
        );
    }

    private String resolveEntityName(Long orgId, String type, Long entityId) {
        if (entityId == null || entityId <= 0 || type == null) {
            return type != null ? type : "SYSTEM";
        }
        if ("MODEL_VERSION".equalsIgnoreCase(type)) {
            return modelVersionRepository.findByIdAndOrgId(entityId, orgId)
                    .map(m -> m.getModelName() + " (" + m.getVersionTag() + ")")
                    .orElse("Model #" + entityId);
        }
        if ("DATASET".equalsIgnoreCase(type)) {
            return datasetRepository.findByIdAndOrgId(entityId, orgId)
                    .map(d -> d.getName())
                    .orElse("Dataset #" + entityId);
        }
        return type + " #" + entityId;
    }

    private boolean matchesQuery(IncidentResponse item, String query) {
        return contains(item.title(), query)
                || contains(item.reason(), query)
                || contains(item.affectedEntityName(), query)
                || contains(item.category(), query)
                || contains(item.actor(), query)
                || contains(item.recommendedAction(), query)
                || String.valueOf(item.id()).equals(query);
    }

    private boolean contains(String text, String query) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(query);
    }

    private String normalizeFilter(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        return raw.trim();
    }
}
