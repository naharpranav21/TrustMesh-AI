package com.trustmesh.monitor.service;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class MonitorEventStreamService {

    private final Map<Long, CopyOnWriteArrayList<SseEmitter>> emittersByOrg = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long orgId) {
        SseEmitter emitter = new SseEmitter(0L);
        emittersByOrg.computeIfAbsent(orgId, ignored -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> removeEmitter(orgId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(ex -> cleanup.run());

        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(Map.of(
                            "orgId", orgId,
                            "connectedAt", Instant.now().toString()
                    ), MediaType.APPLICATION_JSON));
        } catch (IOException e) {
            cleanup.run();
        }
        return emitter;
    }

    public void publish(Long orgId, String eventName, Object payload) {
        List<SseEmitter> emitters = emittersByOrg.get(orgId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .name(eventName)
                        .data(payload, MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                removeEmitter(orgId, emitter);
            }
        }
    }

    private void removeEmitter(Long orgId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emittersByOrg.get(orgId);
        if (list != null) {
            list.remove(emitter);
        }
    }
}
