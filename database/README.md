# TrustMesh AI Database

Persistent H2 storage (PostgreSQL compatibility mode) lives in this folder (`trustmesh.mv.db`).

- **JDBC URL (from `backend/`):** `jdbc:h2:file:../database/trustmesh;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH`
- **H2 Console:** `http://localhost:8080/h2-console` (User: `sa`, Password: empty)
- **Reference Schema:** See [schema.sql](./schema.sql).
- **Reset Seed Data:** Stop the backend, delete `database/trustmesh.mv.db`, and restart the backend — `DataSeeder` automatically repopulates initial datasets, models, inference logs, and security incidents.
