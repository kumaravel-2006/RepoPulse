import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useAuth } from '../hooks/useAuth'
import { getGitHubLoginUrl, getHealth } from '../services/api'

export default function AppLayout({ children }) {
  const { user, logout } = useAuth()
  const [health, setHealth] = useState(null)

  useEffect(() => {
    let active = true
    getHealth()
      .then((res) => {
        if (active) setHealth(res?.status || 'UP')
      })
      .catch(() => {
        if (active) setHealth('DOWN')
      })
    return () => {
      active = false
    }
  }, [])

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="topbar-inner">
          <Link to="/" className="brand">
            <span className="brand-mark">RP</span>
            <span>RepoPulse</span>
          </Link>

          <div className="topbar-right">
            <span
              className={`badge ${health === 'UP' ? 'badge-low' : 'badge-neutral'}`}
              title="Spring Boot Backend Status"
            >
              Backend: {health || '...'}
            </span>

            {user ? (
              <>
                <span className="badge badge-neutral">
                  @{user.username}
                </span>
                <a href={getGitHubLoginUrl()} className="btn btn-secondary btn-sm">
                  Reconnect GitHub
                </a>
                <button type="button" onClick={logout} className="btn btn-secondary btn-sm">
                  Switch Account
                </button>
              </>
            ) : (
              <Link to="/login" className="btn btn-primary btn-sm">
                Connect GitHub
              </Link>
            )}
          </div>
        </div>
      </header>

      <main className="main-container">{children}</main>
    </div>
  )
}
