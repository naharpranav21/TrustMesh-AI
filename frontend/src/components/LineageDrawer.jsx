import { useEffect, useState } from 'react'
import {
  Activity,
  Box,
  Database,
  Download,
  ShieldAlert,
  ShieldCheck,
  UserCheck,
  X,
} from 'lucide-react'
import CopyHashButton from './CopyHashButton'
import StatusBadge from './StatusBadge'
import { getProvenanceTrace } from '../api/trustmeshApi'
import { formatTimestamp, truncateHash } from '../utils/formatters'

function buildFallbackTrace(inference) {
  if (!inference) return null

  const isMismatch = inference.status === 'MODEL_MISMATCH'
  const isDrift = inference.status === 'DRIFT_DETECTED'

  const expectedHash =
    inference.expectedModelSha256 ??
    '8e41c7093fa2b18d54c0e9231f6a4b7d20e8931a54f7c12d8b60e49a3c1f7021'
  const runtimeHash = isMismatch
    ? inference.runtimeModelSha256 ??
      'deadbeef77c2a91f008d4b2219e8c3a5019f47b8220c14d9e8a71234f09b9999'
    : inference.runtimeModelSha256 ?? expectedHash

  return {
    inferenceId: inference.id,
    offline: true,
    inferenceEvent: {
      predictionLabel: inference.prediction,
      confidenceScore: inference.confidence,
      executionHost: inference.environment,
      verificationStatus: inference.status,
      timestamp: inference.timestamp,
      note: isDrift
        ? 'Statistical shift detected — requires review, not auto-classified as attack'
        : null,
    },
    modelArtifact: {
      modelName: inference.modelName,
      modelVersion: inference.modelVersion,
      expectedSha256: expectedHash,
      runtimeSha256: runtimeHash,
      hashMatch: expectedHash.toLowerCase() === runtimeHash.toLowerCase(),
      approvalStatus: isMismatch ? 'FLAGGED' : 'APPROVED',
    },
    trainingDataset: {
      datasetName: inference.datasetName ?? 'fin-risk-train',
      datasetVersion: inference.datasetVersion ?? 'v1',
      merkleRoot:
        inference.datasetMerkleRoot ??
        '9f84c2a1e47b81d0395a2c7710a6e38f94d10b2288e5a7f61329c4d87e3b109d',
    },
    attribution: {
      datasetContributor:
        inference.datasetContributor ?? 'a.sharma@trustmesh.ai',
      modelContributor: inference.modelContributor ?? 'm.chen@trustmesh.ai',
    },
  }
}

function normalizeTrace(raw, inference) {
  const fallback = buildFallbackTrace(inference)
  if (!raw || typeof raw !== 'object') return fallback

  const inf = raw.inferenceEvent ?? raw.inference ?? raw
  const mdl = raw.modelArtifact ?? raw.model ?? {}
  const ds = raw.trainingDataset ?? raw.dataset ?? {}
  const attr = raw.attribution ?? raw.accountability ?? {}

  const expectedSha256 =
    mdl.expectedSha256 ??
    mdl.registeredSha256 ??
    fallback.modelArtifact.expectedSha256
  const runtimeSha256 =
    mdl.runtimeSha256 ??
    mdl.observedSha256 ??
    mdl.actualSha256 ??
    fallback.modelArtifact.runtimeSha256

  return {
    inferenceId: raw.inferenceId ?? inference.id,
    offline: false,
    inferenceEvent: {
      predictionLabel:
        inf.predictionLabel ?? inf.prediction ?? fallback.inferenceEvent.predictionLabel,
      confidenceScore: Number(
        inf.confidenceScore ?? inf.confidence ?? fallback.inferenceEvent.confidenceScore
      ),
      executionHost:
        inf.executionHost ?? inf.environment ?? fallback.inferenceEvent.executionHost,
      verificationStatus:
        inf.verificationStatus ?? inf.status ?? fallback.inferenceEvent.verificationStatus,
      timestamp: inf.timestamp ?? fallback.inferenceEvent.timestamp,
      note: inf.note ?? fallback.inferenceEvent.note,
    },
    modelArtifact: {
      modelName: mdl.modelName ?? mdl.name ?? fallback.modelArtifact.modelName,
      modelVersion:
        mdl.modelVersion ?? mdl.versionTag ?? fallback.modelArtifact.modelVersion,
      expectedSha256,
      runtimeSha256,
      hashMatch:
        typeof mdl.hashMatch === 'boolean'
          ? mdl.hashMatch
          : expectedSha256.toLowerCase() === runtimeSha256.toLowerCase(),
      approvalStatus:
        mdl.approvalStatus ?? mdl.status ?? fallback.modelArtifact.approvalStatus,
    },
    trainingDataset: {
      datasetName: ds.datasetName ?? ds.name ?? fallback.trainingDataset.datasetName,
      datasetVersion:
        ds.datasetVersion ?? ds.version ?? fallback.trainingDataset.datasetVersion,
      merkleRoot:
        ds.merkleRoot ?? ds.latestMerkleRoot ?? fallback.trainingDataset.merkleRoot,
    },
    attribution: {
      datasetContributor:
        attr.datasetContributor ??
        ds.contributor ??
        fallback.attribution.datasetContributor,
      modelContributor:
        attr.modelContributor ??
        mdl.contributor ??
        fallback.attribution.modelContributor,
    },
  }
}

function TimelineStep({ icon: Icon, title, stepNumber, accent = 'slate', children }) {
  const nodeColors = {
    emerald: 'border-[#7EC5AF] bg-[#1D6B52] text-white',
    amber: 'border-[#E6B265] bg-[#FBE6C2] text-[#7A3E06]',
    rose: 'border-[#EAA3A1] bg-[#B63E3A] text-white',
    slate: 'border-white/70 bg-[#e6f2f3] text-[#132a2c]',
  }

  return (
    <div className="relative pl-10 pb-6 last:pb-0">
      <div
        className={`absolute left-0 top-0.5 flex h-7 w-7 items-center justify-center rounded-full border ${
          nodeColors[accent] ?? nodeColors.slate
        }`}
      >
        <Icon className="h-3.5 w-3.5 stroke-[1.75]" />
      </div>

      <div className="clay-surface rounded-2xl p-4 space-y-3">
        <div className="flex items-center justify-between gap-2">
          <span className="text-base font-bold tracking-tight text-[#132a2c]">
            {title}
          </span>
          <span className="font-mono text-sm font-bold text-[#24484b]">
            STEP 0{stepNumber}
          </span>
        </div>
        {children}
      </div>
    </div>
  )
}

export default function LineageDrawer({ inference, onClose }) {
  const [trace, setTrace] = useState(() => buildFallbackTrace(inference))
  const [isLoading, setIsLoading] = useState(false)

  useEffect(() => {
    const handleKeyDown = (event) => {
      if (event.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [onClose])

  useEffect(() => {
    if (!inference) return undefined
    let cancelled = false

    Promise.resolve().then(() => {
      if (!cancelled) setIsLoading(true)
    })

    getProvenanceTrace(inference.id)
      .then((data) => {
        if (!cancelled) {
          setTrace(normalizeTrace(data, inference))
        }
      })
      .catch(() => {
        if (!cancelled) {
          setTrace(buildFallbackTrace(inference))
        }
      })
      .finally(() => {
        if (!cancelled) setIsLoading(false)
      })

    return () => {
      cancelled = true
    }
  }, [inference])

  if (!inference || !trace) return null

  const infAccent =
    trace.inferenceEvent.verificationStatus === 'TRUSTED'
      ? 'emerald'
      : trace.inferenceEvent.verificationStatus === 'DRIFT_DETECTED'
      ? 'amber'
      : 'rose'

  const modelAccent = trace.modelArtifact.hashMatch ? 'emerald' : 'rose'

  const handleDownloadSafetyPass = () => {
    const passText = [
      '====================================================',
      '    TRUSTMESH AI — PROVENANCE CERTIFICATE',
      '====================================================',
      `Inference ID: #${trace.inferenceId}`,
      `Checked On:   ${formatTimestamp(trace.inferenceEvent.timestamp)}`,
      '',
      '1. Inference Event:',
      `   Prediction: ${trace.inferenceEvent.predictionLabel}`,
      `   Confidence: ${(trace.inferenceEvent.confidenceScore * 100).toFixed(1)}%`,
      `   Status:     ${trace.inferenceEvent.verificationStatus}`,
      `   Host Env:   ${trace.inferenceEvent.executionHost}`,
      '',
      '2. Model Artifact Integrity:',
      `   AI Model:   ${trace.modelArtifact.modelName} (${trace.modelArtifact.modelVersion})`,
      `   Match?:     ${trace.modelArtifact.hashMatch ? 'YES — Matches registered SHA-256 baseline' : 'NO — Integrity mismatch detected'}`,
      `   Saved Hash: ${trace.modelArtifact.expectedSha256}`,
      `   Live Hash:  ${trace.modelArtifact.runtimeSha256}`,
      '',
      '3. Training Dataset Integrity:',
      `   Dataset:    ${trace.trainingDataset.datasetName} (${trace.trainingDataset.datasetVersion})`,
      `   Merkle Root:${trace.trainingDataset.merkleRoot || 'Unlinked'}`,
      '',
      '4. Cryptographic Attribution:',
      `   Dataset Contributor: ${trace.attribution.datasetContributor}`,
      `   Model Approver:      ${trace.attribution.modelContributor}`,
      '====================================================',
    ].join('\n')

    const blob = new Blob([passText], { type: 'text/plain;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `trustmesh-provenance-${trace.inferenceId}.txt`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)
  }

  return (
    <div className="fixed inset-0 z-40 flex justify-end">
      {/* Backdrop */}
      <div
        onClick={onClose}
        aria-hidden="true"
        className="fixed inset-0 bg-[#132a2c]/25 backdrop-blur-[2px]"
      />

      {/* Frosted-Glass Slide-Over Drawer */}
      <aside
        role="dialog"
        aria-modal="true"
        aria-label="Cryptographic Provenance Trace"
        className="relative z-10 w-full max-w-lg h-full overflow-y-auto bg-[#e4eff0]/95 backdrop-blur-xl border-l border-white/60 shadow-[-16px_0_48px_rgba(35,68,70,0.2)] p-6 flex flex-col"
      >
        {/* Drawer Header */}
        <header className="flex items-start justify-between gap-4 pb-4 mb-6 border-b border-[#132a2c]/12">
          <div>
            <div className="flex items-center gap-2">
              <span className="font-mono text-sm font-bold text-[#24484b]">
                #{inference.id}
              </span>
              {trace.offline && (
                <StatusBadge status="FLAGGED" label="TRACE UNAVAILABLE" />
              )}
            </div>
            <h5 className="mt-1 font-heading font-bold text-[#132a2c]">
              Cryptographic Provenance Trace
            </h5>
            <p className="mt-0.5 text-sm text-[#24484b]">
              4-step verification chain linking prediction to model artifact, training dataset, and approver
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close Provenance Trace"
            className="clay-button inline-flex h-8 w-8 items-center justify-center rounded-2xl text-[#132a2c]"
          >
            <X className="h-4 w-4" />
          </button>
        </header>

        {isLoading && (
          <div className="mb-4 text-sm text-[#24484b] font-mono">
            Loading cryptographic provenance trace…
          </div>
        )}

        {/* Vertical 4-Step Proof Timeline */}
        <div className="relative flex-1">
          {/* Connecting Vertical Hairline */}
          <div
            aria-hidden="true"
            className="absolute left-[13px] top-4 bottom-8 w-px bg-[#659da0]/50"
          />

          {/* Step 1: Inference Event */}
          <TimelineStep
            icon={Activity}
            title="Inference Event"
            stepNumber={1}
            accent={infAccent}
          >
            <div className="flex items-center justify-between gap-2">
              <div>
                <span className="text-sm text-[#24484b] block">
                  Predicted Output
                </span>
                <span className="text-base font-bold text-[#132a2c]">
                  {trace.inferenceEvent.predictionLabel}
                </span>
              </div>
              <StatusBadge status={trace.inferenceEvent.verificationStatus} />
            </div>

            <div className="grid grid-cols-2 gap-3 text-sm pt-1">
              <div>
                <span className="text-sm text-[#24484b] block">
                  Confidence Score
                </span>
                <span className="font-mono font-bold text-[#132a2c]">
                  {(trace.inferenceEvent.confidenceScore * 100).toFixed(1)}%
                </span>
              </div>
              <div>
                <span className="text-sm text-[#24484b] block">
                  Execution Host
                </span>
                <span className="font-mono font-bold text-[#132a2c]">
                  {trace.inferenceEvent.executionHost}
                </span>
              </div>
            </div>

            <div className="text-sm font-mono text-[#24484b]">
              Time: {formatTimestamp(trace.inferenceEvent.timestamp)}
            </div>

            {trace.inferenceEvent.note && (
              <p className="text-sm text-[#7A3E06] bg-[#FBE6C2] border border-[#E6B265] rounded-xl px-3 py-2 font-bold italic">
                Statistical input/confidence drift detected — non-malicious environment shift.
              </p>
            )}
          </TimelineStep>

          {/* Step 2: Model Artifact Integrity */}
          <TimelineStep
            icon={Box}
            title="Model Artifact Integrity"
            stepNumber={2}
            accent={modelAccent}
          >
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <span className="text-base font-bold text-[#132a2c]">
                  {trace.modelArtifact.modelName}
                </span>
                <span className="rounded-lg bg-[#e6f2f3]/90 border border-white/70 px-2 py-0.5 font-mono text-sm font-bold text-[#132a2c]">
                  {trace.modelArtifact.modelVersion}
                </span>
              </div>
              <StatusBadge status={trace.modelArtifact.approvalStatus} />
            </div>

            <div className="space-y-2 text-sm pt-1">
              <div className="flex items-center justify-between gap-2">
                <span className="text-[#24484b]">Registered SHA-256</span>
                <div className="flex items-center gap-1.5 font-mono font-bold text-[#132a2c]">
                  <span>{truncateHash(trace.modelArtifact.expectedSha256)}</span>
                  <CopyHashButton
                    value={trace.modelArtifact.expectedSha256}
                    label="Copy registered model SHA-256"
                  />
                </div>
              </div>

              <div className="flex items-center justify-between gap-2">
                <span className="text-[#24484b]">Observed Runtime SHA-256</span>
                <div className="flex items-center gap-1.5 font-mono">
                  <span
                    className={
                      trace.modelArtifact.hashMatch
                        ? 'text-[#134E3A] font-bold'
                        : 'text-[#8F2220] font-bold'
                    }
                  >
                    {truncateHash(trace.modelArtifact.runtimeSha256)}
                  </span>
                  <CopyHashButton
                    value={trace.modelArtifact.runtimeSha256}
                    label="Copy observed runtime SHA-256"
                  />
                </div>
              </div>
            </div>

            <div className="flex items-center gap-1.5 text-sm pt-1">
              {trace.modelArtifact.hashMatch ? (
                <>
                  <ShieldCheck className="h-4 w-4 text-[#134E3A] stroke-[2]" />
                  <span className="text-[#134E3A] font-bold">
                    Verified — observed artifact SHA-256 matches registered baseline.
                  </span>
                </>
              ) : (
                <>
                  <ShieldAlert className="h-4 w-4 text-[#8F2220] stroke-[2]" />
                  <span className="text-[#8F2220] font-bold">
                    Integrity Mismatch — runtime artifact fingerprint differs from registered baseline.
                  </span>
                </>
              )}
            </div>
          </TimelineStep>

          {/* Step 3: Training Dataset Integrity */}
          <TimelineStep
            icon={Database}
            title="Training Dataset Integrity"
            stepNumber={3}
            accent="slate"
          >
            <div className="flex items-center justify-between gap-2 text-sm">
              <div>
                <span className="text-sm text-[#24484b] block">
                  Dataset Name
                </span>
                <span className="text-base font-bold text-[#132a2c]">
                  {trace.trainingDataset.datasetName}
                </span>
              </div>
              <span className="rounded-lg bg-[#e6f2f3]/90 border border-white/70 px-2 py-0.5 font-mono text-sm font-bold text-[#132a2c]">
                {trace.trainingDataset.datasetVersion}
              </span>
            </div>

            <div className="flex items-center justify-between gap-2 text-sm pt-1">
              <span className="text-[#24484b]">Merkle Root</span>
              <div className="flex items-center gap-1.5 font-mono font-bold text-[#132a2c]">
                <span>{truncateHash(trace.trainingDataset.merkleRoot)}</span>
                <CopyHashButton
                  value={trace.trainingDataset.merkleRoot}
                  label="Copy dataset Merkle root"
                />
              </div>
            </div>
          </TimelineStep>

          {/* Step 4: Cryptographic Attribution */}
          <TimelineStep
            icon={UserCheck}
            title="Cryptographic Attribution"
            stepNumber={4}
            accent="slate"
          >
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-sm">
              <div className="rounded-xl bg-[#e6f2f3]/80 border border-white/65 p-3">
                <span className="text-sm text-[#24484b] block">
                  Dataset Contributor
                </span>
                <span className="mt-1 block font-mono font-bold text-[#132a2c] truncate">
                  {trace.attribution.datasetContributor}
                </span>
              </div>
              <div className="rounded-xl bg-[#e6f2f3]/80 border border-white/65 p-3">
                <span className="text-sm text-[#24484b] block">
                  Model Approver
                </span>
                <span className="mt-1 block font-mono font-bold text-[#132a2c] truncate">
                  {trace.attribution.modelContributor}
                </span>
              </div>
            </div>
          </TimelineStep>
        </div>

        {/* Download Provenance Certificate Action */}
        <div className="pt-5 mt-5 border-t border-[#132a2c]/12">
          <button
            type="button"
            onClick={handleDownloadSafetyPass}
            className="clay-pill w-full inline-flex items-center justify-center gap-2 rounded-2xl bg-[#1D6B52] hover:bg-[#175742] border border-[#56A88C]/50 px-4 py-3 text-sm font-bold text-white transition-all"
          >
            <Download className="h-4 w-4 stroke-[2]" />
            <span>Download Provenance Certificate</span>
          </button>
        </div>
      </aside>
    </div>
  )
}
