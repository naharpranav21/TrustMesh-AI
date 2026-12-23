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

export const registerDataset = (payload) =>
  unwrap(apiClient.post('/datasets/register', payload))

export const verifyDataset = (id, payload) =>
  unwrap(apiClient.post(`/datasets/${id}/verify-upload`, payload))

export const deleteDataset = (id) =>
  unwrap(apiClient.delete(`/datasets/${id}`))

// Models (/models)
export const getModels = (params) =>
  unwrap(apiClient.get('/models', { params }))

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

// Inferences (/inferences)
export const getInferences = (params) =>
  unwrap(apiClient.get('/inferences', { params }))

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

// Offline Demo Fallback partitioned by Organization
const DEMO_FALLBACK_BY_ORG = {
  'aerovision-defense': {
    summary: {
      verifiedDatasets: 2,
      approvedModels: 2,
      flaggedModels: 1,
      monitoredInferences: 15,
      tamperingAlerts: 2,
      driftNotices: 2,
      pipelineHealth: {
        datasetMerkleVerificationRate: 100,
        modelSignatureCoverage: 66.7,
        inferenceBaselineStability: 80.0,
      },
      incidents: [
        {
          id: 'inc-aero-1',
          kind: 'TAMPER',
          severity: 'CRITICAL',
          title: 'Live AI file changed on yolov8-traffic-detector (v1.0.0)',
          detail: 'Saved original file ID d586321c9aff... does not match live file 57bbb1fe92e3...',
          source: 'Check AI Brain (Model)',
          actor: 'approver@aerovision.ai',
          timestamp: '2026-12-08T14:20:00Z',
        },
        {
          id: 'inc-aero-2',
          kind: 'DRIFT',
          severity: 'MEDIUM',
          title: 'Camera lighting changed on yolov8-traffic-detector (v1.0.0)',
          detail: 'Traffic camera photos got darker/rainy compared to traffic-cam-v1 baseline.',
          source: 'Live AI History',
          actor: 'edge-cam-junction-4',
          timestamp: '2026-12-08T14:05:00Z',
        },
      ],
    },
    datasets: [
      {
        id: 'ds-aero-1',
        name: 'traffic-cam-v1',
        versionCount: 1,
        latestMerkleRoot: 'a7b39f4e812c09d44f08e16a3d5b2019c7e4f8a21d0c3b6f9e1a44d28b50c713',
        contributor: 'engineer@aerovision.ai',
        status: 'VERIFIED',
        updatedAt: '2026-12-08T10:10:00Z',
      },
      {
        id: 'ds-aero-2',
        name: 'highway-signs-v2',
        versionCount: 1,
        latestMerkleRoot: 'f91c22b08d47e6a31094c51822d04e77b139a6f4c8e2017d55b8a42c90e14d88',
        contributor: 'engineer@aerovision.ai',
        status: 'VERIFIED',
        updatedAt: '2026-12-08T11:30:00Z',
      },
    ],
    models: [
      {
        id: 'mod-aero-1',
        name: 'yolov8-traffic-detector',
        versionTag: 'v1.0.0',
        datasetVersion: 'traffic-cam-v1 · v1',
        sha256: '4c8f11e2a93d74b0c51e82a9d63f1047b2c8e91d4f6a3072c8b5e19a04d73f62',
        rsaVerified: true,
        rsaStatusLabel: 'Approved by Admin',
        status: 'APPROVED',
        contributor: 'approver@aerovision.ai',
        updatedAt: '2026-12-08T12:45:00Z',
      },
      {
        id: 'mod-aero-2',
        name: 'yolov8-night-patch',
        versionTag: 'v1.1.0-unverified',
        datasetVersion: 'traffic-cam-v1 · v1',
        sha256: 'b239d1b9e8be711e1125afe5745fc66283b46dbd001a1fb311eab293c7a2fa63',
        rsaVerified: false,
        rsaStatusLabel: 'Not Approved Yet',
        status: 'FLAGGED',
        contributor: 'engineer@aerovision.ai',
        updatedAt: '2026-12-08T13:10:00Z',
      },
    ],
    inferences: [
      {
        id: 'inf-aero-1',
        timestamp: '2026-12-08T14:20:00Z',
        modelName: 'yolov8-traffic-detector',
        modelVersion: 'v1.0.0',
        inputSha256: 'd81c44b92e1a03f7b6c8e294a15d3087f24c9b1e60a8d735c4e2910b8f7a6321',
        prediction: 'VEHICLE_DETECTED',
        confidence: 0.94,
        environment: 'edge-cam-junction-4',
        status: 'TRUSTED',
        datasetName: 'traffic-cam-v1',
        datasetVersion: 'v1',
        datasetContributor: 'engineer@aerovision.ai',
        modelContributor: 'approver@aerovision.ai',
      },
    ],
  },
  'medscan-diagnostics': {
    summary: {
      verifiedDatasets: 1,
      approvedModels: 1,
      flaggedModels: 0,
      monitoredInferences: 1,
      tamperingAlerts: 0,
      driftNotices: 0,
      pipelineHealth: {
        datasetMerkleVerificationRate: 100,
        modelSignatureCoverage: 100,
        inferenceBaselineStability: 100,
      },
      incidents: [],
    },
    datasets: [
      {
        id: 'ds-med-1',
        name: 'chest-xray-triage',
        versionCount: 1,
        latestMerkleRoot: 'c4e82a19d7b306f18e2a94c510d7f3e6a82b4c910d5e7f2a8c1b304e9d6a5f12',
        contributor: 'admin@medscan.io',
        status: 'VERIFIED',
        updatedAt: '2026-12-04T09:15:00Z',
      },
    ],
    models: [
      {
        id: 'mod-med-1',
        name: 'radiology-triage-vit',
        versionTag: 'v1.0.0',
        datasetVersion: 'chest-xray-triage · v1',
        sha256: '9e41b2c7d8a305f6e12a84c903d7b5e2a61c8f3d90e4b7a2c5d81f6e3a90b421',
        rsaVerified: true,
        rsaStatusLabel: 'RSA-2048 Verified',
        status: 'APPROVED',
        contributor: 'admin@medscan.io',
        updatedAt: '2026-12-04T15:30:00Z',
      },
    ],
    inferences: [
      {
        id: 'inf-med-1',
        timestamp: '2026-12-05T14:15:00Z',
        modelName: 'radiology-triage-vit',
        modelVersion: 'v1.0.0',
        inputSha256: '7b3a91c4e2d805f1a6c394b820e5d7f3a19c4b82e60d5a3f8c2e190b7d4a6513',
        prediction: 'NORMAL_SCAN',
        confidence: 0.97,
        environment: 'clinic-eu-central-1',
        status: 'TRUSTED',
        datasetName: 'chest-xray-triage',
        datasetVersion: 'v1',
        datasetContributor: 'admin@medscan.io',
        modelContributor: 'admin@medscan.io',
      },
    ],
  },
}

export function getDemoDataForOrg(orgSlug) {
  return DEMO_FALLBACK_BY_ORG[orgSlug] ?? DEMO_FALLBACK_BY_ORG['aerovision-defense']
}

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
