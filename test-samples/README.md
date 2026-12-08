# Test Sample Files

Real PNG images and ONNX-formatted binary artifacts for testing TrustMesh AI through the UI (`http://localhost:5173`). Nothing in the backend or frontend hardcodes these files — the backend computes real SHA-256 hashes, 8×8 perceptual dHashes, and Merkle roots on upload.

- `datasets/baseline/` (`scan_01.png` – `scan_04.png`): Upload all 4 files to **Register New Baseline**.
- `datasets/clean-verify/` (`scan_01.png` – `scan_04.png`): Upload all 4 files to **Verify Batch Against Baseline** to verify `MERKLE MATCH: YES` (`UNCHANGED`).
- `datasets/tampered-verify/`: Upload all 4 files (`scan_01.png`, `scan_02.png`, `scan_03_cropped.png`, `scan_05_extra.png`) to **Verify Batch Against Baseline** to see `MERKLE MATCH: NO` with all 5 categories (`UNCHANGED`, `MODIFIED`, `NEAR_DUPLICATE`, `ADDED`, `DELETED`).
- `models/model_v1_valid.onnx`: Upload to **Register Model Version**, approve it, then upload again in **Verify Deployed File** (`VERIFIED`).
- `models/model_v1_tampered.onnx`: Upload in **Verify Deployed File** to trigger real SHA-256 mismatch detection (`FLAGGED` + `TAMPER` incident).
