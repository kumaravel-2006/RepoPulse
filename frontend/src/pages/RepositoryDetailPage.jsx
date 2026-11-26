import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import AppLayout from '../layouts/AppLayout'
import { AnalysisStatusBadge, RiskBadge } from '../components/StatusBadges'
import OverviewTab from '../components/repo/OverviewTab'
import CodeSmellsTab from '../components/repo/CodeSmellsTab'
import ArchitectureTab from '../components/repo/ArchitectureTab'
import GitInsightsTab from '../components/repo/GitInsightsTab'
import CommitsTab from '../components/repo/CommitsTab'
import PullRequestsTab from '../components/repo/PullRequestsTab'
import ActivityHistoryTab from '../components/repo/ActivityHistoryTab'
import { useAuth } from '../hooks/useAuth'
import {
  getAnalysisStatus,
  getPullRequestAnalyses,
  getRepository,
  getRepositoryAnalyses,
  getRepositoryBranches,
  getRepositoryCommits,
  getRepositoryPushes,
  triggerAnalysis,
} from '../services/api'
import { extractApiError, formatDateTime } from '../utils/formatters'

const TABS = [
  { id: 'overview', label: 'Overview & Risk' },
  { id: 'smells', label: 'Code Smells' },
  { id: 'architecture', label: 'Architecture & Cycles' },
  { id: 'git-insights', label: 'Hotspots, Churn & Ownership' },
  { id: 'commits', label: 'Commits & Diff' },
  { id: 'pull-requests', label: 'Pull Requests (Webhooks)' },
  { id: 'history', label: 'Pushes & Analysis History' },
]

export default function RepositoryDetailPage() {
  const { id } = useParams()
  const repositoryId = Number(id)
  const navigate = useNavigate()
  const { user, loading: authLoading } = useAuth()

  const [repository, setRepository] = useState(null)
  const [analyses, setAnalyses] = useState([])
  const [selectedAnalysisId, setSelectedAnalysisId] = useState(null)
  const [pullRequests, setPullRequests] = useState([])
  const [pushes, setPushes] = useState([])
  const [branches, setBranches] = useState([])
  const [commits, setCommits] = useState([])

  const [activeTab, setActiveTab] = useState('overview')
  const [loading, setLoading] = useState(true)
  const [gitLoading, setGitLoading] = useState(false)
  const [triggering, setTriggering] = useState(false)
  const [activeJobId, setActiveJobId] = useState(null)
  const [activeJobStatus, setActiveJobStatus] = useState(null)
  const [error, setError] = useState(null)

  const loadGitData = useCallback(async () => {
    setGitLoading(true)
    try {
      const [branchList, commitList] = await Promise.all([
        getRepositoryBranches(repositoryId).catch(() => []),
        getRepositoryCommits(repositoryId).catch(() => []),
      ])
      setBranches(Array.isArray(branchList) ? branchList : [])
      setCommits(Array.isArray(commitList) ? commitList : [])
    } finally {
      setGitLoading(false)
    }
  }, [repositoryId])

  const loadAll = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const [repoData, analysisList, prList, pushList] = await Promise.all([
        getRepository(repositoryId),
        getRepositoryAnalyses(repositoryId),
        getPullRequestAnalyses(repositoryId).catch(() => []),
        getRepositoryPushes(repositoryId).catch(() => []),
      ])
      setRepository(repoData)
      const safeAnalyses = Array.isArray(analysisList) ? analysisList : []
      setAnalyses(safeAnalyses)
      setPullRequests(Array.isArray(prList) ? prList : [])
      setPushes(Array.isArray(pushList) ? pushList : [])

      const running = safeAnalyses.find((a) => a.status === 'PENDING' || a.status === 'RUNNING')
      if (running) {
        setActiveJobId(running.analysisId)
        setActiveJobStatus(running.status)
      }

      const firstCompleted = safeAnalyses.find((a) => a.status === 'COMPLETED')
      setSelectedAnalysisId((prev) => prev || firstCompleted?.analysisId || null)
    } catch (err) {
      setError(extractApiError(err, 'Failed to load repository details'))
    } finally {
      setLoading(false)
    }
  }, [repositoryId])

  useEffect(() => {
    if (!authLoading && !user) {
      navigate('/login', { replace: true })
      return undefined
    }
    if (authLoading || !user || !repositoryId) {
      return undefined
    }

    let active = true
    Promise.all([
      getRepository(repositoryId),
      getRepositoryAnalyses(repositoryId),
      getPullRequestAnalyses(repositoryId).catch(() => []),
      getRepositoryPushes(repositoryId).catch(() => []),
    ])
      .then(([repoData, analysisList, prList, pushList]) => {
        if (!active) return
        setRepository(repoData)
        const safeAnalyses = Array.isArray(analysisList) ? analysisList : []
        setAnalyses(safeAnalyses)
        setPullRequests(Array.isArray(prList) ? prList : [])
        setPushes(Array.isArray(pushList) ? pushList : [])

        const running = safeAnalyses.find((a) => a.status === 'PENDING' || a.status === 'RUNNING')
        if (running) {
          setActiveJobId(running.analysisId)
          setActiveJobStatus(running.status)
        }

        const firstCompleted = safeAnalyses.find((a) => a.status === 'COMPLETED')
        setSelectedAnalysisId((prev) => prev || firstCompleted?.analysisId || null)
        setError(null)
      })
      .catch((err) => {
        if (active) setError(extractApiError(err, 'Failed to load repository details'))
      })
      .finally(() => {
        if (active) setLoading(false)
      })

    Promise.all([
      getRepositoryBranches(repositoryId).catch(() => []),
      getRepositoryCommits(repositoryId).catch(() => []),
    ]).then(([branchList, commitList]) => {
      if (!active) return
      setBranches(Array.isArray(branchList) ? branchList : [])
      setCommits(Array.isArray(commitList) ? commitList : [])
    })

    return () => {
      active = false
    }
  }, [authLoading, user, repositoryId, navigate])

  // Poll active Kafka analysis job status every 2 seconds until COMPLETED or FAILED
  useEffect(() => {
    if (!activeJobId) return undefined

    const timer = setInterval(async () => {
      try {
        const statusResp = await getAnalysisStatus(activeJobId)
        setActiveJobStatus(statusResp.status)
        if (statusResp.status === 'COMPLETED' || statusResp.status === 'FAILED') {
          clearInterval(timer)
          setActiveJobId(null)
          const updated = await getRepositoryAnalyses(repositoryId)
          setAnalyses(Array.isArray(updated) ? updated : [])
          if (statusResp.status === 'COMPLETED') {
            setSelectedAnalysisId(statusResp.analysisId)
          }
        }
      } catch {
        clearInterval(timer)
        setActiveJobId(null)
      }
    }, 2000)

    return () => clearInterval(timer)
  }, [activeJobId, repositoryId])

  const handleTriggerAnalysis = async () => {
    setTriggering(true)
    setError(null)
    try {
      const created = await triggerAnalysis(repositoryId)
      setActiveJobId(created.analysisId)
      setActiveJobStatus(created.status)
      setAnalyses((prev) => [created, ...prev])
    } catch (err) {
      setError(extractApiError(err, 'Failed to queue repository analysis'))
    } finally {
      setTriggering(false)
    }
  }

  const activeAnalysis = useMemo(() => {
    if (selectedAnalysisId) {
      const found = analyses.find((a) => a.analysisId === selectedAnalysisId && a.status === 'COMPLETED')
      if (found) return found
    }
    return analyses.find((a) => a.status === 'COMPLETED') || null
  }, [analyses, selectedAnalysisId])

  const latestStatusAnalysis = analyses[0] || null

  return (
    <AppLayout>
      <div style={{ marginBottom: '1rem' }}>
        <Link to="/" style={{ fontSize: '0.86rem', color: 'var(--text-secondary)' }}>
          &larr; Back to Repositories
        </Link>
      </div>

      {error && (
        <div className="alert alert-error" style={{ marginBottom: '1rem' }}>
          {error}
        </div>
      )}

      {loading && !repository ? (
        <div className="card empty-state">Loading repository workspace...</div>
      ) : repository ? (
        <>
          <div className="card" style={{ marginBottom: '1.25rem' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: '1rem', flexWrap: 'wrap' }}>
              <div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem', flexWrap: 'wrap' }}>
                  <h1 style={{ margin: 0, fontSize: '1.55rem' }}>{repository.fullName}</h1>
                  <span className="badge badge-neutral mono">{repository.defaultBranch}</span>
                  {latestStatusAnalysis && <AnalysisStatusBadge status={latestStatusAnalysis.status} />}
                  {activeAnalysis && <RiskBadge level={activeAnalysis.riskLevel} score={activeAnalysis.riskScore} />}
                </div>
                <div className="mono" style={{ fontSize: '0.8rem', color: 'var(--text-secondary)', marginTop: '0.35rem' }}>
                  Clone URL: {repository.cloneUrl} • Owner: @{repository.ownerUsername || user?.username} • Updated {formatDateTime(repository.updatedAt)}
                </div>
              </div>

              <div style={{ display: 'flex', gap: '0.6rem', flexWrap: 'wrap' }}>
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={() => {
                    loadAll()
                    loadGitData()
                  }}
                >
                  Refresh
                </button>
                <button
                  type="button"
                  className="btn btn-primary"
                  onClick={handleTriggerAnalysis}
                  disabled={triggering || Boolean(activeJobId)}
                >
                  {activeJobId
                    ? `Analyzing (${activeJobStatus || 'PENDING'})...`
                    : triggering
                      ? 'Queuing Job...'
                      : 'Analyse Repository'}
                </button>
              </div>
            </div>

            {activeJobId && (
              <div className="alert alert-info" style={{ marginTop: '1rem', display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
                <AnalysisStatusBadge status={activeJobStatus || 'PENDING'} />
                <span>
                  Background Kafka analysis job <strong>#{activeJobId}</strong> is running. Results will update automatically when completed.
                </span>
              </div>
            )}
          </div>

          <div className="tabs-bar" role="tablist">
            {TABS.map((tab) => {
              let countLabel = ''
              if (tab.id === 'smells' && activeAnalysis?.details?.codeSmells) {
                countLabel = ` (${activeAnalysis.details.codeSmells.length})`
              } else if (tab.id === 'pull-requests') {
                countLabel = ` (${pullRequests.length})`
              } else if (tab.id === 'commits') {
                countLabel = ` (${commits.length})`
              } else if (tab.id === 'history') {
                countLabel = ` (${pushes.length + analyses.length})`
              }

              return (
                <button
                  key={tab.id}
                  type="button"
                  role="tab"
                  aria-selected={activeTab === tab.id}
                  className={`tab-btn ${activeTab === tab.id ? 'active' : ''}`}
                  onClick={() => setActiveTab(tab.id)}
                >
                  {tab.label}
                  {countLabel}
                </button>
              )
            })}
          </div>

          {activeTab === 'overview' && <OverviewTab analysis={activeAnalysis} />}
          {activeTab === 'smells' && <CodeSmellsTab details={activeAnalysis?.details} />}
          {activeTab === 'architecture' && (
            <ArchitectureTab analysis={activeAnalysis} details={activeAnalysis?.details} />
          )}
          {activeTab === 'git-insights' && <GitInsightsTab details={activeAnalysis?.details} />}
          {activeTab === 'commits' && (
            <CommitsTab
              repositoryId={repositoryId}
              branches={branches}
              commits={commits}
              loading={gitLoading}
              onReload={loadGitData}
            />
          )}
          {activeTab === 'pull-requests' && (
            <PullRequestsTab
              pullRequests={pullRequests}
              loading={loading}
              onRefresh={loadAll}
            />
          )}
          {activeTab === 'history' && (
            <ActivityHistoryTab
              pushes={pushes}
              analyses={analyses}
              selectedAnalysisId={activeAnalysis?.analysisId}
              onSelectAnalysis={(analysisId) => {
                setSelectedAnalysisId(analysisId)
                setActiveTab('overview')
              }}
            />
          )}
        </>
      ) : null}
    </AppLayout>
  )
}
