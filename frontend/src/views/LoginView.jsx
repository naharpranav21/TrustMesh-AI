import { useState } from 'react'
import { Building2, KeyRound, Lock, Mail, Shield, Sparkles, User } from 'lucide-react'
import { useAuth } from '../context/useAuth'
import { MagneticButton } from '@/components/core/magnetic'
import StatusBadge from '../components/StatusBadge'

const DEMO_PRESETS = [
  {
    id: 'aero-approver',
    label: 'AeroVision (Approver)',
    org: 'AeroVision Defense',
    role: 'SECURITY_APPROVER',
    email: 'approver@aerovision.ai',
    password: 'Password123!',
  },
  {
    id: 'aero-engineer',
    label: 'AeroVision (ML Engineer)',
    org: 'AeroVision Defense',
    role: 'ML_ENGINEER',
    email: 'engineer@aerovision.ai',
    password: 'Password123!',
  },
  {
    id: 'medscan-admin',
    label: 'MedScan (Admin)',
    org: 'MedScan Diagnostics',
    role: 'ORG_ADMIN',
    email: 'admin@medscan.io',
    password: 'Password123!',
  },
]

export default function LoginView() {
  const { login, registerCompany } = useAuth()
  const [mode, setMode] = useState('login')
  const [email, setEmail] = useState('approver@aerovision.ai')
  const [password, setPassword] = useState('Password123!')
  const [companyName, setCompanyName] = useState('')
  const [fullName, setFullName] = useState('')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')

  const handleSubmit = async (e) => {
    e.preventDefault()
    setErrorMessage('')
    setIsSubmitting(true)
    try {
      if (mode === 'login') {
        await login(email, password)
      } else {
        await registerCompany({
          companyName,
          fullName,
          email,
          password,
        })
      }
    } catch (err) {
      const apiMsg =
        err?.response?.data?.message ||
        (mode === 'login'
          ? 'Invalid credentials or backend unavailable.'
          : 'Unable to register organization. Check your inputs.')
      setErrorMessage(apiMsg)
    } finally {
      setIsSubmitting(false)
    }
  }

  const handleDemoLogin = async (preset) => {
    setErrorMessage('')
    setMode('login')
    setEmail(preset.email)
    setPassword(preset.password)
    setIsSubmitting(true)
    try {
      await login(preset.email, preset.password)
    } catch {
      setErrorMessage(`Demo sign-in failed for ${preset.email}`)
    } finally {
      setIsSubmitting(false)
    }
  }

  return (
    <div className="min-h-screen bg-[#e4eff0] text-[#132a2c] flex items-center justify-center px-4 py-10">
      <div className="w-full max-w-4xl grid grid-cols-1 lg:grid-cols-[1fr_1.15fr] gap-6 items-stretch">
        {/* Left Brand & Multi-Tenant Overview Rail */}
        <div className="rounded-2xl bg-[#659da0] border border-white/35 shadow-[0_14px_32px_-8px_rgba(35,68,70,0.28)] p-7 flex flex-col justify-between text-white">
          <div className="space-y-6">
            <div className="flex items-center gap-3">
              <div className="flex h-10 w-10 items-center justify-center rounded-2xl bg-white/20 border border-white/40 text-white">
                <Shield className="h-5 w-5 stroke-[1.75]" />
              </div>
              <div>
                <p className="text-sm font-bold tracking-[0.18em] uppercase">
                  TRUSTMESH AI
                </p>
                <p className="text-xs text-[#e6f2f3]">
                  Simple AI Safety &amp; File Checker
                </p>
              </div>
            </div>

            <div className="space-y-3">
              <h2 className="text-2xl font-bold tracking-tight leading-snug text-white">
                Keep Every Company&apos;s Photos &amp; AI Models Separate and Safe
              </h2>
              <p className="text-sm text-[#e6f2f3] leading-relaxed">
                Each company gets its own private workspace with its own admin key, original training photos, and live safety alerts.
              </p>
            </div>
          </div>

          <div className="mt-8 space-y-3">
            <div className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-[#e6f2f3]">
              <Sparkles className="h-3.5 w-3.5" />
              <span>Quick Demo Login</span>
            </div>
            <div className="space-y-2">
              {DEMO_PRESETS.map((preset) => (
                <button
                  key={preset.id}
                  type="button"
                  disabled={isSubmitting}
                  onClick={() => handleDemoLogin(preset)}
                  className="w-full flex items-center justify-between gap-2 rounded-2xl bg-white/18 hover:bg-white/28 border border-white/35 px-3.5 py-2.5 text-left transition-all disabled:opacity-50"
                >
                  <div className="min-w-0">
                    <p className="text-xs font-bold text-white truncate">
                      {preset.label}
                    </p>
                    <p className="text-[11px] font-mono text-[#e6f2f3] truncate">
                      {preset.email}
                    </p>
                  </div>
                  <StatusBadge status={preset.role} />
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* Right Glass-Clay Sign In / Register Card */}
        <div className="clay-surface rounded-2xl p-7 flex flex-col justify-between">
          <div>
            {/* Mode Toggle Tabs */}
            <div className="grid grid-cols-2 gap-2 rounded-2xl bg-[#e6f2f3]/65 border border-white/60 p-1.5 mb-6">
              <button
                type="button"
                onClick={() => {
                  setMode('login')
                  setErrorMessage('')
                }}
                className={`rounded-xl py-2 text-sm font-bold transition-all ${
                  mode === 'login'
                    ? 'clay-button text-[#132a2c]'
                    : 'text-[#24484b] hover:text-[#132a2c]'
                }`}
              >
                Sign In
              </button>
              <button
                type="button"
                onClick={() => {
                  setMode('register')
                  setEmail('')
                  setPassword('')
                  setErrorMessage('')
                }}
                className={`rounded-xl py-2 text-sm font-bold transition-all ${
                  mode === 'register'
                    ? 'clay-button text-[#132a2c]'
                    : 'text-[#24484b] hover:text-[#132a2c]'
                }`}
              >
                Register Organization
              </button>
            </div>

            <div className="mb-5">
              <h3 className="text-xl font-bold text-[#132a2c]">
                {mode === 'login'
                  ? 'Sign in to your workspace'
                  : 'Create a new tenant organization'}
              </h3>
              <p className="mt-1 text-sm text-[#24484b]">
                {mode === 'login'
                  ? 'Enter your company email or choose a quick demo persona.'
                  : 'Generates a dedicated RSA-2048 keypair and ORG_ADMIN account.'}
              </p>
            </div>

            <form onSubmit={handleSubmit} className="space-y-4">
              {mode === 'register' && (
                <>
                  <label className="block space-y-1.5">
                    <span className="text-xs font-semibold text-[#24484b]">
                      Organization Name
                    </span>
                    <div className="relative">
                      <Building2 className="h-4 w-4 text-[#24484b] absolute left-3.5 top-1/2 -translate-y-1/2" />
                      <input
                        type="text"
                        required
                        value={companyName}
                        onChange={(e) => setCompanyName(e.target.value)}
                        placeholder="e.g. Quantum BioLabs"
                        className="clay-input w-full rounded-xl pl-10 pr-3 py-2.5 text-sm"
                      />
                    </div>
                  </label>

                  <label className="block space-y-1.5">
                    <span className="text-xs font-semibold text-[#24484b]">
                      Admin Full Name
                    </span>
                    <div className="relative">
                      <User className="h-4 w-4 text-[#24484b] absolute left-3.5 top-1/2 -translate-y-1/2" />
                      <input
                        type="text"
                        required
                        value={fullName}
                        onChange={(e) => setFullName(e.target.value)}
                        placeholder="e.g. Dr. Kai Mercer"
                        className="clay-input w-full rounded-xl pl-10 pr-3 py-2.5 text-sm"
                      />
                    </div>
                  </label>
                </>
              )}

              <label className="block space-y-1.5">
                <span className="text-xs font-semibold text-[#24484b]">
                  Work Email
                </span>
                <div className="relative">
                  <Mail className="h-4 w-4 text-[#24484b] absolute left-3.5 top-1/2 -translate-y-1/2" />
                  <input
                    type="email"
                    required
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="name@company.ai"
                    className="clay-input w-full rounded-xl pl-10 pr-3 py-2.5 text-sm"
                  />
                </div>
              </label>

              <label className="block space-y-1.5">
                <span className="text-xs font-semibold text-[#24484b]">
                  Password
                </span>
                <div className="relative">
                  <Lock className="h-4 w-4 text-[#24484b] absolute left-3.5 top-1/2 -translate-y-1/2" />
                  <input
                    type="password"
                    required
                    minLength={8}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="Minimum 8 characters"
                    className="clay-input w-full rounded-xl pl-10 pr-3 py-2.5 text-sm"
                  />
                </div>
              </label>

              {errorMessage && (
                <div className="rounded-xl border border-[#EAA3A1] bg-[#FDF1F0] px-3.5 py-2.5 text-xs font-semibold text-[#B63E3A]">
                  {errorMessage}
                </div>
              )}

              <MagneticButton
                type="submit"
                disabled={isSubmitting}
                wrapperClassName="w-full pt-1"
                innerClassName="w-full flex items-center justify-center gap-2"
                className="clay-pill w-full inline-flex items-center justify-center rounded-2xl bg-[#1D6B52] hover:bg-[#175742] border border-[#56A88C]/50 px-5 py-3 text-sm font-bold text-white transition-all disabled:opacity-50"
              >
                <KeyRound className="h-4 w-4 stroke-[1.75]" />
                <span>
                  {isSubmitting
                    ? 'Authenticating…'
                    : mode === 'login'
                    ? 'Sign In'
                    : 'Create Organization & Sign In'}
                </span>
              </MagneticButton>
            </form>
          </div>

          <p className="mt-6 text-xs text-[#24484b] text-center font-mono">
            Demo password: <span className="font-bold text-[#132a2c]">Password123!</span>
          </p>
        </div>
      </div>
    </div>
  )
}
