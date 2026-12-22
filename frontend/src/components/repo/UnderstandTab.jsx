import { useEffect, useId, useMemo, useState } from 'react'
import mermaid from 'mermaid'
import {
  getArchitectureView,
  getRequestFlow,
  getUnderstandingEndpoints,
  getUnderstandingStatus,
  startUnderstanding,
} from '../../services/api'
import { RiskBadge } from '../StatusBadges'
import { extractApiError } from '../../utils/formatters'

mermaid.initialize({
  startOnLoad: false,
  securityLevel: 'strict',
  theme: 'default',
})

const WARNING_MESSAGES = {
  TRUNCATED: 'The diagram or flow was truncated to keep the view readable.',
  GRANULARITY_REDUCED: 'Diagram granularity was automatically reduced to keep edge count readable.',
  FILE_LIMIT_REACHED: 'Only the first 5,000 Java source files were parsed.',
  LOW_RESOLUTION: 'Many calls could not be statically resolved, so the view may be incomplete.',
}

const HTTP_METHOD_COLORS = {
  GET: { bg: '#dbeafe', color: '#1d4ed8' },
  POST: { bg: '#dcfce7', color: '#15803d' },
  PUT: { bg: '#fef3c7', color: '#b45309' },
  PATCH: { bg: '#ede9fe', color: '#6d28d9' },
  DELETE: { bg: '#fee2e2', color: '#b91c1c' },
}

export default function UnderstandTab({ analysis }) {
  const analysisId = analysis?.analysisId
  const renderIdPrefix = useId().replace(/[^a-zA-Z0-9_-]/g, '')

  const [subTab, setSubTab] = useState('architecture')
  const [jobStatus, setJobStatus] = useState(null)
  const [statusLoading, setStatusLoading] = useState(Boolean(analysisId))
  const [statusError, setStatusError] = useState(null)

  // Architecture controls & state
  const [granularity, setGranularity] = useState('AUTO')
  const [includeDto, setIncludeDto] = useState(false)
  const [includeConfig, setIncludeConfig] = useState(false)
  const [includeUtil, setIncludeUtil] = useState(false)
  const [includeEntity, setIncludeEntity] = useState(false)
  const [archData, setArchData] = useState(null)
  const [archLoading, setArchLoading] = useState(false)
  const [archError, setArchError] = useState(null)

  // Request-Flow controls & state
  const [endpointsData, setEndpointsData] = useState(null)
  const [endpointsLoading, setEndpointsLoading] = useState(false)
  const [endpointSearch, setEndpointSearch] = useState('')
  const [selectedEndpointId, setSelectedEndpointId] = useState(null)
  const [maxDepth, setMaxDepth] = useState(8)
  const [flowIncludeUtil, setFlowIncludeUtil] = useState(false)
  const [includeAsync, setIncludeAsync] = useState(true)
  const [flowData, setFlowData] = useState(null)
  const [flowLoading, setFlowLoading] = useState(false)
  const [flowError, setFlowError] = useState(null)
  const [selectedStepIndex, setSelectedStepIndex] = useState(null)

  // Diagram rendering state
  const [svgMarkup, setSvgMarkup] = useState('')
  const [mermaidError, setMermaidError] = useState(false)
  const [showRawMermaid, setShowRawMermaid] = useState(false)
  const [zoom, setZoom] = useState(100)
  const [dismissedWarnings, setDismissedWarnings] = useState({})
  const [copied, setCopied] = useState(false)

  useEffect(() => {
    if (!analysisId) return
    let cancelled = false
    getUnderstandingStatus(analysisId)
      .then((data) => {
        if (!cancelled) {
          setJobStatus(data)
          setStatusError(null)
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setStatusError(extractApiError(err, 'Failed to load understanding status'))
        }
      })
      .finally(() => {
        if (!cancelled) {
          setStatusLoading(false)
        }
      })
    return () => {
      cancelled = true
    }
  }, [analysisId])

  useEffect(() => {
    if (!analysisId) return
    if (jobStatus?.status !== 'PENDING' && jobStatus?.status !== 'RUNNING') return

    const timer = setInterval(async () => {
      try {
        const data = await getUnderstandingStatus(analysisId)
        setJobStatus(data)
      } catch (err) {
        setStatusError(extractApiError(err, 'Failed to poll understanding status'))
      }
    }, 2000)

    return () => clearInterval(timer)
  }, [analysisId, jobStatus?.status])

  useEffect(() => {
    if (!analysisId || jobStatus?.status !== 'COMPLETED' || subTab !== 'architecture') return
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setArchLoading(true)
          setArchError(null)
        }
        return getArchitectureView(analysisId, {
          granularity,
          includeDto,
          includeConfig,
          includeUtil,
          includeEntity,
        })
      })
      .then((data) => {
        if (!cancelled) setArchData(data)
      })
      .catch((err) => {
        if (!cancelled) setArchError(extractApiError(err, 'Failed to load architecture view'))
      })
      .finally(() => {
        if (!cancelled) setArchLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [analysisId, jobStatus?.status, subTab, granularity, includeDto, includeConfig, includeUtil, includeEntity])

  useEffect(() => {
    if (!analysisId || jobStatus?.status !== 'COMPLETED' || subTab !== 'flow') return
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) setEndpointsLoading(true)
        return getUnderstandingEndpoints(analysisId)
      })
      .then((data) => {
        if (!cancelled) {
          setEndpointsData(data)
          if (data?.endpoints?.length > 0) {
            setSelectedEndpointId((prev) => prev || data.endpoints[0].endpointId)
          }
        }
      })
      .catch((err) => {
        if (!cancelled) setFlowError(extractApiError(err, 'Failed to load endpoints'))
      })
      .finally(() => {
        if (!cancelled) setEndpointsLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [analysisId, jobStatus?.status, subTab])

  useEffect(() => {
    if (!analysisId || jobStatus?.status !== 'COMPLETED' || subTab !== 'flow' || !selectedEndpointId) return
    let cancelled = false
    Promise.resolve()
      .then(() => {
        if (!cancelled) {
          setFlowLoading(true)
          setFlowError(null)
          setSelectedStepIndex(null)
        }
        return getRequestFlow(analysisId, {
          endpointId: selectedEndpointId,
          maxDepth,
          includeUtil: flowIncludeUtil,
          includeAsync,
        })
      })
      .then((data) => {
        if (!cancelled) setFlowData(data)
      })
      .catch((err) => {
        if (!cancelled) setFlowError(extractApiError(err, 'Failed to load request flow'))
      })
      .finally(() => {
        if (!cancelled) setFlowLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [analysisId, jobStatus?.status, subTab, selectedEndpointId, maxDepth, flowIncludeUtil, includeAsync])

  const activeMermaid = subTab === 'architecture' ? archData?.mermaid : flowData?.mermaid

  useEffect(() => {
    let cancelled = false
    async function renderDiagram() {
      if (!activeMermaid) {
        setSvgMarkup('')
        setMermaidError(false)
        return
      }
      try {
        const uniqueId = `mermaid-${renderIdPrefix}-${Date.now()}`
        const { svg } = await mermaid.render(uniqueId, activeMermaid)
        if (!cancelled) {
          setSvgMarkup(svg)
          setMermaidError(false)
        }
      } catch {
        if (!cancelled) {
          setSvgMarkup('')
          setMermaidError(true)
        }
      }
    }
    renderDiagram()
    return () => {
      cancelled = true
    }
  }, [activeMermaid, renderIdPrefix])

  const filteredEndpoints = useMemo(() => {
    const list = endpointsData?.endpoints || []
    if (!endpointSearch.trim()) return list
    const q = endpointSearch.trim().toLowerCase()
    return list.filter(
      (ep) =>
        (ep.path || '').toLowerCase().includes(q) ||
        (ep.httpMethod || '').toLowerCase().includes(q) ||
        (ep.handler || '').toLowerCase().includes(q)
    )
  }, [endpointsData, endpointSearch])

  const handleGenerate = async (force = false) => {
    if (!analysisId) return
    setStatusError(null)
    try {
      const res = await startUnderstanding(analysisId, force)
      setJobStatus((prev) => ({ ...(prev || {}), jobId: res.jobId, status: res.status }))
    } catch (err) {
      setStatusError(extractApiError(err, 'Failed to start understanding job'))
    }
  }

  const handleCopyMermaid = async () => {
    if (!activeMermaid) return
    try {
      await navigator.clipboard.writeText(activeMermaid)
      setCopied(true)
      setTimeout(() => setCopied(false), 1800)
    } catch {
      // ignore clipboard errors
    }
  }

  const handleDownloadSvg = () => {
    if (!svgMarkup) return
    const blob = new Blob([svgMarkup], { type: 'image/svg+xml;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `repopulse-${subTab}-${analysisId}.svg`
    link.click()
    URL.revokeObjectURL(url)
  }

  if (!analysisId) {
    return (
      <div className="panel">
        <div className="empty-state">Run and select a completed analysis first to generate repository understanding.</div>
      </div>
    )
  }

  if (statusLoading && !jobStatus) {
    return (
      <div className="panel">
        <div className="empty-state">Checking understanding status...</div>
      </div>
    )
  }

  if (!jobStatus?.status) {
    return (
      <div className="panel" style={{ textAlign: 'center', padding: '2.5rem 1.5rem' }}>
        <h3 style={{ marginTop: 0 }}>Repository Understanding</h3>
        <p style={{ color: 'var(--text-muted, #64748b)', maxWidth: 520, margin: '0.5rem auto 1.25rem' }}>
          Generate an architectural dependency flowchart, endpoint request-flow sequence diagrams, and plain-English explanations from this repository&apos;s Java source code.
        </p>
        {statusError && (
          <div className="alert alert-danger" style={{ maxWidth: 520, margin: '0 auto 1rem' }}>
            {statusError}
          </div>
        )}
        <button type="button" className="btn btn-primary" onClick={() => handleGenerate(false)}>
          Generate Understanding
        </button>
      </div>
    )
  }

  if (jobStatus.status === 'PENDING' || jobStatus.status === 'RUNNING') {
    return (
      <div className="panel" style={{ textAlign: 'center', padding: '2.5rem 1.5rem' }}>
        <h3 style={{ marginTop: 0 }}>Analyzing Repository Understanding...</h3>
        <p style={{ color: 'var(--text-muted, #64748b)' }}>
          Job #{jobStatus.jobId} is currently <strong>{jobStatus.status}</strong>. Parsing Java sources, call chains, Kafka topics, and JPA tables...
        </p>
      </div>
    )
  }

  if (jobStatus.status === 'FAILED') {
    return (
      <div className="panel">
        <div className="alert alert-danger" style={{ marginBottom: '1rem' }}>
          <strong>Understanding generation failed</strong>
          {jobStatus.errorCode ? ` (${jobStatus.errorCode})` : ''}: {jobStatus.errorMessage || 'Unknown error'}
        </div>
        <button type="button" className="btn btn-primary" onClick={() => handleGenerate(true)}>
          Retry Understanding
        </button>
      </div>
    )
  }

  const activeWarnings = subTab === 'architecture' ? archData?.warnings : flowData?.warnings
  const allWarnings = [
    ...(jobStatus.warnings || []),
    ...(activeWarnings || []),
  ].filter((w, i, arr) => arr.indexOf(w) === i && !dismissedWarnings[w])

  const activeExplanation = subTab === 'architecture' ? archData?.explanation : flowData?.explanation
  const mainExplanationSections = (activeExplanation || []).filter((s) => s.title !== 'Caveat')
  const caveatSection = (activeExplanation || []).find((s) => s.title === 'Caveat')

  const diagramLoading = subTab === 'architecture' ? archLoading : flowLoading
  const activeError = subTab === 'architecture' ? archError : flowError
  const selectedStep = (flowData?.steps || []).find((s) => s.index === selectedStepIndex)

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      {/* Clean Header Bar: Sub-tabs + Actions + View Controls */}
      <div className="panel" style={{ display: 'flex', flexDirection: 'column', gap: '0.9rem' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem' }}>
          <div style={{ display: 'inline-flex', gap: '0.4rem' }}>
            <button
              type="button"
              className={`btn ${subTab === 'architecture' ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => setSubTab('architecture')}
            >
              Architecture
            </button>
            <button
              type="button"
              className={`btn ${subTab === 'flow' ? 'btn-primary' : 'btn-secondary'}`}
              onClick={() => setSubTab('flow')}
            >
              Request Flow
            </button>
          </div>

          <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
            <button type="button" className="btn btn-secondary" onClick={handleCopyMermaid} disabled={!activeMermaid}>
              {copied ? 'Copied!' : 'Copy Mermaid'}
            </button>
            <button type="button" className="btn btn-secondary" onClick={handleDownloadSvg} disabled={!svgMarkup}>
              Download SVG
            </button>
            <button type="button" className="btn btn-secondary" onClick={() => handleGenerate(true)}>
              Regenerate
            </button>
          </div>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', flexWrap: 'wrap', paddingTop: '0.65rem', borderTop: '1px solid rgba(148, 163, 184, 0.18)' }}>
          {subTab === 'architecture' ? (
            <>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.45rem', fontSize: '0.88rem' }}>
                <span style={{ color: 'var(--text-muted, #64748b)' }}>Granularity</span>
                <select
                  value={granularity}
                  onChange={(e) => setGranularity(e.target.value)}
                  style={{ padding: '0.3rem 0.55rem', borderRadius: 6 }}
                >
                  <option value="AUTO">Auto{archData?.granularity && granularity === 'AUTO' ? ` (${archData.granularity})` : ''}</option>
                  <option value="CLASS">Class</option>
                  <option value="MODULE">Module</option>
                  <option value="LAYER">Layer</option>
                </select>
              </label>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.35rem', fontSize: '0.88rem' }}>
                <input type="checkbox" checked={includeDto} onChange={(e) => setIncludeDto(e.target.checked)} />
                DTOs
              </label>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.35rem', fontSize: '0.88rem' }}>
                <input type="checkbox" checked={includeConfig} onChange={(e) => setIncludeConfig(e.target.checked)} />
                Config
              </label>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.35rem', fontSize: '0.88rem' }}>
                <input type="checkbox" checked={includeUtil} onChange={(e) => setIncludeUtil(e.target.checked)} />
                Util/Other
              </label>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.35rem', fontSize: '0.88rem' }}>
                <input type="checkbox" checked={includeEntity} onChange={(e) => setIncludeEntity(e.target.checked)} />
                Entities
              </label>
            </>
          ) : (
            <>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.45rem', fontSize: '0.88rem' }}>
                <span style={{ color: 'var(--text-muted, #64748b)' }}>Max Depth</span>
                <input
                  type="number"
                  min={1}
                  max={15}
                  value={maxDepth}
                  onChange={(e) => setMaxDepth(Math.max(1, Math.min(15, Number(e.target.value) || 8)))}
                  style={{ width: 58, padding: '0.25rem 0.45rem', borderRadius: 6 }}
                />
              </label>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.35rem', fontSize: '0.88rem' }}>
                <input type="checkbox" checked={flowIncludeUtil} onChange={(e) => setFlowIncludeUtil(e.target.checked)} />
                Include Util/Other
              </label>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.35rem', fontSize: '0.88rem' }}>
                <input type="checkbox" checked={includeAsync} onChange={(e) => setIncludeAsync(e.target.checked)} />
                Follow Async Kafka
              </label>
            </>
          )}
        </div>
      </div>

      {/* Endpoint Picker (Request Flow only) */}
      {subTab === 'flow' && (
        <div className="panel" style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
          {endpointsLoading ? (
            <div className="empty-state">Loading HTTP entry points...</div>
          ) : !endpointsData?.endpoints?.length ? (
            <div className="empty-state">{endpointsData?.message || 'No HTTP entry points were detected in this repository.'}</div>
          ) : (
            <>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '0.75rem', flexWrap: 'wrap' }}>
                <strong>Endpoints ({filteredEndpoints.length})</strong>
                <input
                  type="text"
                  placeholder="Filter by path, method, or handler..."
                  value={endpointSearch}
                  onChange={(e) => setEndpointSearch(e.target.value)}
                  style={{ padding: '0.35rem 0.65rem', borderRadius: 6, minWidth: 260 }}
                />
              </div>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.45rem', maxHeight: 140, overflowY: 'auto' }}>
                {filteredEndpoints.map((ep) => {
                  const isSelected = ep.endpointId === selectedEndpointId
                  const methodStyle = HTTP_METHOD_COLORS[ep.httpMethod] || { bg: '#e2e8f0', color: '#334155' }
                  return (
                    <button
                      key={ep.endpointId}
                      type="button"
                      onClick={() => setSelectedEndpointId(ep.endpointId)}
                      className={`btn ${isSelected ? 'btn-primary' : 'btn-secondary'}`}
                      style={{ display: 'inline-flex', alignItems: 'center', gap: '0.45rem', padding: '0.35rem 0.65rem', fontSize: '0.85rem' }}
                    >
                      <span style={{ background: methodStyle.bg, color: methodStyle.color, padding: '0.1rem 0.4rem', borderRadius: 4, fontWeight: 700, fontSize: '0.75rem' }}>
                        {ep.httpMethod}
                      </span>
                      <span>{ep.path}</span>
                      {ep.riskLevel && <RiskBadge level={ep.riskLevel} />}
                    </button>
                  )
                })}
              </div>
            </>
          )}
        </div>
      )}

      {/* Warnings */}
      {allWarnings.map((warning) => (
        <div
          key={warning}
          className="alert alert-info"
          style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '1rem' }}
        >
          <span>
            <strong>{warning}:</strong> {WARNING_MESSAGES[warning] || 'See analysis details for more information.'}
          </span>
          <button
            type="button"
            className="btn btn-secondary"
            style={{ padding: '0.2rem 0.6rem', fontSize: '0.8rem' }}
            onClick={() => setDismissedWarnings((prev) => ({ ...prev, [warning]: true }))}
          >
            Dismiss
          </button>
        </div>
      ))}

      {activeError && <div className="alert alert-danger">{activeError}</div>}

      {/* Full-Width Diagram Viewer */}
      <div className="panel" style={{ overflow: 'hidden' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem', flexWrap: 'wrap', gap: '0.5rem' }}>
          <div style={{ display: 'flex', gap: '0.85rem', fontSize: '0.82rem', flexWrap: 'wrap', alignItems: 'center', color: 'var(--text-muted, #64748b)' }}>
            {subTab === 'architecture' ? (
              <>
                <span><span style={{ display: 'inline-block', width: 10, height: 10, background: '#f8d7da', border: '1px solid #c0392b', marginRight: 4 }} />High risk</span>
                <span><span style={{ display: 'inline-block', width: 10, height: 10, background: '#fff3cd', border: '1px solid #d68910', marginRight: 4 }} />Medium risk</span>
                <span><span style={{ display: 'inline-block', width: 10, height: 10, background: '#d4edda', border: '1px solid #1e8449', marginRight: 4 }} />Low risk</span>
                <span>Solid = dependency/call</span>
                <span>Dashed = Kafka</span>
                <span>Thick = database</span>
              </>
            ) : (
              <span style={{ color: 'inherit' }}>
                {flowData?.endpoint ? (
                  <>
                    <strong>{flowData.endpoint.httpMethod} {flowData.endpoint.path}</strong> &mdash; {flowData.endpoint.handler}
                  </>
                ) : 'Sequence Diagram'}
              </span>
            )}
          </div>

          <div style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', fontSize: '0.82rem' }}>
            <button
              type="button"
              className="btn btn-secondary"
              style={{ padding: '0.15rem 0.45rem', fontSize: '0.8rem' }}
              onClick={() => setZoom((z) => Math.max(50, z - 25))}
              aria-label="Zoom out"
            >
              -
            </button>
            <input
              type="range"
              min={50}
              max={250}
              step={10}
              value={zoom}
              onChange={(e) => setZoom(Number(e.target.value))}
            />
            <button
              type="button"
              className="btn btn-secondary"
              style={{ padding: '0.15rem 0.45rem', fontSize: '0.8rem' }}
              onClick={() => setZoom((z) => Math.min(250, z + 25))}
              aria-label="Zoom in"
            >
              +
            </button>
            <span style={{ minWidth: 42, textAlign: 'right' }}>{zoom}%</span>
            {zoom !== 100 && (
              <button
                type="button"
                className="btn btn-secondary"
                style={{ padding: '0.15rem 0.45rem', fontSize: '0.78rem' }}
                onClick={() => setZoom(100)}
              >
                Reset
              </button>
            )}
          </div>
        </div>

        {diagramLoading ? (
          <div className="empty-state" style={{ minHeight: '540px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
            Rendering diagram...
          </div>
        ) : mermaidError ? (
          <div>
            <div className="alert alert-danger" style={{ marginBottom: '0.75rem' }}>
              The diagram could not be rendered.
            </div>
            <button
              type="button"
              className="btn btn-secondary"
              onClick={() => setShowRawMermaid((v) => !v)}
            >
              {showRawMermaid ? 'Hide Mermaid source' : 'Show Mermaid source'}
            </button>
            {showRawMermaid && (
              <pre style={{ marginTop: '0.75rem', padding: '0.75rem', background: '#0f172a', color: '#e2e8f0', borderRadius: 8, overflowX: 'auto' }}>
                {activeMermaid}
              </pre>
            )}
          </div>
        ) : svgMarkup ? (
          <div
            style={{
              display: 'flex',
              overflow: 'auto',
              minHeight: '540px',
              height: '68vh',
              maxHeight: '760px',
              border: '1px solid rgba(148, 163, 184, 0.2)',
              borderRadius: 8,
              padding: '1rem',
              background: '#ffffff',
            }}
          >
            <style>{`
              .mermaid-svg-stage svg {
                width: 100% !important;
                height: auto !important;
                max-width: none !important;
                display: block;
              }
            `}</style>
            <div
              className="mermaid-svg-stage"
              style={{ width: `${zoom}%`, flexShrink: 0, margin: 'auto' }}
              dangerouslySetInnerHTML={{ __html: svgMarkup }}
            />
          </div>
        ) : (
          <div className="empty-state" style={{ minHeight: '540px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
            No diagram available.
          </div>
        )}
      </div>

      {/* Clean Explanation Cards Below the Diagram */}
      {mainExplanationSections.length > 0 && (
        <div className="panel" style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
          <h3 style={{ margin: 0 }}>{subTab === 'architecture' ? 'Architecture Explanation' : 'Request Flow Explanation'}</h3>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(280px, 1fr))', gap: '1rem' }}>
            {mainExplanationSections.map((section) => (
              <div
                key={section.title}
                style={{
                  padding: '0.9rem 1rem',
                  borderRadius: 8,
                  border: '1px solid rgba(148, 163, 184, 0.2)',
                  background: 'rgba(148, 163, 184, 0.04)',
                }}
              >
                <h4 style={{ margin: '0 0 0.4rem', fontSize: '0.95rem' }}>{section.title}</h4>
                <p style={{ margin: 0, fontSize: '0.9rem', lineHeight: 1.55, color: 'var(--text-secondary, #cbd5e1)' }}>
                  {section.text}
                </p>
              </div>
            ))}
          </div>
          {caveatSection && (
            <p style={{ margin: 0, fontSize: '0.82rem', color: 'var(--text-muted, #94a3b8)', borderTop: '1px solid rgba(148, 163, 184, 0.15)', paddingTop: '0.75rem' }}>
              <strong>Note:</strong> {caveatSection.text}
            </p>
          )}
        </div>
      )}

      {/* Execution Steps (Request Flow only, cleanly below explanation) */}
      {subTab === 'flow' && flowData?.steps?.length > 0 && (
        <div className="panel">
          <h3 style={{ marginTop: 0, marginBottom: '0.75rem' }}>Execution Steps ({flowData.steps.length})</h3>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.4rem' }}>
            {flowData.steps.map((step) => {
              const active = step.index === selectedStepIndex
              return (
                <button
                  key={step.index}
                  type="button"
                  onClick={() => setSelectedStepIndex(step.index)}
                  style={{
                    textAlign: 'left',
                    padding: '0.55rem 0.8rem',
                    borderRadius: 6,
                    border: active ? '1px solid #3b82f6' : '1px solid rgba(148,163,184,0.2)',
                    background: active ? 'rgba(59,130,246,0.1)' : 'transparent',
                    cursor: 'pointer',
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    gap: '0.75rem',
                    color: 'inherit',
                  }}
                >
                  <span style={{ fontSize: '0.9rem' }}>
                    <strong>{step.index}.</strong>{' '}
                    <span style={{ opacity: 0.75, fontSize: '0.8rem' }}>[{step.type}]</span>{' '}
                    {step.from} &rarr; {step.to}: <code>{step.label}</code>
                    {step.async && <span style={{ marginLeft: 6, fontSize: '0.78rem', color: '#818cf8' }}>(async)</span>}
                  </span>
                  {step.riskLevel && <RiskBadge level={step.riskLevel} />}
                </button>
              )
            })}
          </div>

          {selectedStep && (
            <div className="alert alert-info" style={{ marginTop: '0.75rem' }}>
              <strong>Step {selectedStep.index}:</strong>{' '}
              Target <code>{selectedStep.to}</code>
              {selectedStep.layer && <> &middot; Layer: <code>{selectedStep.layer}</code></>}
              {selectedStep.riskLevel && <> &middot; Risk: <strong>{selectedStep.riskLevel}</strong></>}
              {selectedStep.filePath && <> &middot; File: <code>{selectedStep.filePath}</code></>}
            </div>
          )}
        </div>
      )}
    </div>
  )
}
