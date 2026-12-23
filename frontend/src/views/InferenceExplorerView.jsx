import { useCallback, useEffect, useState } from 'react'
import { ChevronRight, Play, Sparkles } from 'lucide-react'
import CopyHashButton from '../components/CopyHashButton'
import GlassCard from '../components/GlassCard'
import LineageDrawer from '../components/LineageDrawer'
import ModalShell from '../components/ModalShell'
import StatusBadge from '../components/StatusBadge'
import { MagneticButton } from '@/components/core/magnetic'
import {
  getDemoDataForOrg,
  getInferences,
  getModels,
  logInference,
} from '../api/trustmeshApi'
import { useAuth } from '../context/useAuth'
import { formatTimestamp, truncateHash } from '../utils/formatters'

const STATUS_FILTERS = [
  { id: 'ALL', label: 'All Checks' },
  { id: 'TRUSTED', label: 'Safe & Original' },
  { id: 'DRIFT_DETECTED', label: 'Weather / Lighting Changed' },
  { id: 'MODEL_MISMATCH', label: 'File Changed / Hacked!' },
]

const EXPECTED_MODEL_HASH =
  '8e41c7093fa2b18d54c0e9231f6a4b7d20e8931a54f7c12d8b60e49a3c1f7021'

function buildSimulationPresets(models) {
  const approvedModel =
    models.find((m) => (m.modelName ?? m.name) === 'yolov8-traffic-detector') ??
    models.find((m) => (m.approvalStatus ?? m.status) === 'APPROVED') ??
    models[0]
  const mismatchTarget =
    models.find((m) => (m.approvalStatus ?? m.status) === 'FLAGGED') ?? approvedModel

  const trustedName = approvedModel?.modelName ?? approvedModel?.name ?? 'yolov8-traffic-detector'
  const trustedVersion = approvedModel?.versionTag ?? 'v1.0.0'
  const trustedHash =
    approvedModel?.sha256Fingerprint ?? approvedModel?.sha256 ?? EXPECTED_MODEL_HASH

  return [
    {
      id: 'TRUSTED',
      label: 'Normal Safe Answer',
      modelName: trustedName,
      modelVersion: trustedVersion,
      prediction: 'LOW_RISK',
      confidence: 0.94,
      inputBrightnessMean: 127.5,
      environment: 'prod-us-east-1a',
      runtimeModelSha256: trustedHash,
      inputSha256:
        '14a9e3b20c7f81d45602a8917d3e4f90b2a1c8e7d6f5a4b3c2d1e0f9a8b7c6d5',
    },
    {
      id: 'DRIFT_DETECTED',
      label: 'Weather / Lighting Change',
      modelName: trustedName,
      modelVersion: trustedVersion,
      prediction: 'REVIEW_QUEUE',
      confidence: 0.61,
      inputBrightnessMean: 198.0,
      environment: 'prod-us-east-1b',
      runtimeModelSha256: trustedHash,
      inputSha256:
        '7c31b0492fa8e6d1095a22c4f8b703d19a6e44b28f01c7d35e9a20b4c6f81234',
    },
    {
      id: 'MODEL_MISMATCH',
      label: 'Swapped / Hacked AI File',
      modelName: mismatchTarget?.modelName ?? mismatchTarget?.name ?? 'yolov8-traffic-detector',
      modelVersion: mismatchTarget?.versionTag ?? 'v1.0.0',
      prediction: 'APPROVE_TXN',
      confidence: 0.98,
      inputBrightnessMean: 133.0,
      environment: 'edge-eu-west-2',
      runtimeModelSha256:
        'deadbeef77c2a91f008d4b2219e8c3a5019f47b8220c14d9e8a71234f09b9999',
      inputSha256:
        '91e0f4c82b73a51d6082c9e4a1f3b7d5029e8a6c4b1d3f5a7e902468ace13579',
    },
  ]
}

const FALLBACK_INFERENCES = [
  {
    id: 'INF-9084',
    timestamp: '2026-12-03T14:52:10Z',
    modelName: 'credit-scorer',
    modelVersion: 'v2.4.0',
    inputSha256:
      '3a7f902e81b4c6d5f1029a8b7c6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0b9c8d',
    prediction: 'LOW_RISK',
    confidence: 0.96,
    environment: 'prod-us-east-1a',
    status: 'TRUSTED',
    datasetName: 'fin-risk-train',
    datasetVersion: 'v4',
    expectedModelSha256: EXPECTED_MODEL_HASH,
    runtimeModelSha256: EXPECTED_MODEL_HASH,
    datasetContributor: 'a.sharma@trustmesh.ai',
    modelContributor: 'm.chen@trustmesh.ai',
  },
  {
    id: 'INF-9083',
    timestamp: '2026-12-03T14:41:02Z',
    modelName: 'credit-scorer',
    modelVersion: 'v2.4.0',
    inputSha256:
      '7c31b0492fa8e6d1095a22c4f8b703d19a6e44b28f01c7d35e9a20b4c6f81234',
    prediction: 'REVIEW_QUEUE',
    confidence: 0.62,
    environment: 'prod-us-east-1b',
    status: 'DRIFT_DETECTED',
    datasetName: 'fin-risk-train',
    datasetVersion: 'v4',
    expectedModelSha256: EXPECTED_MODEL_HASH,
    runtimeModelSha256: EXPECTED_MODEL_HASH,
    datasetContributor: 'a.sharma@trustmesh.ai',
    modelContributor: 'm.chen@trustmesh.ai',
  },
  {
    id: 'INF-9081',
    timestamp: '2026-12-08T14:15:44Z',
    modelName: 'yolov8-traffic-detector',
    modelVersion: 'v1.0.0',
    inputSha256:
      '91e0f4c82b73a51d6082c9e4a1f3b7d5029e8a6c4b1d3f5a7e902468ace13579',
    prediction: 'VEHICLE_DETECTED',
    confidence: 0.99,
    environment: 'edge-cam-junction-4',
    status: 'MODEL_MISMATCH',
    datasetName: 'traffic-cam-v1',
    datasetVersion: 'v1',
    expectedModelSha256:
      '2d90b7a41e8c63f0915a72d4c8e1b0637f94a21d8c5e30b7a941d62f08e3c590',
    runtimeModelSha256:
      'deadbeef77c2a91f008d4b2219e8c3a5019f47b8220c14d9e8a71234f09b9999',
    datasetContributor: 'r.patel@trustmesh.ai',
    modelContributor: 'r.patel@trustmesh.ai',
  },
  {
    id: 'INF-9078',
    timestamp: '2026-12-03T13:49:18Z',
    modelName: 'claims-vision-ocr',
    modelVersion: 'v3.1.0-rc2',
    inputSha256:
      '4b8d1c2e7f09a365b4c2d1e0f8a9b7c6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0',
    prediction: 'VALID_CLAIM',
    confidence: 0.91,
    environment: 'prod-ap-south-1',
    status: 'TRUSTED',
    datasetName: 'claims-vision-ocr',
    datasetVersion: 'v3',
    expectedModelSha256:
      '5a12f48e9c701b33d6e2a0948c7b15f039d4e82a10c6b7f54d91e20a8c3b4d12',
    runtimeModelSha256:
      '5a12f48e9c701b33d6e2a0948c7b15f039d4e82a10c6b7f54d91e20a8c3b4d12',
    datasetContributor: 'm.chen@trustmesh.ai',
    modelContributor: 'm.chen@trustmesh.ai',
  },
]

function normalizeInferences(raw) {
  const list = Array.isArray(raw) ? raw : raw?.inferences ?? raw?.items
  if (!Array.isArray(list)) return FALLBACK_INFERENCES
  if (list.length === 0) return []

  return list.map((item, idx) => ({
    id: item.id ?? item.inferenceId ?? `INF-${9000 + idx}`,
    timestamp: item.timestamp ?? item.createdAt ?? new Date().toISOString(),
    modelName: item.modelName ?? item.model?.name ?? 'credit-scorer',
    modelVersion: item.modelVersion ?? item.model?.versionTag ?? 'v2.4.0',
    inputSha256: item.inputSha256 ?? item.inputFingerprint ?? item.inputHash ?? '—',
    prediction: item.prediction ?? item.predictionLabel ?? 'UNKNOWN',
    confidence: Math.max(
      0,
      Math.min(1, Number(item.confidence ?? item.confidenceScore ?? 0.9))
    ),
    environment:
      item.environment ?? item.executionEnvironment ?? item.host ?? 'prod-us-east-1a',
    status: String(item.status ?? item.verificationStatus ?? 'TRUSTED')
      .trim()
      .toUpperCase(),
    datasetName: item.datasetName,
    datasetVersion: item.datasetVersion,
    expectedModelSha256: item.expectedModelSha256,
    runtimeModelSha256: item.runtimeModelSha256,
    datasetContributor: item.datasetContributor,
    modelContributor: item.modelContributor,
  }))
}

function getConfidenceBarColor(status) {
  if (status === 'MODEL_MISMATCH') return 'bg-[#B63E3A]'
  if (status === 'DRIFT_DETECTED') return 'bg-[#C7771A]'
  return 'bg-[#1D6B52]'
}

function SimulateInferenceModal({ models, onClose, onLogged }) {
  const presets = buildSimulationPresets(models)
  const [scenario, setScenario] = useState('TRUSTED')
  const [modelName, setModelName] = useState(presets[0].modelName)
  const [modelVersion, setModelVersion] = useState(presets[0].modelVersion)
  const [prediction, setPrediction] = useState(presets[0].prediction)
  const [confidence, setConfidence] = useState(String(presets[0].confidence))
  const [inputBrightnessMean, setInputBrightnessMean] = useState(
    presets[0].inputBrightnessMean
  )
  const [environment, setEnvironment] = useState(presets[0].environment)
  const [runtimeModelSha256, setRuntimeModelSha256] = useState(
    presets[0].runtimeModelSha256
  )
  const [inputSha256, setInputSha256] = useState(presets[0].inputSha256)
  const [isSubmitting, setIsSubmitting] = useState(false)

  const applyPreset = (preset) => {
    setScenario(preset.id)
    setModelName(preset.modelName)
    setModelVersion(preset.modelVersion)
    setPrediction(preset.prediction)
    setConfidence(String(preset.confidence))
    setInputBrightnessMean(preset.inputBrightnessMean)
    setEnvironment(preset.environment)
    setRuntimeModelSha256(preset.runtimeModelSha256)
    setInputSha256(preset.inputSha256)
  }

  const handleSubmit = async (event) => {
    event.preventDefault()
    setIsSubmitting(true)

    const parsedConfidence = Math.max(
      0,
      Math.min(1, Number(confidence) || 0.85)
    )

    const payload = {
      modelName: modelName.trim(),
      modelVersion: modelVersion.trim(),
      prediction: prediction.trim(),
      confidence: parsedConfidence,
      inputBrightnessMean,
      environment: environment.trim(),
      runtimeModelSha256: runtimeModelSha256.trim(),
      inputSha256: inputSha256.trim(),
      simulatedScenario: scenario,
      status: scenario,
    }

    try {
      const response = await logInference(payload)
      onLogged({ created: response, offline: false })
    } catch {
      const derivedStatus =
        runtimeModelSha256.trim().toLowerCase() !== EXPECTED_MODEL_HASH &&
        scenario === 'MODEL_MISMATCH'
          ? 'MODEL_MISMATCH'
          : scenario

      onLogged({
        offline: true,
        created: {
          id: `INF-${Math.floor(1000 + Math.random() * 8999)}`,
          timestamp: new Date().toISOString(),
          modelName: payload.modelName,
          modelVersion: payload.modelVersion,
          inputSha256: payload.inputSha256,
          prediction: payload.prediction,
          confidence: parsedConfidence,
          environment: payload.environment,
          status: derivedStatus,
          expectedModelSha256: EXPECTED_MODEL_HASH,
          runtimeModelSha256: payload.runtimeModelSha256,
          datasetName: 'fin-risk-train',
          datasetVersion: 'v4',
          datasetContributor: 'a.sharma@trustmesh.ai',
          modelContributor: 'm.chen@trustmesh.ai',
        },
      })
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <ModalShell
      title="Test a Live AI Prediction"
      subtitle="Try sending a normal prediction, a weather/lighting shift, or a swapped AI file"
      maxWidthClass="max-w-xl"
      onClose={onClose}
    >
      {/* Scenario Presets */}
      <div className="mb-4 space-y-2">
          <span className="text-[11px] font-semibold uppercase tracking-wider text-slate-600">
            Quick Scenario Preset
          </span>
          <div className="flex flex-wrap gap-2">
            {presets.map((preset) => {
              const active = scenario === preset.id
              return (
                <button
                  key={preset.id}
                  type="button"
                  onClick={() => applyPreset(preset)}
                  className={`inline-flex items-center gap-1.5 rounded-2xl px-3 py-1.5 text-xs font-semibold transition-all ${
                    active
                      ? 'clay-button text-[#132a2c]'
                      : 'bg-[#e6f2f3]/55 text-[#24484b] border border-white/60 hover:text-[#132a2c] hover:bg-[#e6f2f3]/85'
                  }`}
                >
                  <Sparkles className="h-3 w-3 stroke-[1.75]" />
                  <span>{preset.label}</span>
                </button>
              )
            })}
          </div>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4">
          {models.length > 0 && (
            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Select Registered Model (auto-fills SHA-256)
              </span>
              <select
                value={`${modelName}::${modelVersion}`}
                onChange={(e) => {
                  const chosen = models.find(
                    (m) =>
                      `${m.modelName ?? m.name}::${m.versionTag}` ===
                      e.target.value
                  )
                  if (!chosen) return
                  setModelName(chosen.modelName ?? chosen.name)
                  setModelVersion(chosen.versionTag)
                  if (scenario !== 'MODEL_MISMATCH') {
                    setRuntimeModelSha256(
                      chosen.sha256Fingerprint ?? chosen.sha256 ?? ''
                    )
                  }
                }}
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              >
                {models.map((m) => {
                  const name = m.modelName ?? m.name
                  return (
                    <option key={m.id} value={`${name}::${m.versionTag}`}>
                      {name} ({m.versionTag}) — {m.approvalStatus ?? m.status}
                    </option>
                  )
                })}
              </select>
            </label>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Model Name
              </span>
              <input
                type="text"
                value={modelName}
                onChange={(e) => setModelName(e.target.value)}
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              />
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Model Version
              </span>
              <input
                type="text"
                value={modelVersion}
                onChange={(e) => setModelVersion(e.target.value)}
                className="clay-input w-full rounded-xl px-3 py-2 text-sm font-mono"
              />
            </label>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Prediction
              </span>
              <input
                type="text"
                value={prediction}
                onChange={(e) => setPrediction(e.target.value)}
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              />
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Confidence (0–1)
              </span>
              <input
                type="number"
                step="0.01"
                min="0"
                max="1"
                value={confidence}
                onChange={(e) => setConfidence(e.target.value)}
                className="clay-input w-full rounded-xl px-3 py-2 text-sm font-mono"
              />
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Environment
              </span>
              <input
                type="text"
                value={environment}
                onChange={(e) => setEnvironment(e.target.value)}
                className="clay-input w-full rounded-xl px-3 py-2 text-sm font-mono"
              />
            </label>
          </div>

          <label className="block space-y-1.5">
            <span className="text-xs font-semibold text-[#24484b]">
              Runtime Model SHA-256
            </span>
            <input
              type="text"
              value={runtimeModelSha256}
              onChange={(e) => setRuntimeModelSha256(e.target.value)}
              className="clay-input w-full rounded-xl px-3 py-2 text-xs font-mono"
            />
          </label>

          <label className="block space-y-1.5">
            <span className="text-xs font-semibold text-[#24484b]">
              Input Fingerprint (SHA-256)
            </span>
            <input
              type="text"
              value={inputSha256}
              onChange={(e) => setInputSha256(e.target.value)}
              className="clay-input w-full rounded-xl px-3 py-2 text-xs font-mono"
            />
          </label>

          <div className="flex items-center justify-end gap-3 pt-2">
            <button
              type="button"
              onClick={onClose}
              className="clay-button rounded-xl px-4 py-2 text-xs font-semibold text-[#24484b]"
            >
              Cancel
            </button>
            <MagneticButton
              type="submit"
              disabled={isSubmitting}
              className="clay-button inline-flex items-center rounded-xl px-4 py-2 text-xs font-semibold text-[#132a2c] disabled:opacity-50"
            >
              <Play className="h-3.5 w-3.5 stroke-[1.75]" />
              <span>{isSubmitting ? 'Logging…' : 'Emit Inference Event'}</span>
            </MagneticButton>
          </div>
        </form>
    </ModalShell>
  )
}

export default function InferenceExplorerView() {
  const { user } = useAuth()
  const isAuditor = user?.role === 'AUDITOR'

  const [inferences, setInferences] = useState([])
  const [models, setModels] = useState([])
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [selectedInference, setSelectedInference] = useState(null)
  const [showSimulateModal, setShowSimulateModal] = useState(false)
  const [isUsingFallback, setIsUsingFallback] = useState(false)
  const [feedback, setFeedback] = useState(null)

  const refreshInferences = useCallback(async () => {
    try {
      const data = await getInferences()
      setInferences(normalizeInferences(data))
      setIsUsingFallback(false)
    } catch {
      const orgInferences = getDemoDataForOrg(user?.orgSlug).inferences
      setInferences(normalizeInferences(orgInferences))
      setIsUsingFallback(true)
    }
  }, [user?.orgSlug])

  useEffect(() => {
    let cancelled = false

    getInferences()
      .then((data) => {
        if (cancelled) return
        setInferences(normalizeInferences(data))
        setIsUsingFallback(false)
      })
      .catch(() => {
        if (cancelled) return
        const orgInferences = getDemoDataForOrg(user?.orgSlug).inferences
        setInferences(normalizeInferences(orgInferences))
        setIsUsingFallback(true)
      })

    getModels()
      .then((data) => {
        if (cancelled) return
        const list = Array.isArray(data) ? data : data?.models ?? []
        setModels(list)
      })
      .catch(() => {
        // Ignore model lookup errors in offline mode
      })

    return () => {
      cancelled = true
    }
  }, [user?.orgId, user?.orgSlug])

  const handleCloseDrawer = useCallback(() => {
    setSelectedInference(null)
  }, [])

  const handleSimulatedLogged = async ({ created, offline }) => {
    setShowSimulateModal(false)
    if (offline) {
      setInferences((prev) => [created, ...prev])
      setIsUsingFallback(true)
      setFeedback({
        tone: 'amber',
        message: `Backend offline — logged simulated ${created.status} event (${created.id}) in local preview.`,
      })
      return
    }

    await refreshInferences()
    setFeedback({
      tone: 'emerald',
      message: 'Inference event logged to TrustMesh provenance ledger.',
    })
  }

  const filterCounts = inferences.reduce(
    (acc, item) => {
      acc.ALL += 1
      acc[item.status] = (acc[item.status] ?? 0) + 1
      return acc
    },
    { ALL: 0, TRUSTED: 0, DRIFT_DETECTED: 0, MODEL_MISMATCH: 0 }
  )

  const filteredInferences = inferences.filter(
    (item) => statusFilter === 'ALL' || item.status === statusFilter
  )

  return (
    <div className="space-y-6">
      {/* Top Bar: Filter Pills + Simulate Action */}
      <div className="clay-surface flex flex-wrap items-center justify-between gap-4 rounded-2xl px-5 py-4">
        <div className="flex flex-wrap items-center gap-2">
          {STATUS_FILTERS.map((filter) => {
            const active = statusFilter === filter.id
            return (
              <button
                key={filter.id}
                type="button"
                onClick={() => setStatusFilter(filter.id)}
                className={`inline-flex items-center gap-1.5 rounded-2xl px-3.5 py-1.5 text-xs font-semibold transition-all ${
                  active
                    ? 'clay-button text-[#132a2c]'
                    : 'bg-[#e6f2f3]/55 text-[#24484b] border border-white/60 hover:text-[#132a2c] hover:bg-[#e6f2f3]/80'
                }`}
              >
                <span>{filter.label}</span>
                <span className="font-mono text-[11px] text-[#24484b]/80">
                  {filterCounts[filter.id] ?? 0}
                </span>
              </button>
            )
          })}
          {isUsingFallback && (
            <StatusBadge status="PENDING" label="OFFLINE DEMO MODE" />
          )}
        </div>

        <div className="flex items-center gap-3">
          {feedback && (
            <span
              className={`text-xs font-semibold ${
                feedback.tone === 'emerald'
                  ? 'text-[#1D6B52]'
                  : 'text-[#7A3E06]'
              }`}
            >
              {feedback.message}
            </span>
          )}
          <MagneticButton
            disabled={isAuditor}
            title={
              isAuditor
                ? 'AUDITOR role has read-only access'
                : 'Simulate an inference event'
            }
            onClick={() => setShowSimulateModal(true)}
            className="clay-button inline-flex items-center rounded-2xl px-4 py-2 text-sm font-semibold text-[#132a2c] disabled:opacity-50 disabled:cursor-not-allowed"
          >
            <Play className="h-3.5 w-3.5 stroke-[1.75]" />
            <span>Test a Live Prediction</span>
          </MagneticButton>
        </div>
      </div>

      {/* Live AI History Table */}
      <GlassCard
        title="Live AI History"
        subtitle="Click any prediction below to open its 4-step AI Proof Card"
        action={
          <span className="rounded-full bg-[#e6f2f3]/75 border border-white/65 px-2.5 py-1 font-mono text-[11px] font-medium text-[#132a2c]">
            {filteredInferences.length} predictions
          </span>
        }
      >
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="text-[#24484b] border-b border-[#659da0]/35">
              <tr>
                <th className="pb-3 pr-4 font-semibold">When</th>
                <th className="pb-3 pr-4 font-semibold">AI Brain Used</th>
                <th className="pb-3 pr-4 font-semibold">Input Photo ID</th>
                <th className="pb-3 pr-4 font-semibold">AI Answer &amp; Certainty</th>
                <th className="pb-3 pr-4 font-semibold">Server / Computer</th>
                <th className="pb-3 pr-4 font-semibold">Safety Check</th>
                <th className="pb-3 text-right font-semibold" aria-label="AI Proof Card" />
              </tr>
            </thead>
            <tbody className="divide-y divide-[#659da0]/25">
              {filteredInferences.length === 0 ? (
                <tr>
                  <td
                    colSpan={7}
                    className="py-8 text-center text-[#24484b]"
                  >
                    No inference events match this filter.
                  </td>
                </tr>
              ) : (
                filteredInferences.map((row) => {
                  const isSelected = selectedInference?.id === row.id
                  const pct = Math.round(row.confidence * 100)

                  return (
                    <tr
                      key={row.id}
                      onClick={() => setSelectedInference(row)}
                      className={`cursor-pointer transition-colors ${
                        isSelected
                          ? 'bg-[#e6f2f3]/80'
                          : 'hover:bg-[#e6f2f3]/55'
                      }`}
                    >
                      <td className="py-3.5 pr-4 font-mono text-[#24484b] whitespace-nowrap">
                        {formatTimestamp(row.timestamp)}
                      </td>
                      <td className="py-3.5 pr-4 whitespace-nowrap">
                        <div className="flex items-center gap-2">
                          <span className="font-semibold text-[#132a2c]">
                            {row.modelName}
                          </span>
                          <span className="rounded-lg bg-[#e6f2f3]/80 border border-white/75 px-2 py-0.5 font-mono text-[11px] font-medium text-[#132a2c]">
                            {row.modelVersion}
                          </span>
                        </div>
                      </td>
                      <td
                        className="py-3.5 pr-4"
                        onClick={(e) => e.stopPropagation()}
                      >
                        <div className="flex items-center gap-1.5 font-mono font-medium text-[#132a2c]">
                          <span>{truncateHash(row.inputSha256, 6, 6)}</span>
                          <CopyHashButton
                            value={row.inputSha256}
                            label={`Copy input SHA-256 for ${row.id}`}
                          />
                        </div>
                      </td>
                      <td className="py-3.5 pr-4 min-w-[190px]">
                        <div className="space-y-1.5">
                          <div className="flex items-center justify-between gap-2">
                            <span className="font-semibold text-[#132a2c]">
                              {row.prediction}
                            </span>
                            <span className="font-mono text-[11px] font-semibold text-[#24484b]">
                              {pct}%
                            </span>
                          </div>
                          <div className="h-2 w-full rounded-full bg-[#e6f2f3]/80 border border-white/55 overflow-hidden">
                            <div
                              className={`h-full rounded-full ${getConfidenceBarColor(row.status)}`}
                              style={{ width: `${pct}%` }}
                            />
                          </div>
                        </div>
                      </td>
                      <td className="py-3.5 pr-4 font-mono text-[#132a2c] whitespace-nowrap">
                        {row.environment}
                      </td>
                      <td className="py-3.5 pr-4 whitespace-nowrap">
                        <StatusBadge status={row.status} />
                      </td>
                      <td className="py-3.5 text-right text-[#24484b]">
                        <ChevronRight className="inline h-4 w-4 stroke-[1.75]" />
                      </td>
                    </tr>
                  )
                })
              )}
            </tbody>
          </table>
        </div>
      </GlassCard>

      {showSimulateModal && (
        <SimulateInferenceModal
          models={models}
          onClose={() => setShowSimulateModal(false)}
          onLogged={handleSimulatedLogged}
        />
      )}

      {selectedInference && (
        <LineageDrawer
          key={selectedInference.id}
          inference={selectedInference}
          onClose={handleCloseDrawer}
        />
      )}
    </div>
  )
}
