package com.trustmesh.dataset;

import com.trustmesh.auth.security.JwtAuthFilter;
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

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class DatasetControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtAuthFilter jwtAuthFilter;

    @Autowired
    private SecurityIncidentRepository securityIncidentRepository;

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
    void registerAndVerifyDetectsAllDiffCategories() throws Exception {
        byte[] imgA = buildPatternPng(1, false, false);
        byte[] imgB = buildPatternPng(2, false, false);
        byte[] imgC = buildPatternPng(3, false, false);

        MockMultipartFile fA = new MockMultipartFile("files", "a.png", "image/png", imgA);
        MockMultipartFile fB = new MockMultipartFile("files", "b.png", "image/png", imgB);
        MockMultipartFile fC = new MockMultipartFile("files", "c.png", "image/png", imgC);

        MvcResult registerResult = mockMvc.perform(multipart("/api/datasets/register")
                        .file(fA)
                        .file(fB)
                        .file(fC)
                        .header("Authorization", authHeader)
                        .param("datasetName", "vision-audit-ds")
                        .param("contributor", "a.sharma@trustmesh.ai"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("vision-audit-ds"))
                .andExpect(jsonPath("$.versionCount").value(1))
                .andExpect(jsonPath("$.status").value("VERIFIED"))
                .andReturn();

        JsonNode registered = objectMapper.readTree(registerResult.getResponse().getContentAsString());
        long datasetId = registered.get("id").asLong();

        // List datasets & version history
        mockMvc.perform(get("/api/datasets").header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("vision-audit-ds")));

        mockMvc.perform(get("/api/datasets/{id}/versions", datasetId).header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].versionTag").value("v1"))
                .andExpect(jsonPath("$[0].assetCount").value(3));

        // 1) Identical batch -> Merkle Root Match = true
        MvcResult cleanVerify = mockMvc.perform(multipart("/api/datasets/{id}/verify-upload", datasetId)
                        .file(new MockMultipartFile("files", "a.png", "image/png", imgA))
                        .file(new MockMultipartFile("files", "b.png", "image/png", imgB))
                        .file(new MockMultipartFile("files", "c.png", "image/png", imgC))
                        .header("Authorization", authHeader)
                        .param("contributor", "verifier@trustmesh.ai"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode cleanJson = objectMapper.readTree(cleanVerify.getResponse().getContentAsString());
        assertTrue(cleanJson.get("merkleMatch").asBoolean());
        assertEquals(cleanJson.get("expectedMerkleRoot").asString(), cleanJson.get("actualMerkleRoot").asString());

        // 2) Mixed batch:
        //    a.png -> UNCHANGED
        //    b.png (replaced with different pattern) -> MODIFIED
        //    c_near.png (c.png with 1 subtle pixel tweak, renamed) -> NEAR_DUPLICATE (c.png consumed)
        //    new.png -> ADDED
        //    (and verify DELETED separately when omitting c.png)
        byte[] imgBModified = buildPatternPng(2, false, true);
        byte[] imgCNearDup = buildPatternPng(3, true, false);
        byte[] imgAdded = buildPatternPng(4, false, false);

        MvcResult mixedVerify = mockMvc.perform(multipart("/api/datasets/{id}/verify-upload", datasetId)
                        .file(new MockMultipartFile("files", "a.png", "image/png", imgA))
                        .file(new MockMultipartFile("files", "b.png", "image/png", imgBModified))
                        .file(new MockMultipartFile("files", "c_near.png", "image/png", imgCNearDup))
                        .file(new MockMultipartFile("files", "new.png", "image/png", imgAdded))
                        .header("Authorization", authHeader)
                        .param("contributor", "verifier@trustmesh.ai"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files[*].category", hasItem("UNCHANGED")))
                .andExpect(jsonPath("$.files[*].category", hasItem("MODIFIED")))
                .andExpect(jsonPath("$.files[*].category", hasItem("NEAR_DUPLICATE")))
                .andExpect(jsonPath("$.files[*].category", hasItem("ADDED")))
                .andReturn();

        JsonNode mixedJson = objectMapper.readTree(mixedVerify.getResponse().getContentAsString());
        assertFalse(mixedJson.get("merkleMatch").asBoolean());

        // 3) Omitting c.png -> DELETED detected
        mockMvc.perform(multipart("/api/datasets/{id}/verify-upload", datasetId)
                        .file(new MockMultipartFile("files", "a.png", "image/png", imgA))
                        .file(new MockMultipartFile("files", "b.png", "image/png", imgB))
                        .header("Authorization", authHeader)
                        .param("contributor", "verifier@trustmesh.ai"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merkleMatch").value(false))
                .andExpect(jsonPath("$.files[*].category", hasItem("DELETED")));

        // 4) Duplicate & Renamed detection:
        //    a.png (unchanged) + a_copy.png (duplicate of a.png within same batch)
        //    + b_renamed.png (same bytes as b.png under new filename -> RENAMED) + c.png
        mockMvc.perform(multipart("/api/datasets/{id}/verify-upload", datasetId)
                        .file(new MockMultipartFile("files", "a.png", "image/png", imgA))
                        .file(new MockMultipartFile("files", "a_copy.png", "image/png", imgA))
                        .file(new MockMultipartFile("files", "b_renamed.png", "image/png", imgB))
                        .file(new MockMultipartFile("files", "c.png", "image/png", imgC))
                        .header("Authorization", authHeader)
                        .param("contributor", "verifier@trustmesh.ai"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merkleMatch").value(false))
                .andExpect(jsonPath("$.files[*].category", hasItem("DUPLICATE")))
                .andExpect(jsonPath("$.files[*].category", hasItem("RENAMED")));

        // 5) Persistent verification history & version comparison endpoints
        mockMvc.perform(get("/api/datasets/{id}/history", datasetId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].datasetName").value("vision-audit-ds"));

        mockMvc.perform(get("/api/datasets/{id}/compare", datasetId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.datasetId").value(datasetId))
                .andExpect(jsonPath("$.merkleMatch").value(true));
    }

    @Test
    void realTestSampleFilesTriggerAllDiffCategories() throws Exception {
        Path baselineDir = Path.of("../test-samples/datasets/baseline");
        Path cleanDir = Path.of("../test-samples/datasets/clean-verify");
        Path tamperedDir = Path.of("../test-samples/datasets/tampered-verify");
        if (!Files.isDirectory(baselineDir)) {
            return;
        }

        MvcResult regRes = mockMvc.perform(multipart("/api/datasets/register")
                        .file(new MockMultipartFile("files", "scan_01.png", "image/png", Files.readAllBytes(baselineDir.resolve("scan_01.png"))))
                        .file(new MockMultipartFile("files", "scan_02.png", "image/png", Files.readAllBytes(baselineDir.resolve("scan_02.png"))))
                        .file(new MockMultipartFile("files", "scan_03.png", "image/png", Files.readAllBytes(baselineDir.resolve("scan_03.png"))))
                        .file(new MockMultipartFile("files", "scan_04.png", "image/png", Files.readAllBytes(baselineDir.resolve("scan_04.png"))))
                        .header("Authorization", authHeader)
                        .param("datasetName", "real-samples-ds")
                        .param("contributor", "tester@trustmesh.ai"))
                .andExpect(status().isCreated())
                .andReturn();

        long datasetId = objectMapper.readTree(regRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(multipart("/api/datasets/{id}/verify-upload", datasetId)
                        .file(new MockMultipartFile("files", "scan_01.png", "image/png", Files.readAllBytes(cleanDir.resolve("scan_01.png"))))
                        .file(new MockMultipartFile("files", "scan_02.png", "image/png", Files.readAllBytes(cleanDir.resolve("scan_02.png"))))
                        .file(new MockMultipartFile("files", "scan_03.png", "image/png", Files.readAllBytes(cleanDir.resolve("scan_03.png"))))
                        .file(new MockMultipartFile("files", "scan_04.png", "image/png", Files.readAllBytes(cleanDir.resolve("scan_04.png"))))
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merkleMatch").value(true));

        mockMvc.perform(multipart("/api/datasets/{id}/verify-upload", datasetId)
                        .file(new MockMultipartFile("files", "scan_01.png", "image/png", Files.readAllBytes(tamperedDir.resolve("scan_01.png"))))
                        .file(new MockMultipartFile("files", "scan_02.png", "image/png", Files.readAllBytes(tamperedDir.resolve("scan_02.png"))))
                        .file(new MockMultipartFile("files", "scan_03_cropped.png", "image/png", Files.readAllBytes(tamperedDir.resolve("scan_03_cropped.png"))))
                        .file(new MockMultipartFile("files", "scan_05_extra.png", "image/png", Files.readAllBytes(tamperedDir.resolve("scan_05_extra.png"))))
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merkleMatch").value(false))
                .andExpect(jsonPath("$.files[*].category", hasItem("UNCHANGED")))
                .andExpect(jsonPath("$.files[*].category", hasItem("MODIFIED")))
                .andExpect(jsonPath("$.files[*].category", hasItem("NEAR_DUPLICATE")))
                .andExpect(jsonPath("$.files[*].category", hasItem("ADDED")))
                .andExpect(jsonPath("$.files[*].category", hasItem("DELETED")));
    }

    @Test
    void rejectsWikipediaAndUnverifiedSourceWith422AndLogsIncident() throws Exception {
        byte[] imgA = buildPatternPng(1, false, false);
        long incidentsBefore = securityIncidentRepository.count();

        MvcResult result = mockMvc.perform(multipart("/api/datasets/register")
                        .file(new MockMultipartFile("files", "wiki_car.png", "image/png", imgA))
                        .header("Authorization", authHeader)
                        .param("datasetName", "wiki-cars-dataset")
                        .param("sourceClaim", "Scraped from https://en.wikipedia.org/wiki/Car")
                        .param("contributor", "tester@trustmesh.ai"))
                .andExpect(status().isUnprocessableEntity())
                .andReturn();

        String errorReason = result.getResolvedException() != null ? result.getResolvedException().getMessage() : "";
        assertTrue(errorReason.contains("Data Verification Failed"));
        assertTrue(errorReason.contains("Unverified data has been removed and blocked"));
        assertEquals(incidentsBefore + 1, securityIncidentRepository.count());
        assertTrue(securityIncidentRepository.findAll().stream()
                .anyMatch(inc -> "UNVERIFIED_DATA_REJECTED".equals(inc.getIncidentType())
                        && "HIGH".equals(inc.getSeverity())
                        && inc.getTitle().contains("wiki-cars-dataset")));
    }

    @Test
    void verifiedDatasetPersistsCitationsAndAutoRemovesUnverifiedFiles() throws Exception {
        byte[] cleanBytes = buildPatternPng(1, false, false);
        byte[] fakeWikiBytes = buildPatternPng(2, false, false);

        MvcResult created = mockMvc.perform(multipart("/api/datasets/register")
                        .file(new MockMultipartFile("files", "clean_sample_1.png", "image/png", cleanBytes))
                        .file(new MockMultipartFile("files", "fake_wiki_data.png", "image/png", fakeWikiBytes))
                        .header("Authorization", authHeader)
                        .param("datasetName", "trusted-traffic-benchmark")
                        .param("sourceClaim", "Traffic camera benchmark dataset from data.gov.in and IEEE ITS guidelines")
                        .param("contributor", "engineer@aerovision.ai"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationStatus").value("AI_VERIFIED"))
                .andExpect(jsonPath("$.citations").isNotEmpty())
                .andExpect(jsonPath("$.rejectedFiles[0].fileName").value("fake_wiki_data.png"))
                .andReturn();

        long datasetId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/datasets/{id}/versions", datasetId)
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].assetCount").value(1))
                .andExpect(jsonPath("$[0].assets", hasSize(1)))
                .andExpect(jsonPath("$[0].assets[0].fileName").value("clean_sample_1.png"))
                .andExpect(jsonPath("$[0].assets[0].citationUrl").isNotEmpty())
                .andExpect(jsonPath("$[0].assets[0].citationDomain").isNotEmpty())
                .andExpect(jsonPath("$[0].citations").isNotEmpty());
    }

    @Test
    void ppmDatasetMismatchGeneratesDeduplicatedIncidentLifecycleAndRecovery() throws Exception {
        // 1) Register 20 GTSRB-style P6 PPM images
        int count = 20;
        byte[][] baselinePpm = new byte[count][];
        var regReq = multipart("/api/datasets/register")
                .header("Authorization", authHeader)
                .param("datasetName", "gtsrb-traffic-signs")
                .param("sourceClaim", "GTSRB traffic sign benchmark dataset from kaggle.com and ieee.org")
                .param("contributor", "approver@aerovision.ai");

        for (int i = 0; i < count; i++) {
            baselinePpm[i] = buildPpmP6(32, 32, i + 1, false);
            String fname = String.format("000%02d.ppm", i);
            regReq.file(new MockMultipartFile("files", fname, "image/x-portable-pixmap", baselinePpm[i]));
        }

        MvcResult regRes = mockMvc.perform(regReq)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("VERIFIED"))
                .andReturn();
        long datasetId = objectMapper.readTree(regRes.getResponse().getContentAsString()).get("id").asLong();

        long incidentsBefore = securityIncidentRepository.count();

        // 2) Verify unchanged 20 PPM batch -> 100% integrity match, 0 new incidents
        var cleanReq = multipart("/api/datasets/{id}/verify-upload", datasetId)
                .header("Authorization", authHeader)
                .param("contributor", "approver@aerovision.ai");
        for (int i = 0; i < count; i++) {
            cleanReq.file(new MockMultipartFile("files", String.format("000%02d.ppm", i), "image/x-portable-pixmap", baselinePpm[i]));
        }
        mockMvc.perform(cleanReq)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merkleMatch").value(true));
        assertEquals(incidentsBefore, securityIncidentRepository.count());

        // 3) Replace STOP sign (00019.ppm) with inverted/speed-limit PPM keeping same filename -> Flagged + 1 OPEN incident
        byte[] speedLimitReplacement = buildPpmP6(32, 32, 99, true);
        var modifiedReq = multipart("/api/datasets/{id}/verify-upload", datasetId)
                .header("Authorization", authHeader)
                .param("contributor", "approver@aerovision.ai");
        for (int i = 0; i < count - 1; i++) {
            modifiedReq.file(new MockMultipartFile("files", String.format("000%02d.ppm", i), "image/x-portable-pixmap", baselinePpm[i]));
        }
        modifiedReq.file(new MockMultipartFile("files", "00019.ppm", "image/x-portable-pixmap", speedLimitReplacement));

        mockMvc.perform(modifiedReq)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merkleMatch").value(false));

        assertEquals(incidentsBefore + 1, securityIncidentRepository.count());

        // Verify dataset is FLAGGED and incident appears in Incident Management & Overview Summary
        mockMvc.perform(get("/api/datasets/{id}", datasetId).header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FLAGGED"));

        MvcResult incListRes = mockMvc.perform(get("/api/incidents")
                        .header("Authorization", authHeader)
                        .param("category", "DATASET_INTEGRITY_MISMATCH")
                        .param("q", "gtsrb-traffic-signs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].datasetName").value("gtsrb-traffic-signs"))
                .andExpect(jsonPath("$[0].datasetVersion").value("v1"))
                .andExpect(jsonPath("$[0].expectedMerkleRoot").isNotEmpty())
                .andExpect(jsonPath("$[0].observedMerkleRoot").isNotEmpty())
                .andExpect(jsonPath("$[0].affectedFilenames").value("00019.ppm"))
                .andExpect(jsonPath("$[0].modifiedCount").value(1))
                .andExpect(jsonPath("$[0].expectedSha256List").isNotEmpty())
                .andExpect(jsonPath("$[0].observedSha256List").isNotEmpty())
                .andReturn();

        long datasetIncidentId = objectMapper.readTree(incListRes.getResponse().getContentAsString())
                .get(0).get("id").asLong();

        mockMvc.perform(get("/api/provenance/dashboard-summary").header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openIncidents").isNumber())
                .andExpect(jsonPath("$.incidents[?(@.id==" + datasetIncidentId + ")].incidentType").value(hasItem("DATASET_INTEGRITY_MISMATCH")));

        // 4) Repeated identical unresolved mismatch -> verification history grows, NO duplicate incident
        var repeatReq = multipart("/api/datasets/{id}/verify-upload", datasetId)
                .header("Authorization", authHeader)
                .param("contributor", "approver@aerovision.ai");
        for (int i = 0; i < count - 1; i++) {
            repeatReq.file(new MockMultipartFile("files", String.format("000%02d.ppm", i), "image/x-portable-pixmap", baselinePpm[i]));
        }
        repeatReq.file(new MockMultipartFile("files", "00019.ppm", "image/x-portable-pixmap", speedLimitReplacement));
        mockMvc.perform(repeatReq).andExpect(status().isOk());

        assertEquals(incidentsBefore + 1, securityIncidentRepository.count());
        mockMvc.perform(get("/api/datasets/{id}/history", datasetId).header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));

        // 5) Org isolation: MedScan cannot see AeroVision's dataset incident
        MvcResult medLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@medscan.io\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String medAuth = "Bearer " + objectMapper.readTree(medLogin.getResponse().getContentAsString()).get("token").asString();
        mockMvc.perform(get("/api/incidents/{id}", datasetIncidentId).header("Authorization", medAuth))
                .andExpect(status().isNotFound());

        // 6) Lifecycle: OPEN -> INVESTIGATING -> RESOLVED; dataset MUST remain FLAGGED until clean re-verification
        mockMvc.perform(patch("/api/incidents/{id}/status", datasetIncidentId)
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INVESTIGATING\",\"notes\":\"Inspecting 00019.ppm STOP sign substitution\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVESTIGATING"));

        mockMvc.perform(patch("/api/incidents/{id}/status", datasetIncidentId)
                        .header("Authorization", authHeader)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"notes\":\"Removed substituted speed limit sign; awaiting re-verification\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolved").value(true))
                .andExpect(jsonPath("$.resolvedBy").value("approver@aerovision.ai"))
                .andExpect(jsonPath("$.resolutionTimestamp").isNotEmpty());

        mockMvc.perform(get("/api/datasets/{id}", datasetId).header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FLAGGED"));

        // 7) Recovery: re-verifying original 20 PPM batch restores VERIFIED status
        var recoverReq = multipart("/api/datasets/{id}/verify-upload", datasetId)
                .header("Authorization", authHeader)
                .param("contributor", "approver@aerovision.ai");
        for (int i = 0; i < count; i++) {
            recoverReq.file(new MockMultipartFile("files", String.format("000%02d.ppm", i), "image/x-portable-pixmap", baselinePpm[i]));
        }
        mockMvc.perform(recoverReq)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merkleMatch").value(true));

        mockMvc.perform(get("/api/datasets/{id}", datasetId).header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"));
    }

    private byte[] buildPpmP6(int width, int height, int seed, boolean invert) {
        String header = "P6\n" + width + " " + height + "\n255\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(header.getBytes(StandardCharsets.US_ASCII));
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int r = (x * 7 + y * 3 + seed * 11) & 0xFF;
                int g = (y * 9 + seed * 5) & 0xFF;
                int b = ((x + y) * 5 + seed * 13) & 0xFF;
                if (invert) {
                    r = 255 - r;
                    g = 255 - g;
                    b = 255 - b;
                }
                out.write(r);
                out.write(g);
                out.write(b);
            }
        }
        return out.toByteArray();
    }

    private byte[] buildPatternPng(int mode, boolean slightTweak, boolean inverted) throws Exception {
        int size = 36;
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int val = switch (mode) {
                    case 1 -> (x * 255) / (size - 1);
                    case 2 -> (y * 255) / (size - 1);
                    case 3 -> ((x + y) * 255) / (2 * (size - 1));
                    default -> ((size - 1 - x) * 255) / (size - 1);
                };
                if (inverted) {
                    val = 255 - val;
                }
                if (slightTweak && x == 1 && y == 1) {
                    val = Math.max(0, val - 8);
                }
                image.setRGB(x, y, new Color(val, val, val).getRGB());
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
