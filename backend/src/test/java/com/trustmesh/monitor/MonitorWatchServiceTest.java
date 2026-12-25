package com.trustmesh.monitor;

import com.trustmesh.auth.security.JwtAuthFilter;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MonitorWatchServiceTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtAuthFilter jwtAuthFilter;

    @Autowired
    private SecurityIncidentRepository incidentRepository;

    private MockMvc mockMvc;
    private String approverHeader;
    private String engineerHeader;

    @BeforeEach
    void setup() throws Exception {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(jwtAuthFilter)
                .build();
        this.approverHeader = "Bearer " + login("approver@aerovision.ai", "Password123!");
        this.engineerHeader = "Bearer " + login("engineer@aerovision.ai", "Password123!");
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asString();
    }

    @Test
    void detectsRealTimeFileModificationAndDeletionWithSecurityGuards(@TempDir Path tempDir) throws Exception {
        byte[] baselineBytes = "trusted-model-weights-v1-payload-12345".getBytes(StandardCharsets.UTF_8);
        Path targetFile = tempDir.resolve("model_v1_watch.onnx");
        Files.write(targetFile, baselineBytes);

        // Register model & verify PENDING cannot be monitored yet
        MvcResult regRes = mockMvc.perform(multipart("/api/models/register")
                        .file(new MockMultipartFile("file", "model_v1_watch.onnx", "application/octet-stream", baselineBytes))
                        .header("Authorization", approverHeader)
                        .param("modelName", "watch-guard-net")
                        .param("versionTag", "v1.0.0")
                        .param("contributor", "approver@aerovision.ai"))
                .andExpect(status().isCreated())
                .andReturn();
        long modelId = objectMapper.readTree(regRes.getResponse().getContentAsString()).get("id").asLong();

        // 1) Unapproved baseline cannot be monitored -> 400 Bad Request
        mockMvc.perform(post("/api/monitor/start")
                        .header("Authorization", approverHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelVersionId": %d,
                                  "directoryPath": "%s",
                                  "targetFileName": "model_v1_watch.onnx"
                                }
                                """.formatted(modelId, escapeJson(tempDir.toString()))))
                .andExpect(status().isBadRequest());

        // Approve model baseline
        mockMvc.perform(post("/api/models/{id}/approve", modelId)
                        .header("Authorization", approverHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"));

        // 2) ML_ENGINEER cannot start monitoring -> 403 Forbidden
        mockMvc.perform(post("/api/monitor/start")
                        .header("Authorization", engineerHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelVersionId": %d,
                                  "directoryPath": "%s",
                                  "targetFileName": "model_v1_watch.onnx"
                                }
                                """.formatted(modelId, escapeJson(tempDir.toString()))))
                .andExpect(status().isForbidden());

        // 3) Path traversal is rejected -> 400 Bad Request
        mockMvc.perform(post("/api/monitor/start")
                        .header("Authorization", approverHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelVersionId": %d,
                                  "directoryPath": "%s/../outside",
                                  "targetFileName": "model_v1_watch.onnx"
                                }
                                """.formatted(modelId, escapeJson(tempDir.toString()))))
                .andExpect(status().isBadRequest());

        // 4) Start WatchService monitor on approved baseline
        MvcResult startRes = mockMvc.perform(post("/api/monitor/start")
                        .header("Authorization", approverHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "modelVersionId": %d,
                                  "directoryPath": "%s",
                                  "targetFileName": "model_v1_watch.onnx"
                                }
                                """.formatted(modelId, escapeJson(tempDir.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andReturn();
        long monitorId = objectMapper.readTree(startRes.getResponse().getContentAsString()).get("id").asLong();

        // Wait briefly for initial baseline scan
        awaitHistoryCount(monitorId, 1, 5000);

        // 5) Modify monitored file -> WatchService detects MODIFIED & flags model
        Files.write(targetFile, "tampered-weights-injected-bytes-9999".getBytes(StandardCharsets.UTF_8));
        awaitEventType(monitorId, "MODIFIED", 7000);

        mockMvc.perform(get("/api/models/{id}", modelId)
                        .header("Authorization", approverHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("FLAGGED"));

        // 6) Delete monitored file -> WatchService detects DELETED & generates incident
        long incidentsBeforeDelete = incidentRepository.count();
        Files.deleteIfExists(targetFile);
        awaitEventType(monitorId, "DELETED", 7000);

        assertTrue(incidentRepository.count() >= incidentsBeforeDelete + 1);
        mockMvc.perform(get("/api/monitor/{id}/history", monitorId)
                        .header("Authorization", approverHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].eventType", hasItem("MODIFIED")))
                .andExpect(jsonPath("$[*].eventType", hasItem("DELETED")));

        // 7) Stop & Restart lifecycle
        mockMvc.perform(post("/api/monitor/{id}/stop", monitorId)
                        .header("Authorization", approverHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("STOPPED"));

        assertEquals(0, mockMvc.perform(get("/api/monitor/allowed-roots")
                        .header("Authorization", approverHeader))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString().isBlank() ? 1 : 0);
    }

    private void awaitHistoryCount(long monitorId, int minCount, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            MvcResult res = mockMvc.perform(get("/api/monitor/{id}/history", monitorId)
                            .header("Authorization", approverHeader))
                    .andReturn();
            JsonNode arr = objectMapper.readTree(res.getResponse().getContentAsString());
            if (arr.isArray() && arr.size() >= minCount) {
                return;
            }
            Thread.sleep(120);
        }
    }

    private void awaitEventType(long monitorId, String eventType, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            MvcResult res = mockMvc.perform(get("/api/monitor/{id}/history", monitorId)
                            .header("Authorization", approverHeader))
                    .andReturn();
            JsonNode arr = objectMapper.readTree(res.getResponse().getContentAsString());
            for (JsonNode item : arr) {
                if (eventType.equals(item.get("eventType").asString())) {
                    return;
                }
            }
            Thread.sleep(150);
        }
        throw new AssertionError("Timed out waiting for WatchService eventType=" + eventType);
    }

    private String escapeJson(String val) {
        return val.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
