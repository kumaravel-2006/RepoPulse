import { AnalysisStatusBadge, RiskBadge } from '../StatusBadges'
import { formatDateTime, shortSha } from '../../utils/formatters'

export default function ActivityHistoryTab({
  pushes,
  analyses,
  selectedAnalysisId,
  onSelectAnalysis,
}) {
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="card">
        <div className="card-header">
          <div>
            <h3 className="card-title">Push Webhook History ({pushes.length})</h3>
            <p className="section-subtitle">GitHub push events received and stored for this repository</p>
          </div>
        </div>

        {pushes.length === 0 ? (
          <div className="empty-state">No push webhook events recorded for this repository yet.</div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Branch / Ref</th>
                  <th>Pusher</th>
                  <th>Range</th>
                  <th>Commits</th>
                  <th>Head Commit Message</th>
                  <th>Time</th>
                </tr>
              </thead>
              <tbody>
                {pushes.map((push) => (
                  <tr key={push.id}>
                    <td className="mono">{push.refName}</td>
                    <td>{push.pusherName || '—'}</td>
                    <td className="mono" style={{ fontSize: '0.8rem' }}>
                      {shortSha(push.beforeSha)} &rarr; {shortSha(push.afterSha)}
                    </td>
                    <td className="mono">{push.commitsCount}</td>
                    <td style={{ color: 'var(--text-secondary)' }}>
                      {push.headCommitMessage || '—'}
                    </td>
                    <td style={{ color: 'var(--text-secondary)', whiteSpace: 'nowrap', fontSize: '0.8rem' }}>
                      {formatDateTime(push.pushedAt || push.createdAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div className="card">
        <div className="card-header">
          <div>
            <h3 className="card-title">Stored Repository Analysis Runs ({analyses.length})</h3>
            <p className="section-subtitle">
              Full lifecycle audit log stored in PostgreSQL. Select any completed run to inspect its snapshot.
            </p>
          </div>
        </div>

        {analyses.length === 0 ? (
          <div className="empty-state">No analysis runs recorded yet.</div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Status</th>
                  <th>Risk</th>
                  <th>Files / LOC</th>
                  <th>Started</th>
                  <th>Completed</th>
                  <th>Snapshot</th>
                </tr>
              </thead>
              <tbody>
                {analyses.map((run) => {
                  const isSelected = run.analysisId === selectedAnalysisId
                  return (
                    <tr key={run.analysisId}>
                      <td className="mono">#{run.analysisId}</td>
                      <td>
                        <AnalysisStatusBadge status={run.status} />
                        {run.errorMessage && (
                          <div style={{ fontSize: '0.78rem', color: 'var(--risk-high)', marginTop: '0.25rem', maxWidth: '280px' }}>
                            {run.errorMessage}
                          </div>
                        )}
                      </td>
                      <td>
                        {run.status === 'COMPLETED' ? (
                          <RiskBadge level={run.riskLevel} score={run.riskScore} />
                        ) : (
                          <span className="badge badge-neutral">—</span>
                        )}
                      </td>
                      <td className="mono" style={{ fontSize: '0.8rem' }}>
                        {run.analyzedFiles} files / {run.totalLinesOfCode} LOC
                      </td>
                      <td style={{ color: 'var(--text-secondary)', fontSize: '0.8rem' }}>
                        {formatDateTime(run.startedAt)}
                      </td>
                      <td style={{ color: 'var(--text-secondary)', fontSize: '0.8rem' }}>
                        {formatDateTime(run.completedAt)}
                      </td>
                      <td>
                        {run.status === 'COMPLETED' ? (
                          <button
                            type="button"
                            className={`btn btn-sm ${isSelected ? 'btn-primary' : 'btn-secondary'}`}
                            onClick={() => onSelectAnalysis(run.analysisId)}
                          >
                            {isSelected ? 'Viewing' : 'Load Snapshot'}
                          </button>
                        ) : (
                          <span style={{ color: 'var(--text-muted)', fontSize: '0.8rem' }}>—</span>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  )
}
