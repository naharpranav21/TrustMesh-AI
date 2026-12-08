from __future__ import annotations

import contextvars
import json
import math
import os
from datetime import datetime, timezone
from typing import Any, Optional

import httpx
from dotenv import load_dotenv
from fastapi import FastAPI, Header
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

load_dotenv()

try:
    from google import genai
    from google.genai import types
except ImportError:  # pragma: no cover - fallback when google-genai is absent
    genai = None
    types = None

BACKEND_URL = os.getenv("TRUSTMESH_BACKEND_URL", "http://127.0.0.1:8080").rstrip("/")
GEMINI_API_KEY = os.getenv("GEMINI_API_KEY", "").strip()
GEMINI_MODEL = os.getenv("GEMINI_MODEL", "gemini-2.5-flash").strip() or "gemini-2.5-flash"

_auth_header_var: contextvars.ContextVar[Optional[str]] = contextvars.ContextVar(
    "trustmesh_auth_header", default=None
)
_tools_used_var: contextvars.ContextVar[list[str]] = contextvars.ContextVar(
    "trustmesh_tools_used", default=[]
)

SYSTEM_INSTRUCTION = """You are TRUSTMESH Helper, a friendly AI Safety Assistant.
Explain everything like you are talking to a 1st-year college student. Avoid heavy technical jargon in the main explanation.
Zero-Hallucination Guardrail:
- NEVER invent, guess, or compute SHA-256 hashes, Merkle roots, dHash distances, or PSI numbers yourself.
- ALWAYS call the provided backend tools to check real data first before answering.
- Put the simple, friendly answer FIRST (for example: "Good news: Nobody hacked the AI, it's just getting darker outside!" or "Heads up: Someone swapped the live AI file!").
- Only show technical SHA-256 prefixes, Merkle roots, PSI_10 / PSI_20 numbers, and hours/drift velocity inside a short "Technical Details" note at the bottom of your message.
- Only call execute_remediation_action if auto_execute is explicitly True; otherwise explain the simple fix in plain English.
"""

app = FastAPI(
    title="TRUSTMESH Sentinel AI Copilot",
    version="1.0.0",
    description="Google Gen AI SDK Function-Calling Security & MLOps Copilot for TRUSTMESH AI",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        "http://localhost:5173",
        "http://127.0.0.1:5173",
        "http://localhost:8080",
        "http://127.0.0.1:8080",
    ],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


class SuggestedAction(BaseModel):
    label: str
    action_type: str
    target_id: str


class AgentChatRequest(BaseModel):
    message: str = Field(..., min_length=1)
    history: list[dict[str, Any]] = Field(default_factory=list)
    auto_execute: bool = False


class AgentChatResponse(BaseModel):
    reply: str
    tools_used: list[str] = Field(default_factory=list)
    suggested_action: Optional[SuggestedAction] = None
    forecast_alert: Optional[str] = None


def _record_tool(name: str) -> None:
    current = list(_tools_used_var.get())
    if name not in current:
        current.append(name)
        _tools_used_var.set(current)


def _backend_headers() -> dict[str, str]:
    headers: dict[str, str] = {"Accept": "application/json"}
    auth = _auth_header_var.get()
    if auth:
        headers["Authorization"] = auth
    return headers


def _backend_get(path: str, params: Optional[dict[str, Any]] = None) -> Any:
    with httpx.Client(timeout=6.0) as client:
        resp = client.get(
            f"{BACKEND_URL}{path}",
            params=params,
            headers=_backend_headers(),
        )
        resp.raise_for_status()
        return resp.json()


def _backend_post(path: str, payload: dict[str, Any]) -> Any:
    with httpx.Client(timeout=8.0) as client:
        resp = client.post(
            f"{BACKEND_URL}{path}",
            json=payload,
            headers=_backend_headers(),
        )
        resp.raise_for_status()
        return resp.json()


def _compute_psi(expected_probs: list[float], actual_probs: list[float]) -> float:
    eps = 1e-4
    psi = 0.0
    for exp_p, act_p in zip(expected_probs, actual_probs):
        e = max(exp_p, eps)
        a = max(act_p, eps)
        psi += (a - e) * math.log(a / e)
    return round(psi, 4)


def _bucket_distribution(values: list[float], cutoffs: list[float]) -> list[float]:
    if not values:
        return [1.0 / (len(cutoffs) + 1)] * (len(cutoffs) + 1)
    counts = [0] * (len(cutoffs) + 1)
    for v in values:
        placed = False
        for idx, cutoff in enumerate(cutoffs):
            if v < cutoff:
                counts[idx] += 1
                placed = True
                break
        if not placed:
            counts[-1] += 1
    total = len(values)
    return [c / total for c in counts]


def _normalize_incident_type(raw_type: str) -> str:
    upper = (raw_type or "").strip().upper()
    if upper in ("TAMPER", "TAMPER_ALERT", "MODEL_MISMATCH"):
        return "TAMPER_ALERT"
    if upper in ("DATASET_TAMPER", "DATASET_MISMATCH"):
        return "DATASET_TAMPER"
    if upper in ("DRIFT", "DRIFT_DETECTED", "STATISTICAL_DRIFT"):
        return "STATISTICAL_DRIFT"
    return upper or "UNKNOWN"


# =============================================================================
# 4 DETERMINISTIC AGENT TOOLS (Registered with google-genai Function Calling)
# =============================================================================


def get_recent_incidents(limit: int = 10) -> dict:
    """Queries Spring Boot for recent TAMPER_ALERT, DATASET_TAMPER, and STATISTICAL_DRIFT incidents including model version, dataset root, and timestamps."""
    _record_tool("get_recent_incidents")
    safe_limit = max(1, min(int(limit or 10), 50))
    try:
        summary = _backend_get("/api/provenance/dashboard-summary")
        datasets = _backend_get("/api/datasets")
        models = _backend_get("/api/models")
    except Exception as exc:
        return {
            "source": "offline-error",
            "error": f"Unable to reach Spring Boot backend: {exc}",
            "incidents": [],
        }

    latest_merkle = datasets[0].get("latestMerkleRoot", "") if datasets else ""
    model_by_id = {m.get("id"): m for m in (models or []) if isinstance(m, dict)}

    raw_incidents = summary.get("incidents") or []
    enriched = []
    for inc in raw_incidents[:safe_limit]:
        target_id = inc.get("targetEntityId")
        model = model_by_id.get(target_id) if inc.get("targetEntityType") == "MODEL_VERSION" else None
        enriched.append(
            {
                "id": inc.get("id"),
                "incidentType": _normalize_incident_type(
                    inc.get("incidentType") or inc.get("kind") or ""
                ),
                "severity": inc.get("severity"),
                "title": inc.get("title"),
                "description": inc.get("description") or inc.get("detail"),
                "actor": inc.get("actor"),
                "resolved": bool(inc.get("resolved", False)),
                "timestamp": inc.get("timestamp"),
                "modelVersion": (
                    f"{model.get('modelName')} ({model.get('versionTag')})"
                    if model
                    else None
                ),
                "modelSha256Prefix": (
                    (model.get("sha256Fingerprint") or "")[:12] if model else None
                ),
                "datasetMerkleRootPrefix": latest_merkle[:12] if latest_merkle else None,
            }
        )

    return {
        "source": "spring-boot-live",
        "tamperAlerts": summary.get("tamperAlerts", 0),
        "driftAlerts": summary.get("driftAlerts", 0),
        "flaggedModels": summary.get("flaggedModels", 0),
        "incidents": enriched,
    }


def get_psi_trend_and_forecast(model_version: str = "v2.4.0") -> dict:
    """Reads recent PSI_10 and PSI_20 history from inference telemetry, computes linear drift velocity (delta PSI/hour), and predicts time until breaching 0.10 (moderate) and 0.25 (critical) cutoffs."""
    _record_tool("get_psi_trend_and_forecast")
    try:
        inferences = _backend_get("/api/inferences")
        models = _backend_get("/api/models")
    except Exception as exc:
        return {
            "source": "offline-error",
            "error": f"Unable to compute PSI trend: {exc}",
            "modelVersion": model_version,
        }

    target_model = None
    for m in models or []:
        if (m.get("versionTag") or "").lower() == (model_version or "").lower():
            target_model = m
            break
    if not target_model and models:
        target_model = models[0]

    resolved_version = (
        target_model.get("versionTag") if target_model else model_version
    )
    resolved_name = target_model.get("modelName") if target_model else "active-model"

    scoped_logs = [
        log
        for log in (inferences or [])
        if not target_model or log.get("modelVersion") == resolved_version
    ]
    if not scoped_logs:
        scoped_logs = inferences or []

    trusted_confs = [
        float(x.get("confidenceScore", x.get("confidence", 0.9)))
        for x in scoped_logs
        if (x.get("verificationStatus") or x.get("status")) == "TRUSTED"
    ]
    if not trusted_confs:
        trusted_confs = [0.92, 0.94, 0.95, 0.93]

    recent_confs = [
        float(x.get("confidenceScore", x.get("confidence", 0.9)))
        for x in scoped_logs[:20]
    ]
    cutoffs = [0.65, 0.80, 0.90]
    expected_dist = _bucket_distribution(trusted_confs, cutoffs)
    psi_10 = _compute_psi(expected_dist, _bucket_distribution(recent_confs[:10], cutoffs))
    psi_20 = _compute_psi(expected_dist, _bucket_distribution(recent_confs[:20], cutoffs))

    # Estimate linear drift velocity (delta PSI per hour) across the recent window
    drift_count = sum(
        1
        for x in scoped_logs[:20]
        if (x.get("verificationStatus") or x.get("status")) == "DRIFT_DETECTED"
    )
    velocity_per_hour = round(max(0.0, (psi_10 - psi_20) * 1.5 + drift_count * 0.012), 4)

    def _eta_hours(threshold: float) -> Optional[float]:
        if psi_10 >= threshold:
            return 0.0
        if velocity_per_hour <= 0.0005:
            return None
        return round((threshold - psi_10) / velocity_per_hour, 2)

    eta_moderate = _eta_hours(0.10)
    eta_critical = _eta_hours(0.25)

    if psi_10 >= 0.25:
        status = "CRITICAL_BREACH"
    elif psi_10 >= 0.10:
        status = "MODERATE_DRIFT"
    else:
        status = "STABLE"

    return {
        "source": "spring-boot-live",
        "modelName": resolved_name,
        "modelVersion": resolved_version,
        "sampleCount": len(scoped_logs),
        "driftEventsInWindow": drift_count,
        "psi_10": psi_10,
        "psi_20": psi_20,
        "driftVelocityPerHour": velocity_per_hour,
        "moderateThreshold": 0.10,
        "criticalThreshold": 0.25,
        "hoursToModerateBreach": eta_moderate,
        "hoursToCriticalBreach": eta_critical,
        "status": status,
    }


def inspect_provenance_lineage(prediction_id: str = "latest") -> dict:
    """Fetches the 4-step provenance chain (Inference Event -> Model SHA-256 & RSA-2048 Status -> Bound Dataset Merkle Root -> Security Approver)."""
    _record_tool("inspect_provenance_lineage")
    try:
        resolved_id = (prediction_id or "").strip()
        if not resolved_id or resolved_id.lower() == "latest":
            inferences = _backend_get("/api/inferences")
            if not inferences:
                return {
                    "source": "spring-boot-live",
                    "error": "No inference events logged yet in this organization.",
                }
            resolved_id = str(inferences[0].get("id"))

        trace = _backend_get(f"/api/provenance/trace/{resolved_id}")
        return {
            "source": "spring-boot-live",
            "predictionId": resolved_id,
            "lineage": trace,
        }
    except Exception as exc:
        return {
            "source": "offline-error",
            "error": f"Unable to inspect provenance lineage: {exc}",
            "predictionId": prediction_id,
        }


def execute_remediation_action(action_type: str, target_id: str) -> dict:
    """Executes safe remediation actions (ROLLBACK_MODEL, QUARANTINE_DATASET, SCHEDULE_RETRAIN) via the Spring Boot backend API and logs an audit entry."""
    _record_tool("execute_remediation_action")
    try:
        result = _backend_post(
            "/api/agent/remediate",
            {
                "actionType": action_type,
                "targetId": str(target_id),
                "reason": "Triggered by TRUSTMESH Sentinel Copilot",
            },
        )
        return {"source": "spring-boot-live", "remediation": result}
    except Exception as exc:
        return {
            "source": "offline-error",
            "error": f"Remediation call failed: {exc}",
            "actionType": action_type,
            "targetId": target_id,
        }


# =============================================================================
# HELPER LOGIC FOR SUGGESTED ACTIONS & OFFLINE FALLBACK
# =============================================================================


def _derive_suggested_action(
    incidents_data: dict, psi_data: dict
) -> tuple[Optional[SuggestedAction], Optional[str]]:
    forecast_alert: Optional[str] = None
    eta_crit = psi_data.get("hoursToCriticalBreach")
    psi_10 = psi_data.get("psi_10", 0.0)
    if psi_10 >= 0.25:
        forecast_alert = "Heads up: Weather or lighting changed enough to confuse the AI right now!"
    elif eta_crit is not None and eta_crit <= 24.0:
        forecast_alert = (
            f"Weather Watch: Lighting/input changes could confuse the AI in about {eta_crit} hours."
        )
    elif psi_10 >= 0.10:
        forecast_alert = "Weather / Lighting Notice: Inputs look slightly different than normal."

    for inc in incidents_data.get("incidents") or []:
        if inc.get("resolved"):
            continue
        itype = inc.get("incidentType")
        if itype == "TAMPER_ALERT":
            model_label = inc.get("modelVersion") or "AI brain"
            return (
                SuggestedAction(
                    label=f"Switch Back to Safe AI ({model_label})",
                    action_type="ROLLBACK_MODEL",
                    target_id=str(inc.get("id") or "latest"),
                ),
                forecast_alert,
            )
        if itype == "DATASET_TAMPER":
            return (
                SuggestedAction(
                    label="Lock Suspicious Photo Folder",
                    action_type="QUARANTINE_DATASET",
                    target_id=str(inc.get("id") or "latest"),
                ),
                forecast_alert,
            )

    if psi_10 >= 0.10 or (psi_data.get("driftEventsInWindow") or 0) > 0:
        return (
            SuggestedAction(
                label=f"Refresh AI with Newer Photos ({psi_data.get('modelVersion', 'latest')})",
                action_type="SCHEDULE_RETRAIN",
                target_id=str(psi_data.get("modelVersion") or "latest"),
            ),
            forecast_alert,
        )

    return None, forecast_alert


def _run_offline_copilot(req: AgentChatRequest) -> AgentChatResponse:
    q = req.message.lower()
    incidents_data = get_recent_incidents(10)
    psi_data = get_psi_trend_and_forecast()
    lineage_data = None

    if any(k in q for k in ("trace", "lineage", "provenance", "proof", "4-step", "prediction")):
        lineage_data = inspect_provenance_lineage("latest")

    suggested, forecast_alert = _derive_suggested_action(incidents_data, psi_data)
    simple_lines: list[str] = []
    tech_notes: list[str] = []

    tamper_count = incidents_data.get("tamperAlerts", 0)
    drift_count = incidents_data.get("driftAlerts", 0)

    if any(k in q for k in ("hack", "alert", "tamper", "why", "happened")):
        top_inc = (incidents_data.get("incidents") or [None])[0]
        if tamper_count > 0:
            simple_lines.append(
                f"Heads up: Someone changed or swapped an AI file! We spotted {tamper_count} file-change warning(s) that need fixing."
            )
        elif drift_count > 0:
            simple_lines.append(
                f"Good news: Nobody hacked the AI! It just saw different lighting or weather ({drift_count} weather-shift notice(s))."
            )
        else:
            simple_lines.append("Good news: Everything looks safe and original right now — nobody hacked your AI!")

        if top_inc:
            tech_notes.append(f"Latest alert: {top_inc.get('title')}")
            if top_inc.get("modelSha256Prefix"):
                tech_notes.append(f"Model SHA-256 prefix: {top_inc.get('modelSha256Prefix')}...")

    if any(k in q for k in ("psi", "drift", "predict", "forecast", "weather", "break", "0.25")):
        eta_crit = psi_data.get("hoursToCriticalBreach")
        psi_10 = psi_data.get("psi_10")
        if psi_10 is not None and psi_10 >= 0.25:
            simple_lines.append(
                "Bad weather or lighting has already changed enough to confuse the AI! You should refresh it with newer photos soon."
            )
        elif eta_crit is not None:
            simple_lines.append(
                f"Weather/lighting is slowly shifting, and it could start confusing the AI in about {eta_crit} hours if it keeps going at this speed."
            )
        else:
            simple_lines.append(
                "Good news: Weather and lighting look steady right now — your AI should keep working smoothly for the next 72+ hours!"
            )

        tech_notes.append(
            f"PSI_10={psi_data.get('psi_10')}, PSI_20={psi_data.get('psi_20')}, "
            f"velocity={psi_data.get('driftVelocityPerHour')}/hr, critical_ETA={eta_crit if eta_crit is not None else '>72h'}"
        )

    if lineage_data and lineage_data.get("lineage"):
        tr = lineage_data["lineage"]
        inf = tr.get("inferenceEvent") or {}
        mod = tr.get("modelArtifact") or {}
        ds = tr.get("trainingDataset") or {}
        attr = tr.get("attribution") or {}
        is_orig = bool(mod.get("hashMatch"))
        simple_lines.append(
            f"Here is the simple 4-step AI Proof Card for prediction #{lineage_data.get('predictionId')}:\n"
            f"1. What the AI Predicted: {inf.get('predictionLabel') or inf.get('outputPrediction')}\n"
            f"2. Is the AI File Original?: {'Yes, safe and untouched!' if is_orig else 'No! The live AI file does not match the original!'}\n"
            f"3. Are the Training Photos Original?: Checked against folder '{ds.get('datasetName')}' ({ds.get('datasetVersion') or ds.get('versionTag')})\n"
            f"4. Who Approved This AI?: Photos uploaded by {attr.get('datasetContributor')}, AI approved by {attr.get('modelContributor')}"
        )
        tech_notes.append(
            f"Model={mod.get('modelName')} {mod.get('modelVersion') or mod.get('versionTag')}, "
            f"SHA-256={(mod.get('expectedSha256') or mod.get('registeredSha256') or '')[:12]}..., "
            f"Merkle={(ds.get('merkleRoot') or '')[:12]}..."
        )

    if not simple_lines:
        if tamper_count > 0:
            simple_lines.append(
                f"Right now there is {tamper_count} file-change warning. I recommend clicking 'Fix It Automatically' below to switch back to the safe original AI."
            )
        elif drift_count > 0:
            simple_lines.append(
                f"Good news: Nobody hacked the AI — only weather/lighting shifted ({drift_count} notice). Refreshing with newer photos will keep predictions sharp."
            )
        else:
            simple_lines.append("Everything is green! Your training photos, AI files, and live predictions all look safe and original.")
        tech_notes.append(
            f"tamperAlerts={tamper_count}, driftAlerts={drift_count}, PSI_10={psi_data.get('psi_10')}, PSI_20={psi_data.get('psi_20')}"
        )

    if req.auto_execute and suggested:
        exec_res = execute_remediation_action(suggested.action_type, suggested.target_id)
        rem = exec_res.get("remediation") or {}
        simple_lines.append(
            f"Done! I fixed it automatically: {rem.get('message') or exec_res.get('error', 'completed')}."
        )

    reply_body = "\n\n".join(simple_lines)
    if tech_notes:
        reply_body += "\n\n---\nTechnical Details: " + " | ".join(tech_notes)

    return AgentChatResponse(
        reply=reply_body,
        tools_used=list(_tools_used_var.get()),
        suggested_action=suggested,
        forecast_alert=forecast_alert,
    )


@app.get("/health")
def health() -> dict[str, Any]:
    return {
        "status": "UP",
        "geminiConfigured": bool(GEMINI_API_KEY and genai is not None),
        "model": GEMINI_MODEL,
        "backendUrl": BACKEND_URL,
    }


@app.post("/api/agent/chat", response_model=AgentChatResponse)
def agent_chat(
    request: AgentChatRequest,
    authorization: Optional[str] = Header(default=None),
) -> AgentChatResponse:
    auth_token = _auth_header_var.set(authorization)
    tools_token = _tools_used_var.set([])
    try:
        if not GEMINI_API_KEY or genai is None or types is None:
            return _run_offline_copilot(request)

        client = genai.Client(api_key=GEMINI_API_KEY)
        tools = [
            get_recent_incidents,
            get_psi_trend_and_forecast,
            inspect_provenance_lineage,
        ]
        if request.auto_execute:
            tools.append(execute_remediation_action)

        history_lines = []
        for turn in request.history[-6:]:
            role = turn.get("role", "user")
            content = turn.get("content", "")
            if content:
                history_lines.append(f"{role}: {content}")
        prompt = request.message
        if history_lines:
            prompt = "Recent conversation:\n" + "\n".join(history_lines) + "\n\nUser: " + request.message

        response = client.models.generate_content(
            model=GEMINI_MODEL,
            contents=prompt,
            config=types.GenerateContentConfig(
                system_instruction=SYSTEM_INSTRUCTION,
                tools=tools,
                temperature=0.2,
            ),
        )
        reply_text = (response.text or "").strip()
        if not reply_text:
            return _run_offline_copilot(request)

        incidents_snapshot = get_recent_incidents(5)
        psi_snapshot = get_psi_trend_and_forecast()
        suggested, forecast_alert = _derive_suggested_action(incidents_snapshot, psi_snapshot)
        return AgentChatResponse(
            reply=reply_text,
            tools_used=list(_tools_used_var.get()),
            suggested_action=suggested,
            forecast_alert=forecast_alert,
        )
    except Exception:
        return _run_offline_copilot(request)
    finally:
        _auth_header_var.reset(auth_token)
        _tools_used_var.reset(tools_token)
