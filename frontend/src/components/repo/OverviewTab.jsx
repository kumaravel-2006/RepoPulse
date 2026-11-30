import { MetricBar, RiskGauge } from '../StatusBadges'
import { formatDateTime, formatNumber } from '../../utils/formatters'

function RiskRadarChart({ dimensions }) {
  const size = 300
  const cx = size / 2
  const cy = size / 2
  const maxRadius = 96
  const levels = [25, 50, 75, 100]
  const count = dimensions.length

  const pointAt = (index, value) => {
    const angle = (Math.PI * 2 * index) / count - Math.PI / 2
    const r = (Math.max(0, Math.min(100, Number(value) || 0)) / 100) * maxRadius
    return {
      x: cx + r * Math.cos(angle),
      y: cy + r * Math.sin(angle),
    }
  }

  const labelPointAt = (index) => {
    const angle = (Math.PI * 2 * index) / count - Math.PI / 2
    const r = maxRadius + 24
    return {
      x: cx + r * Math.cos(angle),
      y: cy + r * Math.sin(angle),
    }
  }

  const dataPoints = dimensions.map((d, idx) => pointAt(idx, d.value))
  const polygonPoints = dataPoints.map((p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(' ')

  return (
    <svg width="100%" viewBox={`0 0 ${size} ${size}`} style={{ maxWidth: '320px', display: 'block', margin: '0 auto' }}>
      {levels.map((lvl) => {
        const ringPoints = dimensions
          .map((_, idx) => {
            const p = pointAt(idx, lvl)
            return `${p.x.toFixed(1)},${p.y.toFixed(1)}`
          })
          .join(' ')
        return (
          <polygon
            key={lvl}
            points={ringPoints}
            fill="none"
            stroke="var(--border-strong)"
            strokeWidth="1"
            strokeDasharray={lvl === 100 ? undefined : '2 3'}
          />
        )
      })}

      {dimensions.map((d, idx) => {
        const outer = pointAt(idx, 100)
        const lp = labelPointAt(idx)
        return (
          <g key={d.shortLabel}>
            <line x1={cx} y1={cy} x2={outer.x} y2={outer.y} stroke="var(--border-subtle)" strokeWidth="1" />
            <text
              x={lp.x}
              y={lp.y}
              textAnchor="middle"
              dominantBaseline="middle"
              fill="var(--text-secondary)"
              fontSize="10"
              fontWeight="600"
            >
              {d.shortLabel}
            </text>
          </g>
        )
      })}

      <polygon
        points={polygonPoints}
        fill="rgba(56, 189, 248, 0.22)"
        stroke="var(--accent-primary)"
        strokeWidth="2"
      />

      {dataPoints.map((p, idx) => (
        <circle key={dimensions[idx].shortLabel} cx={p.x} cy={p.y} r="3.5" fill="var(--accent-primary)">
          <title>{`${dimensions[idx].label}: ${formatNumber(dimensions[idx].value, 1)} / 100`}</title>
        </circle>
      ))}
    </svg>
  )
}

export default function OverviewTab({ analysis }) {
  if (!analysis) {
    return (
      <div className="card empty-state">
        No completed repository analysis stored yet. Click <strong>Analyse Repository</strong> above to analyze this project.
      </div>
    )
  }

  const dimensions = [
    { label: 'Complexity Risk', shortLabel: 'Complexity', value: analysis.complexityRisk, weight: 0.20 },
    { label: 'Coupling Risk', shortLabel: 'Coupling', value: analysis.couplingRisk, weight: 0.15 },
    { label: 'Cohesion Risk', shortLabel: 'Cohesion', value: analysis.cohesionRisk, weight: 0.15 },
    { label: 'Code Smell Risk', shortLabel: 'Smells', value: analysis.codeSmellRisk, weight: 0.15 },
    { label: 'Size Risk', shortLabel: 'Size', value: analysis.sizeRisk, weight: 0.10 },
    { label: 'Dependency Risk', shortLabel: 'Deps', value: analysis.dependencyRisk, weight: 0.10 },
    { label: 'Git Churn Risk', shortLabel: 'Churn', value: analysis.churnRisk, weight: 0.10 },
    { label: 'Hotspot Risk', shortLabel: 'Hotspots', value: analysis.hotspotRisk, weight: 0.05 },
    { label: 'Architecture Risk', shortLabel: 'Arch', value: analysis.architectureRisk, weight: 0.0 },
  ]

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="grid-2">
        <div className="card" style={{ display: 'flex', flexDirection: 'column', justifyContent: 'space-between', gap: '1rem' }}>
          <div style={{ display: 'flex', gap: '1.5rem', alignItems: 'center', flexWrap: 'wrap' }}>
            <RiskGauge score={analysis.riskScore} level={analysis.riskLevel} />
            <div style={{ flex: 1, minWidth: '220px' }}>
              <h3 className="card-title" style={{ marginBottom: '0.5rem' }}>
                Overall Repository Risk
              </h3>
              <p style={{ margin: '0 0 0.85rem', color: 'var(--text-secondary)', fontSize: '0.9rem' }}>
                {analysis.riskExplanation || 'Risk score computed from static complexity, coupling, cohesion, code smells, architecture, and Git churn.'}
              </p>
              <div style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
                Analysis #{analysis.analysisId} • Completed {formatDateTime(analysis.completedAt)}
              </div>
            </div>
          </div>

          <div style={{ borderTop: '1px solid var(--border-subtle)', paddingTop: '0.85rem' }}>
            <div style={{ fontSize: '0.78rem', color: 'var(--text-secondary)', marginBottom: '0.4rem', fontWeight: 600, textTransform: 'uppercase', letterSpacing: '0.04em' }}>
              9-Axis Risk Radar
            </div>
            <RiskRadarChart dimensions={dimensions} />
          </div>
        </div>

        <div className="card">
          <h3 className="card-title" style={{ marginBottom: '1rem' }}>
            Risk Breakdown &amp; Weighted Points
          </h3>
          {dimensions.map((d) => {
            const pts = (Number(d.value) || 0) * d.weight
            const suffix = d.weight > 0
              ? ` (${Math.round(d.weight * 100)}% • +${formatNumber(pts, 2)} pts)`
              : ' (Informational)'
            return (
              <MetricBar
                key={d.shortLabel}
                label={`${d.label}${suffix}`}
                value={d.value}
              />
            )
          })}
        </div>
      </div>

      <div className="grid-4">
        <div className="kpi-card">
          <div className="kpi-label">Java Files</div>
          <div className="kpi-value">{analysis.analyzedFiles} / {analysis.totalFiles}</div>
          <div className="kpi-sub">Failed files: {analysis.failedFiles}</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Lines of Code</div>
          <div className="kpi-value">{analysis.totalLinesOfCode.toLocaleString()}</div>
          <div className="kpi-sub">Avg class LOC: {formatNumber(analysis.averageClassLoc)}</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Classes &amp; Methods</div>
          <div className="kpi-value">{analysis.totalClasses} / {analysis.totalMethods}</div>
          <div className="kpi-sub">Max class LOC: {analysis.maxClassLoc}</div>
        </div>
        <div className="kpi-card">
          <div className="kpi-label">Avg / Max Complexity</div>
          <div className="kpi-value">
            {formatNumber(analysis.averageMethodComplexity)} / {analysis.maxMethodComplexity}
          </div>
          <div className="kpi-sub">
            {analysis.complexMethods} complex methods ({formatNumber(analysis.complexMethodPercentage)}%)
          </div>
        </div>
      </div>

      <div className="grid-3">
        <div className="card">
          <h3 className="card-title" style={{ marginBottom: '0.75rem' }}>Structure &amp; Size</h3>
          <div style={{ display: 'grid', gap: '0.5rem', fontSize: '0.88rem' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Total Class Methods</span>
              <span className="mono">{analysis.totalClassMethods}</span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Total Class Fields</span>
              <span className="mono">{analysis.totalClassFields}</span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Avg Method LOC</span>
              <span className="mono">{formatNumber(analysis.averageMethodLoc)}</span>
            </div>
          </div>
        </div>

        <div className="card">
          <h3 className="card-title" style={{ marginBottom: '0.75rem' }}>Class Coupling</h3>
          <div style={{ display: 'grid', gap: '0.5rem', fontSize: '0.88rem' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Total Dependencies</span>
              <span className="mono">{analysis.totalDependencies}</span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Avg / Max per Class</span>
              <span className="mono">
                {formatNumber(analysis.averageClassDependencies)} / {analysis.maxClassDependencies}
              </span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Highly Coupled (&ge; 5)</span>
              <span className="mono">
                {analysis.highlyCoupledClasses} ({formatNumber(analysis.highlyCoupledClassPercentage)}%)
              </span>
            </div>
          </div>
        </div>

        <div className="card">
          <h3 className="card-title" style={{ marginBottom: '0.75rem' }}>Class Cohesion</h3>
          <div style={{ display: 'grid', gap: '0.5rem', fontSize: '0.88rem' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Avg Class Cohesion</span>
              <span className="mono">{formatNumber(analysis.averageClassCohesion)}</span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Total Shared Field Pairs</span>
              <span className="mono">{analysis.totalSharedFieldPairs}</span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span style={{ color: 'var(--text-secondary)' }}>Low Cohesion (&lt; 0.5)</span>
              <span className="mono">
                {analysis.lowCohesionClasses} ({formatNumber(analysis.lowCohesionClassPercentage)}%)
              </span>
            </div>
          </div>
        </div>
      </div>
    </div>
  )
}
