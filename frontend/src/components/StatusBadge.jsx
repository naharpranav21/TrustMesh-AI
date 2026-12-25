const STATUS_STYLES = {
  VERIFIED: 'bg-[#1D6B52] text-white border-[#7EC5AF]/60',
  HEALTHY: 'bg-[#1D6B52] text-white border-[#7EC5AF]/60',
  APPROVED: 'bg-[#1D6B52] text-white border-[#7EC5AF]/60',
  TRUSTED: 'bg-[#1D6B52] text-white border-[#7EC5AF]/60',
  UNCHANGED: 'bg-[#1D6B52] text-white border-[#7EC5AF]/60',
  ADDED: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  DRIFT: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
  DRIFT_DETECTED: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
  STATISTICAL_DRIFT: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
  NEAR_DUPLICATE: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
  RENAMED: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
  DUPLICATE: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
  PENDING: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
  FLAGGED: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  MODEL_MISMATCH: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  TAMPER: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  TAMPERING: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  TAMPER_ALERT: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  MODIFIED: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  DELETED: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  QUARANTINED: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  UNVERIFIED_DATA_REJECTED: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  DATASET_INTEGRITY_MISMATCH: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  ATTENTION_REQUIRED: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  AI_VERIFIED: 'bg-[#1D6B52] text-white border-[#7EC5AF]/60',
  OPEN: 'bg-[#B63E3A] text-white border-[#EAA3A1]/65',
  INVESTIGATING: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
  RESOLVED: 'bg-[#1D6B52] text-white border-[#7EC5AF]/60',
  REMEDIATION: 'bg-[#25637A] text-white border-[#8BC4D9]/60',
  ORG_ADMIN: 'bg-[#1D6B52] text-white border-[#7EC5AF]/60',
  SECURITY_APPROVER: 'bg-[#25637A] text-white border-[#8BC4D9]/60',
  ML_ENGINEER: 'bg-[#e6f2f3] text-[#132a2c] border-white/75',
  CONTRIBUTOR: 'bg-[#e6f2f3] text-[#132a2c] border-white/75',
  AUDITOR: 'bg-[#FBE6C2] text-[#7A3E06] border-[#E6B265]',
}

const STATUS_LABELS = {
  VERIFIED: 'Verified',
  HEALTHY: 'Healthy',
  TRUSTED: 'Trusted',
  UNCHANGED: 'Unchanged',
  APPROVED: 'Approved (RSA)',
  NEAR_DUPLICATE: 'Near-Duplicate (dHash)',
  RENAMED: 'Renamed File',
  DUPLICATE: 'Exact Duplicate',
  ADDED: 'Added File',
  DRIFT: 'Statistical Drift',
  DRIFT_DETECTED: 'Drift Detected',
  STATISTICAL_DRIFT: 'Statistical Drift',
  TAMPER: 'Integrity Mismatch',
  TAMPERING: 'Integrity Mismatch',
  TAMPER_ALERT: 'Integrity Mismatch',
  MODEL_MISMATCH: 'Integrity Mismatch',
  FLAGGED: 'Flagged',
  MODIFIED: 'Modified',
  DELETED: 'Deleted',
  PENDING: 'Pending Approval',
  QUARANTINED: 'Quarantined',
  UNVERIFIED_DATA_REJECTED: 'Unverified Source Blocked',
  DATASET_INTEGRITY_MISMATCH: 'Dataset Integrity Mismatch',
  ATTENTION_REQUIRED: 'Attention Required',
  AI_VERIFIED: 'AI Citation Verified',
  OPEN: 'Open',
  INVESTIGATING: 'Investigating',
  RESOLVED: 'Resolved',
  REMEDIATION: 'Remediation Audit',
  ORG_ADMIN: 'Org Admin',
  SECURITY_APPROVER: 'Security Approver',
  ML_ENGINEER: 'ML Engineer',
  CONTRIBUTOR: 'Contributor',
  AUDITOR: 'Auditor (Read-Only)',
}

const DEFAULT_STYLE = 'bg-[#e6f2f3] text-[#132a2c] border-white/60'

export default function StatusBadge({ status, label, className = '' }) {
  const normalized = String(status ?? '').trim().toUpperCase()
  const toneClasses = STATUS_STYLES[normalized] ?? DEFAULT_STYLE
  const displayText = label ?? STATUS_LABELS[normalized] ?? (normalized || 'UNKNOWN')

  return (
    <span
      className={`clay-pill inline-flex items-center px-2.5 py-1 rounded-2xl border text-[11px] font-bold tracking-wide ${toneClasses} ${className}`.trim()}
    >
      {displayText}
    </span>
  )
}
