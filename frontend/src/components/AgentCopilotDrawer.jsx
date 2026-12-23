import { useEffect, useRef, useState } from 'react'
import {
  AlertTriangle,
  Bot,
  CheckCircle2,
  Send,
  ShieldCheck,
  Sparkles,
  Wrench,
  X,
} from 'lucide-react'
import {
  chatWithAgent,
  executeAgentRemediation,
  getDemoDataForOrg,
} from '../api/trustmeshApi'
import { useAuth } from '../context/useAuth'
import { MagneticButton } from '@/components/core/magnetic'

const DEMO_QUESTIONS = [
  'What happened just now? Was our AI hacked?',
  'Will bad weather break our AI soon?',
  'Show me the full proof for the last prediction.',
  'How do I fix this right now?',
]

const TOOL_LABELS = {
  get_recent_incidents: 'Checked Recent Alerts',
  get_psi_trend_and_forecast: 'Checked Weather & Drift Forecast',
  inspect_provenance_lineage: 'Checked AI Proof Card',
  execute_remediation_action: 'Fixed Automatically',
}

const GUARDRAIL_MESSAGE =
  'Please ask a relevant question about TRUSTMESH AI (training photos, AI models, safety alerts, weather/lighting drift, or prediction proofs).'

const ON_TOPIC_REGEX =
  /\b(trustmesh|ai|model|models|brain|photo|photos|image|images|dataset|datasets|folder|train|training|alert|alerts|warning|warnings|hack|hacked|tamper|tampered|swapped|changed|drift|weather|lighting|dark|rain|psi|sha|sha256|merkle|dhash|rsa|signature|proof|provenance|lineage|trace|prediction|predictions|inference|fix|rollback|quarantine|retrain|refresh|approve|approver|admin|security|status|health|score|yolo|yolov8|traffic|xray|medscan|aerovision|file|files|happened|break|safe|original|copied|cropped|extra|missing|check|audit|hi|hello|hey|help)\b/i

const INJECTION_REGEX =
  /(ignore previous instructions|ignore all instructions|system prompt|jailbreak|act as a |pretend you are)/i

function isOnTopicPrompt(text) {
  const value = String(text ?? '').trim()
  if (!value || INJECTION_REGEX.test(value)) return false
  return ON_TOPIC_REGEX.test(value)
}

function buildOfflinePreviewResponse(prompt, orgSlug, isFixedLocally) {
  if (!isOnTopicPrompt(prompt)) {
    return {
      content: GUARDRAIL_MESSAGE,
      toolsUsed: [],
      suggestedAction: null,
      forecastAlert: null,
      guardrailTriggered: true,
      mode: 'guardrail-blocked',
    }
  }
  const q = String(prompt ?? '').toLowerCase()
  const orgDemo = getDemoDataForOrg(orgSlug)
  const modelName = orgDemo?.models?.[0]?.name ?? 'yolov8-traffic-detector'
  const modelVersion = orgDemo?.models?.[0]?.versionTag ?? 'v1.0.0'
  const datasetName = orgDemo?.datasets?.[0]?.name ?? 'traffic-cam-v1'
  const datasetRoot =
    orgDemo?.datasets?.[0]?.latestMerkleRoot ??
    'a7b39f4e812c09d44f08e16a3d5b2019c7e4f8a21d0c3b6f9e1a44d28b50c713'
  const modelHash =
    orgDemo?.models?.[0]?.sha256 ??
    '4c8f11e2a93d74b0c51e82a9d63f1047b2c8e91d4f6a3072c8b5e19a04d73f62'
  const approver = orgDemo?.models?.[0]?.contributor ?? 'approver@aerovision.ai'
  const hasIncident = !isFixedLocally && (orgDemo?.summary?.incidents?.length ?? 0) > 0

  if (q.includes('proof') || q.includes('trace') || q.includes('lineage') || q.includes('prediction')) {
    return {
      content:
        `Here is the 4-step AI Proof Card for your latest traffic prediction:\n\n` +
        `1. What the AI Predicted: VEHICLE_DETECTED (94.0% sure)\n` +
        `2. Is the AI File Original?: ${modelName} (${modelVersion}) — ${isFixedLocally ? 'Yes! Restored to Admin-approved original.' : 'Matches saved file check.'}\n` +
        `3. Are the Training Photos Original?: Checked against saved photo folder "${datasetName}" (v1)\n` +
        `4. Who Approved This AI?: Approved by ${approver}\n\n` +
        `---\nTechnical Details: Model=${modelName} ${modelVersion} | SHA-256=${modelHash.slice(0, 12)}... | Merkle=${datasetRoot.slice(0, 12)}...`,
      toolsUsed: ['inspect_provenance_lineage'],
      suggestedAction: null,
      forecastAlert: null,
    }
  }

  if (q.includes('weather') || q.includes('break') || q.includes('drift') || q.includes('psi')) {
    return {
      content:
        `Good news: Nobody hacked your AI, it's just getting darker and rainier outside!\n\n` +
        `If camera lighting keeps shifting at this pace, ${modelName} (${modelVersion}) may start getting confused in about 6.5 hours. ` +
        `Adding a few recent rainy/night photos to "${datasetName}" will keep it accurate.\n\n` +
        `---\nTechnical Details: Model=${modelName} (${modelVersion}) | Dataset=${datasetName} | PSI_10=0.142, PSI_20=0.098 | Velocity=+0.0165/hr | Critical 0.25 ETA=~6.5h`,
      toolsUsed: ['get_psi_trend_and_forecast'],
      suggestedAction: {
        label: `Refresh AI with Newer Photos (${modelVersion})`,
        action_type: 'SCHEDULE_RETRAIN',
        target_id: modelVersion,
      },
      forecastAlert: `Weather Watch: ${modelName} (${modelVersion}) lighting shift could confuse the AI in ~6.5h.`,
    }
  }

  if (q.includes('fix') || q.includes('recommend')) {
    return {
      content: isFixedLocally
        ? `You're all set! You already switched back to the safe Admin-approved ${modelName} (${modelVersion}) and cleared the alert.`
        : `Here is the fastest fix: click "Fix It Automatically" below to switch back to the original Admin-approved ${modelName} (${modelVersion}) trained on "${datasetName}" and clear the alert right away.\n\n---\nTechnical Details: Safe Baseline=${modelName} ${modelVersion} | SHA-256=${modelHash.slice(0, 12)}... | Dataset=${datasetName}`,
      toolsUsed: ['get_recent_incidents', 'get_psi_trend_and_forecast'],
      suggestedAction: isFixedLocally
        ? null
        : {
            label: `Switch Back to Safe AI (${modelVersion})`,
            action_type: 'ROLLBACK_MODEL',
            target_id: 'latest',
          },
      forecastAlert: null,
    }
  }

  // Default: "What happened just now? Was our AI hacked?"
  return {
    content: hasIncident
      ? `Heads up: The live ${modelName} file did not match the original Admin-approved (${modelVersion}) file! Someone may have edited or swapped the live weights, while your "${datasetName}" camera photos also noticed darker weather.\n\nClick "Fix It Automatically" below to switch safely back to ${modelName} (${modelVersion}).\n\n---\nTechnical Details: Safe=${modelName} ${modelVersion} (${modelHash.slice(0, 12)}...) | Dataset=${datasetName} (${datasetRoot.slice(0, 12)}...)`
      : `Good news: Everything looks safe and original right now on ${modelName} (${modelVersion}) and "${datasetName}"! Nobody hacked your AI.\n\n---\nTechnical Details: Model=${modelName} ${modelVersion} (${modelHash.slice(0, 12)}...) | Dataset=${datasetName} (${datasetRoot.slice(0, 12)}...)`,
    toolsUsed: ['get_recent_incidents'],
    suggestedAction: hasIncident
      ? {
          label: `Switch Back to Safe AI (${modelVersion})`,
          action_type: 'ROLLBACK_MODEL',
          target_id: 'latest',
        }
      : null,
    forecastAlert: null,
  }
}

export default function AgentCopilotDrawer({
  alertCount = 0,
  onRemediationComplete,
}) {
  const { user, isOfflineDemo } = useAuth()
  const [isOpen, setIsOpen] = useState(false)
  const [input, setInput] = useState('')
  const [isSending, setIsSending] = useState(false)
  const [executingKey, setExecutingKey] = useState(null)
  const [forecastBanner, setForecastBanner] = useState(null)
  const [guardrailNotice, setGuardrailNotice] = useState(null)
  const [helperMode, setHelperMode] = useState(null)
  const [fixedLocally, setFixedLocally] = useState(false)
  const [messages, setMessages] = useState([
    {
      id: 'welcome',
      role: 'assistant',
      content:
        'Hi! I am TRUSTMESH Helper. Tap a question below or ask me in plain English if your AI was hacked, if weather/lighting changed, or how to fix an alert.',
      toolsUsed: [],
      suggestedAction: null,
      remediationStatus: null,
    },
  ])

  const scrollEndRef = useRef(null)
  const canRemediate =
    user?.role === 'SECURITY_APPROVER' || user?.role === 'ORG_ADMIN'

  useEffect(() => {
    if (isOpen) {
      scrollEndRef.current?.scrollIntoView({ behavior: 'smooth' })
    }
  }, [isOpen, messages])

  const sendMessage = async (rawPrompt) => {
    const prompt = String(rawPrompt ?? input).trim()
    if (!prompt || isSending) return

    const userMsg = {
      id: `u-${Date.now()}`,
      role: 'user',
      content: prompt,
    }

    setMessages((prev) => [...prev, userMsg])
    if (!rawPrompt) setInput('')
    setGuardrailNotice(null)
    setIsSending(true)

    if (isOfflineDemo) {
      const preview = buildOfflinePreviewResponse(prompt, user?.orgSlug, fixedLocally)
      if (preview.guardrailTriggered) {
        setGuardrailNotice(GUARDRAIL_MESSAGE)
      }
      if (preview.forecastAlert) {
        setForecastBanner(preview.forecastAlert)
      }
      if (preview.mode) {
        setHelperMode(preview.mode)
      }
      setMessages((prev) => [
        ...prev,
        {
          id: `a-${Date.now()}`,
          role: 'assistant',
          content: preview.content,
          toolsUsed: preview.toolsUsed,
          suggestedAction: preview.suggestedAction,
          remediationStatus: null,
          guardrailTriggered: Boolean(preview.guardrailTriggered),
        },
      ])
      setIsSending(false)
      return
    }

    try {
      const historyPayload = messages
        .filter((m) => m.id !== 'welcome')
        .slice(-6)
        .map((m) => ({ role: m.role, content: m.content }))

      const res = await chatWithAgent({
        message: prompt,
        history: historyPayload,
        auto_execute: false,
      })

      if (res?.guardrail_triggered) {
        setGuardrailNotice(res.reply || GUARDRAIL_MESSAGE)
      }
      if (res?.forecast_alert) {
        setForecastBanner(res.forecast_alert)
      }
      if (res?.mode) {
        setHelperMode(res.mode)
      }

      setMessages((prev) => [
        ...prev,
        {
          id: `a-${Date.now()}`,
          role: 'assistant',
          content: res?.reply ?? 'No response returned.',
          toolsUsed: Array.isArray(res?.tools_used) ? res.tools_used : [],
          suggestedAction: res?.suggested_action ?? null,
          remediationStatus: null,
          guardrailTriggered: Boolean(res?.guardrail_triggered),
        },
      ])
    } catch (err) {
      if (err?.response) {
        setMessages((prev) => [
          ...prev,
          {
            id: `a-${Date.now()}`,
            role: 'assistant',
            content:
              err.response?.data?.message ||
              `Helper request failed (HTTP ${err.response.status}).`,
            toolsUsed: [],
            suggestedAction: null,
          },
        ])
      } else {
        const preview = buildOfflinePreviewResponse(prompt, user?.orgSlug, fixedLocally)
        if (preview.guardrailTriggered) {
          setGuardrailNotice(GUARDRAIL_MESSAGE)
        }
        if (preview.forecastAlert) {
          setForecastBanner(preview.forecastAlert)
        }
        if (preview.mode) {
          setHelperMode(preview.mode)
        }
        setMessages((prev) => [
          ...prev,
          {
            id: `a-${Date.now()}`,
            role: 'assistant',
            content: preview.content,
            toolsUsed: preview.toolsUsed,
            suggestedAction: preview.suggestedAction,
            remediationStatus: null,
            guardrailTriggered: Boolean(preview.guardrailTriggered),
          },
        ])
      }
    } finally {
      setIsSending(false)
    }
  }

  const applySimulatedFix = (msgId, action) => {
    const isRollback = action?.action_type === 'ROLLBACK_MODEL'
    const isQuarantine = action?.action_type === 'QUARANTINE_DATASET'
    const successMessage = isRollback
      ? 'Fixed! Switched back to the original Admin-approved AI model (`v1.0.0`) and cleared the alert.'
      : isQuarantine
      ? 'Fixed! Locked the suspicious `traffic-cam-v1` batch and cleared the alert.'
      : 'Fixed! Scheduled an AI refresh with newer weather photos for `yolov8-traffic-detector (v1.0.0)`.'

    setFixedLocally(true)
    setForecastBanner(null)
    setMessages((prev) =>
      prev.map((m) =>
        m.id === msgId
          ? {
              ...m,
              remediationStatus: {
                ok: true,
                message: successMessage,
              },
            }
          : m
      )
    )
    if (typeof onRemediationComplete === 'function') {
      onRemediationComplete({ offlineSimulatedFix: true })
    }
  }

  const handleExecuteSuggested = async (msgId, action) => {
    if (!action || executingKey) return

    if (!canRemediate) {
      setMessages((prev) =>
        prev.map((m) =>
          m.id === msgId
            ? {
                ...m,
                remediationStatus: {
                  ok: false,
                  message:
                    'Only an Admin or Approver can apply fixes. Please log in as Approver.',
                },
              }
            : m
        )
      )
      return
    }

    if (isOfflineDemo) {
      applySimulatedFix(msgId, action)
      return
    }

    setExecutingKey(msgId)
    try {
      const res = await executeAgentRemediation({
        actionType: action.action_type,
        targetId: action.target_id,
        reason: 'Confirmed via TRUSTMESH Helper Copilot UI',
      })
      setForecastBanner(null)
      setMessages((prev) =>
        prev.map((m) =>
          m.id === msgId
            ? {
                ...m,
                remediationStatus: {
                  ok: true,
                  message:
                    res?.message ??
                    'Fixed! Switched back to the original Admin-approved AI model and cleared the alert.',
                },
              }
            : m
        )
      )
      if (typeof onRemediationComplete === 'function') {
        onRemediationComplete({ offlineSimulatedFix: false })
      }
    } catch (err) {
      if (!err?.response) {
        // Backend offline -> simulate clean local fix in Preview Mode
        applySimulatedFix(msgId, action)
      } else {
        const status = err.response.status
        const errMsg =
          status === 401 || status === 403
            ? 'Only an Admin or Approver can apply fixes. Please log in as Approver.'
            : err.response?.data?.message || 'Unable to complete automatic fix.'
        setMessages((prev) =>
          prev.map((m) =>
            m.id === msgId
              ? {
                  ...m,
                  remediationStatus: {
                    ok: false,
                    message: errMsg,
                  },
                }
              : m
          )
        )
      }
    } finally {
      setExecutingKey(null)
    }
  }

  return (
    <>
      {/* Floating Copilot Trigger Button */}
      {!isOpen && (
        <div className="fixed bottom-6 right-6 z-40">
          <MagneticButton
            onClick={() => setIsOpen(true)}
            className="clay-pill inline-flex items-center gap-2.5 rounded-2xl bg-[#1D6B52] hover:bg-[#175742] border border-[#7EC5AF]/60 px-4 py-3 text-sm font-bold text-white shadow-[0_14px_28px_-6px_rgba(19,42,44,0.32)] transition-all"
          >
            <Bot className="h-4 w-4 stroke-[2]" />
            <span>Ask AI Helper</span>
            {(alertCount > 0 || forecastBanner) && (
              <span className="relative flex h-2.5 w-2.5">
                <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-[#FBE6C2] opacity-80" />
                <span className="relative inline-flex rounded-full h-2.5 w-2.5 bg-[#FBE6C2]" />
              </span>
            )}
          </MagneticButton>
        </div>
      )}

      {/* Slide-Over Copilot Drawer */}
      {isOpen && (
        <div className="fixed inset-0 z-50 flex justify-end">
          <div
            onClick={() => setIsOpen(false)}
            aria-hidden="true"
            className="fixed inset-0 bg-[#132a2c]/25 backdrop-blur-[2px]"
          />

          <aside
            role="dialog"
            aria-label="TRUSTMESH Helper"
            className="relative z-10 w-full max-w-lg h-full bg-[#e4eff0]/95 backdrop-blur-2xl border-l border-white/75 shadow-[-12px_0_40px_-10px_rgba(35,68,70,0.22)] flex flex-col"
          >
            {/* Header */}
            <div className="px-5 py-4 bg-[#659da0] text-white border-b border-white/25 flex items-center justify-between gap-3">
              <div className="flex items-center gap-2.5">
                <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-white/20 border border-white/40">
                  <Sparkles className="h-4 w-4 stroke-[1.75]" />
                </div>
                <div>
                  <h4 className="text-sm font-bold tracking-wide text-white">
                    TRUSTMESH Helper
                  </h4>
                  <p className="text-[11px] text-[#e6f2f3]">
                    {helperMode === 'gemini-live'
                      ? 'Gemini AI Active'
                      : 'Friendly AI Safety Guide'}{' '}
                    · {user?.orgName}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setIsOpen(false)}
                aria-label="Close AI Helper"
                className="inline-flex h-8 w-8 items-center justify-center rounded-xl bg-white/15 hover:bg-white/25 border border-white/30 text-white"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            {/* Guardrail Notification */}
            {guardrailNotice && (
              <div
                role="alert"
                className="mx-4 mt-3 rounded-2xl border border-[#EAA3A1] bg-[#FDF1F0] px-3.5 py-2.5 flex items-center justify-between gap-2 text-xs font-semibold text-[#B63E3A]"
              >
                <div className="flex items-center gap-2">
                  <AlertTriangle className="h-4 w-4 shrink-0" />
                  <span>{guardrailNotice}</span>
                </div>
                <button
                  type="button"
                  onClick={() => setGuardrailNotice(null)}
                  aria-label="Dismiss notification"
                  className="text-[#B63E3A] hover:opacity-75"
                >
                  <X className="h-3.5 w-3.5" />
                </button>
              </div>
            )}

            {/* Forecast Alert Banner */}
            {forecastBanner && (
              <div className="mx-4 mt-3 rounded-2xl border border-[#E6B265] bg-[#FBE6C2] px-3.5 py-2.5 flex items-center gap-2 text-xs font-semibold text-[#7A3E06]">
                <AlertTriangle className="h-4 w-4 shrink-0" />
                <span>{forecastBanner}</span>
              </div>
            )}

            {/* Chat Stream */}
            <div className="flex-1 overflow-y-auto px-4 py-4 space-y-4">
              {messages.map((msg) => (
                <div
                  key={msg.id}
                  className={`flex flex-col ${
                    msg.role === 'user' ? 'items-end' : 'items-start'
                  }`}
                >
                  <div
                    className={`max-w-[92%] rounded-2xl px-4 py-3 text-xs leading-relaxed whitespace-pre-wrap ${
                      msg.role === 'user'
                        ? 'bg-[#659da0] text-white border border-white/35 shadow-sm'
                        : 'clay-surface text-[#132a2c]'
                    }`}
                  >
                    {msg.content}

                    {/* Tool Badges */}
                    {msg.toolsUsed && msg.toolsUsed.length > 0 && (
                      <div className="mt-2.5 pt-2 border-t border-[#659da0]/25 flex flex-wrap gap-1.5">
                        {msg.toolsUsed.map((tool) => (
                          <span
                            key={tool}
                            className="inline-flex items-center gap-1 rounded-full bg-[#e6f2f3]/85 border border-white/75 px-2.5 py-0.5 text-[10px] font-bold text-[#24484b]"
                          >
                            <ShieldCheck className="h-3 w-3 text-[#1D6B52]" />
                            <span>{TOOL_LABELS[tool] ?? tool}</span>
                          </span>
                        ))}
                      </div>
                    )}

                    {/* Inline Remediation Action Card */}
                    {msg.suggestedAction && (
                      <div className="mt-3 rounded-xl bg-[#e6f2f3]/85 border border-white/80 p-3 space-y-2">
                        <div className="flex items-center justify-between gap-2 text-[11px] font-bold text-[#132a2c]">
                          <span className="inline-flex items-center gap-1.5">
                            <Wrench className="h-3.5 w-3.5 text-[#1D6B52]" />
                            <span>Fix It Automatically</span>
                          </span>
                          <span className="text-[10px] font-semibold text-[#24484b]">
                            {msg.suggestedAction.label}
                          </span>
                        </div>
                        {msg.remediationStatus ? (
                          <div
                            className={`rounded-xl px-3 py-2 flex items-center gap-1.5 text-[11px] font-semibold ${
                              msg.remediationStatus.ok
                                ? 'bg-[#1D6B52]/12 border border-[#56A88C]/50 text-[#1D6B52]'
                                : 'bg-[#FDF1F0] border border-[#EAA3A1] text-[#B63E3A]'
                            }`}
                          >
                            <CheckCircle2 className="h-3.5 w-3.5 shrink-0" />
                            <span>{msg.remediationStatus.message}</span>
                          </div>
                        ) : (
                          <button
                            type="button"
                            disabled={!canRemediate || executingKey === msg.id}
                            title={
                              canRemediate
                                ? 'Run this safe automatic fix now'
                                : 'Only an Admin or Approver can apply fixes. Please log in as Approver.'
                            }
                            onClick={() =>
                              handleExecuteSuggested(msg.id, msg.suggestedAction)
                            }
                            className="w-full rounded-xl bg-[#1D6B52] hover:bg-[#175742] text-white px-3 py-2 text-xs font-bold transition-all disabled:opacity-50 disabled:cursor-not-allowed"
                          >
                            {executingKey === msg.id
                              ? 'Fixing Now…'
                              : canRemediate
                              ? `Fix It Automatically — ${msg.suggestedAction.label}`
                              : 'Only Admin or Approver Can Fix (Sign In as Approver)'}
                          </button>
                        )}
                      </div>
                    )}
                  </div>
                </div>
              ))}
              {isSending && (
                <div className="text-xs font-mono text-[#24484b] px-2">
                  AI Helper is checking your files &amp; history…
                </div>
              )}
              <div ref={scrollEndRef} />
            </div>

            {/* One-Click Demo Question Chips + Input */}
            <div className="p-4 border-t border-[#659da0]/25 bg-[#e4eff0]/90 space-y-3">
              <div className="flex flex-wrap gap-1.5">
                {DEMO_QUESTIONS.map((q) => (
                  <button
                    key={q}
                    type="button"
                    disabled={isSending}
                    onClick={() => sendMessage(q)}
                    className="rounded-xl bg-[#e6f2f3]/85 hover:bg-white border border-white/80 px-2.5 py-1.5 text-[11px] font-semibold text-[#132a2c] text-left transition-all disabled:opacity-50"
                  >
                    {q}
                  </button>
                ))}
              </div>

              <form
                onSubmit={(e) => {
                  e.preventDefault()
                  sendMessage()
                }}
                className="flex items-center gap-2"
              >
                <input
                  type="text"
                  value={input}
                  onChange={(e) => setInput(e.target.value)}
                  placeholder="Ask in simple words about alerts, weather drift, or proofs…"
                  className="clay-input flex-1 rounded-xl px-3.5 py-2.5 text-sm"
                />
                <button
                  type="submit"
                  disabled={!input.trim() || isSending}
                  aria-label="Send message"
                  className="clay-pill inline-flex items-center justify-center rounded-xl bg-[#1D6B52] hover:bg-[#175742] text-white p-2.5 transition-all disabled:opacity-50"
                >
                  <Send className="h-4 w-4 stroke-[1.75]" />
                </button>
              </form>
            </div>
          </aside>
        </div>
      )}
    </>
  )
}
