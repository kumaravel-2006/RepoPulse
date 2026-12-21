import axios from 'axios'

const BACKEND_ORIGIN =
  import.meta.env.VITE_API_BASE_URL ||
  (import.meta.env.DEV ? 'http://localhost:8080' : window.location.origin)

const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '',
  timeout: 60000,
  withCredentials: true,
})

export function getGitHubLoginUrl() {
  return `${BACKEND_ORIGIN}/api/auth/github`
}

export async function getHealth() {
  const { data } = await http.get('/api/health')
  return data
}

export async function getCurrentUser() {
  const { data } = await http.get('/api/auth/me')
  return data
}

export async function logoutSession() {
  await http.post('/api/auth/logout')
}

export async function getRepositories(userId) {
  const params = userId ? { userId } : undefined
  const { data } = await http.get('/api/repositories', { params })
  return data
}

export async function getRepository(repositoryId) {
  const { data } = await http.get(`/api/repositories/${repositoryId}`)
  return data
}

export async function syncRepositories(userId) {
  const { data } = await http.post('/api/repositories/sync', null, {
    params: { userId },
  })
  return data
}

export async function getRepositoryBranches(repositoryId) {
  const { data } = await http.get(`/api/repositories/${repositoryId}/branches`)
  return data
}

export async function getRepositoryCommits(repositoryId, branch) {
  const params = branch ? { branch } : undefined
  const { data } = await http.get(`/api/repositories/${repositoryId}/commits`, { params })
  return data
}

export async function compareRepositoryCommits(repositoryId, oldCommit, newCommit) {
  const { data } = await http.get(`/api/repositories/${repositoryId}/diff`, {
    params: { oldCommit, newCommit },
  })
  return data
}

export async function getRepositoryPushes(repositoryId) {
  const { data } = await http.get(`/api/repositories/${repositoryId}/pushes`)
  return data
}

export async function triggerAnalysis(repositoryId) {
  const { data } = await http.post(`/api/analyses/repositories/${repositoryId}`)
  return data
}

export async function runSyncAnalysis(repositoryId) {
  const { data } = await http.get(`/api/git/analyze/${repositoryId}`)
  return data
}

export async function getAnalysis(analysisId) {
  const { data } = await http.get(`/api/analyses/${analysisId}`)
  return data
}

export async function getAnalysisStatus(analysisId) {
  const { data } = await http.get(`/api/analyses/${analysisId}/status`)
  return data
}

export async function getRepositoryAnalyses(repositoryId, status) {
  const params = status ? { status } : undefined
  const { data } = await http.get(`/api/analyses/repositories/${repositoryId}`, { params })
  return data
}

export async function getLatestRepositoryAnalysis(repositoryId) {
  const { data } = await http.get(`/api/analyses/repositories/${repositoryId}/latest`)
  return data
}

export async function getAllAnalyses(status) {
  const params = status ? { status } : undefined
  const { data } = await http.get('/api/analyses', { params })
  return data
}

export async function getPullRequestAnalyses(repositoryId) {
  const { data } = await http.get(`/api/pull-requests/repositories/${repositoryId}`)
  return data
}

export async function getPullRequestAnalysis(prAnalysisId) {
  const { data } = await http.get(`/api/pull-requests/analyses/${prAnalysisId}`)
  return data
}

export function getWebhookEndpointUrl() {
  return `${BACKEND_ORIGIN}/api/webhooks/github`
}

export async function startUnderstanding(analysisId, force = false) {
  const { data } = await http.post(`/api/analyses/${analysisId}/understanding`, null, {
    params: { force },
  })
  return data
}

export async function getUnderstandingStatus(analysisId) {
  const { data } = await http.get(`/api/analyses/${analysisId}/understanding/status`)
  return data
}

export async function getArchitectureView(analysisId, params = {}) {
  const { data } = await http.get(`/api/analyses/${analysisId}/architecture`, { params })
  return data
}

export async function getUnderstandingEndpoints(analysisId) {
  const { data } = await http.get(`/api/analyses/${analysisId}/endpoints`)
  return data
}

export async function getRequestFlow(analysisId, params = {}) {
  const { data } = await http.get(`/api/analyses/${analysisId}/flow`, { params })
  return data
}
