import axios from 'axios'

const TOKEN_STORAGE_KEY = 'trustmesh_token'
const USER_STORAGE_KEY = 'trustmesh_user'

let unauthorizedHandler = null

export const setUnauthorizedHandler = (handler) => {
  unauthorizedHandler = handler
}

export const getStoredToken = () => {
  try {
    return localStorage.getItem(TOKEN_STORAGE_KEY)
  } catch {
    return null
  }
}

export const getStoredUserRole = () => {
  try {
    const raw = localStorage.getItem(USER_STORAGE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw)
    return parsed?.role ?? null
  } catch {
    return null
  }
}

export const setStoredToken = (token) => {
  try {
    if (token) {
      localStorage.setItem(TOKEN_STORAGE_KEY, token)
    } else {
      localStorage.removeItem(TOKEN_STORAGE_KEY)
    }
  } catch {
    // Ignore storage errors in restricted contexts
  }
}

const apiClient = axios.create({
  baseURL: '/api',
  headers: {
    'Content-Type': 'application/json',
  },
  timeout: 15000,
})

apiClient.interceptors.request.use((config) => {
  const token = getStoredToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  const role = getStoredUserRole()
  if (role) {
    config.headers['X-User-Role'] = role
  }
  if (config.data instanceof FormData) {
    if (typeof config.headers?.delete === 'function') {
      config.headers.delete('Content-Type')
    } else {
      delete config.headers['Content-Type']
    }
  }
  return config
})

apiClient.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error?.response?.status
    const requestUrl = error?.config?.url ?? ''
    const isAuthEntry =
      requestUrl.includes('/auth/login') || requestUrl.includes('/auth/register-company')

    if (status === 401 && !isAuthEntry && typeof unauthorizedHandler === 'function') {
      unauthorizedHandler()
    }
    return Promise.reject(error)
  }
)

const unwrap = (promise) => promise.then((response) => response.data)

// Auth (/auth)
export const loginUser = (payload) =>
  unwrap(apiClient.post('/auth/login', payload))

export const registerCompany = (payload) =>
  unwrap(apiClient.post('/auth/register-company', payload))

export const getCurrentUser = () =>
  unwrap(apiClient.get('/auth/me'))

export const getOrgUsers = () =>
  unwrap(apiClient.get('/auth/users'))

export const createOrgUser = (payload) =>
  unwrap(apiClient.post('/auth/users', payload))

// Datasets (/datasets)
export const getDatasets = (params) =>
  unwrap(apiClient.get('/datasets', { params }))

export const getDatasetById = (id) =>
  unwrap(apiClient.get(`/datasets/${id}`))

export const getDatasetVersions = (id) =>
  unwrap(apiClient.get(`/datasets/${id}/versions`))

export const getDatasetHistory = (id) =>
  unwrap(apiClient.get(`/datasets/${id}/history`))

export const compareDatasetVersions = (id, params) =>
  unwrap(apiClient.get(`/datasets/${id}/compare`, { params }))

export const registerDataset = (payload) =>
  unwrap(apiClient.post('/datasets/register', payload))

export const verifyDataset = (id, payload) =>
  unwrap(apiClient.post(`/datasets/${id}/verify-upload`, payload))

export const deleteDataset = (id) =>
  unwrap(apiClient.delete(`/datasets/${id}`))

// Models (/models)
export const getModels = (params) =>
  unwrap(apiClient.get('/models', { params }))

export const getModelHistory = (id) =>
  unwrap(apiClient.get(`/models/${id}/history`))

export const getAllModelHistory = () =>
  unwrap(apiClient.get('/models/history'))

export const getModelById = (id) =>
  unwrap(apiClient.get(`/models/${id}`))

export const registerModel = (payload) =>
  unwrap(apiClient.post('/models/register', payload))

export const approveModel = (id, payload) =>
  unwrap(apiClient.post(`/models/${id}/approve`, payload))

export const verifyModel = (id, payload) =>
  unwrap(apiClient.post(`/models/${id}/verify-integrity`, payload))

export const deleteModel = (id) =>
  unwrap(apiClient.delete(`/models/${id}`))

// Real-Time Model Monitoring (/monitor)
export const getMonitors = () =>
  unwrap(apiClient.get('/monitor'))

export const getMonitorAllowedRoots = () =>
  unwrap(apiClient.get('/monitor/allowed-roots'))

export const startMonitor = (payload) =>
  unwrap(apiClient.post('/monitor/start', payload))

export const stopMonitor = (id) =>
  unwrap(apiClient.post(`/monitor/${id}/stop`))

export const restartMonitor = (id) =>
  unwrap(apiClient.post(`/monitor/${id}/restart`))

export const getMonitorHistory = (monitorId) =>
  unwrap(
    apiClient.get(monitorId ? `/monitor/${monitorId}/history` : '/monitor/history')
  )

// Inferences (/inferences)
export const getInferences = (params) =>
  unwrap(apiClient.get('/inferences', { params }))

export const getDriftAnalysis = (params) =>
  unwrap(apiClient.get('/inferences/drift-analysis', { params }))

export const getInferenceById = (id) =>
  unwrap(apiClient.get(`/inferences/${id}`))

export const logInference = (payload) =>
  unwrap(apiClient.post('/inferences/log', payload))

export const verifyInference = (id, payload) =>
  unwrap(apiClient.post(`/inferences/${id}/verify`, payload))

// Provenance (/provenance)
export const getDashboardSummary = () =>
  unwrap(apiClient.get('/provenance/dashboard-summary'))

export const getProvenanceTrace = (inferenceId) =>
  unwrap(apiClient.get(`/provenance/trace/${inferenceId}`))

export const getProvenance = (params) =>
  unwrap(apiClient.get('/provenance', { params }))

export const getProvenanceById = (id) =>
  unwrap(apiClient.get(`/provenance/${id}`))

export const getDatasetProvenance = (datasetId) =>
  unwrap(apiClient.get(`/provenance/datasets/${datasetId}`))

// Incident Management (/incidents)
export const getIncidents = (params) =>
  unwrap(apiClient.get('/incidents', { params }))

export const getIncidentById = (id) =>
  unwrap(apiClient.get(`/incidents/${id}`))

export const updateIncidentStatus = (id, payload) =>
  unwrap(apiClient.patch(`/incidents/${id}/status`, payload))

export const getModelProvenance = (modelId) =>
  unwrap(apiClient.get(`/provenance/models/${modelId}`))

export const getInferenceProvenance = (inferenceId) =>
  unwrap(apiClient.get(`/provenance/inferences/${inferenceId}`))

export const verifyProvenanceChain = (id) =>
  unwrap(apiClient.post(`/provenance/${id}/verify`))

// Autonomous Copilot Agent (/agent)
export const chatWithAgent = (payload) =>
  unwrap(apiClient.post('/agent/chat', payload))

export const executeAgentRemediation = (payload) =>
  unwrap(apiClient.post('/agent/remediate', payload))

const trustmeshApi = {
  client: apiClient,
  auth: {
    login: loginUser,
    registerCompany,
    me: getCurrentUser,
    listUsers: getOrgUsers,
    createUser: createOrgUser,
  },
  datasets: {
    list: getDatasets,
    getById: getDatasetById,
    register: registerDataset,
    verify: verifyDataset,
    remove: deleteDataset,
  },
  models: {
    list: getModels,
    getById: getModelById,
    register: registerModel,
    approve: approveModel,
    verify: verifyModel,
    remove: deleteModel,
  },
  inferences: {
    list: getInferences,
    getById: getInferenceById,
    log: logInference,
    verify: verifyInference,
  },
  provenance: {
    dashboardSummary: getDashboardSummary,
    trace: getProvenanceTrace,
    list: getProvenance,
    getById: getProvenanceById,
    byDataset: getDatasetProvenance,
    byModel: getModelProvenance,
    byInference: getInferenceProvenance,
    verifyChain: verifyProvenanceChain,
  },
  agent: {
    chat: chatWithAgent,
    remediate: executeAgentRemediation,
  },
}

export default trustmeshApi
