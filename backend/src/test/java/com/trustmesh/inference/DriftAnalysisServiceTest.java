package com.trustmesh.inference;

import com.trustmesh.auth.security.JwtAuthFilter;
import com.trustmesh.inference.service.DriftAnalysisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class DriftAnalysisServiceTest {

    @Autowired
    private DriftAnalysisService driftAnalysisService;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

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
    void handlesInsufficientSamplesZeroVarianceAndNonFiniteValuesSafely() {
        // Insufficient samples (< 3) must not raise false outlier alerts
        assertFalse(driftAnalysisService.isOutlier(0.40, 0.94, 0.01, 2, 0.15));
        assertEquals(0.0, driftAnalysisService.computeZScore(0.40, 0.94, 0.01, 2, 0.15));

        // Zero variance within tolerance -> no outlier, Z-score 0
        double mean = driftAnalysisService.computeMean(List.of(0.95, 0.95, 0.95));
        double std = driftAnalysisService.computeStdDev(List.of(0.95, 0.95, 0.95), mean);
        assertEquals(0.95, mean, 1e-6);
        assertEquals(0.0, std, 1e-6);
        assertFalse(driftAnalysisService.isOutlier(0.92, mean, std, 3, 0.15));

        // Zero variance with extreme drop beyond delta -> outlier triggered
        assertTrue(driftAnalysisService.isOutlier(0.55, mean, std, 3, 0.15));

        // NaN inputs filtered cleanly
        double cleanMean = driftAnalysisService.computeMean(List.of(0.90, Double.NaN, 0.94));
        assertEquals(0.92, cleanMean, 1e-6);
        assertFalse(driftAnalysisService.isOutlier(Double.NaN, 0.92, 0.02, 5, 0.15));
    }

    @Test
    void computesPositivePsiWhenWindowDivergesFromBaseline() {
        List<Double> baseline = List.of(0.94, 0.95, 0.96, 0.93, 0.95, 0.94, 0.95, 0.96);
        List<Double> shiftedWindow = List.of(0.52, 0.58, 0.61, 0.54, 0.59, 0.60, 0.55, 0.57);

        double[] cutoffs = {0.65, 0.80, 0.90};
        double stablePsi = driftAnalysisService.computePsiFromValues(baseline, baseline, cutoffs);
        double shiftedPsi = driftAnalysisService.computePsiFromValues(baseline, shiftedWindow, cutoffs);

        assertEquals(0.0, stablePsi, 1e-6);
        assertTrue(shiftedPsi > DriftAnalysisService.PSI_CRITICAL_THRESHOLD);
    }

    @Test
    void exposesOrgIsolatedDriftAnalysisAndBaselinesEndpoints() throws Exception {
        mockMvc.perform(get("/api/inferences/drift-analysis")
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelVersionId").isNumber())
                .andExpect(jsonPath("$.confidenceMean").isNumber())
                .andExpect(jsonPath("$.psiConfidence10").isNumber())
                .andExpect(jsonPath("$.status").isNotEmpty())
                .andExpect(jsonPath("$.trend").isArray());

        mockMvc.perform(get("/api/inferences/baselines")
                        .header("Authorization", authHeader))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }
}
