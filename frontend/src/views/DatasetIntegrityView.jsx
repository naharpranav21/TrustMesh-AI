import { useCallback, useEffect, useRef, useState } from 'react'
import {
  Database,
  FileImage,
  ShieldCheck,
  UploadCloud,
  X,
} from 'lucide-react'
import CopyHashButton from '../components/CopyHashButton'
import GlassCard from '../components/GlassCard'
import StatusBadge from '../components/StatusBadge'
import { MagneticButton } from '@/components/core/magnetic'
import {
  getDatasets,
  getDemoDataForOrg,
  registerDataset,
  verifyDataset,
} from '../api/trustmeshApi'
import { useAuth } from '../context/useAuth'
import {
  computeFileSha256,
  formatBytes,
  formatTimestamp,
  truncateHash,
} from '../utils/formatters'

const DIFF_CATEGORIES = [
  'ALL',
  'UNCHANGED',
  'MODIFIED',
  'NEAR_DUPLICATE',
  'ADDED',
  'DELETED',
]

const DIFF_CATEGORY_LABELS = {
  ALL: 'All Photos',
  UNCHANGED: 'Safe & Original',
  MODIFIED: 'Photo Edited / Changed',
  NEAR_DUPLICATE: 'Cropped / Copied Photo',
  ADDED: 'Extra Unknown Photo',
  DELETED: 'Missing Photo',
}

const CATEGORY_NOTES = {
  UNCHANGED: 'Photo is 100% original and unchanged',
  MODIFIED: 'This photo was edited or changed after saving',
  NEAR_DUPLICATE: 'Looks like a cropped or copied version of a saved photo',
  ADDED: 'New extra photo that was not in the original folder',
  DELETED: 'Photo from the original folder is missing here',
}

const FALLBACK_DATASETS = [
  {
    id: 'ds-fin-risk-v4',
    name: 'fin-risk-train',
    versionCount: 4,
    latestMerkleRoot:
      '9f84c2a1e47b81d0395a2c7710a6e38f94d10b2288e5a7f61329c4d87e3b109d',
    contributor: 'a.sharma@trustmesh.ai',
    updatedAt: '2026-12-03T14:12:00Z',
    status: 'VERIFIED',
  },
  {
    id: 'ds-claims-vision-v3',
    name: 'claims-vision-ocr',
    versionCount: 3,
    latestMerkleRoot:
      '4d19f8c023ab77e15890c4a21f336b8e0912d45a7c66b023ef1849d2a09c5512',
    contributor: 'm.chen@trustmesh.ai',
    updatedAt: '2026-12-03T11:45:00Z',
    status: 'DRIFT_DETECTED',
  },
  {
    id: 'ds-kyc-docs-v2',
    name: 'kyc-identity-frames',
    versionCount: 2,
    latestMerkleRoot:
      '7a31b90e442f1c88d05a66e29c4b11f87203d9a5e6b4012f8c3a7d109e442b61',
    contributor: 'r.patel@trustmesh.ai',
    updatedAt: '2026-12-02T18:20:00Z',
    status: 'VERIFIED',
  },
]

function normalizeDatasets(raw) {
  const list = Array.isArray(raw) ? raw : raw?.datasets ?? raw?.items
  if (!Array.isArray(list)) return FALLBACK_DATASETS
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
      fallbackTarget?.latestMerkleRoot ??
      '',
    actualMerkleRoot:
      raw?.actualMerkleRoot ?? raw?.actualRoot ?? raw?.merkleRoot ?? '',
    files: normalizeDiffItems(raw),
    simulated: Boolean(raw?.simulated),
  }
}

function buildSimulatedVerification(files, targetDataset) {
  const expectedRoot =
    targetDataset?.latestMerkleRoot ??
    '9f84c2a1e47b81d0395a2c7710a6e38f94d10b2288e5a7f61329c4d87e3b109d'
  const uploadedNames = files.map((file) => file.name)

  const simulatedFiles = [
    {
      id: 'sim-1',
      fileName: uploadedNames[0] ?? 'frame_001.png',
      category: 'UNCHANGED',
      expectedHash: 'a41f92c88e01b720',
      actualHash: 'a41f92c88e01b720',
      detail: CATEGORY_NOTES.UNCHANGED,
    },
    {
      id: 'sim-2',
      fileName: uploadedNames[1] ?? 'frame_002_cropped.png',
      category: 'NEAR_DUPLICATE',
      expectedHash: '7b10d4e219f08a31',
      actualHash: '3c99a014e781bc20',
      dHashDistance: 2,
      detail: 'Perceptual dHash match (Hamming distance 2)',
    },
    {
      id: 'sim-3',
      fileName: uploadedNames[2] ?? 'frame_003_tampered.png',
      category: 'MODIFIED',
      expectedHash: '19e2c44a88b031d9',
      actualHash: 'f802a19d7710cc42',
      detail: CATEGORY_NOTES.MODIFIED,
    },
    ...(uploadedNames.slice(3).map((name, idx) => ({
      id: `sim-added-${idx}`,
      fileName: name,
      category: 'ADDED',
      expectedHash: '',
      actualHash: '88d10e4a92c17f03',
      detail: CATEGORY_NOTES.ADDED,
    }))),
    {
      id: 'sim-deleted',
      fileName: 'baseline_audit_004.png',
      category: 'DELETED',
      expectedHash: 'c2091b74a883e51f',
      actualHash: '',
      detail: CATEGORY_NOTES.DELETED,
    },
  ]

  return {
    datasetName: targetDataset?.name ?? 'Baseline Dataset',
    merkleMatch: false,
    expectedMerkleRoot: expectedRoot,
    actualMerkleRoot:
      '3b19e80477c2a91f008d4b2219e8c3a5019f47b8220c14d9e8a71234f09b6c11',
    files: simulatedFiles,
    simulated: true,
  }
}

export default function DatasetIntegrityView() {
  const { user } = useAuth()
  const isAuditor = user?.role === 'AUDITOR'

  const [datasets, setDatasets] = useState(FALLBACK_DATASETS)
  const [isUsingFallback, setIsUsingFallback] = useState(false)

  const [selectedDatasetId, setSelectedDatasetId] = useState(FALLBACK_DATASETS[0].id)
  const [datasetName, setDatasetName] = useState('')
  const [contributor, setContributor] = useState(() => user?.email ?? '')
  const [selectedFiles, setSelectedFiles] = useState([])
  const [isDragging, setIsDragging] = useState(false)
  const [highlightTarget, setHighlightTarget] = useState(false)

  const [isSubmitting, setIsSubmitting] = useState(false)
  const [actionFeedback, setActionFeedback] = useState(null)
  const [verificationResult, setVerificationResult] = useState(null)
  const [diffFilter, setDiffFilter] = useState('ALL')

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
      const orgDatasets = normalizeDatasets(
        getDemoDataForOrg(user?.orgSlug).datasets
      )
      setDatasets(orgDatasets)
      setIsUsingFallback(true)
    }
  }, [user?.orgSlug])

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
        const orgDatasets = normalizeDatasets(
          getDemoDataForOrg(user?.orgSlug).datasets
        )
        setDatasets(orgDatasets)
        setIsUsingFallback(true)
      })

    return () => {
      cancelled = true
    }
  }, [user?.orgId, user?.orgSlug])

  const appendFiles = (fileList) => {
    const incoming = Array.from(fileList ?? []).filter(
      (file) => file && file.size >= 0
    )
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
    }
    formData.append('contributor', contributor.trim() || 'anonymous')
    formData.append('contributorName', contributor.trim() || 'anonymous')
    selectedFiles.forEach((file) => {
      formData.append('files', file)
    })
    return formData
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
    setActionFeedback(null)

    try {
      const response = await registerDataset(buildMultipartFormData(true))
      await refreshDatasets()
      if (response?.id != null) {
        setSelectedDatasetId(String(response.id))
      }
      setActionFeedback({
        tone: 'emerald',
        message: `Registered baseline "${trimmedName}" (${response?.versionCount ?? 1} version).`,
      })
      setSelectedFiles([])
    } catch (err) {
      if (err?.response) {
        const apiMessage =
          err.response?.data?.message ||
          err.response?.data?.error ||
          `Failed to register baseline (HTTP ${err.response.status}).`
        setActionFeedback({
          tone: 'crimson',
          message: apiMessage,
        })
        return
      }
      const firstHash = await computeFileSha256(selectedFiles[0])
      const simulatedDataset = {
        id: `ds-${Date.now()}`,
        name: trimmedName,
        versionCount: 1,
        latestMerkleRoot: firstHash,
        contributor: contributor.trim() || 'local-operator@trustmesh.ai',
        updatedAt: new Date().toISOString(),
        status: 'VERIFIED',
      }
      setDatasets((prev) => [simulatedDataset, ...prev])
      setSelectedDatasetId(simulatedDataset.id)
      setIsUsingFallback(true)
      setActionFeedback({
        tone: 'amber',
        message: `Backend offline — simulated baseline registration for "${trimmedName}".`,
      })
      setSelectedFiles([])
    } finally {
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
      setActionFeedback({
        tone: 'emerald',
        message: `Verification completed for "${targetDataset.name}".`,
      })
    } catch (err) {
      if (err?.response) {
        const apiMessage =
          err.response?.data?.message ||
          err.response?.data?.error ||
          `Verification failed (HTTP ${err.response.status}).`
        setActionFeedback({
          tone: 'crimson',
          message: apiMessage,
        })
        return
      }
      setVerificationResult(
        buildSimulatedVerification(selectedFiles, targetDataset)
      )
      setDiffFilter('ALL')
      setIsUsingFallback(true)
      setActionFeedback({
        tone: 'amber',
        message: `Backend offline — displaying simulated Merkle & dHash diff for "${targetDataset.name}".`,
      })
    } finally {
      setIsSubmitting(false)
    }
  }

  const diffCounts = (verificationResult?.files ?? []).reduce(
    (acc, file) => {
      acc.ALL += 1
      acc[file.category] = (acc[file.category] ?? 0) + 1
      return acc
    },
    { ALL: 0, UNCHANGED: 0, MODIFIED: 0, NEAR_DUPLICATE: 0, ADDED: 0, DELETED: 0 }
  )

  const filteredDiffFiles = (verificationResult?.files ?? []).filter(
    (item) => diffFilter === 'ALL' || item.category === diffFilter
  )

  return (
    <div className="space-y-6">
      {/* Register or Verify Dataset Panel */}
      <div ref={formPanelRef} className="scroll-mt-6">
        <GlassCard
          title="Save or Check Training Photos"
          subtitle="Save an original photo folder first, or upload photos later to catch edited, copied, or sneaked-in images"
          action={
            isUsingFallback && (
              <StatusBadge status="PENDING" label="OFFLINE PREVIEW" />
            )
          }
        >
          <div className="space-y-5">
            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              <label className="block space-y-1.5">
                <span className="text-xs font-semibold text-[#24484b]">
                  Pick Saved Folder (to Check)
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
                    <option value="">No photo folders saved yet</option>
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
                New Photo Folder Name
              </span>
              <input
                type="text"
                value={datasetName}
                onChange={(e) => setDatasetName(e.target.value)}
                placeholder="e.g. cat-vs-dog-photos"
                className="clay-input w-full rounded-xl px-3 py-2 text-sm"
              />
            </label>

            <label className="block space-y-1.5">
              <span className="text-xs font-semibold text-[#24484b]">
                Uploaded By (Name / Email)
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
              accept="image/*"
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
              Drop your training photos here or click to pick files
            </p>
            <p className="mt-1 text-xs text-[#24484b]">
              Supports PNG, JPG, WEBP, and TIFF photos to check if anything changed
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
                <span>Save Original Photos</span>
              </MagneticButton>

              <MagneticButton
                disabled={isSubmitting || isAuditor}
                title={
                  isAuditor
                    ? 'View-only account cannot make changes'
                    : 'Check uploaded photos against the saved original folder'
                }
                onClick={handleVerifyBatch}
                className="clay-pill inline-flex items-center rounded-2xl bg-[#1D6B52] hover:bg-[#175742] border border-[#56A88C]/50 px-4 py-2.5 text-sm font-semibold text-white transition-all disabled:opacity-50 disabled:cursor-not-allowed"
              >
                <ShieldCheck className="h-4 w-4 stroke-[1.75]" />
                <span>Check Uploaded Photos</span>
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
        </div>
      </GlassCard>
      </div>

      {/* Verification Diff Drawer / Card */}
      {verificationResult && (
        <GlassCard
          title={`Photo Check Results — ${verificationResult.datasetName}`}
          subtitle={
            verificationResult.simulated
              ? 'Sample preview comparison (server offline)'
              : 'Line-by-line check comparing your uploaded photos against the saved originals'
          }
          action={
            <div className="flex items-center gap-2">
              <StatusBadge
                status={verificationResult.merkleMatch ? 'VERIFIED' : 'TAMPER'}
                label={
                  verificationResult.merkleMatch
                    ? 'ALL PHOTOS MATCH!'
                    : 'CHANGES FOUND!'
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
                  Exact Folder Match?
                </span>
                <div className="mt-1.5 text-sm font-bold font-mono text-[#132a2c]">
                  {verificationResult.merkleMatch ? 'Yes — 100% Safe' : 'No — Something Changed'}
                </div>
              </div>

              <div>
                <span className="text-[11px] font-semibold uppercase tracking-wider text-[#24484b]">
                  Saved Folder Fingerprint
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
                    filteredDiffFiles.map((row) => (
                      <tr
                        key={row.id}
                        className="hover:bg-[#e6f2f3]/75 transition-colors"
                      >
                        <td className="px-4 py-3 font-semibold text-[#132a2c]">
                          {row.fileName}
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
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </GlassCard>
      )}

      {/* Saved Photo Folders List */}
      <GlassCard
        title="Saved Photo Folders"
        subtitle="Original training photo folders saved safely with tamper-proof fingerprints"
        action={
          <span className="rounded-full bg-[#e6f2f3]/75 border border-white/65 px-2.5 py-1 font-mono text-[11px] font-medium text-[#132a2c]">
            {datasets.length} folders
          </span>
        }
      >
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="text-[#24484b] border-b border-[#659da0]/35">
              <tr>
                <th className="pb-3 pr-4 font-semibold">Photo Folder</th>
                <th className="pb-3 pr-4 font-semibold">Saved Batches</th>
                <th className="pb-3 pr-4 font-semibold">Folder Fingerprint</th>
                <th className="pb-3 pr-4 font-semibold">Uploaded By</th>
                <th className="pb-3 pr-4 font-semibold">Saved On</th>
                <th className="pb-3 text-right font-semibold">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#659da0]/25">
              {datasets.length === 0 ? (
                <tr>
                  <td
                    colSpan={6}
                    className="py-8 text-center text-sm text-[#24484b]"
                  >
                    No photo folders saved yet. Drop photos above and click{' '}
                    <span className="font-semibold text-[#132a2c]">
                      Save Original Photos
                    </span>
                    .
                  </td>
                </tr>
              ) : (
                datasets.map((ds) => (
                  <tr
                    key={ds.id}
                    className="hover:bg-[#e6f2f3]/55 transition-colors"
                  >
                    <td className="py-3.5 pr-4">
                      <div className="flex items-center gap-2.5">
                        <span className="font-semibold text-sm text-[#132a2c]">
                          {ds.name}
                        </span>
                        <StatusBadge status={ds.status} />
                      </div>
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
                          : 'Check This Folder'}
                      </MagneticButton>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </GlassCard>
    </div>
  )
}
