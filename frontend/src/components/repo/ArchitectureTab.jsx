export default function ArchitectureTab({ analysis, details }) {
  if (!analysis || !details) {
    return (
      <div className="card empty-state">
        Run a repository analysis to inspect circular dependencies and layered package violations.
      </div>
    )
  }

  const cycles = details.circularDependencies || []
  const violations = details.architectureViolations || []

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="grid-2">
        <div className="kpi-card">
          <div className="kpi-label">Circular Dependency Cycles</div>
          <div className="kpi-value" style={{ color: cycles.length > 0 ? 'var(--risk-high)' : 'var(--risk-low)' }}>
            {cycles.length}
          </div>
          <div className="kpi-sub">Class-level dependency cycles detected</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Architecture Layer Violations</div>
          <div className="kpi-value" style={{ color: violations.length > 0 ? 'var(--risk-medium)' : 'var(--risk-low)' }}>
            {violations.length}
          </div>
          <div className="kpi-sub">Lower layers depending on higher packages (entities &rarr; services &rarr; ui)</div>
        </div>
      </div>

      <div className="card">
        <div className="card-header">
          <h3 className="card-title">Circular Dependencies ({cycles.length})</h3>
        </div>
        {cycles.length === 0 ? (
          <div className="empty-state">No circular class dependencies detected.</div>
        ) : (
          <div style={{ display: 'grid', gap: '0.6rem' }}>
            {cycles.map((item, idx) => (
              <div key={idx} className="card-elevated mono" style={{ fontSize: '0.86rem', color: '#fda4af' }}>
                {(item.cycle || []).join(' → ')}
              </div>
            ))}
          </div>
        )}
      </div>

      <div className="card">
        <div className="card-header">
          <h3 className="card-title">Architecture Violations ({violations.length})</h3>
        </div>
        {violations.length === 0 ? (
          <div className="empty-state">No package layer violations detected.</div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Source Package</th>
                  <th>Target Package</th>
                  <th>Violation</th>
                </tr>
              </thead>
              <tbody>
                {violations.map((v, idx) => (
                  <tr key={`${v.sourcePackage}-${v.targetPackage}-${idx}`}>
                    <td className="mono">{v.sourcePackage}</td>
                    <td className="mono">{v.targetPackage}</td>
                    <td style={{ color: 'var(--text-secondary)' }}>{v.message}</td>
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
