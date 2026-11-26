import { formatNumber } from '../../utils/formatters'

export default function GitInsightsTab({ details }) {
  if (!details) {
    return (
      <div className="card empty-state">
        Run a repository analysis to compute Git churn, contributors, complexity hotspots, and file ownership.
      </div>
    )
  }

  const totalCommits = details.gitCommitAnalysis?.totalCommits ?? 0
  const contributors = details.contributors || []
  const fileChurn = details.fileChurn || []
  const hotspots = details.hotspots || []
  const ownership = details.ownership || []

  const maxChurn = fileChurn.reduce((max, item) => Math.max(max, item.changeCount || 0), 1)

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="grid-4">
        <div className="kpi-card">
          <div className="kpi-label">Analyzed Git Commits</div>
          <div className="kpi-value">{totalCommits}</div>
          <div className="kpi-sub">History scanned via JGit</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Contributors</div>
          <div className="kpi-value">{contributors.length}</div>
          <div className="kpi-sub">Unique author emails</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Hotspot Files</div>
          <div className="kpi-value">{hotspots.length}</div>
          <div className="kpi-sub">Churn + complexity + smells</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Tracked Ownership Files</div>
          <div className="kpi-value">{ownership.length}</div>
          <div className="kpi-sub">Dominant contributor share</div>
        </div>
      </div>

      <div className="card">
        <div className="card-header">
          <h3 className="card-title">Code Hotspots ({hotspots.length})</h3>
          <span className="section-subtitle">Files combining high Git churn, complexity, smells, and coupling</span>
        </div>
        {hotspots.length === 0 ? (
          <div className="empty-state">No hotspots recorded.</div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>File</th>
                  <th>Changes</th>
                  <th>LOC</th>
                  <th>Complexity</th>
                  <th>Code Smells</th>
                  <th>Dependencies</th>
                </tr>
              </thead>
              <tbody>
                {hotspots.slice(0, 25).map((h, idx) => (
                  <tr key={`${h.file}-${idx}`}>
                    <td className="mono">{h.file}</td>
                    <td className="mono">{h.changeCount}</td>
                    <td className="mono">{h.loc}</td>
                    <td className="mono">{h.complexity}</td>
                    <td className="mono">{h.codeSmellCount}</td>
                    <td className="mono">{h.dependencyCount}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div className="grid-2">
        <div className="card">
          <div className="card-header">
            <h3 className="card-title">Contributors ({contributors.length})</h3>
          </div>
          {contributors.length === 0 ? (
            <div className="empty-state">No contributor records.</div>
          ) : (
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Author</th>
                    <th>Email</th>
                    <th>Commits</th>
                  </tr>
                </thead>
                <tbody>
                  {contributors.map((c, idx) => (
                    <tr key={`${c.email}-${idx}`}>
                      <td>{c.name}</td>
                      <td className="mono" style={{ color: 'var(--text-secondary)' }}>{c.email}</td>
                      <td className="mono">{c.commitCount}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>

        <div className="card">
          <div className="card-header">
            <h3 className="card-title">Top File Churn ({fileChurn.length})</h3>
          </div>
          {fileChurn.length === 0 ? (
            <div className="empty-state">No churn records.</div>
          ) : (
            <div>
              {fileChurn.slice(0, 15).map((item, idx) => (
                <div key={`${item.file}-${idx}`} className="bar-row">
                  <div className="bar-meta">
                    <span className="mono" style={{ fontSize: '0.78rem' }}>{item.file}</span>
                    <span className="mono">{item.changeCount} changes</span>
                  </div>
                  <div className="bar-track">
                    <div
                      className="bar-fill"
                      style={{
                        width: `${Math.round(((item.changeCount || 0) / maxChurn) * 100)}%`,
                        background: 'var(--accent-primary)',
                      }}
                    />
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>

      <div className="card">
        <div className="card-header">
          <h3 className="card-title">File Ownership ({ownership.length})</h3>
        </div>
        {ownership.length === 0 ? (
          <div className="empty-state">No ownership records.</div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>File</th>
                  <th>Primary Owner</th>
                  <th>Email</th>
                  <th>Owner / Total Changes</th>
                  <th>Ownership %</th>
                </tr>
              </thead>
              <tbody>
                {ownership.slice(0, 25).map((o, idx) => (
                  <tr key={`${o.file}-${idx}`}>
                    <td className="mono">{o.file}</td>
                    <td>{o.ownerName}</td>
                    <td className="mono" style={{ color: 'var(--text-secondary)' }}>{o.ownerEmail}</td>
                    <td className="mono">{o.ownerChangeCount} / {o.totalChanges}</td>
                    <td className="mono">{formatNumber(o.ownershipPercentage, 1)}%</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  )
}
