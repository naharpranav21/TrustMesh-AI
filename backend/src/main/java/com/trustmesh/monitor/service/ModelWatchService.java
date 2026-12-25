package com.trustmesh.monitor.service;

import com.trustmesh.auth.entity.Role;
import com.trustmesh.auth.security.AuthenticatedUser;
import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.crypto.CryptoUtils;
import com.trustmesh.model.dto.ModelIntegrityResponse;
import com.trustmesh.model.entity.ApprovalStatus;
import com.trustmesh.model.entity.ModelVerificationRecord;
import com.trustmesh.model.entity.ModelVersion;
import com.trustmesh.model.repository.ModelVerificationRecordRepository;
import com.trustmesh.model.repository.ModelVersionRepository;
import com.trustmesh.model.service.ModelIntegrityService;
import com.trustmesh.monitor.dto.MonitorEventResponse;
import com.trustmesh.monitor.dto.MonitorStatusResponse;
import com.trustmesh.monitor.dto.StartMonitorRequest;
import com.trustmesh.monitor.entity.ModelMonitorConfig;
import com.trustmesh.monitor.entity.ModelMonitorEvent;
import com.trustmesh.monitor.entity.MonitorStatus;
import com.trustmesh.monitor.repository.ModelMonitorConfigRepository;
import com.trustmesh.monitor.repository.ModelMonitorEventRepository;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class ModelWatchService {

    private static final long DEDUPLICATE_WINDOW_MS = 12000L;
    private static final String MISSING_FILE_SENTINEL = "0000000000000000000000000000000000000000000000000000000000000000";

    private final ModelMonitorConfigRepository monitorConfigRepository;
    private final ModelMonitorEventRepository monitorEventRepository;
    private final ModelVersionRepository modelVersionRepository;
    private final ModelVerificationRecordRepository verificationRecordRepository;
    private final SecurityIncidentRepository securityIncidentRepository;
    private final ModelIntegrityService modelIntegrityService;
    private final MonitorEventStreamService eventStreamService;

    @Value("${trustmesh.monitor.allowed-roots:./monitored-models,../monitored-models,./test-samples/models,../test-samples/models}")
    private String allowedRootsProperty;

    private final Map<Long, ActiveMonitorHandle> activeHandles = new ConcurrentHashMap<>();
    private final ExecutorService watcherPool = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "trustmesh-watch-service");
        thread.setDaemon(true);
        return thread;
    });

    public List<String> listAllowedRoots() {
        TenantContext.require();
        return resolveAllowedRoots().stream().map(Path::toString).toList();
    }

    public List<MonitorStatusResponse> listMonitors() {
        Long orgId = TenantContext.requireOrgId();
        return monitorConfigRepository.findByOrgIdOrderByUpdatedAtDesc(orgId).stream()
                .map(this::toStatusResponse)
                .toList();
    }

    public List<MonitorEventResponse> listOrgHistory() {
        Long orgId = TenantContext.requireOrgId();
        return monitorEventRepository.findTop50ByOrgIdOrderByDetectedAtDesc(orgId).stream()
                .map(this::toEventResponse)
                .toList();
    }

    public List<MonitorEventResponse> listMonitorHistory(Long monitorId) {
        Long orgId = TenantContext.requireOrgId();
        monitorConfigRepository.findByIdAndOrgId(monitorId, orgId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Monitor not found: " + monitorId));
        return monitorEventRepository.findByOrgIdAndMonitorIdOrderByDetectedAtDesc(orgId, monitorId).stream()
                .map(this::toEventResponse)
                .toList();
    }

    public MonitorStatusResponse startMonitor(StartMonitorRequest request) {
        TenantContext.requireRole(Role.ORG_ADMIN, Role.SECURITY_APPROVER);
        AuthenticatedUser actor = TenantContext.require();

        if (request == null || request.modelVersionId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "modelVersionId is required");
        }
        if (request.directoryPath() == null || request.directoryPath().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "directoryPath is required");
        }

        ModelVersion baseline = modelVersionRepository.findByIdAndOrgId(request.modelVersionId(), actor.orgId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Model version not found: " + request.modelVersionId()
                ));

        if (baseline.getApprovalStatus() != ApprovalStatus.APPROVED) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Only an APPROVED model can be configured as a monitoring baseline (current status: "
                            + baseline.getApprovalStatus() + ")"
            );
        }

        Path validatedDir = validateAndResolveDirectory(request.directoryPath());
        String targetFileName = sanitizeFileName(request.targetFileName());
        Instant now = Instant.now();

        ModelMonitorConfig config = monitorConfigRepository
                .findByOrgIdAndModelVersionIdAndDirectoryPath(actor.orgId(), baseline.getId(), validatedDir.toString())
                .orElseGet(() -> ModelMonitorConfig.builder()
                        .orgId(actor.orgId())
                        .modelVersionId(baseline.getId())
                        .modelName(baseline.getModelName())
                        .versionTag(baseline.getVersionTag())
                        .directoryPath(validatedDir.toString())
                        .targetFileName(targetFileName)
                        .createdBy(actor.email())
                        .createdByUserId(actor.userId())
                        .createdAt(now)
                        .updatedAt(now)
                        .build());

        config.setTargetFileName(targetFileName);
        config.setStatus(MonitorStatus.RUNNING);
        config.setLastEventSummary("WatchService active on " + validatedDir + " (target: " + targetFileName + ")");
        config.setUpdatedAt(now);
        config = monitorConfigRepository.save(config);

        stopHandleIfActive(config.getId());
        launchWatchThread(config, validatedDir, actor.userId(), actor.email());
        runInitialBaselineScan(config, validatedDir, actor.userId(), actor.email());

        ModelMonitorConfig refreshed = monitorConfigRepository.findById(config.getId()).orElse(config);
        MonitorStatusResponse response = toStatusResponse(refreshed);
        eventStreamService.publish(actor.orgId(), "monitor-status", response);
        return response;
    }

    public MonitorStatusResponse stopMonitor(Long monitorId) {
        TenantContext.requireRole(Role.ORG_ADMIN, Role.SECURITY_APPROVER);
        AuthenticatedUser actor = TenantContext.require();

        ModelMonitorConfig config = monitorConfigRepository.findByIdAndOrgId(monitorId, actor.orgId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Monitor not found: " + monitorId));

        stopHandleIfActive(monitorId);
        Instant now = Instant.now();
        config.setStatus(MonitorStatus.STOPPED);
        config.setLastEventSummary("Monitoring stopped by " + actor.email());
        config.setUpdatedAt(now);
        ModelMonitorConfig saved = monitorConfigRepository.save(config);

        recordSystemEvent(saved, "MONITOR_STOPPED", null, true, null, "Stopped by " + actor.email());
        MonitorStatusResponse response = toStatusResponse(saved);
        eventStreamService.publish(actor.orgId(), "monitor-status", response);
        return response;
    }

    public MonitorStatusResponse restartMonitor(Long monitorId) {
        TenantContext.requireRole(Role.ORG_ADMIN, Role.SECURITY_APPROVER);
        AuthenticatedUser actor = TenantContext.require();

        ModelMonitorConfig config = monitorConfigRepository.findByIdAndOrgId(monitorId, actor.orgId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Monitor not found: " + monitorId));

        stopHandleIfActive(monitorId);
        Path validatedDir = validateAndResolveDirectory(config.getDirectoryPath());
        Instant now = Instant.now();
        config.setStatus(MonitorStatus.RUNNING);
        config.setLastEventSummary("Monitoring restarted by " + actor.email());
        config.setUpdatedAt(now);
        config = monitorConfigRepository.save(config);

        launchWatchThread(config, validatedDir, actor.userId(), actor.email());
        runInitialBaselineScan(config, validatedDir, actor.userId(), actor.email());

        ModelMonitorConfig refreshed = monitorConfigRepository.findById(config.getId()).orElse(config);
        MonitorStatusResponse response = toStatusResponse(refreshed);
        eventStreamService.publish(actor.orgId(), "monitor-status", response);
        return response;
    }

    @PreDestroy
    public void shutdownAllMonitors() {
        for (Long id : new ArrayList<>(activeHandles.keySet())) {
            stopHandleIfActive(id);
        }
        watcherPool.shutdownNow();
    }

    private void launchWatchThread(ModelMonitorConfig config, Path directory, Long actorUserId, String actorEmail) {
        try {
            WatchService watchService = FileSystems.getDefault().newWatchService();
            directory.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.ENTRY_DELETE
            );
            ActiveMonitorHandle handle = new ActiveMonitorHandle(watchService);
            activeHandles.put(config.getId(), handle);

            watcherPool.submit(() -> runWatchLoop(config.getId(), config.getOrgId(), directory, actorUserId, actorEmail, handle));
        } catch (IOException e) {
            config.setStatus(MonitorStatus.ERROR);
            config.setLastEventSummary("Unable to initialize WatchService: " + e.getMessage());
            config.setUpdatedAt(Instant.now());
            monitorConfigRepository.save(config);
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to start directory WatchService: " + e.getMessage()
            );
        }
    }

    private void runWatchLoop(
            Long monitorId,
            Long orgId,
            Path directory,
            Long actorUserId,
            String actorEmail,
            ActiveMonitorHandle handle
    ) {
        try {
            while (!handle.stopped && !Thread.currentThread().isInterrupted()) {
                WatchKey key = handle.watchService.poll(500, TimeUnit.MILLISECONDS);
                if (key == null) {
                    reconcileTargetState(monitorId, orgId, directory, actorUserId, actorEmail, handle);
                    continue;
                }
                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        continue;
                    }
                    Path changedRel = (Path) event.context();
                    if (changedRel == null) {
                        continue;
                    }
                    String changedName = changedRel.getFileName().toString();
                    handleFilesystemEvent(monitorId, orgId, directory, changedName, kind, actorUserId, actorEmail, handle);
                }
                if (!key.reset()) {
                    break;
                }
            }
        } catch (ClosedWatchServiceException | InterruptedException ignored) {
            // Normal shutdown on stop/restart
        } catch (Exception ex) {
            monitorConfigRepository.findById(monitorId).ifPresent(cfg -> {
                cfg.setStatus(MonitorStatus.ERROR);
                cfg.setLastEventSummary("Watch loop error: " + ex.getMessage());
                cfg.setUpdatedAt(Instant.now());
                monitorConfigRepository.save(cfg);
            });
        }
    }

    private void reconcileTargetState(
            Long monitorId,
            Long orgId,
            Path directory,
            Long actorUserId,
            String actorEmail,
            ActiveMonitorHandle handle
    ) {
        ModelMonitorConfig config = monitorConfigRepository.findById(monitorId).orElse(null);
        if (config == null || config.getStatus() != MonitorStatus.RUNNING) {
            return;
        }
        String targetName = config.getTargetFileName();
        Path targetPath = directory.resolve(targetName).normalize();
        if (!targetPath.startsWith(directory) || Files.isSymbolicLink(targetPath)) {
            return;
        }

        boolean exists = Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)
                && Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS);
        if (!exists) {
            if (Boolean.TRUE.equals(handle.lastTargetExisted)) {
                handle.lastTargetExisted = false;
                if (!isDuplicateEvent(handle, targetName, "DELETED", MISSING_FILE_SENTINEL)) {
                    handleTargetDeletion(config, targetName, actorUserId, actorEmail);
                }
            }
            return;
        }

        String currentSha;
        try {
            currentSha = CryptoUtils.sha256(targetPath);
        } catch (IOException ignored) {
            return;
        }

        String prevSha = handle.lastTargetSha256;
        boolean wasMissing = Boolean.FALSE.equals(handle.lastTargetExisted);
        handle.lastTargetExisted = true;
        handle.lastTargetSha256 = currentSha;

        if (wasMissing) {
            if (waitForWriteCompletion(targetPath)) {
                verifyFileOnDisk(monitorId, orgId, targetPath, "REPLACED", actorUserId, actorEmail, handle);
            }
        } else if (prevSha != null && !prevSha.equalsIgnoreCase(currentSha)) {
            if (waitForWriteCompletion(targetPath)) {
                verifyFileOnDisk(monitorId, orgId, targetPath, "MODIFIED", actorUserId, actorEmail, handle);
            }
        }
    }

    private void runInitialBaselineScan(ModelMonitorConfig config, Path directory, Long actorUserId, String actorEmail) {
        Path candidate = directory.resolve(config.getTargetFileName()).normalize();
        if (!candidate.startsWith(directory) || Files.isSymbolicLink(candidate)) {
            return;
        }
        ActiveMonitorHandle handle = activeHandles.get(config.getId());
        if (Files.isRegularFile(candidate)) {
            try {
                if (handle != null) {
                    handle.lastTargetExisted = true;
                    handle.lastTargetSha256 = CryptoUtils.sha256(candidate);
                }
            } catch (IOException ignored) {
                // Handled by verifyFileOnDisk
            }
            verifyFileOnDisk(config.getId(), config.getOrgId(), candidate, "BASELINE_CHECK", actorUserId, actorEmail, handle);
        } else {
            if (handle != null) {
                handle.lastTargetExisted = false;
            }
            recordSystemEvent(
                    config,
                    "MONITOR_STARTED",
                    null,
                    true,
                    null,
                    "WatchService started on " + directory + " (awaiting " + config.getTargetFileName() + ")"
            );
        }
    }

    private void handleFilesystemEvent(
            Long monitorId,
            Long orgId,
            Path directory,
            String changedName,
            WatchEvent.Kind<?> kind,
            Long actorUserId,
            String actorEmail,
            ActiveMonitorHandle handle
    ) {
        ModelMonitorConfig config = monitorConfigRepository.findById(monitorId).orElse(null);
        if (config == null || config.getStatus() != MonitorStatus.RUNNING) {
            return;
        }

        if (!changedName.equals(config.getTargetFileName()) && !isModelArtifactFile(changedName)) {
            return;
        }

        Path candidate = directory.resolve(changedName).normalize();
        if (!candidate.startsWith(directory)) {
            return;
        }
        if (Files.isSymbolicLink(candidate)) {
            return;
        }

        if (kind == StandardWatchEventKinds.ENTRY_DELETE) {
            if (!changedName.equals(config.getTargetFileName())) {
                return;
            }
            if (isDuplicateEvent(handle, changedName, "DELETED", MISSING_FILE_SENTINEL)) {
                return;
            }
            handleTargetDeletion(config, changedName, actorUserId, actorEmail);
            return;
        }

        if (!waitForWriteCompletion(candidate)) {
            return;
        }

        String eventType = kind == StandardWatchEventKinds.ENTRY_CREATE
                ? (changedName.equals(config.getTargetFileName()) ? "REPLACED" : "CREATED")
                : "MODIFIED";

        verifyFileOnDisk(monitorId, orgId, candidate, eventType, actorUserId, actorEmail, handle);
    }

    private void verifyFileOnDisk(
            Long monitorId,
            Long orgId,
            Path filePath,
            String eventType,
            Long actorUserId,
            String actorEmail,
            ActiveMonitorHandle handle
    ) {
        ModelMonitorConfig config = monitorConfigRepository.findById(monitorId).orElse(null);
        if (config == null) {
            return;
        }
        ModelVersion baseline = modelVersionRepository.findByIdAndOrgId(config.getModelVersionId(), orgId).orElse(null);
        if (baseline == null) {
            return;
        }

        String observedSha256;
        try {
            observedSha256 = CryptoUtils.sha256(filePath);
        } catch (IOException e) {
            return;
        }

        String fileName = filePath.getFileName().toString();
        if (handle != null && fileName.equals(config.getTargetFileName())) {
            handle.lastTargetExisted = true;
            handle.lastTargetSha256 = observedSha256;
        }
        if (handle != null && isDuplicateEvent(handle, fileName, eventType, observedSha256)) {
            return;
        }

        boolean matchesTargetName = fileName.equals(config.getTargetFileName());
        boolean hashMatched = baseline.getSha256Fingerprint().equalsIgnoreCase(observedSha256);

        Long incidentId = null;
        if (matchesTargetName || !hashMatched) {
            ModelIntegrityResponse result = modelIntegrityService.evaluateAndRecordVerification(
                    orgId,
                    actorUserId,
                    actorEmail != null ? actorEmail : "watch-service",
                    baseline,
                    observedSha256,
                    "WATCH_SERVICE",
                    "WatchService detected " + eventType + " on " + filePath + " — expected SHA-256 "
                            + baseline.getSha256Fingerprint() + ", observed " + observedSha256
            );
            incidentId = result.incidentId();
        }

        Instant now = Instant.now();
        String details = hashMatched
                ? eventType + " verified: " + fileName + " matches baseline SHA-256"
                : eventType + " mismatch on " + fileName + ": observed " + observedSha256.substring(0, 12) + "...";

        ModelMonitorEvent eventRecord = monitorEventRepository.save(ModelMonitorEvent.builder()
                .orgId(orgId)
                .monitorId(config.getId())
                .modelVersionId(baseline.getId())
                .modelName(baseline.getModelName())
                .fileName(fileName)
                .eventType(eventType)
                .expectedSha256(baseline.getSha256Fingerprint())
                .observedSha256(observedSha256)
                .matched(hashMatched)
                .incidentId(incidentId)
                .details(details)
                .detectedAt(now)
                .build());

        config.setLastCheckedAt(now);
        config.setUpdatedAt(now);
        config.setEventsCount(config.getEventsCount() + 1);
        if (!hashMatched) {
            config.setMismatchCount(config.getMismatchCount() + 1);
        }
        config.setLastEventSummary(details);
        monitorConfigRepository.save(config);

        MonitorEventResponse payload = toEventResponse(eventRecord);
        eventStreamService.publish(orgId, "monitor-event", payload);
        eventStreamService.publish(orgId, "dashboard-update", Map.of(
                "type", hashMatched ? "MONITOR_VERIFIED" : "MONITOR_MISMATCH",
                "monitorId", config.getId(),
                "incidentId", incidentId != null ? incidentId : 0L,
                "timestamp", now.toString()
        ));
    }

    private void handleTargetDeletion(
            ModelMonitorConfig config,
            String fileName,
            Long actorUserId,
            String actorEmail
    ) {
        ModelVersion baseline = modelVersionRepository.findByIdAndOrgId(config.getModelVersionId(), config.getOrgId()).orElse(null);
        if (baseline == null) {
            return;
        }
        Instant now = Instant.now();
        baseline.setApprovalStatus(ApprovalStatus.FLAGGED);
        modelVersionRepository.save(baseline);

        SecurityIncident incident = securityIncidentRepository.save(SecurityIncident.builder()
                .orgId(config.getOrgId())
                .createdByUserId(actorUserId)
                .incidentType("TAMPER")
                .severity("CRITICAL")
                .targetEntityType("MODEL_VERSION")
                .targetEntityId(baseline.getId())
                .actor(actorEmail != null ? actorEmail : "watch-service")
                .title("Monitored model file deleted: " + fileName + " (" + baseline.getModelName() + ")")
                .description("WatchService detected deletion of baseline model artifact " + config.getDirectoryPath() + "/" + fileName)
                .recommendedAction("Restore signed baseline model artifact or investigate unauthorized filesystem deletion.")
                .resolved(false)
                .timestamp(now)
                .build());

        verificationRecordRepository.save(ModelVerificationRecord.builder()
                .orgId(config.getOrgId())
                .modelVersionId(baseline.getId())
                .modelName(baseline.getModelName())
                .modelVersion(baseline.getVersionTag())
                .registeredFingerprint(baseline.getSha256Fingerprint())
                .observedFingerprint(MISSING_FILE_SENTINEL)
                .verificationTimestamp(now)
                .userId(actorUserId)
                .verifiedBy(actorEmail != null ? actorEmail : "watch-service")
                .verificationResult("MISMATCH")
                .approvalStatus(ApprovalStatus.FLAGGED.name())
                .incidentId(incident.getId())
                .source("WATCH_SERVICE")
                .build());

        String details = "Target model file deleted: " + fileName;
        ModelMonitorEvent eventRecord = monitorEventRepository.save(ModelMonitorEvent.builder()
                .orgId(config.getOrgId())
                .monitorId(config.getId())
                .modelVersionId(baseline.getId())
                .modelName(baseline.getModelName())
                .fileName(fileName)
                .eventType("DELETED")
                .expectedSha256(baseline.getSha256Fingerprint())
                .observedSha256(MISSING_FILE_SENTINEL)
                .matched(false)
                .incidentId(incident.getId())
                .details(details)
                .detectedAt(now)
                .build());

        config.setLastCheckedAt(now);
        config.setUpdatedAt(now);
        config.setEventsCount(config.getEventsCount() + 1);
        config.setMismatchCount(config.getMismatchCount() + 1);
        config.setLastEventSummary(details);
        monitorConfigRepository.save(config);

        eventStreamService.publish(config.getOrgId(), "monitor-event", toEventResponse(eventRecord));
        eventStreamService.publish(config.getOrgId(), "dashboard-update", Map.of(
                "type", "MONITOR_DELETED",
                "monitorId", config.getId(),
                "incidentId", incident.getId(),
                "timestamp", now.toString()
        ));
    }

    private void recordSystemEvent(
            ModelMonitorConfig config,
            String eventType,
            String observedSha256,
            boolean matched,
            Long incidentId,
            String details
    ) {
        ModelMonitorEvent saved = monitorEventRepository.save(ModelMonitorEvent.builder()
                .orgId(config.getOrgId())
                .monitorId(config.getId())
                .modelVersionId(config.getModelVersionId())
                .modelName(config.getModelName())
                .fileName(config.getTargetFileName())
                .eventType(eventType)
                .observedSha256(observedSha256)
                .matched(matched)
                .incidentId(incidentId)
                .details(details)
                .detectedAt(Instant.now())
                .build());
        eventStreamService.publish(config.getOrgId(), "monitor-event", toEventResponse(saved));
    }

    private boolean waitForWriteCompletion(Path path) {
        long previousSize = -1L;
        for (int attempt = 0; attempt < 10; attempt++) {
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            try {
                long currentSize = Files.size(path);
                if (currentSize >= 0 && currentSize == previousSize && attempt >= 1) {
                    return true;
                }
                previousSize = currentSize;
                Thread.sleep(90L);
            } catch (IOException e) {
                try {
                    Thread.sleep(90L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return Files.isReadable(path);
    }

    private boolean isDuplicateEvent(
            ActiveMonitorHandle handle,
            String fileName,
            String eventType,
            String observedSha256
    ) {
        long nowMs = System.currentTimeMillis();
        RecentCheck prev = handle.recentChecks.get(fileName);
        if (prev != null
                && (nowMs - prev.timestampMs) < DEDUPLICATE_WINDOW_MS
                && Objects.equals(prev.sha256, observedSha256)
                && (Objects.equals(prev.eventType, eventType) || !"DELETED".equals(eventType))) {
            return true;
        }
        handle.recentChecks.put(fileName, new RecentCheck(nowMs, eventType, observedSha256));
        return false;
    }

    private boolean isModelArtifactFile(String fileName) {
        String lower = fileName.toLowerCase();
        return lower.endsWith(".onnx") || lower.endsWith(".pt") || lower.endsWith(".pth")
                || lower.endsWith(".bin") || lower.endsWith(".safetensors") || lower.endsWith(".h5");
    }

    private Path validateAndResolveDirectory(String rawPath) {
        String trimmed = rawPath.trim();
        if (trimmed.contains("..") || trimmed.contains("\0")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid directoryPath: directory traversal ('..') is forbidden"
            );
        }

        List<Path> allowedRoots = resolveAllowedRoots();
        if (allowedRoots.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "No monitoring directories are configured on the server"
            );
        }

        Path inputPath = Path.of(trimmed);
        Path candidate = null;
        if (inputPath.isAbsolute()) {
            candidate = inputPath.normalize();
        } else {
            // Try direct CWD match first, then parent directory (for mvnw runs from backend/), then under allowedRoots
            List<Path> probes = new ArrayList<>();
            probes.add(Path.of("").toAbsolutePath().normalize().resolve(inputPath).normalize());
            probes.add(Path.of("").toAbsolutePath().normalize().resolve("..").normalize().resolve(inputPath).normalize());
            for (Path root : allowedRoots) {
                probes.add(root.resolve(inputPath).normalize());
            }
            for (Path probe : probes) {
                if (Files.exists(probe, LinkOption.NOFOLLOW_LINKS)) {
                    candidate = probe;
                    break;
                }
            }
            if (candidate == null) {
                candidate = probes.getFirst();
            }
        }

        if (Files.isSymbolicLink(candidate)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Symbolic links are not permitted as monitored directories"
            );
        }
        if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS) || !Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Monitored directory does not exist: " + trimmed
            );
        }

        Path realCandidate;
        try {
            realCandidate = candidate.toRealPath(LinkOption.NOFOLLOW_LINKS);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unable to resolve monitored directory: " + trimmed);
        }

        Path matchingRoot = allowedRoots.stream()
                .filter(realCandidate::startsWith)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Monitoring is restricted to configured directories under: " + allowedRoots
                ));

        // Verify no path component between allowedRoot and target directory is a symbolic link
        Path rel = matchingRoot.relativize(realCandidate);
        Path walk = matchingRoot;
        for (Path part : rel) {
            if (part.toString().isEmpty()) {
                continue;
            }
            walk = walk.resolve(part);
            if (Files.isSymbolicLink(walk)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Symbolic link segment detected in monitored path"
                );
            }
        }

        return realCandidate;
    }

    private List<Path> resolveAllowedRoots() {
        if (allowedRootsProperty == null || allowedRootsProperty.isBlank()) {
            return List.of();
        }
        return Arrays.stream(allowedRootsProperty.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(raw -> {
                    Path p = Path.of(raw).toAbsolutePath().normalize();
                    if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
                        try {
                            return p.toRealPath(LinkOption.NOFOLLOW_LINKS);
                        } catch (IOException ignored) {
                            return p;
                        }
                    }
                    return p;
                })
                .distinct()
                .toList();
    }

    private String sanitizeFileName(String raw) {
        if (raw == null || raw.isBlank()) {
            return "model_v1_valid.onnx";
        }
        String normalized = raw.replace('\\', '/').trim();
        if (normalized.contains("/") || normalized.contains("..")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "targetFileName must be a filename, not a path");
        }
        return normalized;
    }

    private void stopHandleIfActive(Long monitorId) {
        ActiveMonitorHandle handle = activeHandles.remove(monitorId);
        if (handle != null) {
            handle.stopped = true;
            try {
                handle.watchService.close();
            } catch (IOException ignored) {
                // Safe close
            }
        }
    }

    private MonitorStatusResponse toStatusResponse(ModelMonitorConfig config) {
        return new MonitorStatusResponse(
                config.getId(),
                config.getModelVersionId(),
                config.getModelName(),
                config.getVersionTag(),
                config.getDirectoryPath(),
                config.getTargetFileName(),
                config.getStatus().name(),
                config.getLastEventSummary(),
                config.getLastCheckedAt(),
                config.getEventsCount(),
                config.getMismatchCount(),
                config.getCreatedBy(),
                config.getUpdatedAt()
        );
    }

    private MonitorEventResponse toEventResponse(ModelMonitorEvent event) {
        return new MonitorEventResponse(
                event.getId(),
                event.getMonitorId(),
                event.getModelVersionId(),
                event.getModelName(),
                event.getFileName(),
                event.getEventType(),
                event.getExpectedSha256(),
                event.getObservedSha256(),
                event.isMatched(),
                event.getIncidentId(),
                event.getDetails(),
                event.getDetectedAt()
        );
    }

    private static final class ActiveMonitorHandle {
        private final WatchService watchService;
        private volatile boolean stopped = false;
        private volatile Boolean lastTargetExisted = null;
        private volatile String lastTargetSha256 = null;
        private final Map<String, RecentCheck> recentChecks = new ConcurrentHashMap<>();

        private ActiveMonitorHandle(WatchService watchService) {
            this.watchService = watchService;
        }
    }

    private record RecentCheck(long timestampMs, String eventType, String sha256) {
    }
}
