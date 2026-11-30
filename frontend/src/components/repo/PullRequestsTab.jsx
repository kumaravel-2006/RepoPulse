import { AnalysisStatusBadge, RiskBadge } from '../StatusBadges'
import { getWebhookEndpointUrl } from '../../services/api'
import { formatDateTime, shortSha } from '../../utils/formatters'

export default function PullRequestsTab({ pullRequests, loading, onRefresh }) {
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="card">
        <div className="card-header">
          <div>
            <h3 className="card-title">Pull Request Webhook Intelligence ({pullRequests.length})</h3>
            <p className="section-subtitle">
              Incremental PR analyses stored inside this repository from GitHub pull_request webhooks
            </p>
          </div>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onRefresh} disabled={loading}>
            {loading ? 'Refreshing...' : 'Refresh PRs'}
          </button>
        </div>

        {loading && pullRequests.length === 0 ? (
          <div className="empty-state">Loading pull request analyses...</div>
        ) : pullRequests.length === 0 ? (
          <div className="empty-state">
            No Pull Request webhook analyses stored for this repository yet.
          </div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>PR</th>
                  <th>Head SHA</th>
                  <th>Status</th>
                  <th>Diff Stats</th>
                  <th>Complexity &amp; Smells</th>
                  <th>PR Risk</th>
                  <th>GitHub Comment</th>
                  <th>Completed</th>
                </tr>
              </thead>
              <tbody>
                {pullRequests.map((pr) => (
                  <tr key={pr.prAnalysisId}>
                    <td>
                      <div style={{ fontWeight: 600 }}>#{pr.prNumber} {pr.prTitle || ''}</div>
                      {pr.riskExplanation && (
                        <div style={{ fontSize: '0.78rem', color: 'var(--text-secondary)', marginTop: '0.25rem' }}>
                          {pr.riskExplanation}
                        </div>
                      )}
                      {pr.errorMessage && (
                        <div style={{ fontSize: '0.78rem', color: 'var(--risk-high)', marginTop: '0.25rem' }}>
                          {pr.errorMessage}
                        </div>
                      )}
                    </td>
                    <td className="mono">{shortSha(pr.headSha)}</td>
                    <td>
                      <AnalysisStatusBadge status={pr.status} />
                    </td>
                    <td className="mono" style={{ fontSize: '0.8rem' }}>
                      {pr.changedFilesCount} files ({pr.analyzedJavaFilesCount} Java)
                      <div style={{ color: 'var(--text-secondary)' }}>
                        +{pr.totalAdditions} / -{pr.totalDeletions}
                      </div>
                    </td>
                    <td className="mono" style={{ fontSize: '0.8rem' }}>
                      Smells: {pr.totalCodeSmells}
                      <div style={{ color: 'var(--text-secondary)' }}>
                        CC&ge;6: {pr.complexMethodsCount} (max {pr.maxMethodComplexity})
                      </div>
                    </td>
                    <td>
                      {pr.status === 'COMPLETED' ? (
                        <RiskBadge level={pr.riskLevel} score={pr.riskScore} />
                      ) : (
                        <span className="badge badge-neutral">—</span>
                      )}
                    </td>
                    <td>
                      {pr.commentUrl ? (
                        <a href={pr.commentUrl} target="_blank" rel="noreferrer" className="btn btn-secondary btn-sm">
                          View Comment ↗
                        </a>
                      ) : (
                        <span style={{ color: 'var(--text-muted)', fontSize: '0.8rem' }}>Not posted</span>
                      )}
                    </td>
                    <td style={{ color: 'var(--text-secondary)', whiteSpace: 'nowrap', fontSize: '0.8rem' }}>
                      {formatDateTime(pr.completedAt || pr.createdAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div className="card">
        <h3 className="card-title" style={{ marginBottom: '0.5rem' }}>GitHub Webhook Configuration</h3>
        <p style={{ margin: '0 0 0.75rem', color: 'var(--text-secondary)', fontSize: '0.86rem' }}>
          Configure your GitHub repository webhook to automatically analyze Pull Requests and record Push events:
        </p>
        <div className="card-elevated mono" style={{ fontSize: '0.82rem', display: 'grid', gap: '0.35rem' }}>
          <div>Payload URL: <span style={{ color: 'var(--accent-primary)' }}>{getWebhookEndpointUrl()}</span></div>
          <div>Content type: application/json</div>
          <div>Events: Pull requests &amp; Pushes</div>
          <div>Signature header: X-Hub-Signature-256 (if GITHUB_WEBHOOK_SECRET is configured)</div>
        </div>
      </div>
    </div>
  )
}
