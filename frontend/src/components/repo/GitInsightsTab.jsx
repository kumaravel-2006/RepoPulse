import { useState } from 'react'
import { formatNumber } from '../../utils/formatters'

function HotspotBubbleChart({ hotspots }) {
  const [selected, setSelected] = useState(hotspots[0] || null)
  if (!hotspots.length) return null

  const width = 640
  const height = 270
  const padLeft = 52
  const padRight = 24
  const padTop = 20
  const padBottom = 38
  const plotW = width - padLeft - padRight
  const plotH = height - padTop - padBottom

  const maxChange = Math.max(1, ...hotspots.map((h) => h.changeCount || 0))
  const maxComplexity = Math.max(1, ...hotspots.map((h) => h.complexity || 0))

  const xFor = (val) => padLeft + ((val || 0) / maxChange) * plotW
  const yFor = (val) => padTop + plotH - ((val || 0) / maxComplexity) * plotH

  return (
    <div className="grid-2" style={{ alignItems: 'center' }}>
      <svg width="100%" viewBox={`0 0 ${width} ${height}`} style={{ background: 'var(--bg-canvas)', borderRadius: 'var(--radius-md)', border: '1px solid var(--border-subtle)' }}>
        <rect
          x={padLeft + plotW / 2}
          y={padTop}
          width={plotW / 2}
          height={plotH / 2}
          fill="rgba(244, 63, 94, 0.08)"
        />
        <line x1={padLeft} y1={padTop} x2={padLeft} y2={padTop + plotH} stroke="var(--border-strong)" strokeWidth="1" />
        <line x1={padLeft} y1={padTop + plotH} x2={padLeft + plotW} y2={padTop + plotH} stroke="var(--border-strong)" strokeWidth="1" />

        <text x={padLeft + plotW / 2} y={height - 10} textAnchor="middle" fill="var(--text-secondary)" fontSize="11">
          Git Churn (Change Count &rarr;)
        </text>
        <text
          x={14}
          y={padTop + plotH / 2}
          textAnchor="middle"
          fill="var(--text-secondary)"
          fontSize="11"
          transform={`rotate(-90 14 ${padTop + plotH / 2})`}
        >
          Complexity (&rarr;)
        </text>

        {hotspots.slice(0, 30).map((h, idx) => {
          const cx = xFor(h.changeCount)
          const cy = yFor(h.complexity)
          const weight = (h.codeSmellCount || 0) + (h.dependencyCount || 0)
          const r = Math.min(20, Math.max(6, 6 + weight * 1.4))
          const isSelected = selected?.file === h.file
          const highRiskZone = h.changeCount >= maxChange * 0.5 && h.complexity >= maxComplexity * 0.5
          const fill = highRiskZone ? 'var(--risk-high)' : 'var(--accent-primary)'

          return (
            <circle
              key={`${h.file}-${idx}`}
              cx={cx}
              cy={cy}
              r={r}
              fill={fill}
              fillOpacity={0.72}
              stroke={isSelected ? 'var(--text-primary)' : 'var(--border-strong)'}
              strokeWidth={isSelected ? 2.5 : 1}
              style={{ cursor: 'pointer' }}
              onMouseEnter={() => setSelected(h)}
              onClick={() => setSelected(h)}
            >
              <title>{`${h.file}\nChanges: ${h.changeCount}, Complexity: ${h.complexity}, Smells: ${h.codeSmellCount}`}</title>
            </circle>
          )
        })}
      </svg>

      <div className="card-elevated">
        <div style={{ fontSize: '0.75rem', textTransform: 'uppercase', color: 'var(--text-muted)', letterSpacing: '0.04em', marginBottom: '0.35rem' }}>
          Selected Hotspot Inspector
        </div>
        {selected ? (
          <div style={{ display: 'grid', gap: '0.55rem' }}>
            <div className="mono" style={{ fontWeight: 700, fontSize: '0.9rem', wordBreak: 'break-all', color: 'var(--accent-primary)' }}>
              {selected.file}
            </div>
            <div className="grid-2" style={{ gap: '0.5rem', fontSize: '0.85rem' }}>
              <div>Changes: <strong className="mono">{selected.changeCount}</strong></div>
              <div>Complexity: <strong className="mono">{selected.complexity}</strong></div>
              <div>LOC: <strong className="mono">{selected.loc}</strong></div>
              <div>Code Smells: <strong className="mono">{selected.codeSmellCount}</strong></div>
              <div>Dependencies: <strong className="mono">{selected.dependencyCount}</strong></div>
            </div>
          </div>
        ) : (
          <div style={{ color: 'var(--text-secondary)', fontSize: '0.86rem' }}>Hover or click a bubble to inspect file metrics.</div>
        )}
      </div>
    </div>
  )
}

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

      {hotspots.length > 0 && (
        <div className="card">
          <div className="card-header">
            <div>
              <h3 className="card-title">Hotspot Risk Matrix (Churn vs Complexity)</h3>
              <p className="section-subtitle">
                Top-right red zone indicates files with both frequent Git changes and high cyclomatic complexity
              </p>
            </div>
          </div>
          <HotspotBubbleChart hotspots={hotspots} />
        </div>
      )}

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
