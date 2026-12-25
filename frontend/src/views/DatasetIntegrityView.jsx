import { useCallback, useEffect, useRef, useState } from 'react'
import {
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Clock,
  Database,
  ExternalLink,
  FileImage,
  GitCompare,
  Globe,
  History,
  Loader2,
  ShieldCheck,
  UploadCloud,
  X,
} from 'lucide-react'
import CopyHashButton from '../components/CopyHashButton'
import GlassCard from '../components/GlassCard'
import StatusBadge from '../components/StatusBadge'
import { MagneticButton } from '@/components/core/magnetic'
import {
  compareDatasetVersions,
  getDatasetHistory,
  getDatasets,
  getDatasetVersions,
  registerDataset,
  verifyDataset,
} from '../api/trustmeshApi'
import { useAuth } from '../context/useAuth'
import {
  formatBytes,
  formatTimestamp,
  truncateHash,
} from '../utils/formatters'

const DIFF_CATEGORIES = [
  'ALL',
  'UNCHANGED',
  'MODIFIED',
  'NEAR_DUPLICATE',
  'RENAMED',
  'DUPLICATE',
  'ADDED',
  'DELETED',
]

const DIFF_CATEGORY_LABELS = {
  ALL: 'All Files',
  UNCHANGED: 'Unchanged',
  MODIFIED: 'Modified',
  NEAR_DUPLICATE: 'Near-Duplicate',
  RENAMED: 'Renamed',
  DUPLICATE: 'Duplicate',
  ADDED: 'Added',
  DELETED: 'Deleted',
}

const CATEGORY_NOTES = {
  UNCHANGED: 'Exact SHA-256 match with baseline',
  MODIFIED: 'File content modified after baseline registration',
  NEAR_DUPLICATE: 'Perceptual dHash similarity match',
  RENAMED: 'Exact SHA-256 match under a different filename',
  DUPLICATE: 'Duplicate content detected in dataset batch',
  ADDED: 'New file not present in baseline',
  DELETED: 'Baseline file missing from uploaded batch',
}

const VERIFICATION_STEPS = [
  {
    site: 'Source Claim & Blocklist',
    detail: 'Scanning source claim & filenames against untrusted source rules...',
  },
  {
    site: 'kaggle.com',
    detail: 'Checking Kaggle public benchmark dataset registry...',
  },
  {
    site: 'huggingface.co',
    detail: 'Verifying Hugging Face Hub dataset cards & metadata...',
  },
  {
    site: 'ieeexplore.ieee.org & arxiv.org',
    detail: 'Cross-checking IEEE Xplore & arXiv research citations...',
  },
  {
    site: 'data.gov.in & ncbi.nlm.nih.gov',
    detail: 'Querying government (.gov / data.gov.in) & NIH/NCBI registries...',
  },
  {
    site: 'geeksforgeeks.org & acm.org',
    detail: 'Matching curated technical guides & ACM publications...',
  },
  {
    site: 'wikipedia.org & Random Blogs',
    detail: 'Blocking Wikipedia, Medium, Reddit, Quora & unverified blogs...',
  },
  {
    site: 'SHA-256 & Merkle Seal',
    detail: 'Computing Merkle root & attaching citations to approved files...',
  },
]

function CitationPill({ citation }) {
  if (!citation?.url) return null
  return (
    <a
      href={citation.url}
      target="_blank"
      rel="noopener noreferrer"
      title={citation.title || citation.url}
      className="inline-flex items-center gap-1.5 rounded-full bg-[#e6f2f3]/90 hover:bg-white border border-[#659da0]/40 px-2.5 py-1 text-[11px] font-medium text-[#132a2c] transition-colors shadow-sm"
    >
      <span className="font-semibold text-[#1D6B52]">{citation.domain}</span>
      {citation.title && (
        <span className="max-w-[190px] truncate text-[#24484b]">
          — {citation.title}
        </span>
      )}
      <ExternalLink className="h-3 w-3 shrink-0 text-[#24484b]" />
    </a>
  )
}

function normalizeDatasets(raw) {
  const list = Array.isArray(raw) ? raw : raw?.datasets ?? raw?.items
  if (!Array.isArray(list)) return []
  if (list.length === 0) return []

  return list.map((item, index) => ({
    id: String(item.id ?? item.datasetId ?? `ds-${index + 1}`),
    name: item.name ?? item.datasetName ?? `dataset-${index + 1}`,
    versionCount: Number(item.versionCount ?? item.versions?.length ?? item.version ?? 1),
    latestMerkleRoot:
      item.latestMerkleRoot ?? item.merkleRoot ?? item.rootHash ?? '—',
    contributor: item.contributor ?? item.contributorName ?? 'Unknown',
    updatedAt: item.updatedAt ?? item.createdAt ?? item.timestamp ?? '',
    status: item.status ?? 'VERIFIED',
    sourceClaim: item.sourceClaim ?? '',
    verificationStatus: item.verificationStatus ?? 'AI_VERIFIED',
    verificationSummary: item.verificationSummary ?? '',
    citations: Array.isArray(item.citations) ? item.citations : [],
  }))
}

function normalizeDiffItems(raw) {
  const items =
    raw?.files ?? raw?.diff ?? raw?.diffs ?? raw?.fileDiffs ?? raw?.entries ?? []
  if (!Array.isArray(items)) return []

  return items.map((entry, idx) => {
    const category = String(
      entry.category ?? entry.status ?? entry.changeType ?? 'UNCHANGED'
    )
      .trim()
      .toUpperCase()

    return {
      id: entry.id ?? `${entry.fileName ?? entry.filename ?? 'file'}-${idx}`,
      fileName: entry.fileName ?? entry.filename ?? entry.path ?? `sample-${idx + 1}.png`,
      category,
      expectedHash: entry.expectedHash ?? entry.baselineHash ?? '',
      actualHash: entry.actualHash ?? entry.uploadedHash ?? '',
      dHashDistance: entry.dHashDistance ?? entry.perceptualDistance ?? null,
      detail: entry.detail ?? CATEGORY_NOTES[category] ?? '',
    }
  })
}

function normalizeVerificationResult(raw, fallbackTarget) {
  const merkleMatch = Boolean(
    raw?.merkleMatch ??
      raw?.merkleRootMatch ??
      raw?.matched ??
      (raw?.expectedMerkleRoot &&
        raw?.actualMerkleRoot &&
        raw.expectedMerkleRoot === raw.actualMerkleRoot)
  )

  return {
    datasetName: raw?.datasetName ?? fallbackTarget?.name ?? 'Selected Dataset',
    merkleMatch,
    expectedMerkleRoot:
      raw?.expectedMerkleRoot ??
      raw?.expectedRoot ??
      raw?.baseMerkleRoot ??
      fallbackTarget?.latestMerkleRoot ??
      '',
    actualMerkleRoot:
      raw?.actualMerkleRoot ?? raw?.actualRoot ?? raw?.targetMerkleRoot ?? raw?.merkleRoot ?? '',
    processingTimeMs: Number(raw?.processingTimeMs ?? 0),
    comparisonLabel:
      raw?.baseVersionTag && raw?.targetVersionTag
        ? `Version Comparison: ${raw.baseVersionTag} → ${raw.targetVersionTag}`
        : null,
    files: normalizeDiffItems(raw),
  }
}

export default function DatasetIntegrityView({ onDataChanged }) {
  const { user } = useAuth()
  const isAuditor = user?.role === 'AUDITOR'

  const [datasets, setDatasets] = useState([])
  const [isUsingFallback, setIsUsingFallback] = useState(false)

  const [selectedDatasetId, setSelectedDatasetId] = useState('')
  const [datasetName, setDatasetName] = useState('')
  const [sourceClaim, setSourceClaim] = useState('')
  const [contributor, setContributor] = useState(() => user?.email ?? '')
  const [selectedFiles, setSelectedFiles] = useState([])
  const [isDragging, setIsDragging] = useState(false)
  const [highlightTarget, setHighlightTarget] = useState(false)

  const [isSubmitting, setIsSubmitting] = useState(false)
  const [isVerifyingSources, setIsVerifyingSources] = useState(false)
  const [verifyStepIndex, setVerifyStepIndex] = useState(0)
  const [actionFeedback, setActionFeedback] = useState(null)
  const [rejectionAlert, setRejectionAlert] = useState(null)
  const [removedFilesWarning, setRemovedFilesWarning] = useState(null)
  const [expandedDatasetAssets, setExpandedDatasetAssets] = useState({})
  const [historyPanel, setHistoryPanel] = useState(null)
  const [verificationResult, setVerificationResult] = useState(null)
  const [diffFilter, setDiffFilter] = useState('ALL')

  useEffect(() => {
    if (!isVerifyingSources) return undefined
    const timer = setInterval(() => {
      setVerifyStepIndex((prev) =>
        prev < VERIFICATION_STEPS.length - 1 ? prev + 1 : prev
      )
    }, 340)
    return () => clearInterval(timer)
  }, [isVerifyingSources])

  const fileInputRef = useRef(null)
  const formPanelRef = useRef(null)
  const targetSelectRef = useRef(null)

  const refreshDatasets = useCallback(async () => {
    try {
      const data = await getDatasets()
      const normalized = normalizeDatasets(data)
      setDatasets(normalized)
      setIsUsingFallback(false)
      if (normalized.length > 0) {
        setSelectedDatasetId((prev) =>
          normalized.some((ds) => ds.id === prev) ? prev : normalized[0].id
        )
      } else {
        setSelectedDatasetId('')
      }
    } catch {
      setDatasets([])
      setIsUsingFallback(true)
    }
  }, [])

  useEffect(() => {
    let cancelled = false

    getDatasets()
      .then((data) => {
        if (cancelled) return
        const normalized = normalizeDatasets(data)
        setDatasets(normalized)
        setIsUsingFallback(false)
        if (normalized.length > 0) {
          setSelectedDatasetId(normalized[0].id)
        } else {
          setSelectedDatasetId('')
        }
      })
      .catch(() => {
        if (cancelled) return
        setDatasets([])
        setIsUsingFallback(true)
      })

    return () => {
      cancelled = true
    }
  }, [user?.orgId, user?.orgSlug])

  const ALLOWED_EXTENSIONS = new Set([
    '.png',
    '.jpg',
    '.jpeg',
    '.webp',
    '.tif',
    '.tiff',
    '.bmp',
    '.gif',
    '.ppm',
  ])
  const MAX_FILE_BYTES = 50 * 1024 * 1024

  const isAllowedImageFile = (file) => {
    const name = String(file?.name ?? '').toLowerCase()
    const dot = name.lastIndexOf('.')
    const ext = dot >= 0 ? name.slice(dot) : ''
    return (
      ALLOWED_EXTENSIONS.has(ext) ||
      String(file?.type ?? '').startsWith('image/') ||
      file?.type === 'image/x-portable-pixmap'
    )
  }

  const appendFiles = (fileList) => {
    const rawFiles = Array.from(fileList ?? []).filter(
      (file) => file && file.size >= 0
    )
    if (rawFiles.length === 0) return

    const rejected = []
    const incoming = rawFiles.filter((file) => {
      if (!isAllowedImageFile(file)) {
        rejected.push(`${file.name} (unsupported format)`)
        return false
      }
      if (file.size > MAX_FILE_BYTES) {
        rejected.push(`${file.name} (exceeds 50 MB limit)`)
        return false
      }
      return true
    })

    if (rejected.length > 0) {
      setActionFeedback({
        tone: 'amber',
        message: `Skipped file(s): ${rejected.join(', ')}. Supported formats: PNG, JPG, WEBP, TIFF, PPM.`,
      })
    }
    if (incoming.length === 0) return

    setSelectedFiles((prev) => {
      const existingKeys = new Set(prev.map((f) => `${f.name}:${f.size}`))
      const uniqueNew = incoming.filter(
        (f) => !existingKeys.has(`${f.name}:${f.size}`)
      )
      return [...prev, ...uniqueNew]
    })
  }

  const handleDrop = (event) => {
    event.preventDefault()
    setIsDragging(false)
    appendFiles(event.dataTransfer.files)
  }

  const handleSelectDataset = (id, { scrollToForm = false } = {}) => {
    const normalizedId = String(id)
    setSelectedDatasetId(normalizedId)
    const match = datasets.find((ds) => String(ds.id) === normalizedId)
    if (match) {
      setDatasetName(match.name)
      if (scrollToForm) {
        setHighlightTarget(true)
        setTimeout(() => setHighlightTarget(false), 1600)
        formPanelRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })
        targetSelectRef.current?.focus({ preventScroll: true })
        setActionFeedback({
          tone: 'emerald',
          message:
            selectedFiles.length > 0
              ? `Target set to "${match.name}" — click "Verify Batch Against Baseline" to verify ${selectedFiles.length} file(s).`
              : `Target set to "${match.name}" — drop files above and click "Verify Batch Against Baseline".`,
        })
      }
    }
  }

  const buildMultipartFormData = (includeName) => {
    const formData = new FormData()
    if (includeName) {
      formData.append('name', datasetName.trim())
      formData.append('datasetName', datasetName.trim())
      formData.append('sourceClaim', sourceClaim.trim())
    }
    formData.append('contributor', contributor.trim() || 'anonymous')
    formData.append('contributorName', contributor.trim() || 'anonymous')
    selectedFiles.forEach((file) => {
      formData.append('files', file)
    })
    return formData
  }

  const handleToggleAssets = async (dataset) => {
    const dsId = String(dataset.id)
    if (expandedDatasetAssets[dsId]) {
      setExpandedDatasetAssets((prev) => {
        const next = { ...prev }
        delete next[dsId]
        return next
      })
      return
    }
    try {
      const versions = await getDatasetVersions(dsId)
      const latestVersion = Array.isArray(versions) ? versions[0] : null
      setExpandedDatasetAssets((prev) => ({
        ...prev,
        [dsId]: {
          assets: latestVersion?.assets ?? [],
          citations: latestVersion?.citations ?? dataset.citations ?? [],
          sourceClaim: latestVersion?.sourceClaim ?? dataset.sourceClaim ?? '',
        },
      }))
    } catch {
      setExpandedDatasetAssets((prev) => ({
        ...prev,
        [dsId]: {
          assets: [],
          citations: dataset.citations ?? [],
          sourceClaim: dataset.sourceClaim ?? '',
        },
      }))
    }
  }

  const handleRegisterBaseline = async () => {
    const trimmedName = datasetName.trim()
    if (!trimmedName) {
      setActionFeedback({
        tone: 'amber',
        message: 'Enter a Dataset Name before registering a new baseline.',
      })
      return
    }
    if (selectedFiles.length === 0) {
      setActionFeedback({
        tone: 'amber',
        message: 'Add at least one image file to compute the baseline Merkle root.',
      })
      return
    }

    setIsSubmitting(true)
    setIsVerifyingSources(true)
    setVerifyStepIndex(0)
    setActionFeedback(null)
    setRejectionAlert(null)
    setRemovedFilesWarning(null)

    try {
      const minDelay = new Promise((resolve) => setTimeout(resolve, 2600))
      const [apiOutcome] = await Promise.all([
        registerDataset(buildMultipartFormData(true)).then(
          (value) => ({ ok: true, value }),
          (error) => ({ ok: false, error })
        ),
        minDelay,
      ])
      if (!apiOutcome.ok) {
        throw apiOutcome.error
      }
      const response = apiOutcome.value
      await refreshDatasets()
      if (response?.id != null) {
        const newId = String(response.id)
        setSelectedDatasetId(newId)
        try {
          const versions = await getDatasetVersions(newId)
          const latestVersion = Array.isArray(versions) ? versions[0] : null
          setExpandedDatasetAssets((prev) => ({
            ...prev,
            [newId]: {
              assets: latestVersion?.assets ?? [],
              citations: latestVersion?.citations ?? response?.citations ?? [],
              sourceClaim: latestVersion?.sourceClaim ?? sourceClaim.trim(),
            },
          }))
        } catch {
          // Ignore optional expansion failure
        }
      }
      if (Array.isArray(response?.rejectedFiles) && response.rejectedFiles.length > 0) {
        setRemovedFilesWarning({
          datasetName: trimmedName,
          rejectedFiles: response.rejectedFiles,
        })
      }
      setActionFeedback({
        tone: 'emerald',
        message: `Verified & saved baseline "${trimmedName}" (${response?.versionCount ?? 1} version) with ${response?.citations?.length ?? 0} trusted citation(s). Ready to proceed!`,
      })
      setSelectedFiles([])
      onDataChanged?.()
    } catch (err) {
      const apiMessage =
        err?.response?.data?.message ||
        err?.response?.data?.error ||
        err?.message ||
        'Dataset registration failed — backend service unreachable.'
      if (err?.response?.status === 422) {
        setRejectionAlert({
          title: 'AI Source Verification Blocked & Removed Unverified Data',
          message: apiMessage,
        })
        onDataChanged?.()
      }
      setActionFeedback({
        tone: 'crimson',
        message: apiMessage,
      })
    } finally {
      setIsVerifyingSources(false)
      setIsSubmitting(false)
    }
  }

  const handleVerifyBatch = async () => {
    const targetDataset = datasets.find(
      (ds) => String(ds.id) === String(selectedDatasetId)
    )
    if (!targetDataset) {
      setActionFeedback({
        tone: 'amber',
        message: 'Select an existing dataset to verify against.',
      })
      return
    }
    if (selectedFiles.length === 0) {
      setActionFeedback({
        tone: 'amber',
        message: 'Upload one or more image files to run batch verification.',
      })
      return
    }

    setIsSubmitting(true)
    setActionFeedback(null)

    try {
      const response = await verifyDataset(
        targetDataset.id,
        buildMultipartFormData(false)
      )
      setVerificationResult(normalizeVerificationResult(response, targetDataset))
      setDiffFilter('ALL')
      await refreshDatasets()
      onDataChanged?.()
      setActionFeedback({
        tone: response?.merkleMatch ? 'emerald' : 'crimson',
        message: response?.merkleMatch
          ? `Verification completed for "${targetDataset.name}" — 100% Integrity Match (${response?.processingTimeMs ?? 1} ms).`
          : `Integrity mismatch detected for "${targetDataset.name}" — dataset flagged and incident logged (${response?.processingTimeMs ?? 1} ms).`,
      })
    } catch (err) {
      const apiMessage =
        err?.response?.data?.message ||
        err?.response?.data?.error ||
        err?.message ||
        `Verification failed for "${targetDataset.name}" — backend service unreachable.`
      setActionFeedback({
        tone: 'crimson',
        message: apiMessage,
      })
    } finally {
      setIsSubmitting(false)
    }
  }

  const handleViewHistory = async (dataset) => {
    try {
      const records = await getDatasetHistory(dataset.id)
      setHistoryPanel({
        datasetName: dataset.name,
        records: Array.isArray(records) ? records : [],
      })
    } catch (err) {
      setActionFeedback({
        tone: 'crimson',
        message: err?.response?.data?.message || 'Unable to load dataset verification history.',
      })
    }
  }

  const handleCompareVersions = async (dataset) => {
    try {
      const comparison = await compareDatasetVersions(dataset.id)
      setVerificationResult(normalizeVerificationResult(comparison, dataset))
      setDiffFilter('ALL')
      setActionFeedback({
        tone: 'emerald',
        message: `Compared ${comparison.baseVersionTag} vs ${comparison.targetVersionTag} (${comparison.processingTimeMs} ms).`,
      })
    } catch (err) {
      setActionFeedback({
        tone: 'crimson',
        message: err?.response?.data?.message || 'Unable to compare dataset versions.',
      })
    }
  }

  const diffCounts = (verificationResult?.files ?? []).reduce(
    (acc, file) => {
      acc.ALL += 1
      acc[file.category] = (acc[file.category] ?? 0) + 1
      return acc
    },
    { ALL: 0, UNCHANGED: 0, MODIFIED: 0, NEAR_DUPLICATE: 0, RENAMED: 0, DUPLICATE: 0, ADDED: 0, DELETED: 0 }
  )

  const filteredDiffFiles = (verificationResult?.files ?? []).filter(
    (item) => diffFilter === 'ALL' || item.category === diffFilter
  )

  return (
    <div className="space-y-6">
      {/* Register or Verify Dataset Panel */}
      <div ref={formPanelRef} className="scroll-mt-6">
        <GlassCard
          title="Dataset Registration & Integrity Verification"
          subtitle="Register a baseline dataset with SHA-256 Merkle root and perceptual dHash, or verify an uploaded batch for modifications, duplicates, renames, additions, or deletions"
          action={
            isUsingFallback && (
              <StatusBadge status="FLAGGED" label="BACKEND UNAVAILABLE" />
            )
          }
        >
          <div className="space-y-5">
            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              <label className="block space-y-1.5">
                <span className="text-xs font-semibold text-[#24484b]">
                  Target Baseline Dataset (for Verification)
                </span>
                <select
                  ref={targetSelectRef}
                  value={selectedDatasetId}
                  onChange={(e) => handleSelectDataset(e.target.value)}
                  className={`clay-input w-full rounded-xl px-3 py-2 text-sm transition-all ${
                    highlightTarget
                      ? 'ring-2 ring-[#1D6B52] bg-[#e6f2f3]'
                      : ''
                  }`}
                >
                  {datasets.length === 0 ? (
                    <option value="">No datasets registered yet</option>
                  ) : (
                    datasets.map((ds) => (
                      <option key={ds.id} value={ds.id}>
                        {ds.name} (v{ds.versionCount})
                      </option>
                    ))
                  )}
                </select>
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Dataset Name
              </span>
              <input
                type="text"
                value={datasetName}
                onChange={(e) => setDatasetName(e.target.value)}
                placeholder="e.g. traffic-cam-v1"
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              />
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Uploaded By (Contributor)
              </span>
              <input
                type="text"
                value={contributor}
                onChange={(e) => setContributor(e.target.value)}
                placeholder="e.g. a.sharma@trustmesh.ai"
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              />
            </label>
          </div>

          <label className="block space-y-1.5">
            <span className="text-xs font-semibold text-[#24484b]">
              Data Source / Claim Description (Checked by AI Citation Gate)
            </span>
            <input
              type="text"
              value={sourceClaim}
              onChange={(e) => setSourceClaim(e.target.value)}
              placeholder="e.g. Traffic camera benchmark dataset from data.gov.in and IEEE ITS guidelines"
              className="clay-input w-full rounded-xl px-3 py-2 text-sm"
            />
            <span className="block text-[11px] text-[#24484b]/85">
              Trusted sources allowed: .gov, .gov.in, IEEE, GeeksforGeeks, arXiv, Kaggle, Hugging Face, NCBI. Wikipedia &amp; unverified blogs are automatically blocked.
            </span>
          </label>

          {/* Dashed Frosted-Glass Drag-and-Drop Image Picker */}
          <div
            onDragOver={(e) => {
              e.preventDefault()
              setIsDragging(true)
            }}
            onDragLeave={() => setIsDragging(false)}
            onDrop={handleDrop}
            onClick={() => fileInputRef.current?.click()}
            role="button"
            tabIndex={0}
            onKeyDown={(e) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault()
                fileInputRef.current?.click()
              }
            }}
            className={`cursor-pointer rounded-2xl border-2 border-dashed p-6 transition-all text-center ${
              isDragging
                ? 'border-[#659da0] bg-[#e6f2f3]/90 shadow-inner'
                : 'border-white/65 bg-[#e6f2f3]/55 hover:bg-[#e6f2f3]/80'
            }`}
          >
            <input
              ref={fileInputRef}
              type="file"
              multiple
              accept="image/*,.ppm,image/x-portable-pixmap"
              onChange={(e) => {
                appendFiles(e.target.files)
                e.target.value = ''
              }}
              className="hidden"
            />
            <div className="mx-auto flex h-11 w-11 items-center justify-center rounded-2xl bg-[#e6f2f3]/85 border border-white/75 text-[#132a2c]">
              <UploadCloud className="h-5 w-5 stroke-[1.75]" />
            </div>
            <p className="mt-3 text-sm font-semibold text-[#132a2c]">
              Drop dataset images here or click to select files
            </p>
            <p className="mt-1 text-xs text-[#24484b]">
              Supports PNG, JPG, WEBP, TIFF, and PPM (P3/P6, e.g. GTSRB) for multithreaded SHA-256 and perceptual dHash verification
            </p>
          </div>

          {/* Selected Files Preview */}
          {selectedFiles.length > 0 && (
            <div className="flex flex-wrap items-center gap-2">
              {selectedFiles.map((file) => (
                <span
                  key={`${file.name}-${file.size}`}
                  className="inline-flex items-center gap-2 rounded-xl bg-[#e6f2f3]/75 border border-white/70 px-3 py-1.5 text-xs text-[#132a2c]"
                >
                  <FileImage className="h-3.5 w-3.5 text-slate-600 stroke-[1.75]" />
                  <span className="truncate max-w-[180px] font-medium">{file.name}</span>
                  <span className="font-mono text-[11px] text-slate-500">
                    {formatBytes(file.size)}
                  </span>
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation()
                      setSelectedFiles((prev) =>
                        prev.filter((f) => f !== file)
                      )
                    }}
                    aria-label={`Remove ${file.name}`}
                    className="text-slate-400 hover:text-slate-800"
                  >
                    <X className="h-3 w-3" />
                  </button>
                </span>
              ))}
              <button
                type="button"
                onClick={() => setSelectedFiles([])}
                className="text-xs font-medium text-slate-500 hover:text-slate-900 ml-1"
              >
                Clear all
              </button>
            </div>
          )}

          {/* Action Buttons & Status Feedback */}
          <div className="flex flex-wrap items-center justify-between gap-4 pt-1">
            <div className="flex flex-wrap items-center gap-3">
              <MagneticButton
                disabled={isSubmitting || isAuditor}
                title={
                  isAuditor
                    ? 'AUDITOR role has read-only access'
                    : 'Register new dataset baseline'
                }
                onClick={handleRegisterBaseline}
                className="clay-button inline-flex items-center rounded-2xl px-4 py-2.5 text-sm font-semibold text-[#132a2c] disabled:opacity-50 disabled:cursor-not-allowed"
              >
                <Database className="h-4 w-4 stroke-[1.75]" />
                <span>Register Baseline Dataset</span>
              </MagneticButton>

              <MagneticButton
                disabled={isSubmitting || isAuditor}
                title={
                  isAuditor
                    ? 'AUDITOR role has read-only access'
                    : 'Verify uploaded batch against selected baseline dataset'
                }
                onClick={handleVerifyBatch}
                className="clay-pill inline-flex items-center rounded-2xl bg-[#1D6B52] hover:bg-[#175742] border border-[#56A88C]/50 px-4 py-2.5 text-sm font-semibold text-white transition-all disabled:opacity-50 disabled:cursor-not-allowed"
              >
                <ShieldCheck className="h-4 w-4 stroke-[1.75]" />
                <span>Verify Uploaded Batch</span>
              </MagneticButton>
            </div>

            {actionFeedback && (
              <span
                className={`text-xs font-semibold ${
                  actionFeedback.tone === 'emerald'
                    ? 'text-[#1D6B52]'
                    : actionFeedback.tone === 'crimson'
                    ? 'text-[#B63E3A]'
                    : 'text-[#7A3E06]'
                }`}
              >
                {actionFeedback.message}
              </span>
            )}
          </div>

          {isVerifyingSources && (
            <div
              role="status"
              aria-live="polite"
              className="rounded-2xl border border-[#659da0]/55 bg-[#e6f2f3]/90 p-4 shadow-sm backdrop-blur-md space-y-3"
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2.5">
                  <span className="inline-flex h-8 w-8 items-center justify-center rounded-xl bg-[#1D6B52] text-white shadow-sm">
                    <Loader2 className="h-4 w-4 animate-spin" />
                  </span>
                  <div>
                    <div className="flex items-center gap-2 text-xs font-bold text-[#132a2c]">
                      <Globe className="h-3.5 w-3.5 text-[#1D6B52] animate-pulse" />
                      <span>Verifying Data Sources &amp; Citations Live...</span>
                    </div>
                    <p className="text-[11px] font-medium text-[#24484b]">
                      {VERIFICATION_STEPS[verifyStepIndex]?.detail}
                    </p>
                  </div>
                </div>
                <span className="rounded-full bg-white/80 border border-[#659da0]/40 px-2.5 py-0.5 font-mono text-[11px] font-semibold text-[#1D6B52]">
                  Step {verifyStepIndex + 1}/{VERIFICATION_STEPS.length}
                </span>
              </div>

              <div className="h-1.5 w-full overflow-hidden rounded-full bg-white/75">
                <div
                  className="h-full rounded-full bg-[#1D6B52] transition-all duration-300"
                  style={{
                    width: `${Math.round(
                      ((verifyStepIndex + 1) / VERIFICATION_STEPS.length) * 100
                    )}%`,
                  }}
                />
              </div>

              <div className="flex flex-wrap gap-1.5">
                {VERIFICATION_STEPS.map((step, idx) => {
                  const isDone = idx < verifyStepIndex
                  const isActive = idx === verifyStepIndex
                  return (
                    <span
                      key={step.site}
                      className={`inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-[10px] font-semibold border transition-all ${
                        isDone
                          ? 'bg-[#1D6B52]/15 text-[#1D6B52] border-[#1D6B52]/30'
                          : isActive
                          ? 'bg-[#1D6B52] text-white border-[#1D6B52] shadow-sm animate-pulse'
                          : 'bg-white/60 text-[#24484b]/75 border-white/80'
                      }`}
                    >
                      {isDone ? (
                        <CheckCircle2 className="h-3 w-3 shrink-0" />
                      ) : isActive ? (
                        <Loader2 className="h-3 w-3 shrink-0 animate-spin" />
                      ) : null}
                      <span>{step.site}</span>
                    </span>
                  )
                })}
              </div>
            </div>
          )}

          {rejectionAlert && (
            <div
              role="alert"
              className="flex items-start justify-between gap-3 rounded-2xl border border-[#B63E3A]/45 bg-[#FEECEC] px-4 py-3 text-xs text-[#7D1D1A]"
            >
              <div className="flex items-start gap-2.5">
                <AlertTriangle className="h-4 w-4 shrink-0 text-[#B63E3A] mt-0.5" />
                <div>
                  <div className="font-bold text-[#7D1D1A]">{rejectionAlert.title}</div>
                  <p className="mt-0.5 leading-relaxed">{rejectionAlert.message}</p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setRejectionAlert(null)}
                aria-label="Dismiss rejection alert"
                className="text-[#7D1D1A]/70 hover:text-[#7D1D1A]"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
          )}

          {removedFilesWarning && (
            <div
              role="status"
              className="flex items-start justify-between gap-3 rounded-2xl border border-amber-500/45 bg-amber-50 px-4 py-3 text-xs text-amber-950"
            >
              <div className="space-y-1">
                <div className="inline-flex items-center gap-1.5 rounded-full bg-amber-200/80 px-2.5 py-0.5 text-[11px] font-bold text-amber-950">
                  <AlertTriangle className="h-3.5 w-3.5" />
                  <span>
                    Auto-Removed {removedFilesWarning.rejectedFiles.length} Unverified File(s) from &ldquo;{removedFilesWarning.datasetName}&rdquo;
                  </span>
                </div>
                <ul className="mt-1 list-disc pl-5 space-y-0.5 text-[11px] text-amber-900">
                  {removedFilesWarning.rejectedFiles.map((item, idx) => (
                    <li key={`${item.file_name ?? item.fileName}-${idx}`}>
                      <span className="font-mono font-semibold">{item.file_name ?? item.fileName}</span>
                      {item.reason ? ` — ${item.reason}` : ''}
                    </li>
                  ))}
                </ul>
              </div>
              <button
                type="button"
                onClick={() => setRemovedFilesWarning(null)}
                aria-label="Dismiss auto-removal warning"
                className="text-amber-900/70 hover:text-amber-950"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
          )}
        </div>
      </GlassCard>
      </div>

      {/* Verification Diff Drawer / Card */}
      {verificationResult && (
        <GlassCard
          title={`Dataset Verification Results — ${verificationResult.datasetName}`}
          subtitle={
            verificationResult.comparisonLabel
              ? `${verificationResult.comparisonLabel} · Processed in ${verificationResult.processingTimeMs} ms`
              : `File-level SHA-256, Merkle root, and perceptual dHash check · Processed in ${verificationResult.processingTimeMs} ms`
          }
          action={
            <div className="flex items-center gap-2">
              {verificationResult.processingTimeMs > 0 && (
                <span className="inline-flex items-center gap-1 rounded-full bg-[#e6f2f3]/80 border border-white/70 px-2.5 py-0.5 font-mono text-[11px] font-semibold text-[#132a2c]">
                  <Clock className="h-3 w-3" />
                  {verificationResult.processingTimeMs} ms
                </span>
              )}
              <StatusBadge
                status={verificationResult.merkleMatch ? 'VERIFIED' : 'TAMPER'}
                label={
                  verificationResult.merkleMatch
                    ? 'MERKLE MATCH'
                    : 'INTEGRITY MISMATCH'
                }
              />
              <button
                type="button"
                onClick={() => setVerificationResult(null)}
                aria-label="Close photo check results"
                className="clay-button inline-flex h-7 w-7 items-center justify-center rounded-xl text-[#24484b] hover:text-[#132a2c]"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
          }
        >
          <div className="space-y-5">
            {/* Folder Fingerprint Comparison */}
            <div className="grid grid-cols-1 md:grid-cols-3 gap-4 rounded-2xl bg-[#e6f2f3]/65 border border-white/65 p-4">
              <div>
                <span className="text-[11px] font-semibold uppercase tracking-wider text-[#24484b]">
                  Merkle Root Verification
                </span>
                <div className="mt-1.5 text-sm font-bold font-mono text-[#132a2c]">
                  {verificationResult.merkleMatch ? '100% Integrity Match' : 'Integrity Mismatch Detected'}
                </div>
              </div>

              <div>
                <span className="text-[11px] font-semibold uppercase tracking-wider text-[#24484b]">
                  Expected Merkle Root
                </span>
                <div className="mt-1.5 flex items-center gap-2 font-mono font-medium text-xs text-[#132a2c]">
                  <span>{truncateHash(verificationResult.expectedMerkleRoot)}</span>
                  <CopyHashButton
                    value={verificationResult.expectedMerkleRoot}
                    label="Copy saved folder fingerprint"
                  />
                </div>
              </div>

              <div>
                <span className="text-[11px] font-semibold uppercase tracking-wider text-[#24484b]">
                  Uploaded Folder Fingerprint
                </span>
                <div className="mt-1.5 flex items-center gap-2 font-mono font-medium text-xs text-[#132a2c]">
                  <span>{truncateHash(verificationResult.actualMerkleRoot)}</span>
                  <CopyHashButton
                    value={verificationResult.actualMerkleRoot}
                    label="Copy uploaded folder fingerprint"
                  />
                </div>
              </div>
            </div>

            {/* Category Filter Pills */}
            <div className="flex flex-wrap items-center gap-2">
              {DIFF_CATEGORIES.map((cat) => {
                const active = diffFilter === cat
                return (
                  <button
                    key={cat}
                    type="button"
                    onClick={() => setDiffFilter(cat)}
                    className={`inline-flex items-center gap-1.5 rounded-2xl px-3.5 py-1.5 text-xs font-semibold transition-all ${
                      active
                        ? 'clay-button text-[#132a2c]'
                        : 'bg-[#e6f2f3]/55 text-[#24484b] border border-white/60 hover:text-[#132a2c] hover:bg-[#e6f2f3]/80'
                    }`}
                  >
                    <span>{DIFF_CATEGORY_LABELS[cat] ?? cat}</span>
                    <span className="font-mono text-[11px] text-[#24484b]/80">
                      {diffCounts[cat] ?? 0}
                    </span>
                  </button>
                )
              })}
            </div>

            {/* Filterable Diff Table */}
            <div className="overflow-x-auto rounded-2xl border border-white/60 bg-[#e6f2f3]/55">
              <table className="w-full text-left text-xs">
                <thead className="bg-[#e6f2f3]/70 text-[#24484b] border-b border-[#659da0]/30">
                  <tr>
                    <th className="px-4 py-3 font-semibold">Photo File</th>
                    <th className="px-4 py-3 font-semibold">Result</th>
                    <th className="px-4 py-3 font-semibold">Saved Fingerprint</th>
                    <th className="px-4 py-3 font-semibold">Uploaded Fingerprint</th>
                    <th className="px-4 py-3 font-semibold">Plain-English Note</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#659da0]/25">
                  {filteredDiffFiles.length === 0 ? (
                    <tr>
                      <td
                        colSpan={5}
                        className="px-4 py-6 text-center text-[#24484b]"
                      >
                        No files match the selected filter ({diffFilter}).
                      </td>
                    </tr>
                  ) : (
                    filteredDiffFiles.map((row) => {
                      const activeTarget = datasets.find(
                        (ds) => String(ds.id) === String(selectedDatasetId)
                      )
                      const rowCitations =
                        row.category === 'UNCHANGED' ? activeTarget?.citations ?? [] : []
                      return (
                        <tr
                          key={row.id}
                          className="hover:bg-[#e6f2f3]/75 transition-colors"
                        >
                          <td className="px-4 py-3 font-semibold text-[#132a2c]">
                            <div>{row.fileName}</div>
                            {rowCitations.length > 0 && (
                              <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
                                <span className="text-[10px] font-semibold uppercase tracking-wide text-[#1D6B52]">
                                  Verified Citations:
                                </span>
                                {rowCitations.slice(0, 2).map((citation, cIdx) => (
                                  <CitationPill key={`${row.id}-c-${cIdx}`} citation={citation} />
                                ))}
                              </div>
                            )}
                          </td>
                          <td className="px-4 py-3">
                            <StatusBadge status={row.category} />
                          </td>
                          <td className="px-4 py-3 font-mono font-medium text-[#24484b]">
                            {truncateHash(row.expectedHash, 6, 6)}
                          </td>
                          <td className="px-4 py-3 font-mono font-medium text-[#132a2c]">
                            {truncateHash(row.actualHash, 6, 6)}
                          </td>
                          <td className="px-4 py-3 text-[#24484b]">
                            {row.detail || CATEGORY_NOTES[row.category] || '—'}
                          </td>
                        </tr>
                      )
                    })
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </GlassCard>
      )}

      {/* Registered Datasets List */}
      <GlassCard
        title="Registered Datasets"
        subtitle="Baseline training datasets registered with SHA-256 Merkle roots and version history"
        action={
          <span className="rounded-full bg-[#e6f2f3]/75 border border-white/65 px-2.5 py-1 font-mono text-[11px] font-medium text-[#132a2c]">
            {datasets.length} datasets
          </span>
        }
      >
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="text-[#24484b] border-b border-[#659da0]/35">
              <tr>
                <th className="pb-3 pr-4 font-semibold">Dataset Name</th>
                <th className="pb-3 pr-4 font-semibold">Versions</th>
                <th className="pb-3 pr-4 font-semibold">Merkle Root</th>
                <th className="pb-3 pr-4 font-semibold">Contributor</th>
                <th className="pb-3 pr-4 font-semibold">Registered At</th>
                <th className="pb-3 text-right font-semibold">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#659da0]/25">
              {datasets.length === 0 ? (
                <tr>
                  <td
                    colSpan={6}
                    className="py-8 text-center text-sm text-[#24484b]"
                  >
                    No datasets registered yet. Register your first baseline dataset to get started.
                  </td>
                </tr>
              ) : (
                datasets.flatMap((ds) => {
                  const isExpanded = Boolean(expandedDatasetAssets[ds.id])
                  const expandedInfo = expandedDatasetAssets[ds.id]
                  const rows = [
                    <tr
                      key={ds.id}
                      className="hover:bg-[#e6f2f3]/55 transition-colors"
                    >
                      <td className="py-3.5 pr-4">
                        <div className="flex items-center gap-2">
                          <button
                            type="button"
                            onClick={() => handleToggleAssets(ds)}
                            title="Inspect verified files and per-asset citations"
                            className="inline-flex h-6 w-6 items-center justify-center rounded-lg bg-[#e6f2f3]/80 text-[#24484b] hover:text-[#132a2c]"
                          >
                            {isExpanded ? (
                              <ChevronDown className="h-3.5 w-3.5" />
                            ) : (
                              <ChevronRight className="h-3.5 w-3.5" />
                            )}
                          </button>
                          <span className="font-semibold text-sm text-[#132a2c]">
                            {ds.name}
                          </span>
                          <StatusBadge status={ds.status} />
                          {ds.verificationStatus === 'AI_VERIFIED' && (
                            <span className="rounded-full bg-[#1D6B52]/15 px-2 py-0.5 text-[10px] font-bold text-[#1D6B52]">
                              AI Verified
                            </span>
                          )}
                        </div>
                        {ds.citations && ds.citations.length > 0 && (
                          <div className="mt-2 ml-8 flex flex-wrap items-center gap-1.5">
                            <span className="text-[10px] font-semibold uppercase tracking-wide text-[#24484b]">
                              Verified Citations:
                            </span>
                            {ds.citations.map((citation, cIdx) => (
                              <CitationPill key={`${ds.id}-cit-${cIdx}`} citation={citation} />
                            ))}
                          </div>
                        )}
                      </td>
                      <td className="py-3.5 pr-4 font-mono font-medium text-[#132a2c]">
                        {ds.versionCount}{' '}
                        {ds.versionCount === 1 ? 'version' : 'versions'}
                      </td>
                      <td className="py-3.5 pr-4">
                        <div className="flex items-center gap-2 font-mono font-medium text-[#132a2c]">
                          <span>{truncateHash(ds.latestMerkleRoot)}</span>
                          <CopyHashButton
                            value={ds.latestMerkleRoot}
                            label={`Copy Merkle root for ${ds.name}`}
                          />
                        </div>
                      </td>
                      <td className="py-3.5 pr-4 text-[#24484b]">
                        {ds.contributor}
                      </td>
                      <td className="py-3.5 pr-4 font-mono text-[#24484b]">
                        {formatTimestamp(ds.updatedAt)}
                      </td>
                      <td className="py-3.5 text-right">
                        <div className="inline-flex flex-wrap items-center justify-end gap-1.5">
                          <button
                            type="button"
                            onClick={() => handleViewHistory(ds)}
                            title="View persistent verification history"
                            className="clay-button inline-flex items-center gap-1 rounded-xl px-2.5 py-1.5 text-[11px] font-semibold text-[#132a2c]"
                          >
                            <History className="h-3.5 w-3.5" />
                            <span>History</span>
                          </button>
                          {ds.versionCount > 1 && (
                            <button
                              type="button"
                              onClick={() => handleCompareVersions(ds)}
                              title="Compare v1 baseline vs latest version"
                              className="clay-button inline-flex items-center gap-1 rounded-xl px-2.5 py-1.5 text-[11px] font-semibold text-[#132a2c]"
                            >
                              <GitCompare className="h-3.5 w-3.5" />
                              <span>Compare Versions</span>
                            </button>
                          )}
                          <MagneticButton
                            actionArea="self"
                            range={160}
                            disabled={isAuditor}
                            title={
                              isAuditor
                                ? 'AUDITOR role has read-only access'
                                : `Select ${ds.name} as verification target`
                            }
                            onClick={() =>
                              handleSelectDataset(ds.id, { scrollToForm: true })
                            }
                            className={`clay-button rounded-2xl px-3 py-1.5 text-xs font-semibold transition-all disabled:opacity-50 disabled:cursor-not-allowed ${
                              String(selectedDatasetId) === String(ds.id)
                                ? 'ring-2 ring-[#1D6B52]/60 text-[#1D6B52]'
                                : 'text-[#132a2c]'
                            }`}
                          >
                            {String(selectedDatasetId) === String(ds.id)
                              ? 'Selected ✓'
                              : 'Verify Batch'}
                          </MagneticButton>
                        </div>
                      </td>
                    </tr>,
                  ]

                  if (isExpanded) {
                    rows.push(
                      <tr key={`${ds.id}-assets`} className="bg-[#e6f2f3]/45">
                        <td colSpan={6} className="px-6 py-3">
                          <div className="space-y-2">
                            <div className="text-[11px] font-semibold text-[#24484b]">
                              Verified Assets ({expandedInfo?.assets?.length ?? 0})
                              {expandedInfo?.sourceClaim ? ` — Claim: "${expandedInfo.sourceClaim}"` : ''}
                            </div>
                            {expandedInfo?.assets?.length > 0 ? (
                              <div className="space-y-2">
                                {expandedInfo.assets.map((asset) => {
                                  const assetCitation = asset.citationUrl
                                    ? {
                                        url: asset.citationUrl,
                                        domain: asset.citationDomain || 'trusted-source',
                                        title: asset.citationDomain || 'Verified Source',
                                      }
                                    : expandedInfo.citations?.[0]
                                  return (
                                    <div
                                      key={asset.id}
                                      className="rounded-xl border border-white/60 bg-white/55 px-3 py-2 flex flex-col gap-1"
                                    >
                                      <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                                        <span className="font-semibold text-[#132a2c]">
                                          {asset.fileName}
                                        </span>
                                        <span className="font-mono text-[11px] text-[#24484b]">
                                          SHA-256: {truncateHash(asset.sha256Hash, 8, 8)} · dHash: {asset.perceptualHash} · {formatBytes(asset.fileSize)}
                                        </span>
                                      </div>
                                      {assetCitation && (
                                        <div className="flex flex-wrap items-center gap-1.5 pt-1 border-t border-[#659da0]/20">
                                          <span className="text-[10px] font-semibold uppercase tracking-wide text-[#1D6B52]">
                                            Verified Citations:
                                          </span>
                                          <CitationPill citation={assetCitation} />
                                        </div>
                                      )}
                                    </div>
                                  )
                                })}
                              </div>
                            ) : (
                              <div className="text-xs text-[#24484b]">
                                No asset breakdown returned for this folder.
                              </div>
                            )}
                          </div>
                        </td>
                      </tr>
                    )
                  }

                  return rows
                })
              )}
            </tbody>
          </table>
        </div>
      </GlassCard>

      {historyPanel && (
        <GlassCard
          title={`Verification History — ${historyPanel.datasetName}`}
          subtitle="Persistent SHA-256 & Merkle verification audit trail"
          action={
            <button
              type="button"
              onClick={() => setHistoryPanel(null)}
              className="clay-button inline-flex h-7 w-7 items-center justify-center rounded-xl text-[#24484b] hover:text-[#132a2c]"
              aria-label="Close dataset verification history"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          }
        >
          {historyPanel.records.length === 0 ? (
            <p className="py-4 text-center text-xs text-[#24484b]">
              No batch verification runs recorded yet for this dataset.
            </p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="text-[#24484b] border-b border-[#659da0]/35">
                  <tr>
                    <th className="pb-2.5 pr-4 font-semibold">Timestamp</th>
                    <th className="pb-2.5 pr-4 font-semibold">Version</th>
                    <th className="pb-2.5 pr-4 font-semibold">Result</th>
                    <th className="pb-2.5 pr-4 font-semibold">Counts (U/M/ND/R/D/A/Del)</th>
                    <th className="pb-2.5 pr-4 font-semibold">Duration</th>
                    <th className="pb-2.5 font-semibold">Verified By</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#659da0]/25">
                  {historyPanel.records.map((rec) => (
                    <tr key={rec.id} className="hover:bg-[#e6f2f3]/55">
                      <td className="py-2.5 pr-4 font-mono text-[#24484b]">
                        {formatTimestamp(rec.verifiedAt)}
                      </td>
                      <td className="py-2.5 pr-4 font-mono text-[#132a2c]">
                        {rec.versionTag}
                      </td>
                      <td className="py-2.5 pr-4">
                        <StatusBadge
                          status={rec.merkleMatch ? 'VERIFIED' : 'FLAGGED'}
                          label={rec.merkleMatch ? 'MERKLE MATCH' : 'MISMATCH'}
                        />
                      </td>
                      <td className="py-2.5 pr-4 font-mono text-[#132a2c]">
                        {rec.unchangedCount}/{rec.modifiedCount}/{rec.nearDuplicateCount}/{rec.renamedCount}/{rec.duplicateCount}/{rec.addedCount}/{rec.deletedCount}
                      </td>
                      <td className="py-2.5 pr-4 font-mono text-[#24484b]">
                        {rec.processingTimeMs} ms
                      </td>
                      <td className="py-2.5 text-[#24484b]">
                        {rec.verifiedBy}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </GlassCard>
      )}
    </div>
  )
}
