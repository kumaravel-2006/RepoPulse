import { formatNumber, getRiskColor } from '../utils/formatters'

export function AnalysisStatusBadge({ status }) {
  const normalized = (status || 'UNKNOWN').toUpperCase()
  const classMap = {
    PENDING: 'badge badge-pending',
    RUNNING: 'badge badge-running',
    COMPLETED: 'badge badge-completed',
    FAILED: 'badge badge-failed',
  }
  const showPulse = normalized === 'PENDING' || normalized === 'RUNNING'

  return (
    <span className={classMap[normalized] || 'badge badge-neutral'}>
      {showPulse && <span className="pulse-dot" />}
      {normalized}
    </span>
  )
}

export function RiskBadge({ level, score }) {
  if (!level && score === null) {
    return <span className="badge badge-neutral">UNSCORED</span>
  }
  const normalized = (level || 'LOW').toUpperCase()
  const classMap = {
    LOW: 'badge badge-low',
    MEDIUM: 'badge badge-medium',
    HIGH: 'badge badge-high',
  }

  return (
    <span className={classMap[normalized] || 'badge badge-neutral'}>
      {normalized}
      {score !== null && score !== undefined ? ` • ${formatNumber(score)}` : ''}
    </span>
  )
}

export function RiskGauge({ score = 0, level = 'LOW' }) {
  const numeric = Math.max(0, Math.min(100, Number(score) || 0))
  const radius = 50
  const circumference = 2 * Math.PI * radius
  const dashOffset = circumference - (numeric / 100) * circumference
  const color = getRiskColor(level || numeric)

  return (
    <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '0.55rem' }}>
      <svg width="132" height="132" viewBox="0 0 132 132" aria-label={`Risk score ${numeric}`}>
        <circle
          cx="66"
          cy="66"
          r={radius}
          fill="none"
          stroke="var(--border-subtle)"
          strokeWidth="10"
        />
        <circle
          cx="66"
          cy="66"
          r={radius}
          fill="none"
          stroke={color}
          strokeWidth="10"
          strokeLinecap="round"
          strokeDasharray={circumference}
          strokeDashoffset={dashOffset}
          transform="rotate(-90 66 66)"
          style={{ transition: 'stroke-dashoffset 0.4s ease' }}
        />
        <text
          x="66"
          y="63"
          textAnchor="middle"
          fill="var(--text-primary)"
          fontSize="24"
          fontWeight="500"
          style={{ fontVariantNumeric: 'tabular-nums' }}
        >
          {formatNumber(numeric, 1)}
        </text>
        <text
          x="66"
          y="82"
          textAnchor="middle"
          fill="var(--text-muted)"
          fontSize="11"
          fontWeight="500"
        >
          / 100
        </text>
      </svg>
      <RiskBadge level={level} />
    </div>
  )
}

export function MetricBar({ label, value }) {
  const pct = Math.max(0, Math.min(100, Number(value) || 0))
  const color = getRiskColor(pct)

  return (
    <div className="bar-row">
      <div className="bar-meta">
        <span style={{ color: 'var(--text-secondary)' }}>{label}</span>
        <span className="mono" style={{ fontWeight: 600 }}>
          {formatNumber(pct, 1)}
        </span>
      </div>
      <div className="bar-track">
        <div className="bar-fill" style={{ width: `${pct}%`, background: color }} />
      </div>
    </div>
  )
}
