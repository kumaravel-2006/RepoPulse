import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useAuth } from '../hooks/useAuth'
import { useTheme } from '../hooks/useTheme'
import { getGitHubLoginUrl, getHealth } from '../services/api'
import { BrandIcon, GitHubIcon, MoonIcon, SunIcon } from '../components/Icons'

export default function LoginPage() {
  const { user, refreshUser, loading } = useAuth()
  const { theme, setTheme } = useTheme()
  const navigate = useNavigate()
  const [backendStatus, setBackendStatus] = useState('Checking')
  const [checkingExisting, setCheckingExisting] = useState(false)

  useEffect(() => {
    if (!loading && user) {
      navigate('/', { replace: true })
    }
  }, [user, loading, navigate])

  useEffect(() => {
    getHealth()
      .then((res) => setBackendStatus(res?.status || 'UP'))
      .catch(() => setBackendStatus('Offline'))
  }, [])

  const handleCheckConnected = async () => {
    setCheckingExisting(true)
    const found = await refreshUser()
    setCheckingExisting(false)
    if (found) {
      navigate('/')
    }
  }

  return (
    <div className="auth-page">
      <header className="auth-topbar">
        <div className="brand">
          <span className="brand-mark">
            <BrandIcon size={15} />
          </span>
          <span>RepoPulse</span>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
          <span className={`badge ${backendStatus === 'UP' ? 'badge-low' : backendStatus === 'Offline' ? 'badge-high' : 'badge-neutral'}`}>
            <span className="status-dot" />
            {backendStatus === 'UP' ? 'Protection & API active' : `API: ${backendStatus}`}
          </span>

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
        </div>
      </header>

      <main className="auth-body">
        <div className="auth-grid">
          <section className="auth-card">
            <div>
              <div style={{ fontSize: '0.78rem', fontWeight: 500, color: 'var(--accent-text)', marginBottom: '0.45rem' }}>
                Repository Health &amp; Risk Workspace
              </div>
              <h1 style={{ margin: '0 0 0.5rem', fontSize: '1.6rem', fontWeight: 500, letterSpacing: '-0.025em' }}>
                Sign in to RepoPulse
              </h1>
              <p style={{ margin: 0, color: 'var(--text-secondary)', fontSize: '0.88rem', lineHeight: 1.55 }}>
                Connect your GitHub account to synchronize Java repositories, run asynchronous AST and architecture analysis, and inspect automated PR risk scores.
              </p>
            </div>

            <div className="inspector-list">
              <div className="inspector-row">
                <span className="inspector-label">Authentication</span>
                <span className="inspector-value">GitHub OAuth 2.0</span>
              </div>
              <div className="inspector-row">
                <span className="inspector-label">Code Analysis</span>
                <span className="inspector-value">AST Complexity, Coupling &amp; 6 Smells</span>
              </div>
              <div className="inspector-row">
                <span className="inspector-label">Architecture</span>
                <span className="inspector-value">Cycle Detection &amp; Layer Rules</span>
              </div>
              <div className="inspector-row">
                <span className="inspector-label">Automation</span>
                <span className="inspector-value">Kafka Workers &amp; PR Webhooks</span>
              </div>
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: '0.65rem' }}>
              <a href={getGitHubLoginUrl()} className="btn btn-github">
                <GitHubIcon size={17} />
                Continue with GitHub
              </a>

              <button
                type="button"
                className="btn btn-secondary"
                onClick={handleCheckConnected}
                disabled={checkingExisting}
              >
                {checkingExisting ? 'Checking existing session...' : 'Use Existing Connected Session'}
              </button>
            </div>
          </section>

          <aside className="auth-preview-card" aria-label="Workspace Preview">
            <div>
              <div style={{ fontSize: '0.75rem', fontWeight: 500, color: 'var(--text-muted)', textTransform: 'uppercase', letterSpacing: '0.05em', marginBottom: '0.6rem' }}>
                Live Posture Overview
              </div>
              <div className="health-headline" style={{ fontSize: '1.22rem' }}>
                <span>Your repository health grade is</span>
                <span className="grade-pill">A</span>
              </div>
              <p className="section-subtitle" style={{ fontSize: '0.82rem' }}>
                Continuous risk scoring across complexity, cohesion, hotspots, and pull requests.
              </p>
            </div>

            <div className="grid-2" style={{ gap: '0.75rem' }}>
              <div className="card-elevated" style={{ padding: '0.85rem 1rem' }}>
                <div style={{ fontSize: '0.74rem', color: 'var(--text-secondary)' }}>Code Quality</div>
                <div className="tabular" style={{ fontSize: '1.45rem', fontWeight: 500, marginTop: '0.15rem' }}>94</div>
              </div>
              <div className="card-elevated" style={{ padding: '0.85rem 1rem' }}>
                <div style={{ fontSize: '0.74rem', color: 'var(--text-secondary)' }}>Architecture</div>
                <div className="tabular" style={{ fontSize: '1.45rem', fontWeight: 500, marginTop: '0.15rem' }}>88</div>
              </div>
              <div className="card-elevated" style={{ padding: '0.85rem 1rem' }}>
                <div style={{ fontSize: '0.74rem', color: 'var(--text-secondary)' }}>Churn Health</div>
                <div className="tabular" style={{ fontSize: '1.45rem', fontWeight: 500, marginTop: '0.15rem' }}>91</div>
              </div>
              <div className="card-elevated" style={{ padding: '0.85rem 1rem' }}>
                <div style={{ fontSize: '0.74rem', color: 'var(--text-secondary)' }}>PR Reviews</div>
                <div className="tabular" style={{ fontSize: '1.45rem', fontWeight: 500, marginTop: '0.15rem' }}>Active</div>
              </div>
            </div>

            <div className="inspector-list" style={{ borderTop: '1px solid var(--border-subtle)', paddingTop: '0.85rem' }}>
              <div className="inspector-row">
                <span className="inspector-label">Execution Queue</span>
                <span className="badge badge-low">Ready</span>
              </div>
              <div className="inspector-row">
                <span className="inspector-label">Webhook Listener</span>
                <span className="mono" style={{ fontSize: '0.78rem', color: 'var(--text-secondary)' }}>/api/webhooks/github</span>
              </div>
            </div>
          </aside>
        </div>
      </main>
    </div>
  )
}
