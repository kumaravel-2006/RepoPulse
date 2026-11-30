import { useEffect, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { useAuth } from '../hooks/useAuth'
import { useTheme } from '../hooks/useTheme'
import { getGitHubLoginUrl, getHealth } from '../services/api'
import {
  AlertIcon,
  BrandIcon,
  DashboardIcon,
  FlameIcon,
  GitCommitIcon,
  GitPullIcon,
  HistoryIcon,
  MenuIcon,
  MoonIcon,
  NetworkIcon,
  RepoIcon,
  SunIcon,
} from '../components/Icons'

const TAB_ICONS = {
  overview: DashboardIcon,
  smells: AlertIcon,
  architecture: NetworkIcon,
  'git-insights': FlameIcon,
  commits: GitCommitIcon,
  'pull-requests': GitPullIcon,
  history: HistoryIcon,
}

export default function AppLayout({ children, repoContext = null, topActions = null }) {
  const { user, logout } = useAuth()
  const { theme, setTheme } = useTheme()
  const location = useLocation()
  const [health, setHealth] = useState(null)
  const [mobileNavOpen, setMobileNavOpen] = useState(false)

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

  const isRoot = location.pathname === '/'
  const initials = (user?.username || 'RP').slice(0, 2).toUpperCase()

  return (
    <div className="app-layout">
      <div
        className={`sidebar-backdrop ${mobileNavOpen ? 'open' : ''}`}
        onClick={() => setMobileNavOpen(false)}
      />

      <aside className={`sidebar ${mobileNavOpen ? 'open' : ''}`}>
        <div className="sidebar-header">
          <Link to="/" className="brand" onClick={() => setMobileNavOpen(false)}>
            <span className="brand-mark">
              <BrandIcon size={15} />
            </span>
            <span>RepoPulse</span>
          </Link>
        </div>

        <nav className="sidebar-nav" aria-label="Primary Navigation">
          <div className="sidebar-group">
            <div className="sidebar-section-label">Overview</div>
            <Link
              to="/"
              className={`sidebar-link ${isRoot && !repoContext ? 'active' : ''}`}
              onClick={() => setMobileNavOpen(false)}
            >
              <span className="sidebar-link-main">
                <DashboardIcon size={16} />
                <span>Dashboard</span>
              </span>
            </Link>
            <Link
              to="/"
              className="sidebar-link"
              onClick={() => setMobileNavOpen(false)}
            >
              <span className="sidebar-link-main">
                <RepoIcon size={16} />
                <span>Repositories</span>
              </span>
            </Link>
          </div>

          {repoContext && (
            <div className="sidebar-group">
              <div className="sidebar-section-label">Repository</div>
              {repoContext.tabs.map((tab) => {
                const Icon = TAB_ICONS[tab.id] || DashboardIcon
                const count = repoContext.counts?.[tab.id]
                const isActive = repoContext.activeTab === tab.id
                return (
                  <button
                    key={tab.id}
                    type="button"
                    className={`sidebar-link ${isActive ? 'active' : ''}`}
                    onClick={() => {
                      repoContext.onSelectTab(tab.id)
                      setMobileNavOpen(false)
                    }}
                  >
                    <span className="sidebar-link-main">
                      <Icon size={16} />
                      <span>{tab.shortLabel || tab.label}</span>
                    </span>
                    {typeof count === 'number' && (
                      <span className="sidebar-count">{count}</span>
                    )}
                  </button>
                )
              })}
            </div>
          )}

          <div className="sidebar-group">
            <div className="sidebar-section-label">Account</div>
            {user ? (
              <>
                <a href={getGitHubLoginUrl()} className="sidebar-link">
                  <span className="sidebar-link-main">
                    <GitPullIcon size={16} />
                    <span>Reconnect GitHub</span>
                  </span>
                </a>
                <button type="button" onClick={logout} className="sidebar-link">
                  <span className="sidebar-link-main">
                    <HistoryIcon size={16} />
                    <span>Switch Account</span>
                  </span>
                </button>
              </>
            ) : (
              <Link to="/login" className="sidebar-link">
                <span className="sidebar-link-main">
                  <RepoIcon size={16} />
                  <span>Connect GitHub</span>
                </span>
              </Link>
            )}
          </div>
        </nav>

        <div className="sidebar-footer">
          <div className="theme-toggle" role="group" aria-label="Color theme">
            <button
              type="button"
              className={`theme-toggle-btn ${theme === 'light' ? 'active' : ''}`}
              onClick={() => setTheme('light')}
            >
              <SunIcon size={13} />
              <span>Light</span>
            </button>
            <button
              type="button"
              className={`theme-toggle-btn ${theme === 'dark' ? 'active' : ''}`}
              onClick={() => setTheme('dark')}
            >
              <MoonIcon size={13} />
              <span>Dark</span>
            </button>
          </div>

          {user && (
            <div className="sidebar-user-card">
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.55rem', minWidth: 0 }}>
                <span className="sidebar-avatar">{initials}</span>
                <div style={{ minWidth: 0 }}>
                  <div
                    style={{
                      fontSize: '0.82rem',
                      fontWeight: 500,
                      color: 'var(--text-primary)',
                      overflow: 'hidden',
                      textOverflow: 'ellipsis',
                      whiteSpace: 'nowrap',
                    }}
                  >
                    @{user.username}
                  </div>
                  <div style={{ fontSize: '0.7rem', color: 'var(--text-muted)' }}>
                    {user.githubConnected ? 'GitHub connected' : 'Session active'}
                  </div>
                </div>
              </div>
              <span
                className="status-dot"
                title={`Backend API: ${health || 'Checking'}`}
                style={{ color: health === 'UP' ? 'var(--risk-low)' : 'var(--risk-high)' }}
              />
            </div>
          )}
        </div>
      </aside>

      <div className="workspace-main">
        <header className="workspace-topbar">
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', minWidth: 0 }}>
            <button
              type="button"
              className="btn btn-secondary btn-sm mobile-menu-btn"
              onClick={() => setMobileNavOpen(true)}
              aria-label="Open menu"
            >
              <MenuIcon size={16} />
            </button>
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', minWidth: 0 }}>
              {repoContext ? (
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.45rem', fontSize: '0.84rem', minWidth: 0 }}>
                  <Link to="/" style={{ color: 'var(--text-secondary)' }}>
                    Repositories
                  </Link>
                  <span style={{ color: 'var(--text-muted)' }}>/</span>
                  <span
                    className="mono"
                    style={{
                      color: 'var(--text-primary)',
                      fontWeight: 500,
                      overflow: 'hidden',
                      textOverflow: 'ellipsis',
                      whiteSpace: 'nowrap',
                    }}
                  >
                    {repoContext.fullName}
                  </span>
                </div>
              ) : (
                <span style={{ fontSize: '0.84rem', color: 'var(--text-secondary)', fontWeight: 500 }}>
                  Workspace Overview
                </span>
              )}
            </div>
          </div>

          <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem', flexWrap: 'wrap' }}>
            {topActions}
            <span
              className={`badge ${health === 'UP' ? 'badge-low' : health === 'DOWN' ? 'badge-high' : 'badge-neutral'}`}
              title="Backend API Status"
            >
              <span className="status-dot" />
              {health === 'UP' ? 'Engine active' : health === 'DOWN' ? 'Engine offline' : 'Checking API'}
            </span>
          </div>
        </header>

        <main className="main-container">{children}</main>
      </div>
    </div>
  )
}
