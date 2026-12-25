import { useCallback, useEffect, useState } from 'react'
import {
  CheckCircle2,
  Clock,
  Search,
  ShieldAlert,
  Wrench,
} from 'lucide-react'
import GlassCard from '../components/GlassCard'
import StatusBadge from '../components/StatusBadge'
import { getIncidents, updateIncidentStatus } from '../api/trustmeshApi'
import { useAuth } from '../context/useAuth'
import { formatTimestamp } from '../utils/formatters'

const STATUS_TABS = ['ALL', 'OPEN', 'INVESTIGATING', 'RESOLVED']
const CATEGORY_OPTIONS = [
  'ALL',
  'DATASET_INTEGRITY_MISMATCH',
  'TAMPER',
  'DRIFT',
  'UNVERIFIED_DATA_REJECTED',
  'REMEDIATION',
]

export default function IncidentManagementView({ onIncidentUpdated }) {
  const { user } = useAuth()
  const canManageIncidents =
    user?.role === 'ORG_ADMIN' || user?.role === 'SECURITY_APPROVER'

  const [incidents, setIncidents] = useState([])
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [categoryFilter, setCategoryFilter] = useState('ALL')
  const [searchQuery, setSearchQuery] = useState('')
  const [isLoading, setIsLoading] = useState(true)
  const [busyId, setBusyId] = useState(null)
  const [feedback, setFeedback] = useState(null)

  const loadIncidents = useCallback(async () => {
    try {
      const data = await getIncidents({
        status: statusFilter,
        category: categoryFilter,
        q: searchQuery.trim() || undefined,
      })
      setIncidents(Array.isArray(data) ? data : [])
    } catch (err) {
      setFeedback({
        tone: 'crimson',
        message:
          err?.response?.data?.message ||
          'Unable to load incidents from Spring Boot backend.',
      })
    } finally {
      setIsLoading(false)
    }
  }, [statusFilter, categoryFilter, searchQuery])

  useEffect(() => {
    let cancelled = false
    getIncidents({
      status: statusFilter,
      category: categoryFilter,
      q: searchQuery.trim() || undefined,
    })
      .then((data) => {
        if (!cancelled) {
          setIncidents(Array.isArray(data) ? data : [])
          setIsLoading(false)
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setFeedback({
            tone: 'crimson',
            message:
              err?.response?.data?.message ||
              'Unable to load incidents from Spring Boot backend.',
          })
          setIsLoading(false)
        }
      })
    return () => {
      cancelled = true
    }
  }, [statusFilter, categoryFilter, searchQuery])

  const handleTransition = async (incident, nextStatus) => {
    setBusyId(incident.id)
    setFeedback(null)
    try {
      await updateIncidentStatus(incident.id, {
        status: nextStatus,
        notes:
          nextStatus === 'RESOLVED'
            ? `Resolved via Incident Management console by ${user?.email}`
            : `Status moved to ${nextStatus} by ${user?.email}`,
      })
      await loadIncidents()
      onIncidentUpdated?.()
      setFeedback({
        tone: 'emerald',
        message: `Incident #${incident.id} updated to ${nextStatus}.`,
      })
    } catch (err) {
      setFeedback({
        tone: 'crimson',
        message:
          err?.response?.data?.message ||
          `Failed to update incident #${incident.id}.`,
      })
    } finally {
      setBusyId(null)
    }
  }

  const counts = incidents.reduce(
    (acc, item) => {
      acc.ALL += 1
      acc[item.status] = (acc[item.status] ?? 0) + 1
      return acc
    },
    { ALL: 0, OPEN: 0, INVESTIGATING: 0, RESOLVED: 0 }
  )

  return (
    <div className="space-y-6">
      <div className="clay-surface rounded-2xl px-5 py-4 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-2">
            {STATUS_TABS.map((status) => {
              const active = statusFilter === status
              return (
                <button
                  key={status}
                  type="button"
                  onClick={() => setStatusFilter(status)}
                  className={`inline-flex items-center gap-1.5 rounded-2xl px-3.5 py-1.5 text-xs font-semibold transition-all ${
                    active
                      ? 'clay-button text-[#132a2c]'
                      : 'bg-[#e6f2f3]/55 text-[#24484b] border border-white/60 hover:text-[#132a2c]'
                  }`}
                >
                  <span>{status}</span>
                  <span className="font-mono text-[11px]">{counts[status] ?? 0}</span>
                </button>
              )
            })}
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <select
              value={categoryFilter}
              onChange={(e) => setCategoryFilter(e.target.value)}
              className="clay-input rounded-xl px-3 py-1.5 text-xs"
            >
              {CATEGORY_OPTIONS.map((cat) => (
                <option key={cat} value={cat}>
                  {cat === 'ALL' ? 'All Categories' : cat}
                </option>
              ))}
            </select>

            <div className="relative">
              <Search className="h-3.5 w-3.5 text-[#24484b] absolute left-3 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Search title, model, dataset, actor..."
                className="clay-input rounded-xl pl-8 pr-3 py-1.5 text-xs w-64"
              />
            </div>
          </div>
        </div>

        {feedback && (
          <div
            className={`text-xs font-semibold ${
              feedback.tone === 'emerald' ? 'text-[#1D6B52]' : 'text-[#B63E3A]'
            }`}
          >
            {feedback.message}
          </div>
        )}
      </div>

      <GlassCard
        title="Security & Integrity Incidents"
        subtitle="Chronological incident lifecycle across dataset ingestion, model binary verification, WatchService monitoring, and inference drift"
        action={
          <span className="rounded-full bg-[#e6f2f3]/75 border border-white/65 px-2.5 py-1 font-mono text-[11px] font-medium text-[#132a2c]">
            {incidents.length} incident(s)
          </span>
        }
      >
        {isLoading ? (
          <p className="py-6 text-center text-xs text-[#24484b]">Loading incidents…</p>
        ) : incidents.length === 0 ? (
          <p className="py-6 text-center text-xs text-[#24484b]">
            {statusFilter === 'ALL' && categoryFilter === 'ALL' && !searchQuery.trim()
              ? 'No security incidents recorded.'
              : 'No incidents match the selected filters.'}
          </p>
        ) : (
          <div className="space-y-3">
            {incidents.map((inc) => (
              <article
                key={inc.id}
                className="rounded-2xl border border-white/65 bg-[#e6f2f3]/75 p-4 space-y-2.5"
              >
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="space-y-1 min-w-0">
                    <div className="flex flex-wrap items-center gap-2 text-xs">
                      <span className="font-mono font-bold text-[#132a2c]">
                        #{inc.id}
                      </span>
                      <StatusBadge status={inc.category} />
                      <StatusBadge status={inc.status} />
                      <span className="rounded-full bg-white/80 border border-[#659da0]/40 px-2 py-0.5 font-mono text-[10px] font-bold text-[#132a2c]">
                        {inc.severity}
                      </span>
                      <span className="text-[#24484b] font-semibold">
                        Affected: {inc.affectedEntityName}
                      </span>
                    </div>
                    <h4 className="text-sm font-bold text-[#132a2c]">{inc.title}</h4>
                    {inc.reason && (
                      <p className="text-xs font-mono text-[#132a2c]/90 break-all">
                        {inc.reason}
                      </p>
                    )}
                    {(inc.expectedMerkleRoot || inc.affectedFilenames) && (
                      <div className="mt-1.5 rounded-xl bg-white/60 border border-white/75 px-3 py-2 text-[11px] space-y-1">
                        {inc.datasetName && (
                          <div className="font-mono text-[#132a2c]">
                            <strong>Dataset:</strong> {inc.datasetName} ({inc.datasetVersion || 'v1'}) ·{' '}
                            <span className="text-[#B63E3A]">
                              mod={inc.modifiedCount ?? 0}, add={inc.addedCount ?? 0}, del={inc.deletedCount ?? 0}, ren={inc.renamedCount ?? 0}
                            </span>
                          </div>
                        )}
                        {inc.expectedMerkleRoot && (
                          <div className="font-mono text-[#24484b] break-all">
                            <strong>Merkle Root:</strong> expected {inc.expectedMerkleRoot.slice(0, 16)}… vs observed {inc.observedMerkleRoot?.slice(0, 16)}…
                          </div>
                        )}
                        {inc.affectedFilenames && (
                          <div className="font-mono text-[#132a2c] break-all">
                            <strong>Affected Files:</strong> {inc.affectedFilenames}
                          </div>
                        )}
                      </div>
                    )}
                    <div className="flex items-start gap-1.5 text-xs text-[#24484b] pt-1">
                      <Wrench className="h-3.5 w-3.5 shrink-0 mt-0.5 text-[#1D6B52]" />
                      <span>
                        <strong className="text-[#132a2c]">Recommended Action:</strong>{' '}
                        {inc.recommendedAction}
                      </span>
                    </div>
                  </div>

                  <div className="flex flex-col items-end gap-2 shrink-0">
                    <div className="flex items-center gap-1 font-mono text-[11px] text-[#24484b]">
                      <Clock className="h-3 w-3" />
                      <span>{formatTimestamp(inc.detectionTimestamp)}</span>
                    </div>

                    {canManageIncidents && (
                      <div className="flex flex-wrap items-center gap-1.5">
                        {inc.status === 'OPEN' && (
                          <button
                            type="button"
                            disabled={busyId === inc.id}
                            onClick={() => handleTransition(inc, 'INVESTIGATING')}
                            className="clay-button inline-flex items-center gap-1 rounded-xl px-2.5 py-1 text-[11px] font-semibold text-[#7A3E06]"
                          >
                            <ShieldAlert className="h-3 w-3" />
                            <span>Investigate</span>
                          </button>
                        )}
                        {inc.status !== 'RESOLVED' && (
                          <button
                            type="button"
                            disabled={busyId === inc.id}
                            onClick={() => handleTransition(inc, 'RESOLVED')}
                            className="clay-pill inline-flex items-center gap-1 rounded-xl bg-[#1D6B52] hover:bg-[#175742] px-2.5 py-1 text-[11px] font-semibold text-white"
                          >
                            <CheckCircle2 className="h-3 w-3" />
                            <span>Resolve</span>
                          </button>
                        )}
                      </div>
                    )}
                  </div>
                </div>

                {inc.resolved && (
                  <div className="border-t border-[#659da0]/25 pt-2 text-[11px] text-[#1D6B52] font-medium">
                    Resolved by <span className="font-semibold">{inc.resolvedBy || inc.actor}</span>{' '}
                    {inc.resolutionTimestamp ? `at ${formatTimestamp(inc.resolutionTimestamp)}` : ''}
                    {inc.resolutionNotes ? ` — ${inc.resolutionNotes}` : ''}
                  </div>
                )}
              </article>
            ))}
          </div>
        )}
      </GlassCard>
    </div>
  )
}
