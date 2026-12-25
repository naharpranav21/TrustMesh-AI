package com.trustmesh.monitor.dto;

public record StartMonitorRequest(
        Long modelVersionId,
        String directoryPath,
        String targetFileName
) {
}
