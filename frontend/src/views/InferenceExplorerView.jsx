import { useCallback, useEffect, useState } from 'react'
import { ChevronRight, Play, Sparkles, TrendingUp } from 'lucide-react'
import CopyHashButton from '../components/CopyHashButton'
import GlassCard from '../components/GlassCard'
import LineageDrawer from '../components/LineageDrawer'
import ModalShell from '../components/ModalShell'
import StatusBadge from '../components/StatusBadge'
import { MagneticButton } from '@/components/core/magnetic'
import {
  getDriftAnalysis,
  getInferences,
  getModels,
  logInference,
} from '../api/trustmeshApi'
import { useAuth } from '../context/useAuth'
import { formatTimestamp, truncateHash } from '../utils/formatters'

const STATUS_FILTERS = [
  { id: 'ALL', label: 'All Inferences' },
  { id: 'TRUSTED', label: 'Trusted' },
  { id: 'DRIFT_DETECTED', label: 'Drift Detected' },
  { id: 'MODEL_MISMATCH', label: 'Integrity Mismatch' },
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

function normalizeInferences(raw) {
  const list = Array.isArray(raw) ? raw : raw?.inferences ?? raw?.items
  if (!Array.isArray(list)) return []
  if (list.length === 0) return []

  return list.map((item, idx) => ({
    id: item.id ?? item.inferenceId ?? `INF-${9000 + idx}`,
    timestamp: item.timestamp ?? item.createdAt ?? new Date().toISOString(),
    modelName: item.modelName ?? item.model?.name ?? 'unknown-model',
    modelVersion: item.modelVersion ?? item.model?.versionTag ?? 'v1.0.0',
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
    zScoreConfidence: item.zScoreConfidence ?? null,
    zScoreBrightness: item.zScoreBrightness ?? null,
    psiConfidence: item.psiConfidence ?? null,
    psiBrightness: item.psiBrightness ?? null,
    driftReason: item.driftReason ?? null,
    simulated: Boolean(item.simulated),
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
  const [errorMessage, setErrorMessage] = useState('')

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
    setErrorMessage('')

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
      simulated: true,
    }

    try {
      const response = await logInference(payload)
      onLogged({ created: response })
    } catch (err) {
      setErrorMessage(
        err?.response?.data?.message ||
          err?.response?.data?.error ||
          'Failed to log simulated inference — ensure target model exists and backend is running.'
      )
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <ModalShell
      title="Simulate Inference Event (Testing Only)"
      subtitle="Clearly labeled simulation payload sent to Java DriftAnalysisService — not connected to a live ML inference engine"
      maxWidthClass="max-w-xl"
      onClose={onClose}
    >
      {errorMessage && (
        <div className="mb-3 rounded-xl border border-[#EAA3A1] bg-[#FDF1F0] px-3.5 py-2.5 text-xs font-semibold text-[#B63E3A]">
          {errorMessage}
        </div>
      )}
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
  const [driftAnalysis, setDriftAnalysis] = useState(null)
  const [selectedModelId, setSelectedModelId] = useState('')
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [selectedInference, setSelectedInference] = useState(null)
  const [showSimulateModal, setShowSimulateModal] = useState(false)
  const [isUsingFallback, setIsUsingFallback] = useState(false)
  const [feedback, setFeedback] = useState(null)

  const refreshDrift = useCallback(async (modelVersionId) => {
    try {
      const params = modelVersionId ? { modelVersionId } : undefined
      const analysis = await getDriftAnalysis(params)
      setDriftAnalysis(analysis)
    } catch {
      setDriftAnalysis(null)
    }
  }, [])

  const refreshInferences = useCallback(async () => {
    try {
      const data = await getInferences()
      setInferences(normalizeInferences(data))
      setIsUsingFallback(false)
      await refreshDrift(selectedModelId)
    } catch (err) {
      setIsUsingFallback(true)
      setFeedback({
        tone: 'crimson',
        message:
          err?.response?.data?.message ||
          'Unable to load inference logs from Spring Boot backend.',
      })
    }
  }, [refreshDrift, selectedModelId])

  useEffect(() => {
    let cancelled = false

    getInferences()
      .then((data) => {
        if (cancelled) return
        setInferences(normalizeInferences(data))
        setIsUsingFallback(false)
      })
      .catch((err) => {
        if (cancelled) return
        setInferences([])
        setIsUsingFallback(true)
        setFeedback({
          tone: 'crimson',
          message:
            err?.response?.data?.message ||
            'Unable to connect to Spring Boot backend for inference monitoring.',
        })
      })

    getModels()
      .then((data) => {
        if (cancelled) return
        const list = Array.isArray(data) ? data : data?.models ?? []
        setModels(list)
        if (list.length > 0) {
          setSelectedModelId(String(list[0].id))
        }
      })
      .catch(() => {
        // Optional model list
      })

    getDriftAnalysis()
      .then((analysis) => {
        if (!cancelled) setDriftAnalysis(analysis)
      })
      .catch(() => {
        // Ignore if backend unavailable
      })

    return () => {
      cancelled = true
    }
  }, [user?.orgId, user?.orgSlug])

  const handleCloseDrawer = useCallback(() => {
    setSelectedInference(null)
  }, [])

  const handleSimulatedLogged = async () => {
    setShowSimulateModal(false)
    await refreshInferences()
    setFeedback({
      tone: 'emerald',
      message: 'Simulated inference event evaluated by Java DriftAnalysisService and persisted.',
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
                  : feedback.tone === 'crimson'
                  ? 'text-[#B63E3A]'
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
                : 'Send a labeled simulation inference event'
            }
            onClick={() => setShowSimulateModal(true)}
            className="clay-button inline-flex items-center rounded-2xl px-4 py-2 text-sm font-semibold text-[#132a2c] disabled:opacity-50 disabled:cursor-not-allowed"
          >
            <Play className="h-3.5 w-3.5 stroke-[1.75]" />
            <span>Simulate Inference</span>
          </MagneticButton>
        </div>
      </div>

      {/* Java Statistical Drift & PSI Analysis */}
      {driftAnalysis && (
        <GlassCard
          title="Java Drift & PSI Baseline Analysis"
          subtitle={driftAnalysis.summary}
          action={
            <div className="flex items-center gap-2">
              {models.length > 0 && (
                <select
                  value={selectedModelId}
                  onChange={(e) => {
                    const nextId = e.target.value
                    setSelectedModelId(nextId)
                    refreshDrift(nextId)
                  }}
                  className="clay-input rounded-xl px-2.5 py-1 text-xs font-mono"
                >
                  {models.map((m) => (
                    <option key={m.id} value={m.id}>
                      {m.modelName ?? m.name} ({m.versionTag})
                    </option>
                  ))}
                </select>
              )}
              <StatusBadge
                status={
                  driftAnalysis.status === 'CRITICAL_BREACH'
                    ? 'FLAGGED'
                    : driftAnalysis.status === 'MODERATE_DRIFT'
                    ? 'DRIFT'
                    : driftAnalysis.status === 'INSUFFICIENT_DATA'
                    ? 'PENDING'
                    : 'VERIFIED'
                }
                label={driftAnalysis.status}
              />
            </div>
          }
        >
          <div className="grid grid-cols-2 md:grid-cols-4 gap-3 text-xs">
            <div className="rounded-xl bg-[#e6f2f3]/70 border border-white/65 p-3">
              <div className="text-[11px] font-semibold text-[#24484b]">Confidence Baseline</div>
              <div className="mt-1 font-mono font-bold text-[#132a2c]">
                μ={Number(driftAnalysis.confidenceMean).toFixed(3)} · σ={Number(driftAnalysis.confidenceStdDev).toFixed(4)}
              </div>
              <div className="mt-0.5 text-[10px] text-[#24484b]">
                {driftAnalysis.baselineSampleCount} trusted baseline samples · ±{driftAnalysis.zScoreThreshold}σ cutoff
              </div>
            </div>
            <div className="rounded-xl bg-[#e6f2f3]/70 border border-white/65 p-3">
              <div className="text-[11px] font-semibold text-[#24484b]">Brightness Baseline</div>
              <div className="mt-1 font-mono font-bold text-[#132a2c]">
                μ={Number(driftAnalysis.brightnessMean).toFixed(1)} · σ={Number(driftAnalysis.brightnessStdDev).toFixed(2)}
              </div>
              <div className="mt-0.5 text-[10px] text-[#24484b]">
                Window PSI: {Number(driftAnalysis.psiBrightness10).toFixed(4)}
              </div>
            </div>
            <div className="rounded-xl bg-[#e6f2f3]/70 border border-white/65 p-3">
              <div className="text-[11px] font-semibold text-[#24484b]">Sliding Window PSI</div>
              <div className="mt-1 font-mono font-bold text-[#132a2c]">
                PSI₁₀={Number(driftAnalysis.psi_10).toFixed(4)} · PSI₂₀={Number(driftAnalysis.psi_20).toFixed(4)}
              </div>
              <div className="mt-0.5 text-[10px] text-[#24484b]">
                Cutoffs: {driftAnalysis.moderateThreshold} (mod) / {driftAnalysis.criticalThreshold} (crit)
              </div>
            </div>
            <div className="rounded-xl bg-[#e6f2f3]/70 border border-white/65 p-3">
              <div className="flex items-center gap-1 text-[11px] font-semibold text-[#24484b]">
                <TrendingUp className="h-3.5 w-3.5" />
                <span>Drift Velocity &amp; ETA</span>
              </div>
              <div className="mt-1 font-mono font-bold text-[#132a2c]">
                {Number(driftAnalysis.driftVelocityPerHour).toFixed(4)} / hr
              </div>
              <div className="mt-0.5 text-[10px] text-[#24484b]">
                Critical ETA:{' '}
                {driftAnalysis.hoursToCriticalBreach != null
                  ? `${driftAnalysis.hoursToCriticalBreach}h`
                  : 'No breach trend'}
              </div>
            </div>
          </div>
        </GlassCard>
      )}

      {/* Inference Monitoring Table */}
      <GlassCard
        title="Inference Monitoring Log"
        subtitle="Click any row to open its 4-step cryptographic provenance trace (simulated events are clearly labeled)"
        action={
          <span className="rounded-full bg-[#e6f2f3]/75 border border-white/65 px-2.5 py-1 font-mono text-[11px] font-medium text-[#132a2c]">
            {filteredInferences.length} events
          </span>
        }
      >
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="text-[#24484b] border-b border-[#659da0]/35">
              <tr>
                <th className="pb-3 pr-4 font-semibold">Timestamp</th>
                <th className="pb-3 pr-4 font-semibold">AI Model</th>
                <th className="pb-3 pr-4 font-semibold">Input Hash</th>
                <th className="pb-3 pr-4 font-semibold">Prediction &amp; Confidence</th>
                <th className="pb-3 pr-4 font-semibold">Environment</th>
                <th className="pb-3 pr-4 font-semibold">Verification &amp; Drift</th>
                <th className="pb-3 text-right font-semibold" aria-label="Provenance Trace" />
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
                        <div className="flex flex-wrap items-center gap-1.5">
                          <StatusBadge status={row.status} />
                          {row.simulated && (
                            <span className="rounded-full bg-white/80 border border-[#659da0]/40 px-2 py-0.5 font-mono text-[10px] font-semibold text-[#24484b]">
                              SIMULATED
                            </span>
                          )}
                        </div>
                        {(row.zScoreConfidence != null || row.driftReason) && (
                          <div className="mt-1 max-w-[260px] truncate font-mono text-[10px] text-[#24484b]" title={row.driftReason ?? ''}>
                            {row.zScoreConfidence != null
                              ? `z_conf=${Number(row.zScoreConfidence).toFixed(2)} · z_bright=${Number(row.zScoreBrightness ?? 0).toFixed(2)} · PSI=${Number(row.psiConfidence ?? 0).toFixed(3)}`
                              : row.driftReason}
                          </div>
                        )}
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
