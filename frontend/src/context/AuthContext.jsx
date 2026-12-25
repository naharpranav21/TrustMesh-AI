import { useCallback, useEffect, useState } from 'react'
import trustmeshApi, {
  getStoredToken,
  setStoredToken,
  setUnauthorizedHandler,
} from '../api/trustmeshApi'
import { AuthContext } from './useAuth'

const USER_STORAGE_KEY = 'trustmesh_user'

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

  const logout = useCallback(() => {
    setStoredToken(null)
    writeStoredUser(null)
    setToken(null)
    setUser(null)
  }, [])

  useEffect(() => {
    setUnauthorizedHandler(() => {
      logout()
    })
  }, [logout])

  const persistSession = useCallback((nextToken, nextUser) => {
    setStoredToken(nextToken)
    writeStoredUser(nextUser)
    setToken(nextToken)
    setUser(nextUser)
  }, [])

  const login = useCallback(
    async (email, password) => {
      const normalizedEmail = String(email ?? '').trim().toLowerCase()
      const res = await trustmeshApi.auth.login({
        email: normalizedEmail,
        password,
      })
      persistSession(res.token, res.user)
      return res.user
    },
    [persistSession]
  )

  const registerCompany = useCallback(
    async (payload) => {
      const res = await trustmeshApi.auth.registerCompany(payload)
      persistSession(res.token, res.user)
      return res.user
    },
    [persistSession]
  )

  const value = {
    user,
    token,
    isAuthenticated: Boolean(token && user),
    login,
    registerCompany,
    logout,
  }

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
