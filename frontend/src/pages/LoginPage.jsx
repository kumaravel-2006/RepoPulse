import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useAuth } from '../hooks/useAuth'
import { getGitHubLoginUrl, getHealth } from '../services/api'

export default function LoginPage() {
  const { user, refreshUser, loading } = useAuth()
  const navigate = useNavigate()
  const [backendStatus, setBackendStatus] = useState('Checking...')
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
      <div className="auth-card">
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '1.25rem' }}>
          <div className="brand">
            <span className="brand-mark">RP</span>
            <span style={{ fontSize: '1.25rem' }}>RepoPulse</span>
          </div>
          <span className={`badge ${backendStatus === 'UP' ? 'badge-low' : 'badge-high'}`}>
            API: {backendStatus}
          </span>
        </div>

        <h1 style={{ margin: '0 0 0.5rem', fontSize: '1.6rem' }}>
          Sign in or register with GitHub
        </h1>
        <p style={{ margin: 0, color: 'var(--text-secondary)', fontSize: '0.94rem' }}>
          Connect your GitHub account to import your Java repositories, run asynchronous code &amp;
          architecture intelligence, and automate Pull Request risk reviews.
        </p>

        <ul className="feature-list">
          <li>
            <span style={{ color: 'var(--accent-primary)' }}>●</span>
            <span>Static AST analysis: cyclomatic complexity, coupling, cohesion &amp; 6 code smell detectors</span>
          </li>
          <li>
            <span style={{ color: 'var(--accent-primary)' }}>●</span>
            <span>Architecture insights: circular dependency cycles &amp; layered package violations</span>
          </li>
          <li>
            <span style={{ color: 'var(--accent-primary)' }}>●</span>
            <span>Git history intelligence: commits, file churn, hotspots, contributors &amp; code ownership</span>
          </li>
          <li>
            <span style={{ color: 'var(--accent-primary)' }}>●</span>
            <span>Kafka-backed async workers &amp; automated GitHub PR + push webhook tracking</span>
          </li>
        </ul>

        <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
          <a href={getGitHubLoginUrl()} className="btn btn-github">
            <svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
              <path d="M12 0C5.37 0 0 5.37 0 12c0 5.31 3.435 9.795 8.205 11.385.6.105.825-.255.825-.57 0-.285-.015-1.23-.015-2.235-3.015.555-3.795-.735-4.035-1.41-.135-.345-.72-1.41-1.23-1.695-.42-.225-1.02-.78-.015-.795.945-.015 1.62.87 1.845 1.23 1.08 1.815 2.805 1.305 3.495.99.105-.78.42-1.305.765-1.605-2.67-.3-5.46-1.335-5.46-5.925 0-1.305.465-2.385 1.23-3.225-.12-.3-.54-1.53.12-3.18 0 0 1.005-.315 3.3 1.23.96-.27 1.98-.405 3-.405s2.04.135 3 .405c2.295-1.56 3.3-1.23 3.3-1.23.66 1.65.24 2.88.12 3.18.765.84 1.23 1.905 1.23 3.225 0 4.605-2.805 5.625-5.475 5.925.435.375.81 1.095.81 2.22 0 1.605-.015 2.895-.015 3.3 0 .315.225.69.825.57A12.02 12.02 0 0 0 24 12c0-6.63-5.37-12-12-12Z" />
            </svg>
            Continue with GitHub
          </a>

          <button
            type="button"
            className="btn btn-secondary"
            onClick={handleCheckConnected}
            disabled={checkingExisting}
          >
            {checkingExisting ? 'Checking existing session...' : 'Use Existing Connected GitHub Session'}
          </button>
        </div>
      </div>
    </div>
  )
}
