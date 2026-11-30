import { useMemo, useState } from 'react'

function DependencyGraphViewer({ nodes, adjacencyMap, cycleNodes, violationEdges }) {
  const [selectedNode, setSelectedNode] = useState(null)

  const displayNodes = useMemo(() => {
    const sorted = [...(nodes || [])].sort((a, b) => {
      const degA = (adjacencyMap?.[a] || []).length
      const degB = (adjacencyMap?.[b] || []).length
      return degB - degA || a.localeCompare(b)
    })
    return sorted.slice(0, 28)
  }, [nodes, adjacencyMap])

  const displaySet = useMemo(() => new Set(displayNodes), [displayNodes])

  const edges = useMemo(() => {
    const result = []
    for (const src of displayNodes) {
      for (const dst of adjacencyMap?.[src] || []) {
        if (displaySet.has(dst)) {
          result.push({ src, dst })
        }
      }
    }
    return result
  }, [displayNodes, adjacencyMap, displaySet])

  const incomingForSelected = useMemo(() => {
    if (!selectedNode) return []
    return edges.filter((e) => e.dst === selectedNode).map((e) => e.src)
  }, [edges, selectedNode])

  const outgoingForSelected = useMemo(() => {
    if (!selectedNode) return []
    return edges.filter((e) => e.src === selectedNode).map((e) => e.dst)
  }, [edges, selectedNode])

  if (displayNodes.length === 0) {
    return <div className="empty-state">No dependency graph nodes available for this analysis.</div>
  }

  const size = 540
  const cx = size / 2
  const cy = size / 2
  const radius = displayNodes.length > 1 ? 195 : 0

  const positions = {}
  displayNodes.forEach((node, idx) => {
    const angle = (Math.PI * 2 * idx) / displayNodes.length - Math.PI / 2
    positions[node] = {
      x: cx + radius * Math.cos(angle),
      y: cy + radius * Math.sin(angle),
    }
  })

  const shortLabel = (name) => {
    if (name.length <= 20) return name
    const parts = name.split('.')
    const last = parts[parts.length - 1]
    return last.length <= 20 ? `..${last}` : `${last.slice(0, 17)}...`
  }

  return (
    <div className="grid-2" style={{ alignItems: 'start' }}>
      <svg
        width="100%"
        viewBox={`0 0 ${size} ${size}`}
        style={{ background: 'var(--bg-canvas)', borderRadius: 'var(--radius-md)', border: '1px solid var(--border-subtle)' }}
      >
        <defs>
          <marker id="dep-arrow" markerWidth="8" markerHeight="8" refX="16" refY="3" orient="auto">
            <path d="M0,0 L0,6 L7,3 z" fill="var(--text-muted)" />
          </marker>
          <marker id="dep-arrow-violation" markerWidth="8" markerHeight="8" refX="16" refY="3" orient="auto">
            <path d="M0,0 L0,6 L7,3 z" fill="var(--risk-medium)" />
          </marker>
          <marker id="dep-arrow-active" markerWidth="8" markerHeight="8" refX="16" refY="3" orient="auto">
            <path d="M0,0 L0,6 L7,3 z" fill="var(--accent-primary)" />
          </marker>
        </defs>

        {edges.map(({ src, dst }) => {
          const p1 = positions[src]
          const p2 = positions[dst]
          const isViolation = violationEdges.has(`${src}->${dst}`)
          const isConnected = selectedNode && (src === selectedNode || dst === selectedNode)
          const dimmed = selectedNode && !isConnected

          return (
            <line
              key={`${src}->${dst}`}
              x1={p1.x}
              y1={p1.y}
              x2={p2.x}
              y2={p2.y}
              stroke={
                isViolation
                  ? 'var(--risk-medium)'
                  : isConnected
                    ? 'var(--accent-primary)'
                    : 'var(--border-strong)'
              }
              strokeWidth={isConnected || isViolation ? 2 : 1.1}
              strokeDasharray={isViolation ? '4 3' : undefined}
              opacity={dimmed ? 0.16 : isConnected || isViolation ? 1 : 0.65}
              markerEnd={
                isViolation
                  ? 'url(#dep-arrow-violation)'
                  : isConnected
                    ? 'url(#dep-arrow-active)'
                    : 'url(#dep-arrow)'
              }
            />
          )
        })}

        {displayNodes.map((node) => {
          const p = positions[node]
          const inCycle = cycleNodes.has(node)
          const isSelected = selectedNode === node
          const isNeighbor = selectedNode && (outgoingForSelected.includes(node) || incomingForSelected.includes(node))
          const dimmed = selectedNode && !isSelected && !isNeighbor

          return (
            <g
              key={node}
              style={{ cursor: 'pointer', opacity: dimmed ? 0.25 : 1 }}
              onClick={() => setSelectedNode(isSelected ? null : node)}
            >
              <circle
                cx={p.x}
                cy={p.y}
                r={isSelected ? 11 : 8}
                fill={inCycle ? 'var(--risk-high)' : isSelected ? 'var(--accent-primary)' : 'var(--bg-surface)'}
                stroke={isSelected ? 'var(--text-primary)' : inCycle ? 'var(--risk-high)' : 'var(--accent-primary)'}
                strokeWidth="2"
              >
                <title>{node}</title>
              </circle>
              <text
                x={p.x}
                y={p.y - 13}
                textAnchor="middle"
                fill="var(--text-primary)"
                fontSize="9.5"
                fontWeight="500"
              >
                {shortLabel(node)}
              </text>
            </g>
          )
        })}
      </svg>

      <div style={{ display: 'grid', gap: '0.85rem' }}>
        <div className="card-elevated" style={{ fontSize: '0.82rem', display: 'flex', gap: '0.85rem', flexWrap: 'wrap' }}>
          <span><strong style={{ color: 'var(--accent-primary)' }}>●</strong> Standard node</span>
          <span><strong style={{ color: 'var(--risk-high)' }}>●</strong> Circular dependency</span>
          <span><strong style={{ color: 'var(--risk-medium)' }}>---&gt;</strong> Layer violation</span>
          {nodes.length > 28 && (
            <span style={{ color: 'var(--text-muted)' }}>Showing top 28 of {nodes.length} nodes</span>
          )}
        </div>

        <div className="card-elevated">
          <div style={{ fontSize: '0.75rem', textTransform: 'uppercase', color: 'var(--text-muted)', letterSpacing: '0.04em', marginBottom: '0.45rem' }}>
            Node Dependency Inspector
          </div>
          {!selectedNode ? (
            <div style={{ color: 'var(--text-secondary)', fontSize: '0.86rem' }}>
              Click any node in the dependency graph to inspect its incoming and outgoing dependencies.
            </div>
          ) : (
            <div style={{ display: 'grid', gap: '0.75rem' }}>
              <div className="mono" style={{ fontWeight: 700, color: 'var(--accent-primary)', wordBreak: 'break-all' }}>
                {selectedNode}
              </div>
              <div>
                <div style={{ fontSize: '0.78rem', color: 'var(--text-secondary)', marginBottom: '0.25rem' }}>
                  Depends On ({outgoingForSelected.length})
                </div>
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.35rem' }}>
                  {outgoingForSelected.length === 0 ? (
                    <span style={{ color: 'var(--text-muted)', fontSize: '0.8rem' }}>None</span>
                  ) : (
                    outgoingForSelected.map((d) => (
                      <span key={d} className="badge badge-neutral mono">{d}</span>
                    ))
                  )}
                </div>
              </div>
              <div>
                <div style={{ fontSize: '0.78rem', color: 'var(--text-secondary)', marginBottom: '0.25rem' }}>
                  Used By ({incomingForSelected.length})
                </div>
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.35rem' }}>
                  {incomingForSelected.length === 0 ? (
                    <span style={{ color: 'var(--text-muted)', fontSize: '0.8rem' }}>None</span>
                  ) : (
                    incomingForSelected.map((d) => (
                      <span key={d} className="badge badge-neutral mono">{d}</span>
                    ))
                  )}
                </div>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  )
}

export default function ArchitectureTab({ analysis, details }) {
  const [graphMode, setGraphMode] = useState('package')

  const cycles = useMemo(() => details?.circularDependencies || [], [details])
  const violations = useMemo(() => details?.architectureViolations || [], [details])

  const cycleNodes = useMemo(() => {
    const set = new Set()
    for (const c of cycles) {
      for (const node of c.cycle || []) {
        set.add(node)
      }
    }
    return set
  }, [cycles])

  const violationEdges = useMemo(() => {
    const set = new Set()
    for (const v of violations) {
      set.add(`${v.sourcePackage}->${v.targetPackage}`)
    }
    return set
  }, [violations])

  if (!analysis || !details) {
    return (
      <div className="card empty-state">
        Run a repository analysis to inspect dependency graphs, circular dependencies, and layered package violations.
      </div>
    )
  }

  const pkgGraph = details.packageDependencyGraph
  const classGraph = details.dependencyGraph

  const activeNodes = graphMode === 'package'
    ? (pkgGraph?.packages || [])
    : (classGraph?.classes || [])
  const activeAdjacency = graphMode === 'package'
    ? (pkgGraph?.dependencies || {})
    : (classGraph?.dependencies || {})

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
        <div className="card-header" style={{ flexWrap: 'wrap' }}>
          <div>
            <h3 className="card-title">Dependency Graph</h3>
            <p className="section-subtitle">Interactive directed dependency map across packages and classes</p>
          </div>
          <div style={{ display: 'flex', gap: '0.5rem' }}>
            <button
              type="button"
              className={`btn btn-sm ${graphMode === 'package' ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => setGraphMode('package')}
            >
              Package Graph ({pkgGraph?.packages?.length || 0})
            </button>
            <button
              type="button"
              className={`btn btn-sm ${graphMode === 'class' ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => setGraphMode('class')}
            >
              Class Graph ({classGraph?.classes?.length || 0})
            </button>
          </div>
        </div>

        <DependencyGraphViewer
          key={graphMode}
          nodes={activeNodes}
          adjacencyMap={activeAdjacency}
          cycleNodes={graphMode === 'class' ? cycleNodes : new Set()}
          violationEdges={graphMode === 'package' ? violationEdges : new Set()}
        />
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
              <div key={idx} className="card-elevated mono" style={{ fontSize: '0.84rem', color: 'var(--risk-high)' }}>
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
