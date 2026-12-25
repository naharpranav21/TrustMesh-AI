# TRUSTMESH AI — Codebase Guide for AI Assistants & Developers

> Share this file with any AI assistant or onboarding developer so it immediately understands the exact architecture, files, data flows, database schema, API contracts, security rules, and run/test commands of **TRUSTMESH AI** without guessing.

---

## 1. What TRUSTMESH AI Does

**TRUSTMESH AI** is a multi-tenant AI security, provenance, and dataset integrity platform. It verifies:
1. **Where training datasets came from** (AI Source & Citation Verification Gate using Google Search Grounding + strict domain whitelist; blocks Wikipedia and unverified blogs/forums, auto-removes suspicious files, and attaches verifiable citations).
2. **Whether training photos/datasets changed** (SHA-256 Merkle root + 8×8 perceptual `dHash` Hamming distance diffing across `UNCHANGED`, `MODIFIED`, `NEAR_DUPLICATE`, `ADDED`, and `DELETED`).
3. **Whether deployed AI model binaries are authentic** (SHA-256 fingerprints + per-organization RSA-2048 digital signatures).
4. **Whether live predictions are trustworthy** (runtime model hash verification, rolling statistical drift detection `>2.5σ`, PSI drift forecasting, and 4-step cryptographic lineage tracing from prediction → model → dataset → contributor).
5. **Interactive AI Copilot ("TRUSTMESH Helper")** with topic/prompt-injection guardrails, live backend tool calling, PSI breach forecasting, and one-click remediation (`ROLLBACK_MODEL`, `QUARANTINE_DATASET`, `SCHEDULE_RETRAIN`).

---

## 2. Tech Stack & Runtime Architecture

```text
┌─────────────────────────────────────────────────────────────────────────┐
│ React 19 + Vite Frontend (Plain JSX, Tailwind v4, Axios)     :5173      │
│  - Proxies "/api/*" -> http://localhost:8080 (frontend/vite.config.js)  │
└────────────────────────────────────┬────────────────────────────────────┘
                                     │ HTTP JSON / multipart/form-data
                                     │ Headers: Authorization: Bearer <JWT>
                                     ▼
┌─────────────────────────────────────────────────────────────────────────┐
│ Java 21 + Spring Boot 4.2.0 Backend (Custom JWT & RBAC)      :8080      │
│  - No Spring Security; uses JwtAuthFilter + ThreadLocal TenantContext   │
│  - Jackson 3 (tools.jackson.databind) + Lombok + Spring Data JPA        │
└──────────────┬───────────────────────────────────────────┬──────────────┘
               │ JDBC (JPA / Hibernate)                    │ HTTP (HttpClient)
               ▼                                           ▼
┌───────────────────────────────────┐    ┌────────────────────────────────┐
│ H2 Embedded File Database         │    │ Python 3 FastAPI AI Service    │
│ database/trustmesh.mv.db          │    │ agent-service/agent_copilot.py │
│ MODE=PostgreSQL;DATABASE_TO_LOWER │    │ google-genai + Search Grounding│
│                                   │    │                          :8000 │
└───────────────────────────────────┘    └────────────────────────────────┘
```

### Important Architectural Facts (Do Not Assume Otherwise)
- **Frontend is JavaScript/JSX (NOT TypeScript):** All UI files are `.jsx`/`.js`. Never introduce `.ts`/`.tsx` unless migrating deliberately.
- **`node_modules/` lives at the repo root**, outside `frontend/`, and `frontend/vite.config.js` uses `cacheDir: '../node_modules/.vite'`.
- **Database is H2 file storage (`database/trustmesh.mv.db`) in PostgreSQL compatibility mode**, NOT a separate Postgres container. No Docker files are used.
- **Startup seeding behavior (`backend/src/main/resources/application.yml`):**
  - `trustmesh.seed.demo-telemetry` is `false` at runtime so the UI starts with **0** datasets, models, inferences, and alerts, while `DataSeeder.java` still seeds the 2 demo organizations and 5 login accounts (`Password123!`).
  - `trustmesh.seed.demo-telemetry` defaults to `true` inside `DataSeeder.java` so `@SpringBootTest` JUnit tests receive full seeded data automatically.
- **Gemini Configuration (`agent-service/.env`):**
  - Uses `google-genai` SDK (`GEMINI_API_KEY`, default primary `gemini-3.1-flash-lite`, fallback chain `gemini-3-flash-preview` → `gemini-flash-latest`).
  - Every Gemini feature (copilot chat + source citation verification) has a deterministic offline/rate-limit fallback so the app and tests work even if `GEMINI_API_KEY` is unset or rate-limited (`429`).

---

## 3. Repository Structure & File Inventory

### Root
- `package.json` — macOS root npm shortcuts (`agent`, `backend`, `frontend`, `start`, `test`).
- `README.md` — Project overview and quick-start guide.
- `TRUSTMESH_AI_CODE_GUIDE.md` — This AI/developer reference file.
- `technical_audit.md` — Earlier deep technical audit snapshot.
- `.gitignore` — Excludes `node_modules/`, `.venv/`, `target/`, `dist/`, `.env`, `*.mv.db`, caches.

### Python AI Microservice (`agent-service/`, port `8000`)
- `agent_copilot.py` — FastAPI app exposing `/health`, `/api/agent/chat` (topic/injection guardrail + `google-genai` automatic function calling with 4 tools: `get_recent_incidents`, `get_psi_trend_and_forecast`, `inspect_provenance_lineage`, `execute_remediation_action`), and `/api/agent/verify-source` (Google Search Grounding + strict trusted-domain whitelist + Wikipedia/blog blocker + per-file filter).
- `test_agent_copilot.py` — Pytest suite (8 tests covering health, guardrails, path-traversal validation, mocked chat/PSI forecast, Wikipedia rejection, Kaggle/Hugging Face citations, and grounding chunk filtering).
- `requirements.txt` — `fastapi`, `uvicorn[standard]`, `google-genai`, `httpx`, `pydantic`, `python-dotenv`, `pytest`.
- `.env.example` — Template for `GEMINI_API_KEY`, `GEMINI_MODEL`, `TRUSTMESH_BACKEND_URL`.

### Spring Boot Backend (`backend/`, port `8080`)
- **Application & Config (`com.trustmesh.*`):**
  - `TrustmeshBackendApplication.java` — Main Spring Boot entry point.
  - `config/CorsConfig.java` — CORS configuration allowing `localhost:5173`, `127.0.0.1:5173`, `Authorization`, `Content-Type`, `X-User-Role`.
  - `config/SecurityHeadersFilter.java` — Adds `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, etc.
  - `config/GlobalExceptionHandler.java` — Maps `ResponseStatusException`, malformed JSON, upload limit errors, and unexpected exceptions to structured JSON `{timestamp, status, error, message}`.
  - `config/DataSeeder.java` — Seeds 2 isolated tenants (`AeroVision Defense` & `MedScan Diagnostics`), per-org RSA-2048 keys, 5 demo users, and optional demo telemetry (`trustmesh.seed.demo-telemetry`).
- **Cryptography (`com.trustmesh.crypto`):**
  - `CryptoUtils.java` — SHA-256 hashing, deterministic Merkle root computation, RSA-2048 keypair generation/signing/verification, PBKDF2 password hashing.
  - `ImageFingerprintUtils.java` — 8×8 perceptual `dHash` image fingerprinting (`ImageIO`) and Hamming distance calculation (`<= 5` = `NEAR_DUPLICATE`).
- **Multi-Tenant Auth & RBAC (`com.trustmesh.auth.*`):**
  - `entity/Organization.java`, `entity/AppUser.java`, `entity/Role.java` (`ORG_ADMIN`, `CONTRIBUTOR`, `ML_ENGINEER`, `SECURITY_APPROVER`, `AUDITOR`).
  - `security/JwtTokenService.java`, `security/JwtAuthFilter.java`, `security/AuthenticatedUser.java`, `security/TenantContext.java` — Stateless HMAC-SHA256 JWT validation and per-request `orgId`/`role` enforcement.
  - `service/AuthService.java`, `controller/AuthController.java`, `repository/*`, `dto/*` — Login, company registration, `/me`, org user management.
- **Module 1: Dataset Integrity & AI Citation Gate (`com.trustmesh.dataset.*`):**
  - `entity/Dataset.java`, `entity/DatasetVersion.java`, `entity/DatasetAsset.java` — Stores Merkle roots, perceptual dHashes, `sourceClaim`, `verificationStatus`, `verificationSummary`, `citationsJson`, and per-asset `citationUrl`/`citationDomain`.
  - `service/DatasetIntegrityService.java` — Intercepts `registerDataset` with pre-registration `agentService.verifyDatasetSource(...)`, strips `rejectedFiles` before Merkle computation, saves `SecurityIncident("UNVERIFIED_DATA_REJECTED", HIGH)` with `@Transactional(noRollbackFor = ResponseStatusException.class)` and throws `422` if unverified/empty/zero-citation; `verifyUpload` performs Merkle & dHash batch diffing.
  - `controller/DatasetController.java`, `repository/*`, `dto/*` (`CitationDto`, `RejectedFileDto`, `SourceVerificationResponse`, `DatasetSummaryResponse`, `DatasetVersionResponse`, `DatasetAssetResponse`, `DatasetVerificationResponse`, `FileDiffEntry`, `DiffCategory`).
- **Module 2: Model Registry (`com.trustmesh.model.*`):**
  - `entity/AiModel.java`, `entity/ModelVersion.java`, `entity/ApprovalStatus.java` (`PENDING`, `APPROVED`, `FLAGGED`, `QUARANTINED`).
  - `service/ModelIntegrityService.java`, `controller/ModelController.java`, `repository/*`, `dto/*` — Artifact SHA-256 registration, org-RSA-2048 signing (`SECURITY_APPROVER` / `ORG_ADMIN` only), runtime binary verification flagging mismatches + logging `TAMPER` incidents.
- **Module 3: Inference Monitoring (`com.trustmesh.inference.*`):**
  - `entity/InferenceLog.java`, `entity/VerificationStatus.java` (`TRUSTED`, `MODEL_MISMATCH`, `DRIFT_DETECTED`).
  - `service/InferenceMonitoringService.java`, `controller/InferenceController.java`, `repository/*`, `dto/*` — Verifies runtime model SHA-256 against `ModelVersion`, calculates rolling baseline mean/stddev for `confidenceScore` and `inputBrightnessMean`, marks `>2.5σ` as `DRIFT_DETECTED` + logs `DRIFT` incident, marks hash mismatch as `MODEL_MISMATCH` + logs `TAMPER` incident.
- **Module 4: Provenance & Dashboard (`com.trustmesh.provenance.*`):**
  - `entity/SecurityIncident.java`, `service/ProvenanceService.java`, `controller/ProvenanceController.java`, `repository/*`, `dto/*` — Full 4-step trace (`InferenceLog -> ModelVersion -> DatasetVersion -> Dataset`), dashboard KPIs & pipeline health percentages, and recent incident stream.
- **AI Agent Gateway (`com.trustmesh.agent.*`):**
  - `service/AgentService.java`, `controller/AgentProxyController.java`, `dto/*` — Proxies `/api/agent/chat` to Python `:8000` (with topic/injection guardrail + Java deterministic fallback), executes `ROLLBACK_MODEL`, `QUARANTINE_DATASET`, `SCHEDULE_RETRAIN`, and exposes `verifyDatasetSource(datasetName, sourceClaim, fileNames)` calling Python `/api/agent/verify-source` with Java fallback.
- **Tests (`backend/src/test/java/com/trustmesh/`):**
  - `TrustmeshBackendApplicationTests.java`, `auth/AuthAndMultiTenantTest.java`, `crypto/CryptoUtilsTest.java`, `crypto/ImageFingerprintUtilsTest.java`, `dataset/DatasetControllerTest.java`, `model/ModelControllerTest.java`, `inference/InferenceAndProvenanceControllerTest.java`, `agent/AgentControllerTest.java` (18 JUnit tests total).

### React Frontend (`frontend/src/`, port `5173`)
- **Theme & Entry:**
  - `index.css` — Seafoam mist (`#e4eff0`), muted teal sidebar (`#659da0`), frosted aqua-slate (`#a6cbcd/85`) claymorphism/glassmorphism tokens (`clay-surface`, `clay-button`, `clay-pill`, `clay-input`), Inter + JetBrains Mono fonts.
  - `main.jsx`, `App.jsx` — Auth-gated layout, sidebar org/user/role footer, Overview dashboard (`Home` KPIs, incident split, safety scorecard, `Start Fresh`), tab switching, floating `AgentCopilotDrawer`.
- **Auth & API:**
  - `context/AuthContext.jsx`, `context/useAuth.js` — JWT + user persistence in `localStorage`, demo login switcher, automatic logout on `401`.
  - `api/trustmeshApi.js` — Axios client targeting `/api`, attaching `Bearer <token>` + `X-User-Role`, exports all endpoint calls + org-partitioned offline demo fallbacks (`getDemoDataForOrg`).
  - `utils/formatters.js` — Client SHA-256 helper (`computeFileSha256`), `truncateHash`, `formatBytes`, `formatTimestamp`.
- **Views (`frontend/src/views/`):**
  - `LoginView.jsx` — Sign In / Register New Organization tabs + 1-click Demo Login buttons.
  - `DatasetIntegrityView.jsx` — Drag-and-drop dataset registration (`Data Source / Claim Description` input, animated multi-source live progress box checking Kaggle/Hugging Face/IEEE/`data.gov.in`/NCBI/GeeksforGeeks/Wikipedia blocklist, `422` red alert banner, amber auto-removed file warning, clickable **Verified Citations** pills per dataset & asset, and Merkle/dHash batch diff table).
  - `ModelRegistryView.jsx` — Register model artifacts (`Add New AI Brain`), RSA sign-off (`Approve`), and live binary tamper check (`Check Live AI File`).
  - `InferenceExplorerView.jsx` — Filterable prediction history (`Live AI History`), `Test a Live Prediction` simulator modal, and click-to-open `LineageDrawer`.
- **Components (`frontend/src/components/`):**
  - `AgentCopilotDrawer.jsx` — Slide-over "TRUSTMESH Helper" chat drawer with 4 one-click demo chips, tool-usage pills, and inline remediation action buttons.
  - `LineageDrawer.jsx` — 4-step "AI Proof Card" slide-over + downloadable Safety Pass.
  - `GlassCard.jsx`, `StatusBadge.jsx`, `CopyHashButton.jsx`, `ModalShell.jsx`, `core/magnetic.jsx`.

### Database & Test Samples
- `database/schema.sql` — Reference DDL for `organizations`, `users`, `datasets`, `dataset_versions`, `dataset_assets`, `ai_models`, `model_versions`, `inference_logs`, `security_incidents`.
- `database/README.md` — H2 persistence notes.
- `test-samples/datasets/` — `baseline/`, `clean-verify/`, `tampered-verify/` PNGs (used by UI and `DatasetControllerTest`).
- `test-samples/models/` — `model_v1_valid.onnx`, `model_v1_tampered.onnx`.
- `test-samples/source-verification-demo/` — 10 presentation-ready folders (`verified/01..05` for Kaggle, Hugging Face, `data.gov.in`, NCBI, IEEE/GFG; `unverified/06..10` for Wikipedia, Medium/WordPress, Reddit/Quora, Social/Spoof, and Mixed partial auto-remove) with `README.md` guide.

---

## 4. Database Schema Overview (`database/schema.sql`)

| Table | Key Columns | Purpose |
|---|---|---|
| `organizations` | `id`, `name`, `slug` (unique), `rsa_public_key`, `rsa_private_key` | Multi-tenant isolation + org RSA-2048 keys |
| `users` | `id`, `org_id` (FK), `full_name`, `email` (unique), `password_hash`, `role` | Org-scoped user accounts & RBAC roles |
| `datasets` | `id`, `org_id` (FK), `name`, `status` (`VERIFIED`/`DRIFT_DETECTED`/`FLAGGED`), `updated_at` | Logical dataset containers (`UNIQUE(org_id, name)`) |
| `dataset_versions` | `id`, `dataset_id` (FK), `version_number`, `merkle_root`, `source_claim`, `verification_status`, `verification_summary`, `citations_json` | Immutable version snapshots + AI verification metadata & citations |
| `dataset_assets` | `id`, `dataset_version_id` (FK), `file_name`, `sha256_hash`, `perceptual_hash`, `file_size`, `citation_url`, `citation_domain` | Per-file SHA-256, 8×8 dHash, and source citation |
| `ai_models` | `id`, `org_id` (FK), `model_name` | Logical AI models (`UNIQUE(org_id, model_name)`) |
| `model_versions` | `id`, `org_id` (FK), `ai_model_id` (FK), `training_dataset_version_id`, `version_tag`, `sha256_fingerprint`, `digital_signature`, `signature_verified`, `approval_status` | Registered model versions + RSA-2048 approval state |
| `inference_logs` | `id`, `org_id` (FK), `model_version_id`, `input_image_hash`, `input_brightness_mean`, `output_prediction`, `confidence_score`, `model_fingerprint_used`, `execution_env`, `verification_status` | Live prediction checks (`TRUSTED`, `MODEL_MISMATCH`, `DRIFT_DETECTED`) |
| `security_incidents` | `id`, `org_id` (FK), `incident_type` (`TAMPER`/`DRIFT`/`UNVERIFIED_DATA_REJECTED`/`REMEDIATION`), `severity`, `target_entity_type`, `target_entity_id`, `title`, `description`, `resolved` | Audit/alert stream displayed on Overview |

---

## 5. REST API Reference

### Spring Boot (`http://localhost:8080/api`)
- **Auth (`/api/auth`) — Public: `/login`, `/register-company`; Authenticated: others**
  - `POST /api/auth/login` — Email/password login -> JWT + user profile.
  - `POST /api/auth/register-company` — Creates org + RSA keys + initial `ORG_ADMIN`.
  - `GET /api/auth/me` — Current authenticated user context.
  - `GET /api/auth/users`, `POST /api/auth/users` (`ORG_ADMIN` only) — List/add org users.
- **Datasets (`/api/datasets`)**
  - `POST /api/datasets/register` (`multipart/form-data`: `datasetName`, `contributor`, optional `sourceClaim`, `files[]`) — Runs AI source verification + auto-removal gate; returns `201` with citations/rejectedFiles or `422` + logs `UNVERIFIED_DATA_REJECTED`.
  - `POST /api/datasets/{datasetId}/verify-upload` (`multipart/form-data`: `files[]`) — Computes Merkle match + per-file dHash diff.
  - `GET /api/datasets`, `GET /api/datasets/{datasetId}`, `GET /api/datasets/{datasetId}/versions`, `DELETE /api/datasets/{datasetId}`.
- **Models (`/api/models`)**
  - `GET /api/models`, `GET /api/models/{versionId}`, `DELETE /api/models/{versionId}`.
  - `POST /api/models/register` (supports `multipart/form-data` with `file` OR `application/json` with `sha256Fingerprint`).
  - `POST /api/models/{versionId}/approve` (`SECURITY_APPROVER` or `ORG_ADMIN` only) — Signs model SHA-256 with org's RSA-2048 private key.
  - `POST /api/models/{versionId}/verify-integrity` (`multipart/form-data` or `application/json`) — Verifies deployed binary hash; flags & logs `TAMPER` on mismatch.
- **Inferences (`/api/inferences`)**
  - `GET /api/inferences` (optional `?status=`), `GET /api/inferences/{id}`, `POST /api/inferences/log`.
- **Provenance (`/api/provenance`)**
  - `GET /api/provenance/dashboard-summary`, `GET /api/provenance/trace/{inferenceId}`, `GET /api/provenance`.
- **Agent Gateway (`/api/agent`)**
  - `POST /api/agent/chat` — Guardrail + forwards to Python `:8000/api/agent/chat` with Java fallback.
  - `POST /api/agent/remediate` — Executes `ROLLBACK_MODEL` / `QUARANTINE_DATASET` (`SECURITY_APPROVER` or `ORG_ADMIN`) or `SCHEDULE_RETRAIN` (any write role; `AUDITOR` is blocked on all write routes).

### Python FastAPI (`http://127.0.0.1:8000`)
- `GET /health` — Service status, Gemini config status, model name, backend URL.
- `POST /api/agent/chat` — Guardrail + Gemini tool calling (`4` backend/PSI tools) + fallback.
- `POST /api/agent/verify-source` — Accepts `{dataset_name, source_claim, file_names}` -> Google Search Grounding + strict whitelist (`gov`, `ieee.org`, `geeksforgeeks.org`, `arxiv.org`, `huggingface.co`, `kaggle.com`, `data.gov.in`, `ncbi.nlm.nih.gov`, `sciencedirect.com`, `acm.org`, `springer.com`, `nature.com`) + explicit Wikipedia/blog rejection + per-file filter.

---

## 6. Seeded Demo Accounts (Password: `Password123!`)
- **AeroVision Defense (`aerovision.ai`):**
  - `admin@aerovision.ai` (`ORG_ADMIN`)
  - `engineer@aerovision.ai` (`ML_ENGINEER`)
  - `approver@aerovision.ai` (`SECURITY_APPROVER`)
- **MedScan Diagnostics (`medscan.io`):**
  - `admin@medscan.io` (`ORG_ADMIN`)
  - `approver@medscan.io` (`SECURITY_APPROVER`)

---

## 7. Run & Test Commands

### macOS (VS Code — 3 Terminals at Project Root)
```zsh
# Terminal 1: Python AI Agent (:8000)
npm run agent

# Terminal 2: Spring Boot Backend (:8080)
npm run backend

# Terminal 3: React + Vite Frontend (:5173)
npm start

# Run full test & lint suite:
npm test
```

### Windows PowerShell (VS Code — 3 Terminals at Project Root)
```powershell
# Terminal 1: Python AI Agent (:8000)
agent-service\.venv\Scripts\uvicorn agent_copilot:app --app-dir agent-service --host 0.0.0.0 --port 8000

# Terminal 2: Spring Boot Backend (:8080)
cd backend; .\mvnw.cmd spring-boot:run

# Terminal 3: React + Vite Frontend (:5173)
npm --prefix frontend start
```
*(Tests on Windows: `agent-service\.venv\Scripts\pytest agent-service -v`, `cd backend; .\mvnw.cmd test`, `npm --prefix frontend run build`, `npm --prefix frontend run lint`.)*
