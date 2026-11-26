import { useMemo, useState } from 'react'

export default function CodeSmellsTab({ details }) {
  const smells = useMemo(() => details?.codeSmells || [], [details])
  const [typeFilter, setTypeFilter] = useState('ALL')
  const [search, setSearch] = useState('')

  const types = useMemo(() => {
    const set = new Set(smells.map((s) => s.smellType).filter(Boolean))
    return ['ALL', ...Array.from(set)]
  }, [smells])

  const filtered = useMemo(() => {
    const term = search.trim().toLowerCase()
    return smells.filter((s) => {
      if (typeFilter !== 'ALL' && s.smellType !== typeFilter) return false
      if (!term) return true
      return (
        s.className?.toLowerCase().includes(term) ||
        s.methodName?.toLowerCase().includes(term) ||
        s.message?.toLowerCase().includes(term) ||
        s.smellType?.toLowerCase().includes(term)
      )
    })
  }, [smells, typeFilter, search])

  if (!details) {
    return (
      <div className="card empty-state">
        Run a repository analysis to detect Long Method, Large Class, Deep Nesting, Too Many Parameters, Empty Catch, and Duplicate Code smells.
      </div>
    )
  }

  return (
    <div className="card">
      <div className="card-header" style={{ flexWrap: 'wrap' }}>
        <div>
          <h3 className="card-title">Detected Code Smells ({filtered.length})</h3>
          <p className="section-subtitle">Static AST detectors across all parsed Java classes and methods</p>
        </div>
        <div style={{ display: 'flex', gap: '0.6rem', flexWrap: 'wrap' }}>
          <select
            className="select"
            value={typeFilter}
            onChange={(e) => setTypeFilter(e.target.value)}
          >
            {types.map((t) => (
              <option key={t} value={t}>{t}</option>
            ))}
          </select>
          <input
            type="search"
            className="input"
            placeholder="Search class or method..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
        </div>
      </div>

      {filtered.length === 0 ? (
        <div className="empty-state">No code smells match the selected filter.</div>
      ) : (
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Smell Type</th>
                <th>Location</th>
                <th>Line</th>
                <th>Actual / Threshold</th>
                <th>Message</th>
              </tr>
            </thead>
            <tbody>
              {filtered.map((smell, idx) => (
                <tr key={`${smell.smellType}-${smell.className}-${smell.lineNumber}-${idx}`}>
                  <td>
                    <span className="badge badge-medium mono">{smell.smellType}</span>
                  </td>
                  <td className="mono">
                    {smell.className}
                    {smell.methodName ? `.${smell.methodName}()` : ''}
                  </td>
                  <td className="mono">{smell.lineNumber || '—'}</td>
                  <td className="mono">
                    {smell.actualValue} / {smell.threshold}
                  </td>
                  <td style={{ color: 'var(--text-secondary)' }}>{smell.message}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
