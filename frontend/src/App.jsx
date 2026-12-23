import { useCallback, useEffect, useState } from 'react'
import {
  Activity,
  AlertTriangle,
  Box,
  Building2,
  Database,
  GitBranch,
  LogOut,
  Menu,
  RefreshCw,
  Shield,
  ShieldAlert,
  TrendingUp,
  X,
} from 'lucide-react'
import GlassCard from './components/GlassCard'
import StatusBadge from './components/StatusBadge'
import { Magnetic, MagneticButton } from '@/components/core/magnetic'
import { getDashboardSummary, getDemoDataForOrg } from './api/trustmeshApi'
import { useAuth } from './context/useAuth'
import AgentCopilotDrawer from './components/AgentCopilotDrawer'
import { formatTimestamp } from './utils/formatters'
import DatasetIntegrityView from './views/DatasetIntegrityView'
import InferenceExplorerView from './views/InferenceExplorerView'
import LoginView from './views/LoginView'
import ModelRegistryView from './views/ModelRegistryView'

const NAV_TABS = [
  {
    id: 'overview',
    label: 'Home',
    icon: Activity,
    subtitle: 'Simple view of your training photos, AI brain, and live safety checks.',
    status: 'HEALTHY',
  },
  {
    id: 'datasets',
    label: 'Check Training Photos',
    icon: Database,
    subtitle: 'Upload training photos to save an original batch or spot edited and extra photos.',
    status: 'VERIFIED',
  },
  {
    id: 'models',
    label: 'Check AI Brain (Model)',
    icon: Box,
    subtitle: 'Save AI model files, get Admin approval, and make sure live files were not swapped.',
    status: 'APPROVED',
  },
  {
    id: 'lineage',
    label: 'Live AI History',
    icon: GitBranch,
    subtitle: 'See recent AI predictions and click any row to open its AI Proof Card.',
    status: 'TRUSTED',
  },
]

const FALLBACK_SUMMARY = {
  verifiedDatasets: 18,
  totalDatasets: 19,
  approvedModels: 12,
  flaggedModels: 2,
  monitoredInferences: 48290,
  tamperingAlerts: 2,
  driftNotices: 3,
  incidents: [
    {
      id: 'INC-2048',
      kind: 'TAMPER',
      title: 'Saved photo folder changed on traffic-cam-v1',
      source: 'Check Training Photos',
      detail: 'Expected sha256:9f84…c12a, observed 3b19…e804.',
      timestamp: '4m ago',
    },
    {
      id: 'INC-2047',
      kind: 'DRIFT',
      title: 'Weather & lighting shift on yolov8-traffic-detector (v1.0.0)',
      source: 'Live AI History',
      detail: 'Camera brightness dropped in rainy traffic scenes.',
      timestamp: '19m ago',
    },
    {
      id: 'INC-2045',
      kind: 'TAMPER',
      title: 'Live AI file changed on yolov8-traffic-detector',
      source: 'Check AI Brain (Model)',
      detail: 'Live file digest does not match saved v1.0.0 baseline.',
      timestamp: '1h ago',
    },
    {
      id: 'INC-2042',
      kind: 'DRIFT',
      title: 'Output confidence entropy shift on triage-llm-7b',
      source: 'Inference Monitor',
      detail: 'Mean token calibration entropy increased +14.2% over 24h window.',
      timestamp: '3h ago',
    },
  ],
  health: {
    datasetMerkleVerificationRate: 94.7,
    modelSignatureCoverage: 85.7,
    inferenceBaselineStability: 91.2,
  },
}

function toNumber(value, fallback) {
  const num = Number(value)
  return Number.isFinite(num) ? num : fallback
}

function clampPercent(value) {
  return Math.max(0, Math.min(100, toNumber(value, 0)))
}

function resolveIncidentKind(rawType) {
  const normalized = String(rawType ?? '').trim().toUpperCase()
  if (normalized.includes('DRIFT') || normalized.includes('SHIFT')) {
    return 'DRIFT'
  }
  return 'TAMPER'
}

function normalizeIncidents(rawList) {
  if (!Array.isArray(rawList)) {
    return FALLBACK_SUMMARY.incidents
  }
  if (rawList.length === 0) {
    return []
  }

  return rawList.map((item, idx) => ({
    id: item.id ?? item.incidentId ?? `INC-${idx + 1}`,
    kind: resolveIncidentKind(
      item.kind ?? item.type ?? item.incidentType ?? item.category ?? item.status
    ),
    title: item.title ?? item.summary ?? item.message ?? 'Security incident detected',
    source: item.source ?? item.component ?? item.target ?? 'TrustMesh Monitor',
    detail: item.detail ?? item.description ?? '',
    timestamp: item.timestamp ?? item.detectedAt ?? item.createdAt ?? 'Just now',
  }))
}

function normalizeDashboardSummary(raw) {
  if (!raw || typeof raw !== 'object') {
    return FALLBACK_SUMMARY
  }

  const healthSource = raw.pipelineHealth ?? raw.health ?? {}
  const incidentsSource = raw.incidents ?? raw.recentIncidents ?? raw.securityIncidents

  return {
    verifiedDatasets: toNumber(
      raw.verifiedDatasets ?? raw.datasets?.verified,
      FALLBACK_SUMMARY.verifiedDatasets
    ),
    totalDatasets: toNumber(
      raw.totalDatasets ?? raw.datasets?.total,
      FALLBACK_SUMMARY.totalDatasets
    ),
    approvedModels: toNumber(
      raw.approvedModels ?? raw.models?.approved,
      FALLBACK_SUMMARY.approvedModels
    ),
    flaggedModels: toNumber(
      raw.flaggedModels ?? raw.models?.flagged,
      FALLBACK_SUMMARY.flaggedModels
    ),
    monitoredInferences: toNumber(
      raw.monitoredInferences ?? raw.inferences?.monitored ?? raw.totalInferences,
      FALLBACK_SUMMARY.monitoredInferences
    ),
    tamperingAlerts: toNumber(
      raw.tamperingAlerts ?? raw.tamperAlerts ?? raw.tamperCount ?? raw.anomalies?.tampering,
      FALLBACK_SUMMARY.tamperingAlerts
    ),
    driftNotices: toNumber(
      raw.driftNotices ?? raw.driftAlerts ?? raw.driftCount ?? raw.anomalies?.drift,
      FALLBACK_SUMMARY.driftNotices
    ),
    incidents: normalizeIncidents(incidentsSource),
    health: {
      datasetMerkleVerificationRate: clampPercent(
        healthSource.datasetMerkleVerificationRate ??
          raw.datasetMerkleVerificationRate ??
          FALLBACK_SUMMARY.health.datasetMerkleVerificationRate
      ),
      modelSignatureCoverage: clampPercent(
        healthSource.modelSignatureCoverage ??
          raw.modelSignatureCoverage ??
          FALLBACK_SUMMARY.health.modelSignatureCoverage
      ),
      inferenceBaselineStability: clampPercent(
        healthSource.inferenceBaselineStability ??
          raw.inferenceBaselineStability ??
          FALLBACK_SUMMARY.health.inferenceBaselineStability
      ),
    },
  }
}

function buildKpiCards(summary) {
  const openAnomaliesTotal = summary.tamperingAlerts + summary.driftNotices

  return [
    {
      label: 'Safe Photo Folders',
      targetTab: 'datasets',
      value: summary.verifiedDatasets.toLocaleString(),
      icon: Database,
      meta: (
        <span className="text-[#24484b]">
          <span className="font-mono font-bold text-[#132a2c]">
            {summary.totalDatasets}
          </span>{' '}
          total photo folders saved
        </span>
      ),
    },
    {
      label: 'Safe AI Brains',
      targetTab: 'models',
      value: summary.approvedModels.toLocaleString(),
      icon: Box,
      meta: (
        <span className="flex items-center gap-2">
          <span className="text-[#134E3A] font-mono font-bold">
            {summary.approvedModels} safe
          </span>
          <span className="text-[#132a2c]/35">·</span>
          <span className="text-[#8F2220] font-mono font-bold">
            {summary.flaggedModels} warning
          </span>
        </span>
      ),
    },
    {
      label: 'Live AI Checks',
      targetTab: 'lineage',
      value: summary.monitoredInferences.toLocaleString(),
      icon: Activity,
      meta: <span className="text-[#24484b]">Predictions checked live</span>,
    },
    {
      label: 'Active Warnings',
      targetTab: 'lineage',
      value: openAnomaliesTotal.toLocaleString(),
      icon: AlertTriangle,
      meta: (
        <span className="flex items-center gap-2">
          <span className="text-[#8F2220] font-mono font-bold">
            {summary.tamperingAlerts} hacked/changed
          </span>
          <span className="text-[#132a2c]/35">·</span>
          <span className="text-[#7A3E06] font-mono font-bold">
            {summary.driftNotices} weather shift
          </span>
        </span>
      ),
    },
  ]
}

function buildHealthMetrics(health) {
  return [
    {
      label: 'Original Training Photos',
      value: health.datasetMerkleVerificationRate,
      barClass: 'bg-[#1D6B52]',
      caption: 'Photo folders still matching their saved original fingerprint',
    },
    {
      label: 'Admin-Approved AI Brains',
      value: health.modelSignatureCoverage,
      barClass: 'bg-[#132a2c]',
      caption: 'AI model files signed and approved by your admin',
    },
    {
      label: 'Steady AI Predictions',
      value: health.inferenceBaselineStability,
      barClass: 'bg-[#C7771A]',
      caption: 'Live predictions behaving normally without sudden shifts',
    },
  ]
}

function IncidentRow({ incident }) {
  const isDrift = incident.kind === 'DRIFT'
  const Icon = isDrift ? TrendingUp : ShieldAlert

  const containerClasses = isDrift
    ? 'border-[#E6B265] border-l-4 border-l-[#C7771A] bg-[#FEF4E1]/90'
    : 'border-[#EAA3A1] border-l-4 border-l-[#B63E3A] bg-[#FDECEC]/90'

  const iconClasses = isDrift ? 'text-[#7A3E06]' : 'text-[#8F2220]'

  return (
    <article
      className={`rounded-2xl border p-4 transition-colors ${containerClasses}`}
    >
      <div className="flex items-start justify-between gap-3">
        <div className="flex items-start gap-3 min-w-0">
          <div className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-xl bg-white/80 border border-white">
            <Icon className={`h-3.5 w-3.5 stroke-[1.75] ${iconClasses}`} />
          </div>
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono text-sm font-bold text-[#132a2c]">
                #{incident.id}
              </span>
              <span className="text-[#132a2c]/35">·</span>
              <span className="text-sm font-bold text-[#24484b]">
                {incident.source}
              </span>
            </div>
            <p className="mt-1 text-base font-bold text-[#132a2c]">
              {incident.title}
            </p>
            {incident.detail && (
              <p className="mt-1 text-sm font-mono text-[#132a2c]/90 leading-relaxed break-all">
                {incident.detail}
              </p>
            )}
            {isDrift && (
              <p className="mt-2 text-sm text-[#7A3E06] font-bold italic">
                Lighting or input weather changed — needs a look, nobody hacked your AI
              </p>
            )}
          </div>
        </div>

        <div className="flex flex-col items-end gap-2 shrink-0">
          <StatusBadge status={incident.kind} />
          <span className="font-mono text-sm text-[#24484b]">
            {formatTimestamp(incident.timestamp)}
          </span>
        </div>
      </div>
    </article>
  )
}

function OverviewDashboard({
  summary,
  isUsingFallback,
  isLoading,
  onRefresh,
  onNavigate,
}) {
  const kpiCards = buildKpiCards(summary)
  const healthMetrics = buildHealthMetrics(summary.health)
  const kpiSpring = { bounce: 0.1 }

  return (
    <div className="space-y-6">
      {/* Subtle Telemetry Source Bar */}
      <div className="flex items-center justify-between text-sm text-[#24484b]">
        <div className="flex items-center gap-2">
          <span
            className={`h-2.5 w-2.5 rounded-full ${
              isUsingFallback ? 'bg-[#C7771A]' : 'bg-[#1D6B52]'
            }`}
          />
          <span className="font-bold text-[#132a2c]">
            {isUsingFallback
              ? 'Offline Preview — showing sample data'
              : 'Live Protection Active'}
          </span>
        </div>
        <MagneticButton
          onClick={onRefresh}
          disabled={isLoading}
          className="clay-button inline-flex items-center px-4 py-2 rounded-2xl text-sm font-bold text-[#132a2c] disabled:opacity-50"
          innerClassName="inline-flex items-center gap-1.5"
        >
          <RefreshCw
            className={`h-3.5 w-3.5 stroke-[2] ${isLoading ? 'animate-spin' : ''}`}
          />
          <span>Start Fresh</span>
        </MagneticButton>
      </div>

      {/* Top 4-Column Aqua-Slate Clay Clickable KPI Tiles */}
      <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-5">
        {kpiCards.map((card) => {
          const Icon = card.icon
          return (
            <Magnetic
              key={card.label}
              intensity={0.14}
              springOptions={kpiSpring}
              actionArea="self"
              range={260}
              className="h-full"
            >
              <button
                type="button"
                onClick={() => onNavigate(card.targetTab)}
                className="w-full h-full text-left cursor-pointer focus:outline-none group"
              >
                <GlassCard className="p-5 h-full transition-transform duration-150 group-hover:-translate-y-0.5">
                  <Magnetic
                    intensity={0.07}
                    springOptions={kpiSpring}
                    actionArea="parent"
                    range={260}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-sm font-bold text-[#24484b] tracking-wide uppercase">
                        {card.label}
                      </span>
                      <div className="flex h-8 w-8 items-center justify-center rounded-xl bg-[#e6f2f3]/80 border border-white/60 text-[#132a2c]">
                        <Icon className="h-4 w-4 stroke-[1.75]" />
                      </div>
                    </div>
                    <div className="mt-3 text-2xl font-bold font-mono tracking-tight text-[#132a2c]">
                      {card.value}
                    </div>
                    <div className="mt-2 text-sm">{card.meta}</div>
                  </Magnetic>
                </GlassCard>
              </button>
            </Magnetic>
          )
        })}
      </div>

      {/* Bottom 65% / 35% Two-Column Split */}
      <div className="grid grid-cols-1 lg:grid-cols-[13fr_7fr] gap-6 items-start">
        <GlassCard
          title="Recent Warnings & Alerts"
          subtitle="Clear split between changed/hacked files and weather or lighting changes"
          action={
            <span className="clay-pill rounded-2xl bg-[#e6f2f3] border border-white/65 px-3 py-1 font-mono text-sm font-bold text-[#132a2c]">
              {summary.incidents.length} alerts
            </span>
          }
        >
          <div className="space-y-3">
            {summary.incidents.length === 0 ? (
              <div className="rounded-2xl border border-white/60 bg-[#e6f2f3]/65 px-4 py-6 text-center text-sm text-[#24484b]">
                No warnings or incidents recorded yet. Upload a dataset in{' '}
                <span className="font-semibold text-[#132a2c]">
                  Check Training Photos
                </span>{' '}
                or test a live prediction to start monitoring.
              </div>
            ) : (
              summary.incidents.map((incident) => (
                <IncidentRow key={incident.id} incident={incident} />
              ))
            )}
          </div>
        </GlassCard>

        <GlassCard
          title="Safety Scorecard"
          subtitle="Live check across your photos, AI brains, and predictions"
        >
          <div className="space-y-4">
            {healthMetrics.map((metric) => (
              <div
                key={metric.label}
                className="rounded-2xl bg-[#e6f2f3]/75 border border-white/60 p-4 space-y-2.5"
              >
                <div className="flex items-baseline justify-between gap-2">
                  <span className="text-sm font-bold text-[#132a2c]">
                    {metric.label}
                  </span>
                  <span className="font-mono text-sm font-bold text-[#132a2c]">
                    {metric.value.toFixed(1)}%
                  </span>
                </div>
                <div
                  className="h-2.5 w-full rounded-full bg-[#132a2c]/15 overflow-hidden"
                  role="progressbar"
                  aria-label={metric.label}
                  aria-valuenow={metric.value}
                  aria-valuemin={0}
                  aria-valuemax={100}
                >
                  <div
                    className={`h-full rounded-full transition-all duration-500 ${metric.barClass}`}
                    style={{ width: `${metric.value}%` }}
                  />
                </div>
                <p className="text-sm text-[#24484b]">{metric.caption}</p>
              </div>
            ))}
          </div>
        </GlassCard>
      </div>
    </div>
  )
}

const EMPTY_SUMMARY = {
  verifiedDatasets: 0,
  totalDatasets: 0,
  approvedModels: 0,
  flaggedModels: 0,
  monitoredInferences: 0,
  tamperingAlerts: 0,
  driftNotices: 0,
  incidents: [],
  health: {
    datasetMerkleVerificationRate: 100,
    modelSignatureCoverage: 100,
    inferenceBaselineStability: 100,
  },
}

export default function App() {
  const { user, isAuthenticated, logout } = useAuth()
  const [activeTab, setActiveTab] = useState('overview')
  const [mobileNavOpen, setMobileNavOpen] = useState(false)
  const [summary, setSummary] = useState(EMPTY_SUMMARY)
  const [isUsingFallback, setIsUsingFallback] = useState(false)
  const [isLoading, setIsLoading] = useState(true)

  const handleRefresh = useCallback(
    async (opts = {}) => {
      if (!isAuthenticated) return
      if (opts?.offlineSimulatedFix) {
        setSummary((prev) => ({
          ...prev,
          tamperingAlerts: 0,
          flaggedModels: 0,
          incidents: prev.incidents.filter((inc) => inc.kind !== 'TAMPER'),
        }))
        return
      }
      setIsLoading(true)
      try {
        const data = await getDashboardSummary()
        setSummary(normalizeDashboardSummary(data))
        setIsUsingFallback(false)
      } catch {
        const orgFallback = getDemoDataForOrg(user?.orgSlug).summary
        setSummary(normalizeDashboardSummary(orgFallback))
        setIsUsingFallback(true)
      } finally {
        setIsLoading(false)
      }
    },
    [isAuthenticated, user?.orgSlug]
  )

  useEffect(() => {
    if (!isAuthenticated || activeTab !== 'overview') return undefined
    let cancelled = false

    getDashboardSummary()
      .then((data) => {
        if (cancelled) return
        setSummary(normalizeDashboardSummary(data))
        setIsUsingFallback(false)
      })
      .catch(() => {
        if (cancelled) return
        const orgFallback = getDemoDataForOrg(user?.orgSlug).summary
        setSummary(normalizeDashboardSummary(orgFallback))
        setIsUsingFallback(true)
      })
      .finally(() => {
        if (!cancelled) setIsLoading(false)
      })

    return () => {
      cancelled = true
    }
  }, [activeTab, isAuthenticated, user?.orgId, user?.orgSlug])

  if (!isAuthenticated) {
    return <LoginView />
  }

  const currentTab =
    NAV_TABS.find((tab) => tab.id === activeTab) ?? NAV_TABS[0]

  const headerStatus =
    activeTab === 'overview'
      ? summary.tamperingAlerts > 0 || summary.flaggedModels > 0
        ? 'FLAGGED'
        : summary.driftNotices > 0
        ? 'DRIFT_DETECTED'
        : 'TRUSTED'
      : currentTab.status

  return (
    <div className="min-h-screen bg-[#e4eff0] text-[#132a2c] flex flex-col md:flex-row">
      {/* Mobile Header Bar */}
      <div className="md:hidden sticky top-0 z-30 h-14 px-4 flex items-center justify-between bg-[#659da0] border-b border-white/25">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-xl bg-white/20 border border-white/40 text-white">
            <Shield className="h-4 w-4 stroke-[1.75]" />
          </div>
          <span className="text-sm font-bold tracking-[0.18em] text-white uppercase">
            TRUSTMESH AI
          </span>
        </div>
        <button
          type="button"
          onClick={() => setMobileNavOpen((prev) => !prev)}
          aria-label="Toggle navigation menu"
          className="inline-flex h-8 w-8 items-center justify-center rounded-xl bg-white/20 border border-white/40 text-white"
        >
          {mobileNavOpen ? <X className="h-4 w-4" /> : <Menu className="h-4 w-4" />}
        </button>
      </div>

      {/* Mobile Nav Backdrop */}
      {mobileNavOpen && (
        <div
          onClick={() => setMobileNavOpen(false)}
          aria-hidden="true"
          className="fixed inset-0 z-20 bg-[#132a2c]/25 backdrop-blur-[2px] md:hidden"
        />
      )}

      {/* Fixed Left Muted-Teal Navigation Rail (#659da0) */}
      <aside
        className={`fixed inset-y-0 left-0 z-30 w-64 bg-[#659da0] border-r border-white/25 shadow-[4px_0_24px_-8px_rgba(35,68,70,0.22)] flex flex-col transition-transform duration-200 ${
          mobileNavOpen ? 'translate-x-0' : '-translate-x-full md:translate-x-0'
        }`}
      >
        {/* Minimal Logo Header */}
        <div className="h-16 px-5 flex items-center gap-3 border-b border-white/20">
          <div className="flex h-8 w-8 items-center justify-center rounded-xl bg-white/20 border border-white/40 text-white">
            <Shield className="h-4 w-4 stroke-[1.75]" />
          </div>
          <span className="text-sm font-bold tracking-[0.18em] text-white uppercase">
            TRUSTMESH AI
          </span>
        </div>

        {/* Navigation Links */}
        <nav className="flex-1 px-3.5 py-5 space-y-2" aria-label="Primary">
          {NAV_TABS.map((tab) => {
            const Icon = tab.icon
            const isActive = tab.id === activeTab

            return (
              <MagneticButton
                key={tab.id}
                onClick={() => {
                  setActiveTab(tab.id)
                  setMobileNavOpen(false)
                }}
                aria-current={isActive ? 'page' : undefined}
                actionArea="self"
                range={200}
                outerIntensity={0.14}
                innerIntensity={0.07}
                wrapperClassName="w-full"
                innerClassName="flex items-center gap-3 w-full"
                className={`w-full flex items-center px-3.5 py-3 rounded-2xl text-base transition-all border ${
                  isActive
                    ? 'bg-white/22 border-white/50 text-[#ffffff] font-bold shadow-[0_8px_18px_-5px_rgba(19,42,44,0.20),inset_0_1.5px_3px_rgba(255,255,255,0.45)]'
                    : 'bg-transparent text-[#e6f2f3] border-transparent font-normal hover:bg-white/10 hover:text-white'
                }`}
              >
                <Icon
                  className={`h-4 w-4 shrink-0 stroke-[1.75] ${
                    isActive ? 'text-white' : 'text-[#e6f2f3]'
                  }`}
                />
                <span className="truncate">{tab.label}</span>
              </MagneticButton>
            )
          })}
        </nav>

        {/* Tenant Organization & User Profile Footer */}
        <div className="px-4 py-4 border-t border-white/20 space-y-3 bg-[#578c8f]/45">
          <div className="flex items-center gap-2 text-xs font-bold text-white">
            <Building2 className="h-3.5 w-3.5 shrink-0 text-[#e6f2f3]" />
            <span className="truncate">{user?.orgName || 'Organization'}</span>
          </div>

          <div className="space-y-1">
            <p className="text-xs font-bold text-white truncate">
              {user?.fullName}
            </p>
            <p className="text-[11px] font-mono text-[#e6f2f3] truncate">
              {user?.email}
            </p>
          </div>

          <div className="flex items-center justify-between gap-2 pt-1">
            <StatusBadge status={user?.role} />
            <button
              type="button"
              onClick={logout}
              title="Sign out"
              className="inline-flex items-center gap-1.5 rounded-xl bg-white/18 hover:bg-white/28 border border-white/35 px-2.5 py-1.5 text-xs font-bold text-white transition-all"
            >
              <LogOut className="h-3.5 w-3.5 stroke-[1.75]" />
              <span>Logout</span>
            </button>
          </div>
        </div>
      </aside>

      {/* Main Content Area */}
      <main className="flex-1 md:pl-64 min-h-screen">
        <div className="max-w-7xl mx-auto px-5 sm:px-8 py-8 sm:py-10 space-y-6">
          <header className="flex items-start justify-between gap-4">
            <div>
              <h4 className="font-heading font-bold tracking-tight text-[#132a2c]">
                {currentTab.label}
              </h4>
              <p className="mt-1 text-base text-[#24484b]">
                {currentTab.subtitle}
              </p>
            </div>
            <StatusBadge status={headerStatus} />
          </header>

          {activeTab === 'overview' && (
            <OverviewDashboard
              summary={summary}
              isUsingFallback={isUsingFallback}
              isLoading={isLoading}
              onRefresh={handleRefresh}
              onNavigate={setActiveTab}
            />
          )}

          {activeTab === 'datasets' && <DatasetIntegrityView />}

          {activeTab === 'models' && <ModelRegistryView />}

          {activeTab === 'lineage' && <InferenceExplorerView />}
        </div>
      </main>

      <AgentCopilotDrawer
        alertCount={summary.tamperingAlerts + summary.driftNotices}
        onRemediationComplete={handleRefresh}
      />
    </div>
  )
}
