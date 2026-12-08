# TrustMesh AI

End-to-end cryptographic provenance, dataset integrity, model governance, and inference drift monitoring platform.

## Project Structure

```text
trustmesh-ai/
├── backend/       # Java 21 + Spring Boot 4.2.0 REST API (port 8080)
├── frontend/      # React + Vite + Tailwind CSS frosted glass & clay UI (port 5173)
├── database/      # Persistent H2 (PostgreSQL mode) storage & SQL schema
├── node_modules/  # Kept outside frontend/ and ignored by .gitignore
└── .gitignore     # GitHub-ready ignores (node_modules, target, dist, *.db)
```

## Run in VS Code (2 Terminals)

### Terminal 1 — Start Backend (`http://localhost:8080`)

```bash
cd backend
export JAVA_HOME="/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home"
./mvnw spring-boot:run
```

### Terminal 2 — Start Frontend (`http://localhost:5173`)

```bash
cd frontend
npm run dev
```

*(On a fresh clone where `node_modules` does not exist yet, run `npm --prefix frontend install --install-strategy=hoisted` or `cd frontend && npm install --prefix ..` to keep `node_modules/` outside `frontend/`.)*

## Run Tests & Build

```bash
# Backend unit & integration tests
cd backend && ./mvnw test

# Frontend production build & lint
cd frontend && npm run build && npm run lint
```
made by pranav jain