import { MetricBar, RiskGauge } from '../StatusBadges'
import { formatDateTime, formatNumber } from '../../utils/formatters'

export default function OverviewTab({ analysis }) {
  if (!analysis) {
    return (
      <div className="card empty-state">
        No completed repository analysis stored yet. Click <strong>Run Analysis (Kafka)</strong> above to analyze this project.
      </div>
    )
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="grid-2">
        <div className="card" style={{ display: 'flex', gap: '1.5rem', alignItems: 'center', flexWrap: 'wrap' }}>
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

        <div className="card">
          <h3 className="card-title" style={{ marginBottom: '1rem' }}>
            9-Dimension Risk Breakdown
          </h3>
          <MetricBar label="Complexity Risk (20%)" value={analysis.complexityRisk} />
          <MetricBar label="Coupling Risk (15%)" value={analysis.couplingRisk} />
          <MetricBar label="Cohesion Risk (15%)" value={analysis.cohesionRisk} />
          <MetricBar label="Code Smell Risk (15%)" value={analysis.codeSmellRisk} />
          <MetricBar label="Size Risk (10%)" value={analysis.sizeRisk} />
          <MetricBar label="Dependency Risk (10%)" value={analysis.dependencyRisk} />
          <MetricBar label="Git Churn Risk (10%)" value={analysis.churnRisk} />
          <MetricBar label="Hotspot Risk (5%)" value={analysis.hotspotRisk} />
          <MetricBar label="Architecture Risk (Informational)" value={analysis.architectureRisk} />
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
