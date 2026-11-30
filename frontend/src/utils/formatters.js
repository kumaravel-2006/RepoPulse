export function formatDateTime(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString(undefined, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
}

export function shortSha(sha) {
  if (!sha) return '—'
  return sha.length > 7 ? sha.slice(0, 7) : sha
}

export function formatNumber(value, decimals = 2) {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '0'
  const num = Number(value)
  return Number.isInteger(num) ? String(num) : num.toFixed(decimals)
}

export function getRiskColor(levelOrScore) {
  if (levelOrScore === 'HIGH' || (typeof levelOrScore === 'number' && levelOrScore >= 66.67)) {
    return 'var(--risk-high)'
  }
  if (levelOrScore === 'MEDIUM' || (typeof levelOrScore === 'number' && levelOrScore >= 33.33)) {
    return 'var(--risk-medium)'
  }
  return 'var(--risk-low)'
}

export function computeHealthGrade(riskScore) {
  if (riskScore === null || riskScore === undefined || Number.isNaN(Number(riskScore))) {
    return '—'
  }
  const score = Number(riskScore)
  if (score <= 25) return 'A'
  if (score <= 45) return 'B'
  if (score <= 65) return 'C'
  if (score <= 80) return 'D'
  return 'F'
}

export function extractApiError(error, fallback = 'An unexpected error occurred') {
  return (
    error?.response?.data?.message ||
    error?.response?.data?.error ||
    error?.message ||
    fallback
  )
}
