# Real-Time Model Monitoring Demo Directory

This directory (`monitored-models/demo-baseline/`) contains a safe baseline model artifact (`model_v1_valid.onnx`) for live `WatchService` demonstration.

## Presentation Demo Steps
1. Sign in as `admin@aerovision.ai` or `approver@aerovision.ai`.
2. In **Model Registry**, register `monitored-models/demo-baseline/model_v1_valid.onnx` and click **Approve & RSA Sign**.
3. Open **Model File Monitoring** (or the Monitoring panel inside **Model Registry** / **Dashboard**):
   - **Baseline Model:** Select the approved model.
   - **Directory Path:** `monitored-models/demo-baseline`
   - **Target Filename:** `model_v1_valid.onnx`
   - Click **Start Monitoring**.
4. Test real-time tamper/deletion detection:
   - Replace `monitored-models/demo-baseline/model_v1_valid.onnx` with `test-samples/models/model_v1_tampered.onnx` (or edit/delete it).
   - Java `WatchService` detects the filesystem event, waits for write completion, recalculates SHA-256, flags the model, creates a `CRITICAL` incident, records monitoring history, and updates the dashboard automatically via Server-Sent Events (SSE).
5. To restore cleanly after the demo, copy `test-samples/models/model_v1_valid.onnx` back into `monitored-models/demo-baseline/model_v1_valid.onnx`.
