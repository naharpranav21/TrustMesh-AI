package com.trustmesh.model;

import com.trustmesh.auth.security.JwtAuthFilter;
import com.trustmesh.provenance.entity.SecurityIncident;
import com.trustmesh.provenance.repository.SecurityIncidentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.List;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class ModelControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SecurityIncidentRepository securityIncidentRepository;

    @Autowired
    private JwtAuthFilter jwtAuthFilter;

    private MockMvc mockMvc;
    private String authHeader;

    @BeforeEach
    void setup() throws Exception {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(jwtAuthFilter)
                .build();
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"approver@aerovision.ai\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        this.authHeader = "Bearer " + objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("token").asString();
    }

    @Test
    void registerApproveAndDetectTamperOnModelVersion() throws Exception {
        // Register a dataset first so we can link its version
        MockMultipartFile datasetFile = new MockMultipartFile(
                "files", "train_01.bin", "application/octet-stream", "training-data".getBytes(StandardCharsets.UTF_8)
        );
        MvcResult dsRes = mockMvc.perform(multipart("/api/datasets/register")
                        .file(datasetFile)
                        .header("Authorization", authHeader)
                        .param("datasetName", "fraud-corpus")
                        .param("contributor", "a.sharma@trustmesh.ai"))
                .andExpect(status().isCreated())
                .andReturn();

        long datasetId = objectMapper.readTree(dsRes.getResponse().getContentAsString()).get("id").asLong();
        MvcResult versionsRes = mockMvc.perform(get("/api/datasets/{id}/versions", datasetId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andReturn();
        long datasetVersionId = objectMapper.readTree(versionsRes.getResponse().getContentAsString())
                .get(0).get("id").asLong();

        // Generate RSA keypair and sign model artifact
        byte[] modelBytes = "weights-v2-tensor-payload".getBytes(StandardCharsets.UTF_8);
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair keyPair = kpg.generateKeyPair();

        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(modelBytes);
        String signatureB64 = Base64.getEncoder().encodeToString(signer.sign());
        String publicKeyPem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----";

        MockMultipartFile artifact = new MockMultipartFile(
                "file", "fraud-gnn.onnx", "application/octet-stream", modelBytes
        );

        MvcResult regRes = mockMvc.perform(multipart("/api/models/register")
                        .file(artifact)
                        .header("Authorization", authHeader)
                        .param("modelName", "fraud-gnn-prod")
                        .param("versionTag", "v2.0.0")
                        .param("trainingDatasetVersionId", String.valueOf(datasetVersionId))
                        .param("digitalSignature", signatureB64)
                        .param("publicKeyPem", publicKeyPem)
                        .param("architectureMeta", "GATv2-3layer")
                        .param("contributor", "m.chen@trustmesh.ai"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.modelName").value("fraud-gnn-prod"))
                .andExpect(jsonPath("$.versionTag").value("v2.0.0"))
                .andExpect(jsonPath("$.signatureVerified").value(true))
                .andExpect(jsonPath("$.approvalStatus").value("PENDING"))
                .andExpect(jsonPath("$.trainingDatasetVersionId").value(datasetVersionId))
                .andExpect(jsonPath("$.trainingDatasetName").value("fraud-corpus"))
                .andReturn();

        long versionId = objectMapper.readTree(regRes.getResponse().getContentAsString()).get("id").asLong();

        // GET /api/models lists linked dataset details
        mockMvc.perform(get("/api/models").header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].modelName", hasItem("fraud-gnn-prod")));

        // Approve model version
        mockMvc.perform(post("/api/models/{versionId}/approve", versionId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"));

        // Verify matching deployed artifact -> VERIFIED
        MockMultipartFile validFile = new MockMultipartFile(
                "file", "fraud-gnn.onnx", "application/octet-stream", modelBytes
        );
        MvcResult okVerify = mockMvc.perform(multipart("/api/models/{versionId}/verify-integrity", versionId)
                        .file(validFile)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.status").value("VERIFIED"))
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"))
                .andReturn();
        assertTrue(objectMapper.readTree(okVerify.getResponse().getContentAsString()).get("verified").asBoolean());

        // Verify tampered artifact -> FLAGGED + SecurityIncident(TAMPER)
        MockMultipartFile tamperedFile = new MockMultipartFile(
                "file", "fraud-gnn.onnx", "application/octet-stream", "backdoored-weights".getBytes(StandardCharsets.UTF_8)
        );
        MvcResult tamperVerify = mockMvc.perform(multipart("/api/models/{versionId}/verify-integrity", versionId)
                        .file(tamperedFile)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.status").value("TAMPER"))
                .andExpect(jsonPath("$.approvalStatus").value("FLAGGED"))
                .andReturn();

        JsonNode tamperJson = objectMapper.readTree(tamperVerify.getResponse().getContentAsString());
        assertFalse(tamperJson.get("verified").asBoolean());
        long incidentId = tamperJson.get("incidentId").asLong();

        List<SecurityIncident> incidents = securityIncidentRepository.findAll();
        assertTrue(incidents.stream().anyMatch(inc -> inc.getId().equals(incidentId) && "TAMPER".equals(inc.getIncidentType())));

        // Verify JSON SHA-256 endpoint also works cleanly
        mockMvc.perform(post("/api/models/{versionId}/verify-integrity", versionId)
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sha256\":\"0000000000000000000000000000000000000000000000000000000000000000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TAMPER"))
                .andExpect(jsonPath("$.approvalStatus").value("FLAGGED"));

        assertEquals("FLAGGED", objectMapper.readTree(
                mockMvc.perform(get("/api/models/{versionId}", versionId)
                                .header("Authorization", authHeader))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString()
        ).get("approvalStatus").asString());

        // Matching fingerprint must NOT auto-approve a previously FLAGGED model or clear alerts
        mockMvc.perform(multipart("/api/models/{versionId}/verify-integrity", versionId)
                        .file(new MockMultipartFile("file", "fraud-gnn.onnx", "application/octet-stream", modelBytes))
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.status").value("VERIFIED"))
                .andExpect(jsonPath("$.approvalStatus").value("FLAGGED"));

        // Persistent verification history contains all completed checks
        mockMvc.perform(get("/api/models/{versionId}/history", versionId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].modelName").value("fraud-gnn-prod"))
                .andExpect(jsonPath("$[0].verificationResult").value("MATCH"))
                .andExpect(jsonPath("$[0].approvalStatus").value("FLAGGED"));
    }

    @Test
    void rejectsInvalidDigitalSignatureOnModelRegistration() throws Exception {
        byte[] modelBytes = "weights-signed-test".getBytes(StandardCharsets.UTF_8);
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair keyPair = kpg.generateKeyPair();

        String publicKeyPem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----";
        String badSignature = Base64.getEncoder().encodeToString("corrupted-rsa-sig".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/models/register")
                        .file(new MockMultipartFile("file", "bad-sig.onnx", "application/octet-stream", modelBytes))
                        .header("Authorization", authHeader)
                        .param("modelName", "invalid-sig-model")
                        .param("versionTag", "v1.0.0")
                        .param("digitalSignature", badSignature)
                        .param("publicKeyPem", publicKeyPem)
                        .param("contributor", "m.chen@trustmesh.ai"))
                .andExpect(status().isBadRequest());
    }
}
