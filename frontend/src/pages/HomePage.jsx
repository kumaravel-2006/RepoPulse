import { useCallback, useEffect, useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import AppLayout from '../layouts/AppLayout'
import { AnalysisStatusBadge, RiskBadge } from '../components/StatusBadges'
import { useAuth } from '../hooks/useAuth'
import {
  getAllAnalyses,
  getRepositories,
  syncRepositories,
} from '../services/api'
import { extractApiError, formatDateTime } from '../utils/formatters'

export default function HomePage() {
  const { user, loading: authLoading } = useAuth()
  const navigate = useNavigate()

  const [repositories, setRepositories] = useState([])
  const [analyses, setAnalyses] = useState([])
  const [search, setSearch] = useState('')
  const [loading, setLoading] = useState(true)
  const [syncing, setSyncing] = useState(false)
  const [banner, setBanner] = useState(null)
  const [error, setError] = useState(null)

  const userId = user?.id

  const loadDashboard = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const [reposData, analysesData] = await Promise.all([
        getRepositories(userId),
        getAllAnalyses().catch(() => []),
      ])
      setRepositories(Array.isArray(reposData) ? reposData : [])
      setAnalyses(Array.isArray(analysesData) ? analysesData : [])
    } catch (err) {
      setError(extractApiError(err, 'Failed to load repositories'))
    } finally {
      setLoading(false)
    }
  }, [userId])

  useEffect(() => {
    if (!authLoading && !user) {
      navigate('/login', { replace: true })
      return undefined
    }
    if (authLoading || !userId) {
      return undefined
    }

    let active = true
    Promise.all([getRepositories(userId), getAllAnalyses().catch(() => [])])
      .then(([reposData, analysesData]) => {
        if (!active) return
        setRepositories(Array.isArray(reposData) ? reposData : [])
        setAnalyses(Array.isArray(analysesData) ? analysesData : [])
        setError(null)
      })
      .catch((err) => {
        if (active) setError(extractApiError(err, 'Failed to load repositories'))
      })
      .finally(() => {
        if (active) setLoading(false)
      })

    return () => {
      active = false
    }
  }, [authLoading, user, userId, navigate])

  const latestAnalysisByRepo = useMemo(() => {
    const map = new Map()
    for (const analysis of analyses) {
      if (!map.has(analysis.repositoryId)) {
        map.set(analysis.repositoryId, analysis)
      }
    }
    return map
  }, [analyses])

  const filteredRepositories = useMemo(() => {
    const term = search.trim().toLowerCase()
    if (!term) return repositories
    return repositories.filter(
      (repo) =>
        repo.name?.toLowerCase().includes(term) ||
        repo.fullName?.toLowerCase().includes(term) ||
        repo.defaultBranch?.toLowerCase().includes(term)
    )
  }, [repositories, search])

  const handleSync = async () => {
    if (!user?.id) return
    setSyncing(true)
    setError(null)
    setBanner(null)
    try {
      const res = await syncRepositories(user.id)
      setBanner(`Synced repositories from GitHub (${res.newRepositoriesSaved} new saved).`)
      await loadDashboard()
    } catch (err) {
      setError(extractApiError(err, 'Failed to sync repositories'))
    } finally {
      setSyncing(false)
    }
  }

  const completedCount = analyses.filter((a) => a.status === 'COMPLETED').length
  const activeCount = analyses.filter((a) => a.status === 'PENDING' || a.status === 'RUNNING').length

  return (
    <AppLayout>
      <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'center', gap: '1rem', marginBottom: '1.5rem' }}>
        <div>
          <h1 style={{ margin: 0, fontSize: '1.65rem' }}>Repositories</h1>
          <p className="section-subtitle">
            Select any connected GitHub repository to view commits, PR intelligence, push events, and run code quality analysis.
          </p>
        </div>

        <div style={{ display: 'flex', gap: '0.65rem', flexWrap: 'wrap' }}>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={loadDashboard}
            disabled={loading}
          >
            Refresh
          </button>
          <button
            type="button"
            className="btn btn-primary"
            onClick={handleSync}
            disabled={syncing || !user?.githubConnected}
            title={!user?.githubConnected ? 'Reconnect GitHub OAuth to sync repositories' : ''}
          >
            {syncing ? 'Syncing...' : 'Sync GitHub Repos'}
          </button>
        </div>
      </div>

      {banner && (
        <div className="alert alert-info" style={{ marginBottom: '1rem' }}>
          {banner}
        </div>
      )}

      {error && (
        <div className="alert alert-error" style={{ marginBottom: '1rem' }}>
          {error}
        </div>
      )}

      <div className="grid-4" style={{ marginBottom: '1.5rem' }}>
        <div className="kpi-card">
          <div className="kpi-label">Connected Repositories</div>
          <div className="kpi-value">{repositories.length}</div>
          <div className="kpi-sub">Synced from @{user?.username || 'github'}</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Total Analyses</div>
          <div className="kpi-value">{analyses.length}</div>
          <div className="kpi-sub">Stored in PostgreSQL</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Completed Reports</div>
          <div className="kpi-value" style={{ color: 'var(--risk-low)' }}>{completedCount}</div>
          <div className="kpi-sub">Ready to inspect</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Active Kafka Jobs</div>
          <div className="kpi-value" style={{ color: 'var(--accent-primary)' }}>{activeCount}</div>
          <div className="kpi-sub">PENDING / RUNNING</div>
        </div>
      </div>

      <div className="card" style={{ marginBottom: '1.5rem' }}>
        <div className="card-header" style={{ marginBottom: '1rem' }}>
          <h2 className="card-title">Your GitHub Repositories ({filteredRepositories.length})</h2>
          <input
            type="search"
            className="input"
            placeholder="Filter by repository or branch..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            style={{ minWidth: '250px' }}
          />
        </div>

        {loading ? (
          <div className="empty-state">Loading repositories...</div>
        ) : filteredRepositories.length === 0 ? (
          <div className="empty-state">
            No repositories found. Click <strong>Sync GitHub Repos</strong> to import your GitHub repositories.
          </div>
        ) : (
          <div className="grid-3">
            {filteredRepositories.map((repo) => {
              const latest = latestAnalysisByRepo.get(repo.id)
              return (
                <div
                  key={repo.id}
                  className="repo-card"
                  role="button"
                  tabIndex={0}
                  onClick={() => navigate(`/repositories/${repo.id}`)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      navigate(`/repositories/${repo.id}`)
                    }
                  }}
                >
                  <div>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: '0.5rem' }}>
                      <div style={{ fontWeight: 700, fontSize: '1.02rem', color: 'var(--text-primary)' }}>
                        {repo.name}
                      </div>
                      <span className="badge badge-neutral mono">{repo.defaultBranch}</span>
                    </div>
                    <div className="mono" style={{ fontSize: '0.78rem', color: 'var(--text-secondary)', marginTop: '0.25rem' }}>
                      {repo.fullName}
                    </div>
                  </div>

                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '0.5rem', flexWrap: 'wrap' }}>
                    {latest ? (
                      <>
                        <AnalysisStatusBadge status={latest.status} />
                        {latest.status === 'COMPLETED' && (
                          <RiskBadge level={latest.riskLevel} score={latest.riskScore} />
                        )}
                      </>
                    ) : (
                      <span className="badge badge-neutral">Not analyzed yet</span>
                    )}
                  </div>

                  <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.76rem', color: 'var(--text-muted)', borderTop: '1px solid var(--border-subtle)', paddingTop: '0.65rem' }}>
                    <span>Updated {formatDateTime(repo.updatedAt)}</span>
                    <span style={{ color: 'var(--accent-primary)', fontWeight: 600 }}>Open Workspace →</span>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </div>
    </AppLayout>
  )
}
