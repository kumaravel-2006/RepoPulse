import { useCallback, useEffect, useState } from 'react'
import { getCurrentUser, logoutSession } from '../services/api'
import { AuthContext } from './useAuth'

const LEGACY_STORAGE_KEY = 'repopulse_user_id'

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null)
  const [loading, setLoading] = useState(true)

  const refreshUser = useCallback(async () => {
    setLoading(true)
    try {
      const me = await getCurrentUser()
      setUser(me)
      return me
    } catch {
      setUser(null)
      return null
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    let active = true
    try {
      localStorage.removeItem(LEGACY_STORAGE_KEY)
    } catch {
      // ignore storage errors
    }

    const params = new URLSearchParams(window.location.search)
    if (params.has('auth') || params.has('userId') || params.has('username') || params.has('reposSaved')) {
      params.delete('auth')
      params.delete('userId')
      params.delete('username')
      params.delete('reposSaved')
      const remaining = params.toString()
      const cleanUrl = window.location.pathname + (remaining ? `?${remaining}` : '')
      window.history.replaceState({}, '', cleanUrl)
    }

    getCurrentUser()
      .then((me) => {
        if (!active) return
        setUser(me)
      })
      .catch(() => {
        if (active) setUser(null)
      })
      .finally(() => {
        if (active) setLoading(false)
      })

    return () => {
      active = false
    }
  }, [])

  const logout = useCallback(async () => {
    try {
      await logoutSession()
    } catch {
      // ignore logout network errors
    }
    setUser(null)
  }, [])

  return (
    <AuthContext.Provider value={{ user, loading, refreshUser, logout }}>
      {children}
    </AuthContext.Provider>
  )
}
