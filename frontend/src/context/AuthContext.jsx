import { useCallback, useEffect, useState } from 'react'
import trustmeshApi, {
  getStoredToken,
  setStoredToken,
  setUnauthorizedHandler,
} from '../api/trustmeshApi'
import { AuthContext } from './useAuth'

const USER_STORAGE_KEY = 'trustmesh_user'

const OFFLINE_DEMO_ACCOUNTS = {
  'admin@aerovision.ai': {
    id: 1,
    orgId: 1,
    orgName: 'AeroVision Defense',
    orgSlug: 'aerovision-defense',
    fullName: 'Aarav Sharma',
    email: 'admin@aerovision.ai',
    role: 'ORG_ADMIN',
  },
  'engineer@aerovision.ai': {
    id: 2,
    orgId: 1,
    orgName: 'AeroVision Defense',
    orgSlug: 'aerovision-defense',
    fullName: 'Maya Chen',
    email: 'engineer@aerovision.ai',
    role: 'ML_ENGINEER',
  },
  'approver@aerovision.ai': {
    id: 3,
    orgId: 1,
    orgName: 'AeroVision Defense',
    orgSlug: 'aerovision-defense',
    fullName: 'Rohan Patel',
    email: 'approver@aerovision.ai',
    role: 'SECURITY_APPROVER',
  },
  'admin@medscan.io': {
    id: 4,
    orgId: 2,
    orgName: 'MedScan Diagnostics',
    orgSlug: 'medscan-diagnostics',
    fullName: 'Dr. Elena Vance',
    email: 'admin@medscan.io',
    role: 'ORG_ADMIN',
  },
  'approver@medscan.io': {
    id: 5,
    orgId: 2,
    orgName: 'MedScan Diagnostics',
    orgSlug: 'medscan-diagnostics',
    fullName: 'Marcus Reid',
    email: 'approver@medscan.io',
    role: 'SECURITY_APPROVER',
  },
}

function readStoredUser() {
  try {
    const raw = localStorage.getItem(USER_STORAGE_KEY)
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

function writeStoredUser(user) {
  try {
    if (user) {
      localStorage.setItem(USER_STORAGE_KEY, JSON.stringify(user))
    } else {
      localStorage.removeItem(USER_STORAGE_KEY)
    }
  } catch {
    // Ignore storage errors
  }
}

export function AuthProvider({ children }) {
  const [token, setToken] = useState(() => getStoredToken())
  const [user, setUser] = useState(() => readStoredUser())
  const [isOfflineDemo, setIsOfflineDemo] = useState(false)

  const logout = useCallback(() => {
    setStoredToken(null)
    writeStoredUser(null)
    setToken(null)
    setUser(null)
    setIsOfflineDemo(false)
  }, [])

  useEffect(() => {
    setUnauthorizedHandler(() => {
      logout()
    })
  }, [logout])

  const persistSession = useCallback((nextToken, nextUser, offline = false) => {
    setStoredToken(nextToken)
    writeStoredUser(nextUser)
    setToken(nextToken)
    setUser(nextUser)
    setIsOfflineDemo(offline)
  }, [])

  const login = useCallback(
    async (email, password) => {
      const normalizedEmail = String(email ?? '').trim().toLowerCase()
      try {
        const res = await trustmeshApi.auth.login({
          email: normalizedEmail,
          password,
        })
        persistSession(res.token, res.user, false)
        return res.user
      } catch (err) {
        const isNetworkDown = !err?.response
        const demoAccount = OFFLINE_DEMO_ACCOUNTS[normalizedEmail]
        if (isNetworkDown && demoAccount && password === 'Password123!') {
          persistSession(`offline-demo-${demoAccount.orgSlug}`, demoAccount, true)
          return demoAccount
        }
        throw err
      }
    },
    [persistSession]
  )

  const registerCompany = useCallback(
    async (payload) => {
      try {
        const res = await trustmeshApi.auth.registerCompany(payload)
        persistSession(res.token, res.user, false)
        return res.user
      } catch (err) {
        const isNetworkDown = !err?.response
        if (isNetworkDown) {
          const slug = String(payload.companyName || 'custom-org')
            .toLowerCase()
            .replace(/[^a-z0-9]+/g, '-')
          const offlineUser = {
            id: Date.now(),
            orgId: Date.now(),
            orgName: payload.companyName,
            orgSlug: slug,
            fullName: payload.fullName,
            email: payload.email,
            role: 'ORG_ADMIN',
          }
          persistSession(`offline-demo-${slug}`, offlineUser, true)
          return offlineUser
        }
        throw err
      }
    },
    [persistSession]
  )

  const value = {
    user,
    token,
    isAuthenticated: Boolean(token && user),
    isOfflineDemo,
    login,
    registerCompany,
    logout,
  }

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
