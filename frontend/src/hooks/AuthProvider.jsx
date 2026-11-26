import { useCallback, useEffect, useState } from 'react'
import { getCurrentUser } from '../services/api'
import { AuthContext } from './useAuth'

const STORAGE_KEY = 'repopulse_user_id'

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null)
  const [loading, setLoading] = useState(true)

  const refreshUser = useCallback(async (explicitUserId) => {
    setLoading(true)
    try {
      const storedId = explicitUserId || localStorage.getItem(STORAGE_KEY)
      const me = await getCurrentUser(storedId ? Number(storedId) : undefined)
      setUser(me)
      if (me?.id) {
        localStorage.setItem(STORAGE_KEY, String(me.id))
      }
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
    const params = new URLSearchParams(window.location.search)
    const authParam = params.get('auth')
    const userIdParam = params.get('userId')

    if (authParam === 'success' && userIdParam) {
      localStorage.setItem(STORAGE_KEY, userIdParam)
      params.delete('auth')
      params.delete('userId')
      params.delete('username')
      params.delete('reposSaved')
      const remaining = params.toString()
      const cleanUrl = window.location.pathname + (remaining ? `?${remaining}` : '')
      window.history.replaceState({}, '', cleanUrl)
    }

    const targetId = userIdParam || localStorage.getItem(STORAGE_KEY)
    getCurrentUser(targetId ? Number(targetId) : undefined)
      .then((me) => {
        if (!active) return
        setUser(me)
        if (me?.id) {
          localStorage.setItem(STORAGE_KEY, String(me.id))
        }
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

  const logout = useCallback(() => {
    localStorage.removeItem(STORAGE_KEY)
    setUser(null)
  }, [])

  return (
    <AuthContext.Provider value={{ user, loading, refreshUser, logout }}>
      {children}
    </AuthContext.Provider>
  )
}
