import { useState } from 'react'
import { compareRepositoryCommits, getRepositoryCommits } from '../../services/api'
import { extractApiError, formatDateTime, shortSha } from '../../utils/formatters'

export default function CommitsTab({ repositoryId, branches, commits, loading, onReload }) {
  const [selectedBranch, setSelectedBranch] = useState('')
  const [branchCommits, setBranchCommits] = useState(null)
  const [branchLoading, setBranchLoading] = useState(false)
  const [oldCommit, setOldCommit] = useState('')
  const [newCommit, setNewCommit] = useState('')
  const [diffEntries, setDiffEntries] = useState(null)
  const [diffLoading, setDiffLoading] = useState(false)
  const [diffError, setDiffError] = useState(null)

  const displayedCommits = branchCommits !== null ? branchCommits : commits

  const handleBranchChange = async (branch) => {
    setSelectedBranch(branch)
    if (!branch) {
      setBranchCommits(null)
      return
    }
    setBranchLoading(true)
    try {
      const list = await getRepositoryCommits(repositoryId, branch)
      setBranchCommits(Array.isArray(list) ? list : [])
    } finally {
      setBranchLoading(false)
    }
  }

  const handleCompare = async (e) => {
    e.preventDefault()
    if (!oldCommit.trim() || !newCommit.trim()) return
    setDiffLoading(true)
    setDiffError(null)
    try {
      const result = await compareRepositoryCommits(repositoryId, oldCommit.trim(), newCommit.trim())
      setDiffEntries(Array.isArray(result) ? result : [])
    } catch (err) {
      setDiffError(extractApiError(err, 'Failed to compare commits'))
    } finally {
      setDiffLoading(false)
    }
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
      <div className="card">
        <div className="card-header">
          <h3 className="card-title">Branches ({branches.length})</h3>
          <button type="button" className="btn btn-secondary btn-sm" onClick={onReload} disabled={loading}>
            {loading ? 'Loading...' : 'Refresh Git Data'}
          </button>
        </div>
        {branches.length === 0 ? (
          <div style={{ color: 'var(--text-secondary)', fontSize: '0.88rem' }}>No branches loaded.</div>
        ) : (
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.5rem' }}>
            {branches.map((branch) => (
              <span key={branch} className="badge badge-neutral mono">
                {branch}
              </span>
            ))}
          </div>
        )}
      </div>

      <div className="card">
        <div className="card-header">
          <div>
            <h3 className="card-title">Compare Commits (Git Diff)</h3>
            <p className="section-subtitle">Select or paste two commit SHAs to inspect added, modified, and deleted files</p>
          </div>
        </div>

        <form onSubmit={handleCompare} style={{ display: 'flex', gap: '0.65rem', flexWrap: 'wrap', alignItems: 'center' }}>
          <input
            type="text"
            className="input mono"
            placeholder="Base / Old Commit SHA"
            value={oldCommit}
            onChange={(e) => setOldCommit(e.target.value)}
            style={{ flex: 1, minWidth: '210px' }}
          />
          <span style={{ color: 'var(--text-muted)' }}>&rarr;</span>
          <input
            type="text"
            className="input mono"
            placeholder="Head / New Commit SHA"
            value={newCommit}
            onChange={(e) => setNewCommit(e.target.value)}
            style={{ flex: 1, minWidth: '210px' }}
          />
          <button
            type="submit"
            className="btn btn-primary"
            disabled={diffLoading || !oldCommit.trim() || !newCommit.trim()}
          >
            {diffLoading ? 'Comparing...' : 'Compare Commits'}
          </button>
        </form>

        {diffError && (
          <div className="alert alert-error" style={{ marginTop: '0.85rem' }}>
            {diffError}
          </div>
        )}

        {diffEntries !== null && (
          <div style={{ marginTop: '1rem' }}>
            {diffEntries.length === 0 ? (
              <div style={{ color: 'var(--text-secondary)', fontSize: '0.88rem' }}>No file differences found.</div>
            ) : (
              diffEntries.map((line, idx) => {
                const upper = line.toUpperCase()
                const cls = upper.startsWith('ADD')
                  ? 'diff-line diff-add'
                  : upper.startsWith('DELETE') || upper.startsWith('REMOVED')
                    ? 'diff-line diff-delete'
                    : 'diff-line diff-modify'
                return (
                  <div key={idx} className={cls}>
                    {line}
                  </div>
                )
              })
            )}
          </div>
        )}
      </div>

      <div className="card">
        <div className="card-header" style={{ flexWrap: 'wrap' }}>
          <h3 className="card-title">Commit History ({displayedCommits.length})</h3>
          {branches.length > 0 && (
            <select
              className="select"
              value={selectedBranch}
              onChange={(e) => handleBranchChange(e.target.value)}
            >
              <option value="">Default Branch</option>
              {branches.map((b) => (
                <option key={b} value={b}>{b}</option>
              ))}
            </select>
          )}
        </div>
        {loading || branchLoading ? (
          <div className="empty-state">Loading commits...</div>
        ) : displayedCommits.length === 0 ? (
          <div className="empty-state">No commits available.</div>
        ) : (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>SHA</th>
                  <th>Message</th>
                  <th>Author</th>
                  <th>Date</th>
                  <th>Diff Select</th>
                </tr>
              </thead>
              <tbody>
                {displayedCommits.map((commit) => (
                  <tr key={commit.hash}>
                    <td className="mono" style={{ color: 'var(--accent-primary)' }}>{shortSha(commit.hash)}</td>
                    <td>{commit.message}</td>
                    <td>{commit.author}</td>
                    <td style={{ color: 'var(--text-secondary)', whiteSpace: 'nowrap' }}>
                      {formatDateTime(commit.timestamp)}
                    </td>
                    <td>
                      <div style={{ display: 'flex', gap: '0.35rem' }}>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => setOldCommit(commit.hash)}
                        >
                          Old
                        </button>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => setNewCommit(commit.hash)}
                        >
                          New
                        </button>
                      </div>
                    </td>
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
