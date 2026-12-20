import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import AppLayout from '../layouts/AppLayout'
import { AnalysisStatusBadge, RiskBadge } from '../components/StatusBadges'
import OverviewTab from '../components/repo/OverviewTab'
import CodeSmellsTab from '../components/repo/CodeSmellsTab'
import ArchitectureTab from '../components/repo/ArchitectureTab'
import UnderstandTab from '../components/repo/UnderstandTab'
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
import { computeHealthGrade, extractApiError, formatDateTime } from '../utils/formatters'

const TABS = [
  { id: 'overview', label: 'Overview & Risk', shortLabel: 'Overview' },
  { id: 'smells', label: 'Code Smells', shortLabel: 'Code Smells' },
  { id: 'architecture', label: 'Architecture & Cycles', shortLabel: 'Architecture' },
  { id: 'understand', label: 'Understand', shortLabel: 'Understand' },
  { id: 'git-insights', label: 'Hotspots, Churn & Ownership', shortLabel: 'Hotspots & Churn' },
  { id: 'commits', label: 'Commits & Diff', shortLabel: 'Commits & Diff' },
  { id: 'pull-requests', label: 'Pull Requests', shortLabel: 'Pull Requests' },
  { id: 'history', label: 'Pushes & History', shortLabel: 'History' },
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
  const healthGrade = computeHealthGrade(activeAnalysis?.riskScore)

  const tabCounts = useMemo(
    () => ({
      smells: activeAnalysis?.details?.codeSmells?.length,
      'pull-requests': pullRequests.length,
      commits: commits.length,
      history: pushes.length + analyses.length,
    }),
    [activeAnalysis, pullRequests.length, commits.length, pushes.length, analyses.length]
  )

  const repoContext = useMemo(
    () => ({
      fullName: repository?.fullName || `Repository #${repositoryId}`,
      tabs: TABS,
      activeTab,
      onSelectTab: setActiveTab,
      counts: tabCounts,
    }),
    [repository?.fullName, repositoryId, activeTab, tabCounts]
  )

  const headerActions = repository ? (
    <>
      <button
        type="button"
        className="btn btn-secondary btn-sm"
        onClick={() => {
          loadAll()
          loadGitData()
        }}
      >
        Refresh
      </button>
      <button
        type="button"
        className="btn btn-primary btn-sm"
        onClick={handleTriggerAnalysis}
        disabled={triggering || Boolean(activeJobId)}
      >
        {activeJobId
          ? `Analyzing (${activeJobStatus || 'PENDING'})...`
          : triggering
            ? 'Queuing...'
            : 'Analyse Repository'}
      </button>
    </>
  ) : null

  return (
    <AppLayout repoContext={repoContext} topActions={headerActions}>
      {error && (
        <div className="alert alert-error" style={{ marginBottom: '1rem' }}>
          {error}
        </div>
      )}

      {loading && !repository ? (
        <div className="card empty-state">Loading repository workspace...</div>
      ) : repository ? (
        <>
          <div className="page-header" style={{ marginBottom: '1.25rem' }}>
            <div>
              <div style={{ marginBottom: '0.45rem' }}>
                <Link to="/" style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
                  &larr; All Repositories
                </Link>
              </div>
              <h1 className="health-headline">
                <span>{repository.fullName}</span>
                <span className="grade-pill" title="Repository health grade">
                  {healthGrade}
                </span>
              </h1>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', flexWrap: 'wrap', marginTop: '0.5rem' }}>
                <span className="badge badge-neutral mono">{repository.defaultBranch}</span>
                {latestStatusAnalysis && <AnalysisStatusBadge status={latestStatusAnalysis.status} />}
                {activeAnalysis && <RiskBadge level={activeAnalysis.riskLevel} score={activeAnalysis.riskScore} />}
                <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
                  Owner: @{repository.ownerUsername || user?.username} &middot; Updated {formatDateTime(repository.updatedAt)}
                </span>
              </div>
            </div>
          </div>

          {activeJobId && (
            <div className="alert alert-info" style={{ marginBottom: '1.15rem', display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
              <AnalysisStatusBadge status={activeJobStatus || 'PENDING'} />
              <span>
                Background analysis job <strong>#{activeJobId}</strong> is running. Results will update automatically when completed.
              </span>
            </div>
          )}

          <div className="tabs-bar" role="tablist">
            {TABS.map((tab) => {
              const count = tabCounts[tab.id]
              return (
                <button
                  key={tab.id}
                  type="button"
                  role="tab"
                  aria-selected={activeTab === tab.id}
                  className={`tab-btn ${activeTab === tab.id ? 'active' : ''}`}
                  onClick={() => setActiveTab(tab.id)}
                >
                  <span>{tab.label}</span>
                  {typeof count === 'number' && <span className="count-pill">{count}</span>}
                </button>
              )
            })}
          </div>

          {activeTab === 'overview' && <OverviewTab analysis={activeAnalysis} />}
          {activeTab === 'smells' && <CodeSmellsTab details={activeAnalysis?.details} />}
          {activeTab === 'architecture' && (
            <ArchitectureTab analysis={activeAnalysis} details={activeAnalysis?.details} />
          )}
          {activeTab === 'understand' && (
            <UnderstandTab key={activeAnalysis?.analysisId} analysis={activeAnalysis} />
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
