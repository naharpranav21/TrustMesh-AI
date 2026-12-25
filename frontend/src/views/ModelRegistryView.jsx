import { useCallback, useEffect, useRef, useState } from 'react'
import {
  Activity,
  CheckCircle2,
  Database,
  FileCode2,
  FolderSearch,
  History,
  KeyRound,
  Play,
  Plus,
  RotateCw,
  ShieldAlert,
  ShieldCheck,
  Square,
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
  getModelHistory,
  getModels,
  getMonitorAllowedRoots,
  getMonitorHistory,
  getMonitors,
  registerModel,
  restartMonitor,
  startMonitor,
  stopMonitor,
  verifyModel,
} from '../api/trustmeshApi'
import { useAuth } from '../context/useAuth'
import {
  formatBytes,
  formatTimestamp,
  truncateHash,
} from '../utils/formatters'

function normalizeModels(raw) {
  const list = Array.isArray(raw) ? raw : raw?.models ?? raw?.items
  if (!Array.isArray(list)) return []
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
          ? 'RSA-2048 Verified'
          : item.rsaStatusLabel && !String(item.rsaStatusLabel).includes('RSA-2048 Verified')
          ? item.rsaStatusLabel
          : 'Awaiting RSA Approval',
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
      onRegistered({ created })
    } catch (err) {
      setErrorMessage(
        err?.response?.data?.message ||
          err?.response?.data?.error ||
          'Failed to register model version — backend request failed.'
      )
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
                placeholder="e.g. model-artifact-name"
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
  const [errorMessage, setErrorMessage] = useState('')
  const fileInputRef = useRef(null)

  const handleRunVerify = async () => {
    if (!candidateFile) return
    setIsVerifying(true)
    setResult(null)
    setErrorMessage('')

    const formData = new FormData()
    formData.append('file', candidateFile)

    try {
      const response = await verifyModel(model.id, formData)
      const matched = Boolean(
        response?.verified ?? response?.match ?? response?.status === 'VERIFIED'
      )
      setResult({
        verificationId: response?.verificationId,
        matched,
        status: response?.status ?? (matched ? 'VERIFIED' : 'TAMPER'),
        expectedHash: response?.expectedSha256 ?? model.sha256,
        actualHash: response?.actualSha256 ?? response?.sha256 ?? '—',
        incidentId: response?.incidentId ?? null,
        message:
          response?.message ??
          (matched
            ? 'Deployed artifact matches registered SHA-256 fingerprint.'
            : 'SHA-256 integrity mismatch detected — incident logged.'),
      })
      onVerified?.({
        modelId: model.id,
        matched,
        approvalStatus: response?.approvalStatus,
      })
    } catch (err) {
      setErrorMessage(
        err?.response?.data?.message ||
          err?.response?.data?.error ||
          'Model integrity verification failed — backend request rejected or unreachable.'
      )
    } finally {
      setIsVerifying(false)
    }
  }

  return (
    <ModalShell
      title={`Verify Model Integrity — ${model.name}`}
      subtitle={`Upload a deployed model artifact to verify against registered SHA-256 (${model.versionTag})`}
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

        {errorMessage && (
          <div className="rounded-xl border border-[#EAA3A1] bg-[#FDF1F0] px-3.5 py-2.5 text-xs font-semibold text-[#B63E3A]">
            {errorMessage}
          </div>
        )}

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
                    ? 'Integrity Verified — SHA-256 Match'
                    : 'Integrity Mismatch Detected'}
                </span>
              </div>
              <StatusBadge status={result.status} />
            </div>

            <p className="text-xs text-[#24484b] leading-relaxed">
              {result.message}
              {result.verificationId ? ` (Verification #${result.verificationId})` : ''}
              {result.incidentId ? ` · Incident #${result.incidentId}` : ''}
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

function ModelHistoryModal({ model, records, isLoading, errorMessage, onClose }) {
  return (
    <ModalShell
      title={`Verification History — ${model.name} (${model.versionTag})`}
      subtitle="Persistent audit records across manual uploads, API checks, and filesystem monitoring"
      maxWidthClass="max-w-3xl"
      onClose={onClose}
    >
      <div className="space-y-4">
        {isLoading ? (
          <p className="py-6 text-center text-xs text-[#24484b]">
            Loading verification records…
          </p>
        ) : errorMessage ? (
          <div className="rounded-xl border border-[#EAA3A1] bg-[#FDF1F0] px-3.5 py-2.5 text-xs font-semibold text-[#B63E3A]">
            {errorMessage}
          </div>
        ) : records.length === 0 ? (
          <p className="py-6 text-center text-xs text-[#24484b]">
            No verification checks have been recorded yet for this model version.
          </p>
        ) : (
          <div className="overflow-x-auto rounded-2xl border border-white/60 bg-[#e6f2f3]/55">
            <table className="w-full text-left text-xs">
              <thead className="bg-[#e6f2f3]/75 text-[#24484b] border-b border-[#659da0]/30">
                <tr>
                  <th className="px-3 py-2.5 font-semibold">Verif. ID</th>
                  <th className="px-3 py-2.5 font-semibold">Result</th>
                  <th className="px-3 py-2.5 font-semibold">Approval</th>
                  <th className="px-3 py-2.5 font-semibold">Registered vs Observed</th>
                  <th className="px-3 py-2.5 font-semibold">User / Source</th>
                  <th className="px-3 py-2.5 font-semibold">Incident</th>
                  <th className="px-3 py-2.5 font-semibold">Timestamp</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#659da0]/25">
                {records.map((rec) => (
                  <tr key={rec.verificationId} className="hover:bg-[#e6f2f3]/75">
                    <td className="px-3 py-2.5 font-mono font-semibold text-[#132a2c]">
                      #{rec.verificationId}
                    </td>
                    <td className="px-3 py-2.5">
                      <StatusBadge
                        status={rec.verificationResult === 'MATCH' ? 'VERIFIED' : 'TAMPER'}
                        label={rec.verificationResult}
                      />
                    </td>
                    <td className="px-3 py-2.5">
                      <StatusBadge status={rec.approvalStatus} />
                    </td>
                    <td className="px-3 py-2.5 font-mono text-[11px] text-[#24484b]">
                      <div>Reg: {truncateHash(rec.registeredFingerprint, 8, 6)}</div>
                      <div>Obs: {truncateHash(rec.observedFingerprint, 8, 6)}</div>
                    </td>
                    <td className="px-3 py-2.5 text-[#24484b]">
                      <div>{rec.verifiedBy} {rec.userId ? `(#${rec.userId})` : ''}</div>
                      <div className="font-mono text-[10px]">{rec.source}</div>
                    </td>
                    <td className="px-3 py-2.5 font-mono text-[#132a2c]">
                      {rec.incidentId ? `#${rec.incidentId}` : '—'}
                    </td>
                    <td className="px-3 py-2.5 font-mono text-[11px] text-[#24484b]">
                      {formatTimestamp(rec.verificationTimestamp)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        <div className="flex justify-end">
          <button
            type="button"
            onClick={onClose}
            className="clay-button rounded-xl px-4 py-2 text-xs font-semibold text-[#24484b]"
          >
            Close
          </button>
        </div>
      </div>
    </ModalShell>
  )
}

export default function ModelRegistryView() {
  const { user, token } = useAuth()
  const canApprove =
    user?.role === 'SECURITY_APPROVER' || user?.role === 'ORG_ADMIN'
  const isAuditor = user?.role === 'AUDITOR'

  const [models, setModels] = useState([])
  const [datasetOptions, setDatasetOptions] = useState([])
  const [isUsingFallback, setIsUsingFallback] = useState(false)
  const [showRegisterModal, setShowRegisterModal] = useState(false)
  const [verifyTargetModel, setVerifyTargetModel] = useState(null)
  const [historyTarget, setHistoryTarget] = useState(null)
  const [approvingId, setApprovingId] = useState(null)
  const [feedback, setFeedback] = useState(null)

  // Real-time WatchService monitor state
  const [monitors, setMonitors] = useState([])
  const [monitorEvents, setMonitorEvents] = useState([])
  const [allowedRoots, setAllowedRoots] = useState([])
  const [monitorModelId, setMonitorModelId] = useState('')
  const [monitorDirPath, setMonitorDirPath] = useState('')
  const [monitorFileName, setMonitorFileName] = useState('')
  const [isMonitorBusy, setIsMonitorBusy] = useState(false)
  const [sseConnected, setSseConnected] = useState(false)

  const refreshMonitoring = useCallback(async () => {
    try {
      const [mList, hList] = await Promise.all([getMonitors(), getMonitorHistory()])
      setMonitors(Array.isArray(mList) ? mList : [])
      setMonitorEvents(Array.isArray(hList) ? hList : [])
    } catch {
      // Ignore if monitor list temporarily unavailable
    }
  }, [])

  const refreshModels = useCallback(async () => {
    try {
      const data = await getModels()
      const normalized = normalizeModels(data)
      setModels(normalized)
      setIsUsingFallback(false)
      const firstApproved = normalized.find((m) => m.status === 'APPROVED')
      if (firstApproved) {
        setMonitorModelId((prev) => prev || String(firstApproved.id))
      }
    } catch (err) {
      setIsUsingFallback(true)
      setFeedback({
        tone: 'crimson',
        message:
          err?.response?.data?.message ||
          'Unable to load models from Spring Boot backend.',
      })
    }
  }, [])

  useEffect(() => {
    let cancelled = false

    getModels()
      .then((data) => {
        if (cancelled) return
        setModels(normalizeModels(data))
        setIsUsingFallback(false)
      })
      .catch((err) => {
        if (cancelled) return
        setModels([])
        setIsUsingFallback(true)
        setFeedback({
          tone: 'crimson',
          message:
            err?.response?.data?.message ||
            'Unable to connect to Spring Boot backend for model registry.',
        })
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
        // Optional dataset suggestions unavailable
      })

    Promise.all([getMonitors(), getMonitorHistory(), getMonitorAllowedRoots()])
      .then(([mList, hList, roots]) => {
        if (cancelled) return
        setMonitors(Array.isArray(mList) ? mList : [])
        setMonitorEvents(Array.isArray(hList) ? hList : [])
        setAllowedRoots(Array.isArray(roots) ? roots : [])
      })
      .catch(() => {
        // Optional monitor fetch
      })

    return () => {
      cancelled = true
    }
  }, [user?.orgId, user?.orgSlug])

  useEffect(() => {
    if (!token) return undefined
    const controller = new AbortController()

    async function subscribeSse() {
      try {
        const res = await fetch('/api/monitor/events', {
          headers: { Authorization: `Bearer ${token}` },
          signal: controller.signal,
        })
        if (!res.ok || !res.body) return
        setSseConnected(true)
        const reader = res.body.getReader()
        const decoder = new TextDecoder()
        let buffer = ''
        while (true) {
          const { value, done } = await reader.read()
          if (done) break
          buffer += decoder.decode(value, { stream: true })
          const frames = buffer.split('\n\n')
          buffer = frames.pop() ?? ''
          if (frames.some((f) => f.includes('monitor-event') || f.includes('monitor-status') || f.includes('dashboard-update'))) {
            refreshMonitoring()
            refreshModels()
          }
        }
      } catch {
        setSseConnected(false)
      }
    }

    subscribeSse()
    return () => {
      controller.abort()
      setSseConnected(false)
    }
  }, [token, refreshModels, refreshMonitoring])

  const handleStartMonitor = async (event) => {
    event.preventDefault()
    if (!monitorModelId) {
      setFeedback({
        tone: 'crimson',
        message: 'Select an APPROVED model version as the monitoring baseline.',
      })
      return
    }
    setIsMonitorBusy(true)
    setFeedback(null)
    try {
      const started = await startMonitor({
        modelVersionId: Number(monitorModelId),
        directoryPath: monitorDirPath.trim(),
        targetFileName: monitorFileName.trim(),
      })
      await refreshMonitoring()
      setFeedback({
        tone: 'emerald',
        message: `WatchService started on "${started.directoryPath}" (${started.targetFileName}).`,
      })
    } catch (err) {
      setFeedback({
        tone: 'crimson',
        message:
          err?.response?.data?.message ||
          err?.response?.data?.error ||
          'Failed to start directory monitor.',
      })
    } finally {
      setIsMonitorBusy(false)
    }
  }

  const handleStopMonitor = async (id) => {
    setIsMonitorBusy(true)
    try {
      await stopMonitor(id)
      await refreshMonitoring()
      setFeedback({ tone: 'emerald', message: `Stopped monitor #${id}.` })
    } catch (err) {
      setFeedback({
        tone: 'crimson',
        message: err?.response?.data?.message || `Failed to stop monitor #${id}.`,
      })
    } finally {
      setIsMonitorBusy(false)
    }
  }

  const handleRestartMonitor = async (id) => {
    setIsMonitorBusy(true)
    try {
      await restartMonitor(id)
      await refreshMonitoring()
      await refreshModels()
      setFeedback({ tone: 'emerald', message: `Restarted monitor #${id}.` })
    } catch (err) {
      setFeedback({
        tone: 'crimson',
        message: err?.response?.data?.message || `Failed to restart monitor #${id}.`,
      })
    } finally {
      setIsMonitorBusy(false)
    }
  }

  const handleApproveModel = async (model) => {
    setApprovingId(model.id)
    setFeedback(null)

    try {
      await approveModel(model.id, { approvedBy: 'trustmesh-console' })
      await refreshModels()
      setFeedback({
        tone: 'emerald',
        message: `Approved and RSA-signed ${model.name} (${model.versionTag}).`,
      })
    } catch (err) {
      setFeedback({
        tone: 'crimson',
        message:
          err?.response?.data?.message ||
          err?.response?.data?.error ||
          `Failed to approve ${model.name} (${model.versionTag}).`,
      })
    } finally {
      setApprovingId(null)
    }
  }

  const handleModelRegistered = async ({ created }) => {
    setShowRegisterModal(false)
    await refreshModels()
    setFeedback({
      tone: 'emerald',
      message: `Registered ${created?.name ?? created?.modelName ?? 'model version'} successfully.`,
    })
  }

  const handleModelVerified = async ({ matched }) => {
    await refreshModels()
    if (!matched) {
      setFeedback({
        tone: 'crimson',
        message: 'Integrity mismatch detected — model flagged and TAMPER incident recorded.',
      })
    } else {
      setFeedback({
        tone: 'emerald',
        message: 'Artifact fingerprint matched registered SHA-256 baseline.',
      })
    }
  }

  const handleOpenHistory = async (model) => {
    setHistoryTarget({ model, records: [], isLoading: true, errorMessage: '' })
    try {
      const records = await getModelHistory(model.id)
      setHistoryTarget({
        model,
        records: Array.isArray(records) ? records : [],
        isLoading: false,
        errorMessage: '',
      })
    } catch (err) {
      setHistoryTarget({
        model,
        records: [],
        isLoading: false,
        errorMessage:
          err?.response?.data?.message ||
          'Failed to fetch persistent verification history from backend.',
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
                  : feedback.tone === 'crimson'
                  ? 'text-[#B63E3A]'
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
          <span>Register AI Model</span>
        </MagneticButton>
      </div>

      {/* Model Cards Grid */}
      {models.length === 0 ? (
        <GlassCard
          title="No AI Models Registered Yet"
          subtitle="Start by verifying a dataset in Dataset Integrity, then register your model artifact here"
        >
          <div className="py-4 text-center text-sm text-[#24484b]">
            Click <span className="font-semibold text-[#132a2c]">Register AI Model</span> above to upload a model artifact (for example{' '}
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
                          : 'Approve & RSA Sign'}
                      </span>
                    </MagneticButton>
                  ) : (
                    <span
                      title="Only ORG_ADMIN or SECURITY_APPROVER can approve a model."
                      className="inline-flex items-center gap-1.5 rounded-2xl bg-[#FBE6C2]/80 border border-[#E6B265] px-3 py-1.5 text-[11px] font-semibold text-[#7A3E06] cursor-not-allowed"
                    >
                      <KeyRound className="h-3 w-3 stroke-[1.75]" />
                      <span>Approval Restricted</span>
                    </span>
                  ))}

                <button
                  type="button"
                  onClick={() => handleOpenHistory(model)}
                  title="View persistent verification history"
                  className="clay-button inline-flex items-center gap-1.5 rounded-2xl px-3 py-1.5 text-xs font-semibold text-[#132a2c]"
                >
                  <History className="h-3.5 w-3.5 stroke-[1.75]" />
                  <span>History</span>
                </button>

                <MagneticButton
                  actionArea="self"
                  range={160}
                  disabled={isAuditor}
                  title={
                    isAuditor
                      ? 'AUDITOR role has read-only access'
                      : 'Verify deployed model artifact SHA-256 fingerprint'
                  }
                  wrapperClassName="inline-block ml-auto"
                  onClick={() => setVerifyTargetModel(model)}
                  className="clay-button inline-flex items-center rounded-2xl px-3.5 py-1.5 text-xs font-semibold text-[#132a2c] disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  <ShieldCheck className="h-3.5 w-3.5 stroke-[1.75]" />
                  <span>Verify Integrity</span>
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

      {historyTarget && (
        <ModelHistoryModal
          model={historyTarget.model}
          records={historyTarget.records}
          isLoading={historyTarget.isLoading}
          errorMessage={historyTarget.errorMessage}
          onClose={() => setHistoryTarget(null)}
        />
      )}

      {/* Real-Time Model File Monitoring (Java NIO WatchService + SSE) */}
      <GlassCard
        title="Real-Time Model File Monitoring (Java NIO WatchService)"
        subtitle="Automatically watch a configured backend directory for creation, modification, deletion, or replacement"
        action={
          <span
            className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-[11px] font-semibold border ${
              sseConnected
                ? 'bg-[#1D6B52]/15 text-[#1D6B52] border-[#1D6B52]/35'
                : 'bg-[#e6f2f3]/80 text-[#24484b] border-white/70'
            }`}
          >
            <Activity className="h-3.5 w-3.5" />
            <span>{sseConnected ? 'SSE Live Stream Active' : 'Polling / Standby'}</span>
          </span>
        }
      >
        <div className="space-y-5">
          <form onSubmit={handleStartMonitor} className="grid grid-cols-1 md:grid-cols-4 gap-3 items-end">
            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">Approved Baseline Model</span>
              <select
                value={monitorModelId}
                onChange={(e) => setMonitorModelId(e.target.value)}
                disabled={!canApprove}
                className="clay-input w-full rounded-xl px-3 py-2 text-xs"
              >
                <option value="">Select approved model…</option>
                {models
                  .filter((m) => m.status === 'APPROVED')
                  .map((m) => (
                    <option key={m.id} value={m.id}>
                      {m.name} ({m.versionTag})
                    </option>
                  ))}
              </select>
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">Monitored Directory Path</span>
              <input
                type="text"
                value={monitorDirPath}
                onChange={(e) => setMonitorDirPath(e.target.value)}
                disabled={!canApprove}
                placeholder="monitored-models/demo-baseline"
                className="clay-input w-full rounded-xl px-3 py-2 text-xs font-mono"
              />
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">Target Model Filename</span>
              <input
                type="text"
                value={monitorFileName}
                onChange={(e) => setMonitorFileName(e.target.value)}
                disabled={!canApprove}
                placeholder="model_v1_valid.onnx"
                className="clay-input w-full rounded-xl px-3 py-2 text-xs font-mono"
              />
            </label>

            <MagneticButton
              type="submit"
              disabled={!canApprove || isMonitorBusy}
              title={
                canApprove
                  ? 'Start Java WatchService monitoring'
                  : 'Only ORG_ADMIN or SECURITY_APPROVER can configure file monitoring'
              }
              className="clay-pill inline-flex items-center justify-center rounded-2xl bg-[#1D6B52] hover:bg-[#175742] border border-[#56A88C]/50 px-4 py-2 text-xs font-semibold text-white disabled:opacity-50"
            >
              <Play className="h-3.5 w-3.5" />
              <span>Start Monitoring</span>
            </MagneticButton>
          </form>

          {allowedRoots.length > 0 && (
            <div className="flex flex-wrap items-center gap-1.5 text-[11px] text-[#24484b]">
              <FolderSearch className="h-3.5 w-3.5 text-[#1D6B52]" />
              <span className="font-semibold">Allowed Directories:</span>
              {allowedRoots.map((root) => (
                <code
                  key={root}
                  className="rounded-lg bg-[#e6f2f3]/80 border border-white/70 px-2 py-0.5 font-mono text-[10px] text-[#132a2c]"
                >
                  {root}
                </code>
              ))}
            </div>
          )}

          {monitors.length > 0 && (
            <div className="space-y-2.5">
              <div className="text-xs font-semibold text-[#132a2c]">Configured Watchers ({monitors.length})</div>
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-3">
                {monitors.map((mon) => (
                  <div
                    key={mon.id}
                    className="rounded-2xl border border-white/65 bg-[#e6f2f3]/70 p-3.5 space-y-2"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div>
                        <div className="text-xs font-bold text-[#132a2c]">
                          {mon.modelName} ({mon.versionTag}) — <span className="font-mono">{mon.targetFileName}</span>
                        </div>
                        <div className="font-mono text-[11px] text-[#24484b] break-all">
                          {mon.directoryPath}
                        </div>
                      </div>
                      <StatusBadge
                        status={mon.status === 'RUNNING' ? 'VERIFIED' : mon.status === 'ERROR' ? 'FLAGGED' : 'PENDING'}
                        label={mon.status}
                      />
                    </div>
                    <div className="text-[11px] text-[#24484b]">
                      {mon.lastEventSummary || 'No events yet'} · Checks: <span className="font-mono font-semibold">{mon.eventsCount}</span> · Mismatches: <span className="font-mono font-semibold text-[#B63E3A]">{mon.mismatchCount}</span>
                    </div>
                    {canApprove && (
                      <div className="flex items-center gap-2 pt-1">
                        {mon.status === 'RUNNING' && (
                          <button
                            type="button"
                            disabled={isMonitorBusy}
                            onClick={() => handleStopMonitor(mon.id)}
                            className="clay-button inline-flex items-center gap-1 rounded-xl px-2.5 py-1 text-[11px] font-semibold text-[#132a2c]"
                          >
                            <Square className="h-3 w-3" />
                            <span>Stop</span>
                          </button>
                        )}
                        <button
                          type="button"
                          disabled={isMonitorBusy}
                          onClick={() => handleRestartMonitor(mon.id)}
                          className="clay-button inline-flex items-center gap-1 rounded-xl px-2.5 py-1 text-[11px] font-semibold text-[#132a2c]"
                        >
                          <RotateCw className="h-3 w-3" />
                          <span>Restart</span>
                        </button>
                      </div>
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}

          {monitorEvents.length > 0 && (
            <div className="space-y-2">
              <div className="text-xs font-semibold text-[#132a2c]">Live WatchService Event History</div>
              <div className="overflow-x-auto rounded-2xl border border-white/60 bg-[#e6f2f3]/55">
                <table className="w-full text-left text-xs">
                  <thead className="bg-[#e6f2f3]/75 text-[#24484b] border-b border-[#659da0]/30">
                    <tr>
                      <th className="px-3 py-2 font-semibold">Detected</th>
                      <th className="px-3 py-2 font-semibold">Event</th>
                      <th className="px-3 py-2 font-semibold">File</th>
                      <th className="px-3 py-2 font-semibold">Result</th>
                      <th className="px-3 py-2 font-semibold">Details</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[#659da0]/25">
                    {monitorEvents.slice(0, 15).map((ev) => (
                      <tr key={ev.id} className="hover:bg-[#e6f2f3]/75">
                        <td className="px-3 py-2 font-mono text-[11px] text-[#24484b] whitespace-nowrap">
                          {formatTimestamp(ev.detectedAt)}
                        </td>
                        <td className="px-3 py-2 font-mono font-semibold text-[#132a2c]">
                          {ev.eventType}
                        </td>
                        <td className="px-3 py-2 font-mono text-[#132a2c]">{ev.fileName}</td>
                        <td className="px-3 py-2">
                          <StatusBadge
                            status={ev.matched ? 'VERIFIED' : 'TAMPER'}
                            label={ev.matched ? 'MATCH' : 'MISMATCH'}
                          />
                        </td>
                        <td className="px-3 py-2 text-[#24484b]">
                          {ev.details}
                          {ev.incidentId ? ` (Incident #${ev.incidentId})` : ''}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}
        </div>
      </GlassCard>
    </div>
  )
}
