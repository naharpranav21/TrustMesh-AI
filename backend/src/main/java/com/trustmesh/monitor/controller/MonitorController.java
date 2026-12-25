package com.trustmesh.monitor.controller;

import com.trustmesh.auth.security.TenantContext;
import com.trustmesh.monitor.dto.MonitorEventResponse;
import com.trustmesh.monitor.dto.MonitorStatusResponse;
import com.trustmesh.monitor.dto.StartMonitorRequest;
import com.trustmesh.monitor.service.ModelWatchService;
import com.trustmesh.monitor.service.MonitorEventStreamService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/api/monitor")
@RequiredArgsConstructor
public class MonitorController {

    private final ModelWatchService modelWatchService;
    private final MonitorEventStreamService eventStreamService;

    @GetMapping
    public List<MonitorStatusResponse> listMonitors() {
        return modelWatchService.listMonitors();
    }

    @GetMapping("/allowed-roots")
    public List<String> listAllowedRoots() {
        return modelWatchService.listAllowedRoots();
    }

    @PostMapping("/start")
    public MonitorStatusResponse startMonitor(@RequestBody StartMonitorRequest request) {
        return modelWatchService.startMonitor(request);
    }

    @PostMapping("/{monitorId}/stop")
    public MonitorStatusResponse stopMonitor(@PathVariable Long monitorId) {
        return modelWatchService.stopMonitor(monitorId);
    }

    @PostMapping("/{monitorId}/restart")
    public MonitorStatusResponse restartMonitor(@PathVariable Long monitorId) {
        return modelWatchService.restartMonitor(monitorId);
    }

    @GetMapping("/history")
    public List<MonitorEventResponse> listOrgHistory() {
        return modelWatchService.listOrgHistory();
    }

    @GetMapping("/{monitorId}/history")
    public List<MonitorEventResponse> listMonitorHistory(@PathVariable Long monitorId) {
        return modelWatchService.listMonitorHistory(monitorId);
    }

    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamEvents() {
        Long orgId = TenantContext.requireOrgId();
        return eventStreamService.subscribe(orgId);
    }
}
