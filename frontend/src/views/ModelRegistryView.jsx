import { useCallback, useEffect, useRef, useState } from 'react'
import {
  CheckCircle2,
  Database,
  FileCode2,
  KeyRound,
  Plus,
  ShieldAlert,
  ShieldCheck,
  UploadCloud,
} from 'lucide-react'
import CopyHashButton from '../components/CopyHashButton'
import GlassCard from '../components/GlassCard'
import ModalShell from '../components/ModalShell'
import StatusBadge from '../components/StatusBadge'
import { MagneticButton } from '@/components/core/magnetic'
import {
  approveModel,
  getDatasets,
  getDemoDataForOrg,
  getModels,
  registerModel,
  verifyModel,
} from '../api/trustmeshApi'
import { useAuth } from '../context/useAuth'
import {
  computeFileSha256,
  formatBytes,
  formatTimestamp,
  truncateHash,
} from '../utils/formatters'

const FALLBACK_MODELS = [
  {
    id: 'mdl-credit-scorer-v2',
    name: 'credit-scorer',
    versionTag: 'v2.4.0',
    datasetVersion: 'fin-risk-train · v4',
    sha256:
      '8e41c7093fa2b18d54c0e9231f6a4b7d20e8931a54f7c12d8b60e49a3c1f7021',
    rsaVerified: true,
    rsaStatusLabel: 'RSA-2048 Verified',
    contributor: 'a.sharma@trustmesh.ai',
    status: 'APPROVED',
    updatedAt: '2026-12-03T13:20:00Z',
  },
  {
    id: 'mdl-claims-vision-v3',
    name: 'claims-vision-ocr',
    versionTag: 'v3.1.0-rc2',
    datasetVersion: 'claims-vision-ocr · v3',
    sha256:
      '5a12f48e9c701b33d6e2a0948c7b15f039d4e82a10c6b7f54d91e20a8c3b4d12',
    rsaVerified: true,
    rsaStatusLabel: 'RSA-2048 Verified',
    contributor: 'm.chen@trustmesh.ai',
    status: 'PENDING',
    updatedAt: '2026-12-03T12:05:00Z',
  },
  {
    id: 'mdl-yolo-night',
    name: 'yolov8-traffic-detector',
    versionTag: 'v1.0.0',
    datasetVersion: 'traffic-cam-v1 · v1',
    sha256:
      '2d90b7a41e8c63f0915a72d4c8e1b0637f94a21d8c5e30b7a941d62f08e3c590',
    rsaVerified: false,
    rsaStatusLabel: 'Not Approved Yet',
    contributor: 'engineer@aerovision.ai',
    status: 'FLAGGED',
    updatedAt: '2026-12-08T10:42:00Z',
  },
]

function normalizeModels(raw) {
  const list = Array.isArray(raw) ? raw : raw?.models ?? raw?.items
  if (!Array.isArray(list)) return FALLBACK_MODELS
  if (list.length === 0) return []

  return list.map((item, idx) => {
    const rsaVerified = Boolean(
      item.rsaVerified ??
        item.signatureValid ??
        (String(item.rsaStatus ?? '').toUpperCase().includes('VERIFIED'))
    )
    const status = String(item.status ?? 'PENDING').trim().toUpperCase()

    return {
      id: item.id ?? item.modelId ?? `mdl-${idx + 1}`,
      name: item.name ?? item.modelName ?? `model-${idx + 1}`,
      versionTag: item.versionTag ?? item.version ?? 'v1.0.0',
      datasetVersion:
        item.datasetVersion ??
        item.trainingDatasetVersion ??
        item.linkedDatasetVersion ??
        'unlinked',
      sha256: item.sha256 ?? item.fingerprint ?? item.artifactHash ?? '—',
      rsaVerified,
      rsaStatusLabel:
        rsaVerified
          ? 'Approved by Admin'
          : item.rsaStatusLabel && !String(item.rsaStatusLabel).includes('RSA-2048 Verified')
          ? item.rsaStatusLabel
          : 'Not Approved Yet',
      contributor: item.contributor ?? item.contributorName ?? 'Unknown',
      status,
      updatedAt: item.updatedAt ?? item.createdAt ?? '',
    }
  })
}

function RegisterModelModal({ datasetOptions, onClose, onRegistered }) {
  const [modelName, setModelName] = useState('')
  const [versionTag, setVersionTag] = useState('')
  const [datasetVersion, setDatasetVersion] = useState(
    datasetOptions[0] ?? ''
  )
  const [contributor, setContributor] = useState('')
  const [artifactFile, setArtifactFile] = useState(null)
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')
  const fileInputRef = useRef(null)

  const handleSubmit = async (event) => {
    event.preventDefault()
    if (!modelName.trim() || !versionTag.trim()) {
      setErrorMessage('Model name and version tag are required.')
      return
    }
    if (!artifactFile) {
      setErrorMessage('Attach a model artifact file to compute its SHA-256 fingerprint.')
      return
    }

    setIsSubmitting(true)
    setErrorMessage('')

    const formData = new FormData()
    formData.append('name', modelName.trim())
    formData.append('modelName', modelName.trim())
    formData.append('versionTag', versionTag.trim())
    formData.append('datasetVersion', datasetVersion.trim())
    formData.append('trainingDatasetVersion', datasetVersion.trim())
    formData.append('contributor', contributor.trim() || 'anonymous')
    formData.append('file', artifactFile)

    try {
      const created = await registerModel(formData)
      onRegistered({ created, offline: false })
    } catch {
      const sha256 = await computeFileSha256(artifactFile)
      onRegistered({
        offline: true,
        created: {
          id: `mdl-${Date.now()}`,
          name: modelName.trim(),
          versionTag: versionTag.trim(),
          datasetVersion: datasetVersion.trim() || 'unlinked',
          sha256,
          rsaVerified: true,
          rsaStatusLabel: 'RSA-2048 Verified (Demo)',
          contributor: contributor.trim() || 'local-operator@trustmesh.ai',
          status: 'PENDING',
          updatedAt: new Date().toISOString(),
        },
      })
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <ModalShell
      title="Register Model Version"
      subtitle="Sign and anchor a model artifact with its linked training dataset version"
      onClose={onClose}
    >
      <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Model Name
              </span>
              <input
                type="text"
                value={modelName}
                onChange={(e) => setModelName(e.target.value)}
                placeholder="e.g. credit-scorer"
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              />
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Version Tag
              </span>
              <input
                type="text"
                value={versionTag}
                onChange={(e) => setVersionTag(e.target.value)}
                placeholder="e.g. v2.5.0"
                className="clay-input w-full rounded-xl px-3 py-2 text-sm font-mono"
              />
            </label>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Training Dataset Version
              </span>
              <input
                type="text"
                list="trustmesh-dataset-versions"
                value={datasetVersion}
                onChange={(e) => setDatasetVersion(e.target.value)}
                placeholder="e.g. kaggle-traffic-signs · v1"
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              />
              <datalist id="trustmesh-dataset-versions">
                {datasetOptions.map((option) => (
                  <option key={option} value={option} />
                ))}
              </datalist>
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Contributor
              </span>
              <input
                type="text"
                value={contributor}
                onChange={(e) => setContributor(e.target.value)}
                placeholder="e.g. m.chen@trustmesh.ai"
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              />
            </label>
          </div>

          <div className="space-y-1.5">
            <span className="text-xs font-semibold text-[#24484b]">
              Model Artifact File
            </span>
            <div
              onClick={() => fileInputRef.current?.click()}
              role="button"
              tabIndex={0}
              onKeyDown={(e) => {
                if (e.key === 'Enter' || e.key === ' ') {
                  e.preventDefault()
                  fileInputRef.current?.click()
                }
              }}
              className="cursor-pointer rounded-2xl border-2 border-dashed border-white/65 bg-[#e6f2f3]/60 hover:bg-[#e6f2f3]/85 p-5 text-center transition-colors"
            >
              <input
                ref={fileInputRef}
                type="file"
                onChange={(e) => {
                  setArtifactFile(e.target.files?.[0] ?? null)
                  e.target.value = ''
                }}
                className="hidden"
              />
              <UploadCloud className="mx-auto h-5 w-5 text-[#24484b] stroke-[1.75]" />
              {artifactFile ? (
                <p className="mt-2 text-xs text-[#132a2c] font-mono font-medium">
                  {artifactFile.name} ({formatBytes(artifactFile.size)})
                </p>
              ) : (
                <p className="mt-2 text-xs text-[#24484b]">
                  Select `.onnx`, `.pt`, `.safetensors`, or `.bin` artifact
                </p>
              )}
            </div>
          </div>

          {errorMessage && (
            <p className="text-xs font-medium text-[#B63E3A]">{errorMessage}</p>
          )}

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
              <Plus className="h-3.5 w-3.5 stroke-[1.75]" />
              <span>{isSubmitting ? 'Registering…' : 'Register Version'}</span>
            </MagneticButton>
          </div>
        </form>
    </ModalShell>
  )
}

function VerifyIntegrityModal({ model, onClose, onVerified }) {
  const [candidateFile, setCandidateFile] = useState(null)
  const [isVerifying, setIsVerifying] = useState(false)
  const [result, setResult] = useState(null)
  const fileInputRef = useRef(null)

  const handleRunVerify = async () => {
    if (!candidateFile) return
    setIsVerifying(true)
    setResult(null)

    const formData = new FormData()
    formData.append('file', candidateFile)

    try {
      const response = await verifyModel(model.id, formData)
      const matched = Boolean(
        response?.verified ?? response?.match ?? response?.status === 'VERIFIED'
      )
      setResult({
        matched,
        status: response?.status ?? (matched ? 'VERIFIED' : 'TAMPER'),
        expectedHash: response?.expectedSha256 ?? model.sha256,
        actualHash: response?.actualSha256 ?? response?.sha256 ?? '—',
        message:
          response?.message ??
          (matched
            ? 'Deployed artifact matches registered SHA-256 fingerprint and RSA signature.'
            : 'Artifact digest mismatch detected — potential tampering or unapproved weight swap.'),
        offline: false,
      })
      onVerified?.({
        modelId: model.id,
        matched,
        approvalStatus: response?.approvalStatus,
        offline: false,
      })
    } catch {
      const actualHash = await computeFileSha256(candidateFile)
      const matched = actualHash.toLowerCase() === model.sha256.toLowerCase()
      setResult({
        matched,
        status: matched ? 'VERIFIED' : 'TAMPER',
        expectedHash: model.sha256,
        actualHash,
        message: matched
          ? 'Client-side SHA-256 matches registered model fingerprint (offline verification).'
          : 'Client-side SHA-256 mismatch — uploaded file differs from registered baseline (offline verification).',
        offline: true,
      })
      onVerified?.({
        modelId: model.id,
        matched,
        approvalStatus: matched ? model.status : 'FLAGGED',
        offline: true,
      })
    } finally {
      setIsVerifying(false)
    }
  }

  return (
    <ModalShell
      title={`Check Live AI File — ${model.name}`}
      subtitle={`Upload your live AI file to make sure it matches the saved original (${model.versionTag})`}
      onClose={onClose}
    >
      <div className="space-y-5">
        <div
          onClick={() => fileInputRef.current?.click()}
          role="button"
          tabIndex={0}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault()
              fileInputRef.current?.click()
            }
          }}
          className="cursor-pointer rounded-2xl border-2 border-dashed border-white/65 bg-[#e6f2f3]/60 hover:bg-[#e6f2f3]/85 p-5 text-center transition-colors"
        >
          <input
            ref={fileInputRef}
            type="file"
            onChange={(e) => {
              setCandidateFile(e.target.files?.[0] ?? null)
              setResult(null)
              e.target.value = ''
            }}
            className="hidden"
          />
          <FileCode2 className="mx-auto h-5 w-5 text-[#24484b] stroke-[1.75]" />
          {candidateFile ? (
            <p className="mt-2 text-xs text-[#132a2c] font-mono font-medium">
              {candidateFile.name} ({formatBytes(candidateFile.size)})
            </p>
          ) : (
            <p className="mt-2 text-xs text-[#24484b]">
              Choose a deployed model file to test live tamper detection
            </p>
          )}
        </div>

        {result && (
          <div
            className={`rounded-2xl border p-4 space-y-2.5 ${
              result.matched
                ? 'border-[#56A88C]/55 bg-[#e6f2f3]/85'
                : 'border-[#EAA3A1] bg-[#FDF1F0]'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-xs font-semibold text-[#132a2c]">
                {result.matched ? (
                  <ShieldCheck className="h-4 w-4 text-[#1D6B52] stroke-[1.75]" />
                ) : (
                  <ShieldAlert className="h-4 w-4 text-[#B63E3A] stroke-[1.75]" />
                )}
                <span>
                  {result.matched
                    ? 'Safe! AI File is Original'
                    : 'Warning: AI File Was Changed!'}
                </span>
              </div>
              <StatusBadge status={result.status} />
            </div>

            <p className="text-xs text-[#24484b] leading-relaxed">
              {result.message}
            </p>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-1 text-[11px] font-mono">
              <div>
                <span className="text-[#24484b] block">Expected SHA-256</span>
                <span className="text-[#132a2c]">
                  {truncateHash(result.expectedHash, 10, 10)}
                </span>
              </div>
              <div>
                <span className="text-[#24484b] block">Actual SHA-256</span>
                <span className="text-[#132a2c] font-medium">
                  {truncateHash(result.actualHash, 10, 10)}
                </span>
              </div>
            </div>
          </div>
        )}

        <div className="flex items-center justify-end gap-3">
          <button
            type="button"
            onClick={onClose}
            className="clay-button rounded-xl px-4 py-2 text-xs font-semibold text-[#24484b]"
          >
            Close
          </button>
          <MagneticButton
            disabled={!candidateFile || isVerifying}
            onClick={handleRunVerify}
            className="clay-pill inline-flex items-center rounded-xl bg-[#1D6B52] hover:bg-[#175742] border border-[#56A88C]/50 px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
          >
            <ShieldCheck className="h-3.5 w-3.5 stroke-[1.75]" />
            <span>{isVerifying ? 'Verifying…' : 'Run Integrity Check'}</span>
          </MagneticButton>
        </div>
      </div>
    </ModalShell>
  )
}

export default function ModelRegistryView() {
  const { user } = useAuth()
  const canApprove =
    user?.role === 'SECURITY_APPROVER' || user?.role === 'ORG_ADMIN'
  const isAuditor = user?.role === 'AUDITOR'

  const [models, setModels] = useState([])
  const [datasetOptions, setDatasetOptions] = useState([])
  const [isUsingFallback, setIsUsingFallback] = useState(false)
  const [showRegisterModal, setShowRegisterModal] = useState(false)
  const [verifyTargetModel, setVerifyTargetModel] = useState(null)
  const [approvingId, setApprovingId] = useState(null)
  const [feedback, setFeedback] = useState(null)

  const refreshModels = useCallback(async () => {
    try {
      const data = await getModels()
      setModels(normalizeModels(data))
      setIsUsingFallback(false)
    } catch {
      const orgModels = getDemoDataForOrg(user?.orgSlug).models
      setModels(normalizeModels(orgModels))
      setIsUsingFallback(true)
    }
  }, [user?.orgSlug])

  useEffect(() => {
    let cancelled = false

    getModels()
      .then((data) => {
        if (cancelled) return
        setModels(normalizeModels(data))
        setIsUsingFallback(false)
      })
      .catch(() => {
        if (cancelled) return
        const orgModels = getDemoDataForOrg(user?.orgSlug).models
        setModels(normalizeModels(orgModels))
        setIsUsingFallback(true)
      })

    getDatasets()
      .then((data) => {
        if (cancelled) return
        const list = Array.isArray(data) ? data : data?.datasets ?? []
        const labels = list
          .filter((ds) => ds?.name)
          .map((ds) => `${ds.name} · v${ds.versionCount ?? 1}`)
        if (labels.length > 0) {
          setDatasetOptions(labels)
        }
      })
      .catch(() => {
        // Keep default dataset suggestion when offline
      })

    return () => {
      cancelled = true
    }
  }, [user?.orgId, user?.orgSlug])

  const handleApproveModel = async (model) => {
    setApprovingId(model.id)
    setFeedback(null)

    try {
      await approveModel(model.id, { approvedBy: 'trustmesh-console' })
      await refreshModels()
      setFeedback({
        tone: 'emerald',
        message: `Approved ${model.name} (${model.versionTag}).`,
      })
    } catch {
      setModels((prev) =>
        prev.map((item) =>
          item.id === model.id ? { ...item, status: 'APPROVED' } : item
        )
      )
      setIsUsingFallback(true)
      setFeedback({
        tone: 'amber',
        message: `Backend offline — approved ${model.name} (${model.versionTag}) in local preview.`,
      })
    } finally {
      setApprovingId(null)
    }
  }

  const handleModelRegistered = async ({ created, offline }) => {
    setShowRegisterModal(false)
    if (offline) {
      setModels((prev) => [created, ...prev])
      setIsUsingFallback(true)
      setFeedback({
        tone: 'amber',
        message: `Backend offline — registered ${created.name} (${created.versionTag}) in local preview.`,
      })
      return
    }

    await refreshModels()
    setFeedback({
      tone: 'emerald',
      message: `Registered ${created?.name ?? 'model version'} successfully.`,
    })
  }

  const handleModelVerified = async ({ modelId, matched, approvalStatus, offline }) => {
    if (offline) {
      if (!matched) {
        setModels((prev) =>
          prev.map((item) =>
            item.id === modelId ? { ...item, status: approvalStatus || 'FLAGGED' } : item
          )
        )
        setFeedback({
          tone: 'amber',
          message: 'Backend offline — flagged model in local preview after tamper mismatch.',
        })
      }
      return
    }

    await refreshModels()
    if (!matched) {
      setFeedback({
        tone: 'amber',
        message: 'Tamper detected — model status updated to FLAGGED and incident recorded.',
      })
    }
  }

  return (
    <div className="space-y-6">
      {/* Top Action Bar */}
      <div className="clay-surface flex flex-wrap items-center justify-between gap-4 rounded-2xl px-5 py-4">
        <div className="flex flex-wrap items-center gap-3">
          <span className="rounded-full bg-[#e6f2f3]/80 border border-white/70 px-3 py-1 font-mono text-xs font-medium text-[#132a2c]">
            {models.length} registered versions
          </span>
          {isUsingFallback && (
            <StatusBadge status="PENDING" label="OFFLINE DEMO MODE" />
          )}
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
        </div>

        <MagneticButton
          disabled={isAuditor}
          title={
            isAuditor
              ? 'AUDITOR role has read-only access'
              : 'Register a new model version'
          }
          onClick={() => setShowRegisterModal(true)}
          className="clay-button inline-flex items-center rounded-2xl px-4 py-2 text-sm font-semibold text-[#132a2c] disabled:opacity-50 disabled:cursor-not-allowed"
        >
          <Plus className="h-4 w-4 stroke-[1.75]" />
          <span>Add New AI Brain</span>
        </MagneticButton>
      </div>

      {/* Model Cards Grid */}
      {models.length === 0 ? (
        <GlassCard
          title="No AI Brains Registered Yet"
          subtitle="Start by verifying a dataset in Check Training Photos, then register your model file here"
        >
          <div className="py-4 text-center text-sm text-[#24484b]">
            Click <span className="font-semibold text-[#132a2c]">+ Add New AI Brain</span> above to upload a model artifact (for example{' '}
            <code className="font-mono text-xs bg-white/70 px-1.5 py-0.5 rounded">test-samples/models/model_v1_valid.onnx</code>).
          </div>
        </GlassCard>
      ) : (
      <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-5">
        {models.map((model) => (
          <GlassCard
            key={model.id}
            title={
              <span className="flex items-center gap-2">
                <span className="text-[#132a2c]">{model.name}</span>
                <span className="rounded-lg bg-[#e6f2f3]/80 border border-white/75 px-2 py-0.5 font-mono text-[11px] font-medium text-[#132a2c]">
                  {model.versionTag}
                </span>
              </span>
            }
            subtitle={`Registered by ${model.contributor} · ${formatTimestamp(model.updatedAt)}`}
            action={<StatusBadge status={model.status} />}
          >
            <div className="space-y-4">
              {/* Linked Training Dataset Version Chip */}
              <div className="flex items-center gap-2">
                <span className="inline-flex items-center gap-1.5 rounded-full bg-[#e6f2f3]/75 border border-white/70 px-3 py-1 text-[11px] font-medium text-[#132a2c]">
                  <Database className="h-3 w-3 text-[#24484b] stroke-[1.75]" />
                  <span>Trained on Photos: {model.datasetVersion}</span>
                </span>
              </div>

              {/* File Fingerprint & Admin Approval */}
              <div className="space-y-2.5 rounded-2xl bg-[#e6f2f3]/65 border border-white/65 p-3.5 text-xs">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-[#24484b] font-medium">File Fingerprint</span>
                  <div className="flex items-center gap-1.5 font-mono font-medium text-[#132a2c]">
                    <span>{truncateHash(model.sha256)}</span>
                    <CopyHashButton
                      value={model.sha256}
                      label={`Copy fingerprint for ${model.name}`}
                    />
                  </div>
                </div>

                <div className="flex items-center justify-between gap-2 pt-2 border-t border-[#659da0]/25">
                  <span className="text-[#24484b] font-medium">Admin Sign-Off</span>
                  <span
                    className={`inline-flex items-center gap-1.5 font-semibold ${
                      model.rsaVerified ? 'text-[#1D6B52]' : 'text-[#B63E3A]'
                    }`}
                  >
                    <KeyRound className="h-3.5 w-3.5 stroke-[1.75]" />
                    <span>{model.rsaStatusLabel}</span>
                  </span>
                </div>
              </div>

              {/* Card Actions */}
              <div className="flex flex-wrap items-center gap-2 pt-1">
                {model.status === 'PENDING' &&
                  (canApprove ? (
                    <MagneticButton
                      actionArea="self"
                      range={160}
                      disabled={approvingId === model.id}
                      onClick={() => handleApproveModel(model)}
                      className="clay-pill inline-flex items-center rounded-2xl bg-[#1D6B52] hover:bg-[#175742] border border-[#56A88C]/50 px-3.5 py-1.5 text-xs font-semibold text-white transition-all disabled:opacity-50"
                    >
                      <CheckCircle2 className="h-3.5 w-3.5 stroke-[1.75]" />
                      <span>
                        {approvingId === model.id
                          ? 'Approving…'
                          : 'Approve AI Brain'}
                      </span>
                    </MagneticButton>
                  ) : (
                    <span
                      title="Only an Admin or Security Checker can approve an AI brain."
                      className="inline-flex items-center gap-1.5 rounded-2xl bg-[#FBE6C2]/80 border border-[#E6B265] px-3 py-1.5 text-[11px] font-semibold text-[#7A3E06] cursor-not-allowed"
                    >
                      <KeyRound className="h-3 w-3 stroke-[1.75]" />
                      <span>Admin Approval Needed</span>
                    </span>
                  ))}

                <MagneticButton
                  actionArea="self"
                  range={160}
                  disabled={isAuditor}
                  title={
                    isAuditor
                      ? 'View-only account cannot run checks'
                      : 'Upload a live AI file to make sure it was not changed'
                  }
                  wrapperClassName="inline-block ml-auto"
                  onClick={() => setVerifyTargetModel(model)}
                  className="clay-button inline-flex items-center rounded-2xl px-3.5 py-1.5 text-xs font-semibold text-[#132a2c] disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  <ShieldCheck className="h-3.5 w-3.5 stroke-[1.75]" />
                  <span>Check Live AI File</span>
                </MagneticButton>
              </div>
            </div>
          </GlassCard>
        ))}
      </div>
      )}

      {showRegisterModal && (
        <RegisterModelModal
          datasetOptions={datasetOptions}
          onClose={() => setShowRegisterModal(false)}
          onRegistered={handleModelRegistered}
        />
      )}

      {verifyTargetModel && (
        <VerifyIntegrityModal
          model={verifyTargetModel}
          onClose={() => setVerifyTargetModel(null)}
          onVerified={handleModelVerified}
        />
      )}
    </div>
  )
}
