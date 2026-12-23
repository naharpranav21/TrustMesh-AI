# TrustMesh AI — Complete Codebase Technical Audit

---

## 1. High-Level Architecture & Tech Stack

### Verified Languages, Frameworks, Libraries & Databases
- **Frontend (`frontend/package.json` — JavaScript/JSX, NOT TypeScript):**
  - `react` `^19.3.1`, `react-dom` `^19.3.1`
  - `vite` `^8.4.0` with `@vitejs/plugin-react` `^6.3.0`
  - `tailwindcss` `^4.3.5` with `@tailwindcss/vite` `^4.3.5`
  - `axios` `^1.22.0` (HTTP client with interceptors)
  - `lucide-react` `^1.87.0` (icons)
  - `motion` `^15.0.0` (spring animations in `Magnetic`/`MagneticButton`)
  - `oxlint` `^1.94.0` (linter)
  - Note: `@types/react` and `@types/react-dom` are listed in `devDependencies`, but there is no `tsconfig.json` and all frontend source files are `.js`/`.jsx`.
- **Backend (`backend/pom.xml`):**
  - Java `21` (compiled & run on Temurin JDK `25.0.5.1` in local dev setup), Spring Boot `4.2.0` (`spring-boot-starter-parent`)
  - `spring-boot-starter-webmvc`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `spring-boot-h2console`
  - `com.h2database:h2` (file-backed H2 in `MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`)
  - `lombok`
  - Jackson 3 (`tools.jackson.databind.ObjectMapper` alongside `com.fasterxml.jackson.annotation.JsonProperty`)
  - Java standard library crypto (`java.security.MessageDigest`, `KeyPairGenerator`, `Signature`, `SecretKeyFactory` PBKDF2, `javax.crypto.Mac` HmacSHA256, `javax.imageio.ImageIO`)
  - Testing: `spring-boot-starter-webmvc-test`, `spring-boot-starter-data-jpa-test`, `spring-boot-starter-validation-test`
  - Note: Spring Security is **not** installed; authentication and RBAC are custom servlet-filter + `ThreadLocal` implementations. No Docker/Kubernetes/Compose files exist (`docker-compose.yml` is absent).
- **Database (`database/` & `backend/src/main/resources/application.yml`):**
  - **H2 embedded file database** (`database/trustmesh.mv.db`) running in **PostgreSQL compatibility mode** (`jdbc:h2:file:../database/trustmesh;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH`) — there is **no standalone PostgreSQL server** running right now; Hibernate `ddl-auto: update` manages runtime tables against `trustmesh.mv.db`.
- **AI Agent Microservice (`agent-service/requirements.txt`):**
  - Python `3.9.6` (`.venv`)
  - `fastapi>=0.115.0`, `uvicorn[standard]>=0.32.0`
  - `google-genai>=1.0.0` (Google Gen AI SDK, targeting `gemini-3.1-flash-lite` / `gemini-3-flash-preview`)
  - `httpx>=0.27.0`, `pydantic>=2.9.0`, `python-dotenv>=1.0.1`, `pytest>=8.3.0`

### High-Level Architecture & Port/Protocol Flow
```text
┌──────────────────────────────────────────────────────────────────────────────┐
│ Browser (React 19 + Vite UI)                         http://localhost:5173   │
│  - axios baseURL: "/api" (Authorization: Bearer <JWT>, X-User-Role: <role>)  │
└──────────────────────────────────┬───────────────────────────────────────────┘
                                   │ HTTP/JSON & multipart/form-data
                                   ▼
┌──────────────────────────────────────────────────────────────────────────────┐
│ Vite Dev Server Proxy (frontend/vite.config.js)      http://localhost:5173   │
│  - Proxies "/api/*" ──► http://localhost:8080/api/*                          │
└──────────────────────────────────┬───────────────────────────────────────────┘
                                   │ HTTP/REST (JSON / Multipart)
                                   ▼
┌──────────────────────────────────────────────────────────────────────────────┐
│ Spring Boot Gateway & Core API (backend/)            http://localhost:8080   │
│  - SecurityHeadersFilter ─► CorsFilter ─► JwtAuthFilter ─► TenantContext     │
│  - Controllers: Auth, Dataset, Model, Inference, Provenance, AgentProxy      │
│  - Spring Data JPA / Hibernate 7.4                                           │
└───────────┬──────────────────────────────────────────┬───────────────────────┘
            │ JDBC (Local File)                        │ java.net.http.HttpClient
            │                                          │ POST http://127.0.0.1:8000/api/agent/chat
            ▼                                          │ (forwards Authorization header)
┌───────────────────────────────┐                      ▼
│ H2 DB (PostgreSQL Mode)       │     ┌────────────────────────────────────────┐
│ database/trustmesh.mv.db      │     │ FastAPI Agent Service (agent-service/) │
│ (Reference: database/schema.sql)    │  http://127.0.0.1:8000                 │
└───────────────────────────────┘     │  - Guardrail + Gemini Function Calling │
                                      │  - Tools call Spring Boot over HTTP    │
                                      │    (http://127.0.0.1:8080/api/...)     │
                                      └────────────────────┬───────────────────┘
                                                           │ HTTPS (Google Gen AI SDK)
                                                           ▼
                                               ┌────────────────────────┐
                                               │ Google Gemini API      │
                                               │ gemini-3.1-flash-lite  │
                                               └────────────────────────┘
```

---

## 2. Complete Directory & File-by-File Inventory

### Folder Tree (Excluding `node_modules`, `.git`, `target`, `__pycache__`, `dist`, `.venv`, `.pytest_cache`)
```text
trustmesh-ai/
├── .gitignore
├── .vscode/settings.json
├── README.md
├── package.json
├── technical_audit.md
├── agent-service/
│   ├── .env
│   ├── .env.example
│   ├── agent_copilot.py
│   ├── requirements.txt
│   └── test_agent_copilot.py
├── backend/
│   ├── mvnw, mvnw.cmd, pom.xml, .mvn/wrapper/maven-wrapper.properties
│   └── src/
│       ├── main/
│       │   ├── java/com/trustmesh/
│       │   │   ├── TrustmeshBackendApplication.java
│       │   │   ├── agent/
│       │   │   │   ├── controller/AgentProxyController.java
│       │   │   │   ├── dto/{AgentChatRequest,AgentChatResponse,RemediationRequest,RemediationResponse,SuggestedActionDto}.java
│       │   │   │   └── service/AgentService.java
│       │   │   ├── auth/
│       │   │   │   ├── controller/AuthController.java
│       │   │   │   ├── dto/{AuthResponse,CreateUserRequest,LoginRequest,RegisterCompanyRequest,UserProfileResponse}.java
│       │   │   │   ├── entity/{AppUser,Organization,Role}.java
│       │   │   │   ├── repository/{AppUserRepository,OrganizationRepository}.java
│       │   │   │   ├── security/{AuthenticatedUser,JwtAuthFilter,JwtTokenService,TenantContext}.java
│       │   │   │   └── service/AuthService.java
│       │   │   ├── config/{CorsConfig,DataSeeder,GlobalExceptionHandler,SecurityHeadersFilter}.java
│       │   │   ├── crypto/{CryptoUtils,ImageFingerprintUtils}.java
│       │   │   ├── dataset/
│       │   │   │   ├── controller/DatasetController.java
│       │   │   │   ├── dto/{DatasetAssetResponse,DatasetSummaryResponse,DatasetVerificationResponse,DatasetVersionResponse,DiffCategory,FileDiffEntry}.java
│       │   │   │   ├── entity/{Dataset,DatasetAsset,DatasetVersion}.java
│       │   │   │   ├── repository/{DatasetAssetRepository,DatasetRepository,DatasetVersionRepository}.java
│       │   │   │   └── service/DatasetIntegrityService.java
│       │   │   ├── inference/
│       │   │   │   ├── controller/InferenceController.java
│       │   │   │   ├── dto/{InferenceLogResponse,LogInferenceRequest}.java
│       │   │   │   ├── entity/{InferenceLog,VerificationStatus}.java
│       │   │   │   ├── repository/InferenceLogRepository.java
│       │   │   │   └── service/InferenceMonitoringService.java
│       │   │   ├── model/
│       │   │   │   ├── controller/ModelController.java
│       │   │   │   ├── dto/{ModelIntegrityResponse,ModelVersionResponse,RegisterModelRequest,VerifyModelIntegrityRequest}.java
│       │   │   │   ├── entity/{AiModel,ApprovalStatus,ModelVersion}.java
│       │   │   │   ├── repository/{AiModelRepository,ModelVersionRepository}.java
│       │   │   │   └── service/ModelIntegrityService.java
│       │   │   └── provenance/
│       │   │       ├── controller/ProvenanceController.java
│       │   │       ├── dto/{DashboardSummaryResponse,ProvenanceTraceResponse}.java
│       │   │       ├── entity/SecurityIncident.java
│       │   │       ├── repository/SecurityIncidentRepository.java
│       │   │       └── service/ProvenanceService.java
│       │   └── resources/application.yml
│       └── test/
│           ├── java/com/trustmesh/
│           │   ├── TrustmeshBackendApplicationTests.java
│           │   ├── agent/AgentControllerTest.java
│           │   ├── auth/AuthAndMultiTenantTest.java
│           │   ├── crypto/{CryptoUtilsTest,ImageFingerprintUtilsTest}.java
│           │   ├── dataset/DatasetControllerTest.java
│           │   ├── inference/InferenceAndProvenanceControllerTest.java
│           │   └── model/ModelControllerTest.java
│           └── resources/application.yml
├── database/{README.md,schema.sql,trustmesh.mv.db}
├── frontend/
│   ├── .oxlintrc.json, index.html, package.json, package-lock.json, vite.config.js
│   ├── public/favicon.svg
│   └── src/
│       ├── App.jsx, index.css, main.jsx
│       ├── api/trustmeshApi.js
│       ├── components/{AgentCopilotDrawer,CopyHashButton,GlassCard,LineageDrawer,ModalShell,StatusBadge}.jsx
│       ├── components/core/magnetic.jsx
│       ├── context/{AuthContext,useAuth}.js(x)
│       ├── utils/formatters.js
│       └── views/{DatasetIntegrityView,InferenceExplorerView,LoginView,ModelRegistryView}.jsx
└── test-samples/
    ├── README.md
    ├── datasets/{baseline,clean-verify,tampered-verify}/*.png
    └── models/{model_v1_tampered.onnx,model_v1_valid.onnx}
```

### File-by-File Inventory

#### Root & Workspace Config
- `package.json`: Defines shortcut scripts (`agent`, `backend`, `frontend`, `start`, `test`) invoking `agent-service/.venv`, `backend/mvnw`, and `frontend/package.json`.
- `README.md`: Quick-start documentation referencing `agent-service/`, `backend/`, `frontend/`, `.env`, and VS Code terminal commands.
- `.gitignore`: Ignores `.env`, `.venv`, `node_modules/`, `target/`, `dist/`, `.DS_Store`, `.vscode/`, and `database/*.db`.
- `.vscode/settings.json`: Enables VS Code Java null-analysis setting.

#### Python Microservice (`agent-service/`)
- `agent-service/requirements.txt`: Declares Python dependencies (`fastapi`, `uvicorn`, `google-genai`, `httpx`, `pydantic`, `python-dotenv`, `pytest`).
- `agent-service/.env` & `agent-service/.env.example`: Environment config template/values (`GEMINI_API_KEY`, `GEMINI_MODEL`, `TRUSTMESH_BACKEND_URL`) loaded by `agent_copilot.py`.
- `agent-service/agent_copilot.py`: FastAPI application exposing `/health` and `/api/agent/chat`, implementing topic guardrails, 4 deterministic backend-calling tools, PSI trend/forecast math, and Gemini function-calling integration; called by Spring Boot `AgentService.java` and calls Spring Boot REST APIs via `httpx`.
- `agent-service/test_agent_copilot.py`: Pytest suite verifying `/health`, off-topic/prompt-injection guardrails, tool path-traversal validation, and mocked PSI forecasting on `agent_copilot.py`.

#### Backend Core & Config (`backend/src/main/java/com/trustmesh/`)
- `TrustmeshBackendApplication.java`: Spring Boot main entrypoint that sets `trustmesh.db.dir` based on working directory and boots all packages.
- `config/CorsConfig.java`: Registers global CORS mappings and a highest-precedence `CorsFilter` allowing `localhost:5173` and `127.0.0.1:5173` with `Authorization`, `Content-Type`, and `X-User-Role`.
- `config/SecurityHeadersFilter.java`: Servlet filter attaching `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`, and `Cache-Control: no-store` on `/api/**`.
- `config/GlobalExceptionHandler.java`: `@RestControllerAdvice` mapping `ResponseStatusException`, malformed JSON, upload size errors (`50MB`), and generic exceptions to JSON error payloads.
- `config/DataSeeder.java`: Startup `ApplicationRunner` seeding two isolated organizations (`AeroVision Defense`, `MedScan Diagnostics`), users, RSA-2048 keys, datasets, models, inference logs, and security incidents when the DB is empty; depends on all JPA repositories and `CryptoUtils`.
- `backend/src/main/resources/application.yml`: Configures port `8080`, H2 PostgreSQL-mode datasource, disabled H2 console (`TRUSTMESH_H2_CONSOLE:false`), Hibernate `ddl-auto: update`, `50MB` multipart cap, JWT secret/TTL, and `http://127.0.0.1:8000/api/agent/chat`.

#### Crypto Package (`com.trustmesh.crypto`)
- `crypto/CryptoUtils.java`: Provides SHA-256 hex digesting, binary Merkle root computation, RSA-2048 keypair generation, `SHA256withRSA` sign/verify, and PBKDF2-HMAC-SHA256 password hashing; used by `AuthService`, `DatasetIntegrityService`, `ModelIntegrityService`, `InferenceMonitoringService`, `AgentService`, and `DataSeeder`.
- `crypto/ImageFingerprintUtils.java`: Computes 64-bit 8×8 perceptual difference hashes (`dHash`) from grayscale resized (`9×8`) images and Hamming distance; used by `DatasetIntegrityService`.

#### Auth & Multi-Tenancy Package (`com.trustmesh.auth`)
- `auth/entity/Role.java`: Enum defining `ORG_ADMIN`, `CONTRIBUTOR`, `ML_ENGINEER`, `SECURITY_APPROVER`, `AUDITOR`; used across `AppUser`, `TenantContext`, `AuthService`, `ModelIntegrityService`, `AgentService`.
- `auth/entity/Organization.java`: JPA entity mapped to `organizations`, holding company metadata and RSA-2048 public/private PEM keys; used by `OrganizationRepository`, `AuthService`, `ModelIntegrityService`, `AgentService`, `DataSeeder`.
- `auth/entity/AppUser.java`: JPA entity mapped to `users`, storing `orgId`, `fullName`, unique `email`, PBKDF2 `passwordHash`, and `role`; used by `AppUserRepository`, `AuthService`, `DataSeeder`.
- `auth/repository/OrganizationRepository.java` & `AppUserRepository.java`: Spring Data JPA interfaces for tenant and user lookups.
- `auth/security/AuthenticatedUser.java`: Java record holding `userId`, `orgId`, `orgName`, `orgSlug`, `role`, `email`, `fullName`; stored in `TenantContext`.
- `auth/security/JwtTokenService.java`: Generates and validates HS256 JWTs (`alg=HS256` check, constant-time signature comparison, expiry validation) via `Mac` and `ObjectMapper`; called by `AuthService` and `JwtAuthFilter`.
- `auth/security/JwtAuthFilter.java`: `OncePerRequestFilter` enforcing `Authorization: Bearer <token>` on `/api/**` (except exact `/api/auth/login` and `/api/auth/register-company` and `OPTIONS`), populating and clearing `TenantContext`.
- `auth/security/TenantContext.java`: `ThreadLocal` holder providing `requireOrgId()`, `requireUserId()`, `requireWriteAccess()` (blocks `AUDITOR`), and `requireRole(...)`; called by all domain services and `AuthService`.
- `auth/dto/{LoginRequest,RegisterCompanyRequest,CreateUserRequest,UserProfileResponse,AuthResponse}.java`: Request/response records consumed by `AuthController` and `AuthService`.
- `auth/service/AuthService.java`: Handles login verification, new organization onboarding + RSA key generation, profile lookup, and `ORG_ADMIN`-scoped team user management.
- `auth/controller/AuthController.java`: Exposes `/api/auth/login`, `/api/auth/register-company`, `/api/auth/me`, and `/api/auth/users` GET/POST.

#### Dataset Package (`com.trustmesh.dataset`)
- `dataset/entity/{Dataset,DatasetVersion,DatasetAsset}.java`: JPA hierarchy (`datasets` -> `dataset_versions` -> `dataset_assets`) with `(org_id, name)` unique constraint on `Dataset`.
- `dataset/repository/{DatasetRepository,DatasetVersionRepository,DatasetAssetRepository}.java`: JPA repositories supporting org-scoped dataset queries and latest version lookup.
- `dataset/dto/{DatasetSummaryResponse,DatasetVersionResponse,DatasetAssetResponse,DatasetVerificationResponse,FileDiffEntry,DiffCategory}.java`: DTOs returned by `DatasetIntegrityService` and `DatasetController`.
- `dataset/service/DatasetIntegrityService.java`: Implements tenant-scoped baseline ingestion, filename sanitization, Merkle root + perceptual `dHash` verification diffing, and dataset CRUD; called by `DatasetController`.
- `dataset/controller/DatasetController.java`: REST controller under `/api/datasets` handling multipart baseline registration, verification uploads, and version listing.

#### Model Package (`com.trustmesh.model`)
- `model/entity/{AiModel,ModelVersion,ApprovalStatus}.java`: JPA entities for logical models and concrete versions (`PENDING`, `APPROVED`, `FLAGGED`) with `(org_id, model_name)` unique constraint on `AiModel`.
- `model/repository/{AiModelRepository,ModelVersionRepository}.java`: Tenant-scoped model repositories; also used by `InferenceMonitoringService`, `ProvenanceService`, and `AgentService`.
- `model/dto/{RegisterModelRequest,VerifyModelIntegrityRequest,ModelVersionResponse,ModelIntegrityResponse}.java`: Request/response DTOs supporting both JSON and multipart field variants.
- `model/service/ModelIntegrityService.java`: Handles model version registration, `SECURITY_APPROVER`/`ORG_ADMIN`-restricted RSA signing (`approveModel`), live SHA-256 verification (logging `TAMPER` incidents on mismatch), and dataset version linking.
- `model/controller/ModelController.java`: REST endpoints under `/api/models` accepting both `multipart/form-data` and `application/json`.

#### Inference Package (`com.trustmesh.inference`)
- `inference/entity/{InferenceLog,VerificationStatus}.java`: JPA entity storing input hash, brightness mean, prediction, confidence, runtime model fingerprint, environment, `orgId`, and `TRUSTED`/`MODEL_MISMATCH`/`DRIFT_DETECTED`.
- `inference/repository/InferenceLogRepository.java`: Tenant-scoped queries including rolling top-30 `TRUSTED` baseline retrieval; used by `InferenceMonitoringService` and `ProvenanceService`.
- `inference/dto/{LogInferenceRequest,InferenceLogResponse}.java`: Inference request and enriched response records (including linked dataset metadata).
- `inference/service/InferenceMonitoringService.java`: Verifies runtime model SHA-256 against registered `ModelVersion`, runs rolling baseline 2.5σ anomaly detection on confidence & brightness, and emits `TAMPER` or `DRIFT` `SecurityIncident` rows.
- `inference/controller/InferenceController.java`: Exposes `/api/inferences`, `/api/inferences/{id}`, and `/api/inferences/log`.

#### Provenance Package (`com.trustmesh.provenance`)
- `provenance/entity/SecurityIncident.java`: JPA entity storing org-scoped `TAMPER`, `DRIFT`, and `REMEDIATION` audit/incident events.
- `provenance/repository/SecurityIncidentRepository.java`: Tenant-scoped incident queries; used by `ProvenanceService`, `ModelIntegrityService`, `InferenceMonitoringService`, and `AgentService`.
- `provenance/dto/{DashboardSummaryResponse,ProvenanceTraceResponse}.java`: KPI aggregation + 4-step provenance trace response DTOs.
- `provenance/service/ProvenanceService.java`: Computes org-scoped KPI metrics, pipeline health percentages, incident feeds, and full `InferenceLog` -> `ModelVersion` -> `DatasetVersion` -> `Dataset` trace chains; called by `ProvenanceController` and `AgentService`.
- `provenance/controller/ProvenanceController.java`: Exposes `/api/provenance/trace/{inferenceId}`, `/api/provenance/dashboard-summary`, and `/api/provenance`.

#### Agent Proxy Package (`com.trustmesh.agent`)
- `agent/dto/{AgentChatRequest,AgentChatResponse,SuggestedActionDto,RemediationRequest,RemediationResponse}.java`: DTOs bridging React, Spring Boot, and FastAPI `/api/agent/*` contracts.
- `agent/service/AgentService.java`: Enforces `TenantContext` + topic guardrail on `/chat`, proxies authenticated chat requests to Python FastAPI (`127.0.0.1:8000`) with a Spring Boot fallback if FastAPI is unreachable, and executes RBAC-checked `ROLLBACK_MODEL`, `QUARANTINE_DATASET`, and `SCHEDULE_RETRAIN` actions.
- `agent/controller/AgentProxyController.java`: Exposes `POST /api/agent/chat` and `POST /api/agent/remediate`.

#### Backend Tests (`backend/src/test/`)
- `resources/application.yml`: Configures isolated in-memory H2 (`jdbc:h2:mem:trustmesh_test`, `ddl-auto: create-drop`) for test runs.
- `TrustmeshBackendApplicationTests.java`: Spring context smoke test.
- `crypto/{CryptoUtilsTest,ImageFingerprintUtilsTest}.java`: Unit tests for SHA-256, Merkle tree, RSA signatures, perceptual `dHash`, and Hamming distance.
- `auth/AuthAndMultiTenantTest.java`: Integration tests verifying `401` on unauthenticated calls, cross-tenant `404` isolation, `403` RBAC rules (`ML_ENGINEER` approval block, `AUDITOR` write block), and new company onboarding.
- `dataset/DatasetControllerTest.java`: Tests dataset registration and diff detection (`UNCHANGED`, `MODIFIED`, `NEAR_DUPLICATE`, `ADDED`, `DELETED`) using synthetic PNGs and `../test-samples`.
- `model/ModelControllerTest.java`: Tests dataset-linked model registration, RSA approval, clean verification, and tamper flagging.
- `inference/InferenceAndProvenanceControllerTest.java`: Tests seeded KPIs, rolling 2.5σ drift flagging, runtime model mismatch flagging, and provenance tracing.
- `agent/AgentControllerTest.java`: Tests off-topic guardrails, chat telemetry response, `403` RBAC blocking `ML_ENGINEER` remediation, and `200` `SECURITY_APPROVER` rollback.

#### Database & Test Samples (`database/`, `test-samples/`)
- `database/schema.sql`: Reference SQL DDL matching the JPA entities; `database/README.md` documents local H2 JDBC setup; `database/trustmesh.mv.db` stores runtime data.
- `test-samples/datasets/{baseline,clean-verify,tampered-verify}/*.png` & `test-samples/models/*.onnx`: Real PNG and ONNX binary fixtures for manual and automated testing.

#### Frontend (`frontend/`)
- `index.html` & `public/favicon.svg`: HTML shell loading Google Fonts (`Inter`, `JetBrains Mono`) and mounting `src/main.jsx`.
- `vite.config.js`: Configures `@` path alias to `src`, root-hoisted cache dir (`../node_modules/.vite`), and `/api` proxy to `http://localhost:8080`.
- `.oxlintrc.json`: Configures `react` and `oxc` lint plugins (`rules-of-hooks`, `only-export-components`).
- `src/index.css`: Tailwind v4 `@theme` modular scale tokens, Inter typography defaults, and glassmorphism/claymorphism utility classes (`.clay-surface`, `.clay-button`, `.clay-pill`, `.clay-input`).
- `src/main.jsx`: Mounts `<App />` wrapped in `<AuthProvider>`.
- `src/api/trustmeshApi.js`: Axios client (`baseURL: '/api'`) injecting `Authorization` and `X-User-Role`, triggering logout on `401`, exposing REST helpers for all modules, and storing company-partitioned `DEMO_FALLBACK_BY_ORG`.
- `src/context/useAuth.js` & `src/context/AuthContext.jsx`: Manages persisted `localStorage` JWT + user profile, login/register API calls, offline demo sign-in (`Password123!`), and global `401` logout hook; consumed by `App.jsx` and all views/drawers.
- `src/utils/formatters.js`: Provides `truncateHash`, `formatTimestamp`, `formatBytes`, and WebCrypto browser-side `computeFileSha256`.
- `src/components/core/magnetic.jsx`: Spring-physics hover components (`Magnetic`, `MagneticButton`) built with `motion/react`; used across `App.jsx`, `LoginView.jsx`, `AgentCopilotDrawer.jsx`, and all feature views.
- `src/components/{GlassCard,ModalShell,CopyHashButton,StatusBadge}.jsx`: Reusable glass/clay containers, modal dialog wrapper, clipboard copy button, and color-coded plain-English status/role badges.
- `src/components/LineageDrawer.jsx`: Slide-over **AI Proof Card** drawer querying `/api/provenance/trace/{id}` (with offline fallback) and generating downloadable `.txt` Safety Pass certificates; opened from `InferenceExplorerView.jsx`.
- `src/components/AgentCopilotDrawer.jsx`: Floating **Ask AI Helper** trigger and **TRUSTMESH Helper** chat drawer calling `/api/agent/chat` and `/api/agent/remediate`, displaying tool-call pills, guardrail alert banners, and local preview simulations; mounted in `App.jsx`.
- `src/views/LoginView.jsx`: Authentication screen with Sign In / Register Organization tabs and 3 one-click Demo Login buttons (`AeroVision (Approver)`, `AeroVision (ML Engineer)`, `MedScan (Admin)`).
- `src/App.jsx`: Top-level layout gating unauthenticated users to `LoginView`, rendering sidebar navigation + tenant/user footer, **Home** KPI cards, alert feed, and health scorecard, and switching between the 4 views.
- `src/views/DatasetIntegrityView.jsx`: **Check Training Photos** screen handling drag-and-drop baseline uploads, target selection/verification, diff category filtering, and client-side fallback comparison.
- `src/views/ModelRegistryView.jsx`: **Check AI Brain (Model)** screen showing model cards, registration modal, RBAC-gated admin approval, and live binary verification modal.
- `src/views/InferenceExplorerView.jsx`: **Live AI History** screen displaying filterable inference logs, live prediction simulation modal (`SimulateInferenceModal`), and row-click trigger for `LineageDrawer`.

---

## 3. End-to-End Data Flow & Connectivity Map

### 1. Authentication, Multi-Tenancy & RBAC
1. **UI (`LoginView.jsx` -> `AuthContext.jsx`):** User clicks a Demo Login preset or submits Sign In / Register Organization. Calls `loginUser()` (`POST /api/auth/login`) or `registerCompany()` (`POST /api/auth/register-company`). If backend returns network error (`!err?.response`), `AuthContext` allows matching offline demo accounts (`Password123!`) into offline preview mode.
2. **Backend (`AuthController` -> `AuthService`):**
   - `login`: Validates PBKDF2 password hash via `CryptoUtils.verifyPassword()`, loads `Organization`, mints HS256 JWT containing `userId`, `orgId`, `orgName`, `orgSlug`, `role`, `email`, `fullName`.
   - `registerCompany`: Validates email regex + slug uniqueness, calls `CryptoUtils.generateRsaKeyPair()`, creates `Organization` and initial `ORG_ADMIN` `AppUser`, returns JWT + profile.
3. **Request Enforcement (`trustmeshApi.js` -> `JwtAuthFilter` -> `TenantContext`):** Axios attaches `Authorization: Bearer <token>` and `X-User-Role`. On every `/api/**` request (excluding exact `/api/auth/login` & `/api/auth/register-company`), `JwtAuthFilter` parses/verifies HS256 JWT (`alg=HS256`, signature, `exp`), binds `AuthenticatedUser` to `TenantContext`, and clears it in `finally`. Services enforce `orgId` filtering and `TenantContext.requireWriteAccess()` (`403` for `AUDITOR`) or `requireRole(...)`. A `401` response triggers Axios interceptor logout back to `LoginView`.

### 2. Dataset Ingestion, Merkle Tree & 8×8 `dHash` Comparison
1. **Register Baseline (`DatasetIntegrityView.jsx` -> `trustmeshApi.registerDataset` -> `POST /api/datasets/register`):**
   - Sends `FormData` (`name`/`datasetName`, `contributor`, `files[]`).
   - `DatasetIntegrityService.registerDataset` checks `requireWriteAccess()`, sanitizes filenames, computes each file's SHA-256 and 8×8 `dHash`, computes a binary Merkle root, creates a new `DatasetVersion` (`v1`, `v2`, ...), and persists `Dataset` + `DatasetVersion` + `DatasetAsset` scoped to `orgId`.
2. **Verify Batch (`DatasetIntegrityView.jsx` -> `trustmeshApi.verifyDataset` -> `POST /api/datasets/{datasetId}/verify-upload`):**
   - Fetches latest baseline `DatasetVersion` for `(datasetId, orgId)`. Compares uploaded files against baseline filenames/hashes/dHashes (`UNCHANGED`, `MODIFIED`, `NEAR_DUPLICATE`, `ADDED`, `DELETED`), recomputes uploaded batch Merkle root, updates `Dataset.status` (`VERIFIED`, `DRIFT_DETECTED`, or `FLAGGED`), and returns `DatasetVerificationResponse` rendered in the filterable UI table. (Offline network failure triggers `buildSimulatedVerification()`).

### 3. Model Registration, RSA-2048 Signing & Binary Verification
1. **Register (`ModelRegistryView.jsx` -> `POST /api/models/register`):** Accepts multipart artifact or JSON 64-hex SHA-256 + optional training dataset link (enforcing same `orgId`). Saves `AiModel` and `ModelVersion` with `approvalStatus = PENDING`.
2. **Approve & Sign (`POST /api/models/{versionId}/approve`):** Restricted by both UI (`canApprove`) and `TenantContext.requireRole(SECURITY_APPROVER, ORG_ADMIN)` (`403` otherwise). Signs the model's `sha256Fingerprint` bytes with the organization's `rsaPrivateKey`, verifies with `rsaPublicKey`, sets `signatureVerified = true`, and updates `approvalStatus = APPROVED`.
3. **Verify Deployed File (`POST /api/models/{versionId}/verify-integrity`):** Computes uploaded artifact's SHA-256. If mismatched, flips `ModelVersion.approvalStatus` to `FLAGGED` and saves a `CRITICAL` `TAMPER` `SecurityIncident` for that `orgId`. (Offline network error computes SHA-256 locally via WebCrypto `crypto.subtle`).

### 4. Inference Logging, Statistical Drift & Provenance Lineage
1. **Log Inference (`InferenceExplorerView.jsx` -> `POST /api/inferences/log`):**
   - `InferenceMonitoringService.logInference` resolves `ModelVersion` within `orgId`.
   - Step A: Checks `modelFingerprintUsed` vs registered `sha256Fingerprint`. Mismatch saves `InferenceLog(MODEL_MISMATCH)` + `SecurityIncident(TAMPER)`.
   - Step B: Fetches up to 30 recent `TRUSTED` logs for `(orgId, modelVersionId)`. If sample count >= 3, checks if new `confidenceScore` or `inputBrightnessMean` deviates > 2.5σ from baseline (or zero-variance fallback deltas). Outliers save `InferenceLog(DRIFT_DETECTED)` + `SecurityIncident(DRIFT)`. Otherwise saves `TRUSTED`.
2. **Lineage / AI Proof Card (`LineageDrawer.jsx` -> `GET /api/provenance/trace/{inferenceId}`):**
   - `ProvenanceService.traceInference` joins `InferenceLog` -> `ModelVersion` -> `DatasetVersion` -> `Dataset` within `orgId`, returning the 4-step proof structure rendered in the slide-over drawer with a client-side `.txt` **Download Safety Pass** generator.

### 5. AI Copilot Chat & Automated Remediation
1. **Chat (`AgentCopilotDrawer.jsx` -> `POST /api/agent/chat` -> `AgentProxyController` -> `AgentService`):**
   - `AgentService.chat` validates input length (<= 1500) and runs Java-side keyword topic guardrails (`isOnTopicMessage`). Passes payload + user `Authorization` header via `HttpClient` to `http://127.0.0.1:8000/api/agent/chat`.
   - FastAPI `agent_copilot.py` runs `_evaluate_topic_guardrail`, executes `genai.Client` (`gemini-3.1-flash-lite` fallback chain) with 4 Python tools calling back into Spring Boot under the forwarded JWT, and returns `{ reply, tools_used, suggested_action, forecast_alert, guardrail_triggered, mode }`. If Python port `8000` is unreachable, `AgentService` returns `buildDeterministicFallback()`. If Spring Boot port `8080` is unreachable, `AgentCopilotDrawer` runs `buildOfflinePreviewResponse()`.
2. **Remediate (`POST /api/agent/remediate`):**
   - `AgentService.remediate` requires write access (`!AUDITOR`) and requires `SECURITY_APPROVER` / `ORG_ADMIN` for `ROLLBACK_MODEL` and `QUARANTINE_DATASET`. Re-signs target model or quarantines target dataset, marks matching `MODEL_VERSION` incidents resolved, inserts a `REMEDIATION` `SecurityIncident` audit entry, and triggers UI KPI refresh.

---

## 4. Core Business Logic & Algorithms Audit

| Feature / Algorithm | Real vs. Simulated | Implementation Details & Location |
|---|---|---|
| **SHA-256 Hashing** | **Real** | Java `MessageDigest.getInstance("SHA-256")` formatted as lowercase 64-char hex (`CryptoUtils.sha256` in `CryptoUtils.java`). Browser offline fallback uses WebCrypto `crypto.subtle.digest('SHA-256', ...)` with deterministic char-math mock if `crypto.subtle` is absent (`formatters.js`). |
| **Merkle Tree** | **Real** | Sorts leaf SHA-256 hex strings lexicographically, pairs adjacent nodes `(left + right)` hashing with SHA-256 (duplicating odd trailing node `left + left`) bottom-up until root (`CryptoUtils.computeMerkleRoot` in `CryptoUtils.java`). |
| **8×8 Perceptual `dHash`** | **Real (for Java `ImageIO`-readable images)** | Resizes decoded `BufferedImage` bilinearly to `9×8` grayscale (`BufferedImage.TYPE_BYTE_GRAY`), sets bit `i` if pixel `(x, y) > (x+1, y)` across 64 horizontal differences, formatted as 16-char hex (`ImageFingerprintUtils.java`). Hamming distance computed via `Long.bitCount(v1 ^ v2)`. Falls back to truncated SHA-256 if input bytes aren't a decodable image. `NEAR_DUPLICATE_MAX_DISTANCE = 5`. |
| **RSA-2048 Signing & Verification** | **Real** | Generates 2048-bit RSA keys per organization via `KeyPairGenerator.getInstance("RSA")` (`CryptoUtils.generateRsaKeyPair`); signs/verifies payloads using `Signature.getInstance("SHA256withRSA")` (`CryptoUtils.signRsa` / `verifyRsaSignature`). |
| **Password Hashing & JWT Auth** | **Real** | Passwords hashed with `PBKDF2WithHmacSHA256` (`65,536` iterations, 16-byte `SecureRandom` salt, 256-bit derived key, `MessageDigest.isEqual`). JWTs signed/verified with `HmacSHA256`, verifying header `alg == "HS256"` and `exp` timestamp (`JwtTokenService.java`). |
| **2.5σ Inference Drift Detection** | **Real** | `InferenceMonitoringService.isStatisticalOutlier` computes mean and population variance/std-dev over up to 30 recent `TRUSTED` logs for `(orgId, modelVersionId)` (requires >= 3 baseline samples). Flags drift if `|value - mean| > 2.5 * stdDev`, or if `stdDev <= 1e-6`, falls back to fixed delta (`0.15` confidence, `25.0` brightness). |
| **PSI Drift & Time-to-Breach Forecast** | **Real Math on Dynamic Buckets (Velocity Heuristic)** | `agent_copilot.py` (`get_psi_trend_and_forecast`) computes actual Population Stability Index `sum((a_i - e_i) * ln(a_i / e_i))` across 4 confidence buckets (`<0.65`, `0.65-0.80`, `0.80-0.90`, `>=0.90`) for recent 10 (`psi_10`) and 20 (`psi_20`) predictions vs `TRUSTED` baseline. **Caveat:** Drift velocity (`delta PSI/hr`) is a simplified heuristic `max(0, (psi_10 - psi_20)*1.5 + drift_count*0.012)` rather than true time-series regression over `timestamp` deltas. |
| **AI Copilot Guardrail & Offline Mode** | **Hybrid** | On-topic check uses deterministic injection phrase blocklist + token set intersection (`ON_TOPIC_KEYWORDS`) in `agent_copilot.py`, `AgentService.java`, and `AgentCopilotDrawer.jsx` (fast, zero-LLM-cost gate) combined with Gemini `system_instruction`. Gemini SDK (`google-genai`) performs real function-calling when a valid key is configured; offline UI/Spring Boot fallbacks use deterministic template formatting. |

---

## 5. Database Schema & API Contract Reference

### Database Schema (`database/schema.sql` & JPA Entities)

1. **`organizations`** (`Organization.java`): `id` (PK), `name`, `slug` (unique, 128), `rsa_public_key` (4096), `rsa_private_key` (4096), `created_at`.
2. **`users`** (`AppUser.java`): `id` (PK), `org_id` (FK -> `organizations.id`), `full_name`, `email` (unique), `password_hash` (512), `role` (`ORG_ADMIN`, `CONTRIBUTOR`, `ML_ENGINEER`, `SECURITY_APPROVER`, `AUDITOR`), `created_at`.
3. **`datasets`** (`Dataset.java`): `id` (PK), `org_id` (NOT NULL FK -> `organizations.id`), `created_by_user_id` (nullable FK -> `users.id`), `name`, `status` (`VERIFIED`/`DRIFT_DETECTED`/`FLAGGED`/`QUARANTINED`), `created_at`, `updated_at`. Unique `(org_id, name)`.
4. **`dataset_versions`** (`DatasetVersion.java`): `id` (PK), `dataset_id` (FK -> `datasets.id` cascade), `version_number`, `version_tag`, `merkle_root` (64), `contributor`, `created_at`.
5. **`dataset_assets`** (`DatasetAsset.java`): `id` (PK), `dataset_version_id` (FK -> `dataset_versions.id` cascade), `file_name`, `sha256_hash` (64), `perceptual_hash` (16), `file_size`.
6. **`ai_models`** (`AiModel.java`): `id` (PK), `org_id` (NOT NULL FK -> `organizations.id`), `created_by_user_id` (nullable FK -> `users.id`), `model_name`, `created_at`. Unique `(org_id, model_name)`.
7. **`model_versions`** (`ModelVersion.java`): `id` (PK), `org_id` (NOT NULL FK -> `organizations.id`), `created_by_user_id` (nullable FK -> `users.id`), `ai_model_id` (FK -> `ai_models.id` cascade), `training_dataset_version_id` (nullable BIGINT), `training_dataset_label`, `model_name`, `version_tag`, `sha256_fingerprint` (64), `digital_signature` (2048), `public_key_pem` (4096), `signature_verified`, `architecture_meta` (1000), `contributor`, `approval_status` (`PENDING`, `APPROVED`, `FLAGGED`), `created_at`.
8. **`inference_logs`** (`InferenceLog.java`): `id` (PK), `org_id` (NOT NULL FK), `created_by_user_id` (nullable FK), `input_image_hash` (64), `input_brightness_mean`, `output_prediction`, `confidence_score`, `model_version_id`, `model_fingerprint_used` (64), `execution_env`, `verification_status` (`TRUSTED`, `MODEL_MISMATCH`, `DRIFT_DETECTED`), `timestamp`.
9. **`security_incidents`** (`SecurityIncident.java`): `id` (PK), `org_id` (NOT NULL FK), `created_by_user_id` (nullable FK), `incident_type` (`TAMPER`, `DRIFT`, `REMEDIATION`), `severity`, `target_entity_type`, `target_entity_id`, `actor`, `title`, `description` (1000), `resolved`, `timestamp`.

### Active REST API Endpoints

#### Java Spring Boot Backend (`http://localhost:8080`)
*(All `/api/**` endpoints except `/api/auth/login` and `/api/auth/register-company` require `Authorization: Bearer <JWT>`. All reads/writes are scoped to JWT `orgId`.)*

| Method | Path | Request Payload | Response Payload | Auth / Role |
|---|---|---|---|---|
| `POST` | `/api/auth/login` | `{ email, password }` | `{ token, user: UserProfileResponse }` | Public |
| `POST` | `/api/auth/register-company` | `{ companyName, slug?, fullName, email, password }` | `{ token, user: UserProfileResponse }` (`201`) | Public |
| `GET` | `/api/auth/me` | — | `UserProfileResponse` | Any Authenticated |
| `GET` | `/api/auth/users` | — | `UserProfileResponse[]` (org-scoped) | `ORG_ADMIN` only |
| `POST` | `/api/auth/users` | `{ fullName, email, password, role }` | `UserProfileResponse` (`201`) | `ORG_ADMIN` only |
| `POST` | `/api/datasets/register` | `multipart/form-data`: `datasetName`/`name`, `contributor`/`contributorName`, `files[]` | `DatasetSummaryResponse` (`201`) | `!AUDITOR` |
| `POST` | `/api/datasets/{datasetId}/verify-upload` | `multipart/form-data`: `contributor`/`contributorName`, `files[]` | `DatasetVerificationResponse` (`files[]` diff) | `!AUDITOR` |
| `GET` | `/api/datasets` | — | `DatasetSummaryResponse[]` | Any Authenticated |
| `GET` | `/api/datasets/{datasetId}` | — | `DatasetSummaryResponse` | Any Authenticated |
| `GET` | `/api/datasets/{datasetId}/versions` | — | `DatasetVersionResponse[]` (with `assets[]`) | Any Authenticated |
| `DELETE` | `/api/datasets/{datasetId}` | — | `204 No Content` | `!AUDITOR` |
| `GET` | `/api/models` | — | `ModelVersionResponse[]` | Any Authenticated |
| `GET` | `/api/models/{versionId}` | — | `ModelVersionResponse` | Any Authenticated |
| `POST` | `/api/models/register` | `multipart/form-data` (`file` + metadata params) OR `application/json` (`RegisterModelRequest`) | `ModelVersionResponse` (`201`) | `!AUDITOR` |
| `POST` | `/api/models/{versionId}/approve` | — | `ModelVersionResponse` (signed w/ org RSA key) | `SECURITY_APPROVER` or `ORG_ADMIN` |
| `POST` | `/api/models/{versionId}/verify-integrity` | `multipart/form-data` (`file`/`sha256`) OR `application/json` (`VerifyModelIntegrityRequest`) | `ModelIntegrityResponse` (`verified`, `incidentId`) | `!AUDITOR` |
| `DELETE` | `/api/models/{versionId}` | — | `204 No Content` | `!AUDITOR` |
| `GET` | `/api/inferences` | Query: `?status=ALL\|TRUSTED\|DRIFT_DETECTED\|MODEL_MISMATCH` | `InferenceLogResponse[]` | Any Authenticated |
| `GET` | `/api/inferences/{id}` | — | `InferenceLogResponse` | Any Authenticated |
| `POST` | `/api/inferences/log` | `LogInferenceRequest` (JSON) | `InferenceLogResponse` (`201`) | `!AUDITOR` |
| `GET` | `/api/provenance/trace/{inferenceId}` | — | `ProvenanceTraceResponse` (4-step chain) | Any Authenticated |
| `GET` | `/api/provenance/dashboard-summary` | — | `DashboardSummaryResponse` (KPIs, health %, top 20 incidents) | Any Authenticated |
| `GET` | `/api/provenance` | — | `SecurityIncidentResponse[]` | Any Authenticated |
| `POST` | `/api/agent/chat` | `{ message, history?, auto_execute? }` | `{ reply, tools_used, suggested_action, forecast_alert, guardrail_triggered, mode }` | Any Authenticated |
| `POST` | `/api/agent/remediate` | `{ actionType/action_type, targetId/target_id, reason? }` | `{ success, actionType, targetId, status, message, auditIncidentId }` | `SECURITY_APPROVER`/`ORG_ADMIN` (for Rollback & Quarantine); `!AUDITOR` (for Schedule Retrain) |

#### Python FastAPI Microservice (`http://127.0.0.1:8000`)

| Method | Path | Request Payload | Response Payload | Auth / Notes |
|---|---|---|---|---|
| `GET` | `/health` | — | `{ status, geminiConfigured, model, backendUrl }` | Open (local healthcheck) |
| `POST` | `/api/agent/chat` | `{ message, history, auto_execute }` | `AgentChatResponse` (`reply`, `tools_used`, `suggested_action`, `forecast_alert`, `guardrail_triggered`, `mode`) | Forwards `Authorization` header to Spring Boot tools |

---

## 6. Honest "What Works vs. What Is Missing / Hardcoded" Audit

### Fully Implemented & Working (Backed by Persistence & Real Logic)
- Real multi-tenant H2 persistence with Hibernate DDL, startup `DataSeeder` (2 companies, 5 users, per-org RSA keys, models, inferences, incidents), PBKDF2 password hashing, and HS256 JWT authentication/isolation (verified by `16/16` Spring Boot tests).
- Real SHA-256 Merkle tree dataset versioning and 8×8 perceptual `dHash` + Hamming distance image diffing (`UNCHANGED`, `MODIFIED`, `NEAR_DUPLICATE`, `ADDED`, `DELETED`).
- Real `SHA256withRSA` model signing/verification using per-organization RSA keys, live artifact hash mismatch detection flagging `FLAGGED` + creating `TAMPER` incidents.
- Real inference monitoring verifying runtime model hashes and performing rolling 30-sample 2.5σ statistical drift detection on confidence and brightness mean, plus full 4-step provenance tracing.
- Live Gemini AI Copilot (`agent_copilot.py`, `4/4` pytest passing) with `google-genai` tool-calling (`gemini-3.1-flash-lite` fallback chain), topic/injection guardrails, and Spring Boot gateway execution of `ROLLBACK_MODEL` / `QUARANTINE_DATASET`.

### Partially Implemented / Mocked / Preview-Only
- **Extensive Client-Side Offline Demo Fallbacks:** `App.jsx`, `trustmeshApi.js` (`DEMO_FALLBACK_BY_ORG`), `AuthContext.jsx` (`OFFLINE_DEMO_ACCOUNTS`), `DatasetIntegrityView.jsx`, `ModelRegistryView.jsx`, `InferenceExplorerView.jsx`, `LineageDrawer.jsx`, and `AgentCopilotDrawer.jsx` all contain hardcoded fallback arrays (`yolov8-traffic-detector`, `traffic-cam-v1`, `credit-scorer`, `fin-risk-train`) and local simulation generators (`buildSimulatedVerification`, `buildOfflinePreviewResponse`, `applySimulatedFix`) that activate when the backend is unreachable.
- **Remediation Actions `QUARANTINE_DATASET` and `SCHEDULE_RETRAIN` Scope:** `ROLLBACK_MODEL` performs real database state mutation (`APPROVED` + RSA re-signing + resolves incidents), whereas `QUARANTINE_DATASET` changes `Dataset.status` to `"QUARANTINED"` (though no downstream enforcement blocks training/inference against quarantined datasets) and `SCHEDULE_RETRAIN` **only writes a `REMEDIATION` audit log row** without triggering any real training pipeline.
- **No Frontend Team/User Management UI:** Backend exposes `GET /api/auth/users` and `POST /api/auth/users` for `ORG_ADMIN`, but the React UI has **no page/modal** for viewing or creating team users.
- **Simulated Inference Trigger:** `InferenceExplorerView.jsx` generates synthetic inference payloads manually in `SimulateInferenceModal` rather than ingesting telemetry from a real live ML serving runtime/camera feed.
- **Non-Persistent Private Key Encryption:** `Organization.rsaPrivateKey` is stored as plaintext Base64 PEM inside H2 `organizations.rsa_private_key` (acceptable for local academic demo, not KMS/vault-backed for production).

### Known Bugs / Dead Code / Technical Debt
1. **Dead API Client Functions & Non-Existent Backend Routes (`trustmeshApi.js`):**
   - `verifyInference` (`POST /api/inferences/{id}/verify`), `getProvenanceById` (`GET /api/provenance/{id}`), `getDatasetProvenance` (`GET /api/provenance/datasets/{datasetId}`), `getModelProvenance` (`GET /api/provenance/models/{modelId}`), `getInferenceProvenance` (`GET /api/provenance/inferences/{inferenceId}`), and `verifyProvenanceChain` (`POST /api/provenance/{id}/verify`) are exported in `trustmeshApi.js` **but have zero corresponding Spring Boot controller endpoints** (and are unused in the UI).
2. **Hardcoded Fallback JWT Secret:** `application.yml` defaults `TRUSTMESH_JWT_SECRET` to a static string (`trustmesh-ai-multi-tenant-hmac-sha256-signing-secret-2026`) unless overridden by env var.
3. **Database Reset Side-Effect vs. Docs:** `DataSeeder` currently seeds `fin-risk-train` & `credit-scorer` / `fraud-gnn-prod` in H2 on a fresh database, whereas the frontend offline fallback showcases `yolov8-traffic-detector` & `traffic-cam-v1` (a domain terminology mismatch between online DB seed data and offline fallback CV fixtures).
4. **Python 3.9 EOL Warnings & Non-Text `thought_signature` Warning:** `.venv` runs Python 3.9.6 (`google-auth` / `urllib3` deprecation warnings); Gemini 3.x responses emit `thought_signature` parts alongside text parts (handled cleanly by SDK concatenation, but logged to console).
5. **FastAPI Direct Endpoint Unauthenticated When Called Directly on `:8000`:** `agent_copilot.py` accepts optional `Authorization` header (for forwarding to Spring Boot) — calling `:8000/api/agent/chat` directly without a JWT bypasses Spring Boot's `JwtAuthFilter` (returning empty backend tool responses rather than HTTP `401`).
6. **Frontend Bundle Size Warning & Non-TypeScript Stack:** `vite build` outputs `index-*.js` at `504.68 kB` (above Vite's 500 kB chunk warning) and uses `.jsx` files without TypeScript type checking despite `@types/react` existing in `package.json`.

---

## 7. Readiness Assessment for Autonomous AI Agent Integration

### Existing Building Blocks Ready for Plug-and-Play Extension
1. **Clean Deterministic Tool Layer (`agent_copilot.py` & REST APIs):** Four typed tool functions (`get_recent_incidents`, `get_psi_trend_and_forecast`, `inspect_provenance_lineage`, `execute_remediation_action`) and REST endpoints already enforce zero-hallucination verification cleanly separate from LLM reasoning.
2. **Multi-Tenant Security & Audit Infrastructure:** `JwtAuthFilter` + `TenantContext` + `SecurityIncident` already support per-tenant identity, write/read RBAC gating (`SECURITY_APPROVER` vs `AUDITOR`), and immutable `REMEDIATION` audit logging (`createdByUserId`, `orgId`, `actor`, `timestamp`).
3. **Human-in-the-Loop UI Contract:** `AgentChatResponse` (`suggested_action`, `auto_execute`, `tools_used`, `guardrail_triggered`) and `AgentCopilotDrawer.jsx` already model the **Suggest -> User Confirm -> Execute** loop cleanly.

### Structural Gaps to Build for a 2–3 Semester Autonomous Agent Roadmap
1. **True Autonomous Loop (Event-Driven Triggers vs. Chat-Only):** Currently the agent is purely **reactive** (runs only when a user opens the drawer and clicks/types). Upgrading to an autonomous agent requires background event streaming/webhooks (e.g., Kafka/Redis Streams or Spring `@Scheduled`/async worker emitting alerts from `InferenceMonitoringService` / `ModelIntegrityService` into an agent triage queue).
2. **Persistent Agent Memory & Plan State:** `history` is statelessly sliced to the last 6 React UI turns in memory. There are no database tables for agent conversations, episodic incident memory, multi-step execution plans, goal state, or reflection/outcome tracking (`remediation_attempts`, `plan_steps`).
3. **Real Asynchronous Workflow / Job Orchestration (`SCHEDULE_RETRAIN` & Rollout):** `SCHEDULE_RETRAIN` and `ROLLBACK_MODEL` currently only flip H2 metadata/audit rows; connecting to real MLOps orchestration (Kubeflow / Airflow / MLflow / Docker model serving containers + model artifact blob storage like S3/MinIO) is needed so actions swap real deployed model weights.
4. **Fine-Grained Agent Authorization & Safety Policies:** Currently the agent simply inherits the caller's JWT. An autonomous background agent needs dedicated service-account / scoped **delegated OAuth/JWT capabilities**, blast-radius limits (rate-limiting auto-rollbacks), dry-run simulation mode, and persisted multi-party approval workflows before executing destructive changes autonomously.
5. **Time-Series Telemetry Store & Real PSI Windowing:** Replacing heuristic `delta PSI/hr` velocity in `agent_copilot.py` with timestamp-indexed sliding windows (TimescaleDB / Postgres partitioning over actual PostgreSQL rather than single-file H2) will enable real forecasting, seasonal weather-pattern baselining, and vector/RAG retrieval over historical post-mortems.
6. **Observability & Evaluation Harness:** Adding OpenTelemetry tracing, structured LLM tool-call eval datasets (beyond the 4 pytest unit tests), and dead-code cleanup/TypeScript migration will harden the platform for production multi-agent orchestration.
