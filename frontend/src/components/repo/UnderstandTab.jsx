import { useEffect, useId, useState } from 'react'
import mermaid from 'mermaid'
import {
  getArchitectureView,
  getUnderstandingStatus,
  startUnderstanding,
} from '../../services/api'
import { extractApiError } from '../../utils/formatters'

mermaid.initialize({
  startOnLoad: false,
  securityLevel: 'strict',
  theme: 'default',
})

const WARNING_MESSAGES = {
  TRUNCATED: 'Showing the top 60 most connected classes because the repository exceeds the class-node limit.',
  GRANULARITY_REDUCED: 'Diagram granularity was automatically reduced to keep edge count readable.',
  FILE_LIMIT_REACHED: 'Only the first 5,000 Java source files were parsed.',
  LOW_RESOLUTION: 'Many calls could not be statically resolved, so the view may be incomplete.',
}

export default function UnderstandTab({ analysis }) {
  const analysisId = analysis?.analysisId
  const renderIdPrefix = useId().replace(/[^a-zA-Z0-9_-]/g, '')

  const [jobStatus, setJobStatus] = useState(null)
  const [statusLoading, setStatusLoading] = useState(Boolean(analysisId))
  const [statusError, setStatusError] = useState(null)

  const [granularity, setGranularity] = useState('AUTO')
  const [includeDto, setIncludeDto] = useState(false)
  const [includeConfig, setIncludeConfig] = useState(false)
  const [includeUtil, setIncludeUtil] = useState(false)
  const [includeEntity, setIncludeEntity] = useState(false)

  const [archData, setArchData] = useState(null)
  const [archLoading, setArchLoading] = useState(false)
  const [archError, setArchError] = useState(null)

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

  // Poll every 2 seconds while PENDING or RUNNING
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
    if (!analysisId || jobStatus?.status !== 'COMPLETED') return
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
        if (!cancelled) {
          setArchData(data)
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setArchError(extractApiError(err, 'Failed to load architecture view'))
        }
      })
      .finally(() => {
        if (!cancelled) {
          setArchLoading(false)
        }
      })
    return () => {
      cancelled = true
    }
  }, [analysisId, jobStatus?.status, granularity, includeDto, includeConfig, includeUtil, includeEntity])

  // Render Mermaid diagram whenever archData.mermaid changes
  useEffect(() => {
    let cancelled = false
    async function renderDiagram() {
      if (!archData?.mermaid) {
        setSvgMarkup('')
        setMermaidError(false)
        return
      }
      try {
        const uniqueId = `mermaid-${renderIdPrefix}-${Date.now()}`
        const { svg } = await mermaid.render(uniqueId, archData.mermaid)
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
  }, [archData?.mermaid, renderIdPrefix])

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
    if (!archData?.mermaid) return
    try {
      await navigator.clipboard.writeText(archData.mermaid)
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
    link.download = `repopulse-architecture-${analysisId}.svg`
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
      <div className="panel" style={{ textAlign: 'center', padding: '2.25rem 1.5rem' }}>
        <h3 style={{ marginTop: 0 }}>Repository Understanding</h3>
        <p style={{ color: 'var(--text-muted, #64748b)', maxWidth: 520, margin: '0.5rem auto 1.25rem' }}>
          Generate an architectural dependency flowchart and plain-English explanation from this repository&apos;s Java source code.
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
      <div className="panel" style={{ textAlign: 'center', padding: '2.25rem 1.5rem' }}>
        <h3 style={{ marginTop: 0 }}>Analyzing Repository Architecture...</h3>
        <p style={{ color: 'var(--text-muted, #64748b)' }}>
          Job #{jobStatus.jobId} is currently <strong>{jobStatus.status}</strong>. Parsing Java sources and building dependency graph...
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

  const allWarnings = [
    ...(jobStatus.warnings || []),
    ...(archData?.warnings || []),
  ].filter((w, i, arr) => arr.indexOf(w) === i && !dismissedWarnings[w])

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
      {/* Sub-tab header + controls */}
      <div className="panel" style={{ display: 'flex', flexWrap: 'wrap', gap: '1rem', alignItems: 'center', justifyContent: 'space-between' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', flexWrap: 'wrap' }}>
          <span className="btn btn-primary" style={{ pointerEvents: 'none' }}>Architecture</span>
          <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', fontSize: '0.9rem' }}>
            <span>Granularity:</span>
            <select
              value={granularity}
              onChange={(e) => setGranularity(e.target.value)}
              style={{ padding: '0.3rem 0.5rem', borderRadius: 6 }}
            >
              <option value="AUTO">Auto{archData?.granularity && granularity === 'AUTO' ? ` (${archData.granularity})` : ''}</option>
              <option value="CLASS">Class</option>
              <option value="MODULE">Module</option>
              <option value="LAYER">Layer</option>
            </select>
          </label>
          <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.3rem', fontSize: '0.88rem' }}>
            <input type="checkbox" checked={includeDto} onChange={(e) => setIncludeDto(e.target.checked)} />
            DTOs
          </label>
          <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.3rem', fontSize: '0.88rem' }}>
            <input type="checkbox" checked={includeConfig} onChange={(e) => setIncludeConfig(e.target.checked)} />
            Config
          </label>
          <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.3rem', fontSize: '0.88rem' }}>
            <input type="checkbox" checked={includeUtil} onChange={(e) => setIncludeUtil(e.target.checked)} />
            Util/Other
          </label>
          <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.3rem', fontSize: '0.88rem' }}>
            <input type="checkbox" checked={includeEntity} onChange={(e) => setIncludeEntity(e.target.checked)} />
            Entities
          </label>
        </div>

        <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
          <button type="button" className="btn btn-secondary" onClick={handleCopyMermaid} disabled={!archData?.mermaid}>
            {copied ? 'Copied!' : 'Copy Mermaid source'}
          </button>
          <button type="button" className="btn btn-secondary" onClick={handleDownloadSvg} disabled={!svgMarkup}>
            Download SVG
          </button>
          <button type="button" className="btn btn-secondary" onClick={() => handleGenerate(true)}>
            Regenerate
          </button>
        </div>
      </div>

      {/* Warnings banner */}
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

      {archError && <div className="alert alert-danger">{archError}</div>}

      {/* Main split: Diagram (~65%) + Explanation (~35%) */}
      <div style={{ display: 'grid', gridTemplateColumns: 'minmax(0, 1.85fr) minmax(280px, 1fr)', gap: '1rem', alignItems: 'start' }}>
        <div className="panel" style={{ overflow: 'hidden' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem', flexWrap: 'wrap', gap: '0.5rem' }}>
            <div style={{ display: 'flex', gap: '0.75rem', fontSize: '0.8rem', flexWrap: 'wrap', alignItems: 'center' }}>
              <span><span style={{ display: 'inline-block', width: 10, height: 10, background: '#f8d7da', border: '1px solid #c0392b', marginRight: 4 }} />High risk</span>
              <span><span style={{ display: 'inline-block', width: 10, height: 10, background: '#fff3cd', border: '1px solid #d68910', marginRight: 4 }} />Medium risk</span>
              <span><span style={{ display: 'inline-block', width: 10, height: 10, background: '#d4edda', border: '1px solid #1e8449', marginRight: 4 }} />Low risk</span>
              <span>Solid = dependency/call</span>
              <span>Dashed = Kafka event</span>
              <span>Thick = database</span>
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

          {archLoading ? (
            <div className="empty-state" style={{ minHeight: '560px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
              Rendering architecture diagram...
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
                  {archData?.mermaid}
                </pre>
              )}
            </div>
          ) : svgMarkup ? (
            <div
              style={{
                display: 'flex',
                overflow: 'auto',
                minHeight: '560px',
                height: '72vh',
                maxHeight: '780px',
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
            <div className="empty-state" style={{ minHeight: '560px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
              No diagram available.
            </div>
          )}
        </div>

        <div className="panel" style={{ display: 'flex', flexDirection: 'column', gap: '0.9rem' }}>
          <h3 style={{ margin: 0 }}>Architecture Explanation</h3>
          {(archData?.explanation || []).map((section) => (
            <div key={section.title}>
              <h4 style={{ margin: '0 0 0.25rem', fontSize: '0.95rem' }}>{section.title}</h4>
              <p style={{ margin: 0, fontSize: '0.9rem', lineHeight: 1.5, color: 'var(--text-secondary, #334155)' }}>
                {section.text}
              </p>
            </div>
          ))}
        </div>
      </div>
    </div>
  )
}
