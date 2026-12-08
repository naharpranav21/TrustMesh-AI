from fastapi.testclient import TestClient

import agent_copilot


def test_health_endpoint():
    client = TestClient(agent_copilot.app)
    resp = client.get("/health")
    assert resp.status_code == 200
    assert resp.json()["status"] == "UP"


def test_psi_forecast_and_chat_with_mocked_backend(monkeypatch):
    def fake_get(path, params=None):
        if path == "/api/provenance/dashboard-summary":
            return {
                "tamperAlerts": 1,
                "driftAlerts": 1,
                "flaggedModels": 1,
                "incidents": [
                    {
                        "id": 9,
                        "incidentType": "TAMPER",
                        "severity": "CRITICAL",
                        "targetEntityType": "MODEL_VERSION",
                        "targetEntityId": 3,
                        "title": "Model artifact integrity mismatch on fraud-gnn-prod (v1.9.3)",
                        "description": "Expected SHA-256 b239d1b9, observed deadbeef",
                        "actor": "approver@aerovision.ai",
                        "resolved": False,
                        "timestamp": "2026-12-08T10:00:00Z",
                    }
                ],
            }
        if path == "/api/datasets":
            return [{"id": 1, "name": "fin-risk-train", "latestMerkleRoot": "a7b39f4e812c09d4"}]
        if path == "/api/models":
            return [
                {
                    "id": 3,
                    "modelName": "fraud-gnn-prod",
                    "versionTag": "v1.9.3",
                    "sha256Fingerprint": "b239d1b9e8be711e",
                }
            ]
        if path == "/api/inferences":
            return [
                {"id": 101, "modelVersion": "v1.9.3", "confidenceScore": 0.55, "verificationStatus": "DRIFT_DETECTED"},
                {"id": 102, "modelVersion": "v1.9.3", "confidenceScore": 0.58, "verificationStatus": "DRIFT_DETECTED"},
                {"id": 103, "modelVersion": "v1.9.3", "confidenceScore": 0.94, "verificationStatus": "TRUSTED"},
                {"id": 104, "modelVersion": "v1.9.3", "confidenceScore": 0.95, "verificationStatus": "TRUSTED"},
            ]
        if path.startswith("/api/provenance/trace/"):
            return {
                "inferenceId": 101,
                "inferenceEvent": {"outputPrediction": "REVIEW_QUEUE", "verificationStatus": "DRIFT_DETECTED"},
                "modelArtifact": {"modelName": "fraud-gnn-prod", "versionTag": "v1.9.3", "registeredSha256": "b239d1b9", "hashMatch": True},
                "trainingDataset": {"datasetName": "fin-risk-train", "versionTag": "v1", "merkleRoot": "a7b39f4e"},
                "attribution": {"datasetContributor": "engineer@aerovision.ai", "modelContributor": "approver@aerovision.ai"},
            }
        return {}

    monkeypatch.setattr(agent_copilot, "_backend_get", fake_get)
    monkeypatch.setattr(agent_copilot, "GEMINI_API_KEY", "")

    client = TestClient(agent_copilot.app)
    resp = client.post(
        "/api/agent/chat",
        json={
            "message": "What happened just now? Was our AI hacked? Will bad weather break our AI soon?",
            "history": [],
            "auto_execute": False,
        },
    )
    assert resp.status_code == 200
    body = resp.json()
    assert "get_recent_incidents" in body["tools_used"]
    assert "get_psi_trend_and_forecast" in body["tools_used"]
    assert body["suggested_action"]["action_type"] == "ROLLBACK_MODEL"
    assert "PSI_10" in body["reply"]
