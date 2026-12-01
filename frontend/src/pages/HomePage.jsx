import { useCallback, useEffect, useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import AppLayout from '../layouts/AppLayout'
import { AnalysisStatusBadge, RiskBadge } from '../components/StatusBadges'
import {
  ActivityIcon,
  CheckCircleIcon,
  DashboardIcon,
  RepoIcon,
} from '../components/Icons'
import { useAuth } from '../hooks/useAuth'
import {
  getAllAnalyses,
  getRepositories,
  syncRepositories,
} from '../services/api'
import {
  computeHealthGrade,
  extractApiError,
  formatDateTime,
  formatNumber,
} from '../utils/formatters'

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
      const safeRepos = Array.isArray(reposData) ? reposData : []
      const repoIds = new Set(safeRepos.map((r) => r.id))
      const safeAnalyses = (Array.isArray(analysesData) ? analysesData : []).filter((a) =>
        repoIds.has(a.repositoryId)
      )
      setRepositories(safeRepos)
      setAnalyses(safeAnalyses)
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
        const safeRepos = Array.isArray(reposData) ? reposData : []
        const repoIds = new Set(safeRepos.map((r) => r.id))
        const safeAnalyses = (Array.isArray(analysesData) ? analysesData : []).filter((a) =>
          repoIds.has(a.repositoryId)
        )
        setRepositories(safeRepos)
        setAnalyses(safeAnalyses)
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

  const repoNameById = useMemo(() => {
    const map = new Map()
    for (const repo of repositories) {
      map.set(repo.id, repo.fullName || repo.name)
    }
    return map
  }, [repositories])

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

  const completedAnalyses = analyses.filter((a) => a.status === 'COMPLETED')
  const completedCount = completedAnalyses.length
  const activeCount = analyses.filter((a) => a.status === 'PENDING' || a.status === 'RUNNING').length
  const averageRisk = useMemo(() => {
    const scored = completedAnalyses.filter((a) => a.riskScore !== null && a.riskScore !== undefined)
    if (scored.length === 0) return null
    const sum = scored.reduce((acc, item) => acc + Number(item.riskScore || 0), 0)
    return sum / scored.length
  }, [completedAnalyses])
  const portfolioGrade = computeHealthGrade(averageRisk)

  const headerActions = (
    <>
      <button
        type="button"
        className="btn btn-secondary btn-sm"
        onClick={loadDashboard}
        disabled={loading}
      >
        Refresh
      </button>
      <button
        type="button"
        className="btn btn-primary btn-sm"
        onClick={handleSync}
        disabled={syncing || !user?.githubConnected}
        title={!user?.githubConnected ? 'Reconnect GitHub OAuth to sync repositories' : ''}
      >
        {syncing ? 'Syncing...' : 'Sync GitHub Repos'}
      </button>
    </>
  )

  return (
    <AppLayout topActions={headerActions}>
      <div className="page-header">
        <div>
          <h1 className="health-headline">
            <span>
              Welcome back, {user?.username || 'developer'}. Your repository health grade is
            </span>
            <span className="grade-pill">{portfolioGrade}</span>
          </h1>
          <p className="section-subtitle">
            {averageRisk !== null
              ? `Portfolio average risk score is ${formatNumber(averageRisk, 1)} / 100 across ${completedCount} completed reports.`
              : 'Select any connected GitHub repository to inspect commits, PR intelligence, and run static risk analysis.'}
          </p>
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
        <div className="metric-tile">
          <span className="metric-icon-ring blue">
            <RepoIcon size={18} />
          </span>
          <div>
            <div className="metric-tile-label">Repositories</div>
            <div className="metric-tile-value">{repositories.length}</div>
            <div className="metric-tile-sub">Synced from @{user?.username || 'github'}</div>
          </div>
        </div>

        <div className="metric-tile">
          <span className="metric-icon-ring amber">
            <DashboardIcon size={18} />
          </span>
          <div>
            <div className="metric-tile-label">Total Analyses</div>
            <div className="metric-tile-value">{analyses.length}</div>
            <div className="metric-tile-sub">Stored reports</div>
          </div>
        </div>

        <div className="metric-tile">
          <span className="metric-icon-ring green">
            <CheckCircleIcon size={18} />
          </span>
          <div>
            <div className="metric-tile-label">Completed</div>
            <div className="metric-tile-value">{completedCount}</div>
            <div className="metric-tile-sub">Ready to inspect</div>
          </div>
        </div>

        <div className="metric-tile">
          <span className={`metric-icon-ring ${activeCount > 0 ? 'blue' : 'green'}`}>
            <ActivityIcon size={18} />
          </span>
          <div>
            <div className="metric-tile-label">Active Jobs</div>
            <div className="metric-tile-value">{activeCount}</div>
            <div className="metric-tile-sub">Queue status</div>
          </div>
        </div>
      </div>

      <div className="card" style={{ marginBottom: '1.5rem' }}>
        <div className="card-header" style={{ flexWrap: 'wrap' }}>
          <h2 className="section-heading">
            <span>Connected repositories</span>
            <span className="count-pill">{filteredRepositories.length}</span>
          </h2>
          <input
            type="search"
            className="input"
            placeholder="Filter by repository or branch..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            style={{ minWidth: '240px' }}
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
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '0.75rem', marginBottom: '0.85rem' }}>
                      <span className="repo-card-icon">
                        <RepoIcon size={18} />
                      </span>
                      <span className="badge badge-neutral mono">{repo.defaultBranch}</span>
                    </div>

                    <div style={{ fontWeight: 600, fontSize: '0.98rem', color: 'var(--text-primary)' }}>
                      {repo.name}
                    </div>
                    <div className="mono" style={{ fontSize: '0.76rem', color: 'var(--text-muted)', marginTop: '0.2rem' }}>
                      {repo.fullName}
                    </div>
                  </div>

                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.45rem', flexWrap: 'wrap' }}>
                    {latest ? (
                      <>
                        <AnalysisStatusBadge status={latest.status} />
                        {latest.status === 'COMPLETED' && (
                          <RiskBadge level={latest.riskLevel} score={latest.riskScore} />
                        )}
                      </>
                    ) : (
                      <span className="badge badge-neutral">Not analyzed</span>
                    )}
                  </div>

                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      borderTop: '1px solid var(--border-subtle)',
                      paddingTop: '0.75rem',
                      gap: '0.5rem',
                    }}
                  >
                    <span className="tabular" style={{ fontSize: '0.74rem', color: 'var(--text-muted)' }}>
                      {formatDateTime(repo.updatedAt)}
                    </span>
                    <span className="btn btn-secondary btn-sm btn-pill">
                      Open
                    </span>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </div>

      <div className="card">
        <div className="card-header">
          <h2 className="section-heading">
            <span>Recent analyses</span>
            <span className="count-pill">{analyses.length}</span>
          </h2>
        </div>

        {analyses.length === 0 ? (
          <div className="empty-state">No analysis runs recorded yet. Open a repository to start an analysis.</div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Repository</th>
                  <th>Run</th>
                  <th>Status</th>
                  <th>Risk</th>
                  <th>Files / LOC</th>
                  <th>Completed</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {analyses.slice(0, 8).map((run) => (
                  <tr key={run.analysisId}>
                    <td style={{ fontWeight: 500 }}>
                      {repoNameById.get(run.repositoryId) || `Repository #${run.repositoryId}`}
                    </td>
                    <td className="mono" style={{ color: 'var(--text-secondary)' }}>
                      #{run.analysisId}
                    </td>
                    <td>
                      <AnalysisStatusBadge status={run.status} />
                    </td>
                    <td>
                      {run.status === 'COMPLETED' ? (
                        <RiskBadge level={run.riskLevel} score={run.riskScore} />
                      ) : (
                        <span className="badge badge-neutral">—</span>
                      )}
                    </td>
                    <td className="mono" style={{ color: 'var(--text-secondary)', fontSize: '0.8rem' }}>
                      {run.analyzedFiles} / {run.totalLinesOfCode}
                    </td>
                    <td style={{ color: 'var(--text-secondary)', whiteSpace: 'nowrap', fontSize: '0.8rem' }}>
                      {formatDateTime(run.completedAt || run.startedAt)}
                    </td>
                    <td style={{ textAlign: 'right' }}>
                      <button
                        type="button"
                        className="btn btn-secondary btn-sm"
                        onClick={() => navigate(`/repositories/${run.repositoryId}`)}
                      >
                        Inspect
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </AppLayout>
  )
}
