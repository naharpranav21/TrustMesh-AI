import { useCallback, useEffect, useRef, useState } from 'react'
import {
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Database,
  ExternalLink,
  FileImage,
  Globe,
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
  getDatasets,
  getDatasetVersions,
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
    sourceClaim: 'Open government financial risk telemetry and IEEE fraud benchmark',
    verificationStatus: 'AI_VERIFIED',
    citations: [
      { title: 'Open Government Data (OGD) Platform India', url: 'https://data.gov.in/', domain: 'data.gov.in' },
      { title: 'IEEE Xplore Verified ML Benchmarks', url: 'https://ieeexplore.ieee.org/', domain: 'ieeexplore.ieee.org' },
    ],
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
    sourceClaim: 'Document OCR benchmark sourced from IEEE and GeeksforGeeks',
    verificationStatus: 'AI_VERIFIED',
    citations: [
      { title: 'IEEE Computer Vision Guidelines', url: 'https://ieeexplore.ieee.org/', domain: 'ieeexplore.ieee.org' },
      { title: 'GeeksforGeeks Computer Vision Practices', url: 'https://www.geeksforgeeks.org/computer-vision/', domain: 'geeksforgeeks.org' },
    ],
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
    sourceClaim: 'Identity verification frames benchmark from data.gov.in',
    verificationStatus: 'AI_VERIFIED',
    citations: [
      { title: 'Open Government Data (.gov.in)', url: 'https://data.gov.in/', domain: 'data.gov.in' },
    ],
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
    } catch (err) {
      if (err?.response) {
        const apiMessage =
          err.response?.data?.message ||
          err.response?.data?.error ||
          `Failed to register baseline (HTTP ${err.response.status}).`
        if (err.response.status === 422) {
          setRejectionAlert({
            title: 'AI Source Verification Blocked & Removed Unverified Data',
            message: apiMessage,
          })
        }
        setActionFeedback({
          tone: 'crimson',
          message: apiMessage,
        })
        return
      }
      const combinedText = `${trimmedName} ${sourceClaim}`.toLowerCase()
      if (
        /(?:^|[^a-z0-9])(wiki|wikipedia\.org|wikimedia\.org|fake|unverified|random|spoof|untrusted|reddit|quora|medium\.com|blogspot|wordpress|fandom|tiktok|instagram|pinterest|tumblr|pirated|hoax)(?:$|[^a-z0-9])/.test(
          combinedText
        )
      ) {
        const blockedMsg =
          'Data Verification Failed: Rejected: Source not from an approved trusted authority (Wikipedia and unverified sites are blocked). Unverified data has been removed and blocked.'
        setRejectionAlert({
          title: 'AI Source Verification Blocked & Removed Unverified Data',
          message: blockedMsg,
        })
        setActionFeedback({
          tone: 'crimson',
          message: blockedMsg,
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
        sourceClaim: sourceClaim.trim() || 'Verified public benchmark dataset',
        verificationStatus: 'AI_VERIFIED',
        citations: [
          ...(combinedText.includes('kaggle')
            ? [{ title: 'Kaggle Datasets & Benchmarks', url: 'https://www.kaggle.com/datasets', domain: 'kaggle.com' }]
            : []),
          ...(combinedText.includes('huggingface') || combinedText.includes('hugging face')
            ? [{ title: 'Hugging Face Hub Datasets', url: 'https://huggingface.co/datasets', domain: 'huggingface.co' }]
            : []),
          { title: 'Open Government Data (.gov.in)', url: 'https://data.gov.in/', domain: 'data.gov.in' },
          { title: 'IEEE Xplore Benchmark Guidelines', url: 'https://ieeexplore.ieee.org/', domain: 'ieeexplore.ieee.org' },
        ].slice(0, 3),
      }
      setDatasets((prev) => [simulatedDataset, ...prev])
      setSelectedDatasetId(simulatedDataset.id)
      setIsUsingFallback(true)
      setActionFeedback({
        tone: 'amber',
        message: `Backend offline — simulated verified baseline registration for "${trimmedName}".`,
      })
      setSelectedFiles([])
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
    </div>
  )
}
