import { request } from './request'



export interface LlmConfigView {
  id: number
  name: string
  provider: string
  modelName: string
  apiKeyMasked: string | null
  baseUrl: string
  status: number
  isDefault: number
  description?: string | null
 
  promptLimitTokens?: number
 
  modelType?: number
 
  embeddingDimension?: number | null
}

export interface LlmConfigSavePayload {
  name: string
  provider: string
  modelName: string
  apiKey?: string | null
  baseUrl?: string | null
  status: number
  isDefault: number
  description?: string | null
  promptLimitTokens?: number | null
  modelType?: number | null
  embeddingDimension?: number | null
}

export interface LlmOption {
  id: number
  name: string
  provider: string
  modelName: string
  baseUrl: string
}

export interface ProjectLlmConfigView {
  llmConfigId: number | null
  llmConfigName: string | null
  configRowMissing: boolean
  options: LlmOption[]
}


export interface GoldenDriftVerdict {
  id: number
  templateDomain: string
  templateName: string
  candidateVersionId: number
  controlVersionId: number
  packName: string
  packVersion: number | null
  snapshotDigest: string
  sampleTotal: number
  driftedCount: number
  driftPercentPp: number
  thresholdPp: number
  passed: boolean
  note: string | null
  createdAt: string
  
  comparisonKind: string

  controlRef: string | null

  candidateRef: string | null

  /** Pipeline axis: exact recall percentage, null on the other axes. */
  recallPercent: number | null

  /** Pipeline axis: exact precision percentage, null on the other axes. */
  precisionPercent: number | null

  /** Pipeline axis: exact anchorless-output percentage, null on the other axes. */
  hallucinationPercent: number | null

  /** Pipeline axis: semantic recall percentage; null when the embedding route
   *  was unavailable or the row predates the semantic axis. */
  semanticRecallPercent: number | null

  semanticPrecisionPercent: number | null

  semanticHallucinationPercent: number | null
}

export interface GoldenDriftPageView {
  rows: GoldenDriftVerdict[]
  total: number
  page: number
  pageSize: number
}


export function listLlmConfigs(modelType?: number | null): Promise<LlmConfigView[]> {
  return request<LlmConfigView[]>({ url: '/llm-configs', method: 'get', params: modelType == null ? undefined : { modelType } })
}


export function createLlmConfig(payload: LlmConfigSavePayload): Promise<LlmConfigView> {
  return request<LlmConfigView>({ url: '/llm-configs', method: 'post', data: payload })
}


export function updateLlmConfig(id: number, payload: LlmConfigSavePayload): Promise<LlmConfigView> {
  return request<LlmConfigView>({ url: `/llm-configs/${id}`, method: 'put', data: payload })
}


/** One unpinned trial-run of the dialog draft (admin mirror of the core receipt). */
export interface LlmProbeReceipt {
  ok: boolean
  errorType: string | null
  errorDetail: string | null
  headersMs: number | null
  firstByteMs: number | null
  completeMs: number | null
  sample: string | null
  promptTokens: number
  completionTokens: number
}

export interface LlmProbeDraftPayload {
  configId?: number | null
  provider: string
  modelName: string
  apiKey?: string | null
  baseUrl?: string | null
  modelType?: number | null
  /** Draft vector width (embedding rows): the trial sends it as the request
   *  `dimensions` — same wire shape as production — and a foreign returned
   *  width comes back as the `dim_mismatch` verdict. */
  embeddingDimension?: number | null
}

/**
 * Trial-run the model-config dialog draft against the provider without
 * saving anything (draft-config trial run). A blank key in edit mode is
 * backfilled from the stored ciphertext inside core; blank key with no row
 * anchor is refused with the field named.
 */
export function probeLlmDraft(payload: LlmProbeDraftPayload): Promise<LlmProbeReceipt> {
  return request<LlmProbeReceipt>({ url: '/llm-configs/probe', method: 'post', data: payload })
}

export function deleteLlmConfig(id: number): Promise<void> {
  return request<void>({ url: `/llm-configs/${id}`, method: 'delete' })
}


export function getProjectLlmConfig(projectId: number): Promise<ProjectLlmConfigView> {
  return request<ProjectLlmConfigView>({ url: `/projects/${projectId}/llm-config`, method: 'get' })
}


export function updateProjectLlmConfig(projectId: number, llmConfigId: number | null): Promise<ProjectLlmConfigView> {
  return request<ProjectLlmConfigView>({
    url: `/projects/${projectId}/llm-config`,
    method: 'put',
    data: { llmConfigId },
  })
}


export function listRouteReplays(filters: {
  domain?: string | null
  controlRef?: string | null
  candidateRef?: string | null
  page: number
  pageSize: number
}): Promise<GoldenDriftPageView> {
  const params: Record<string, string | number> = { page: filters.page, pageSize: filters.pageSize }
  if (filters.domain) params.domain = filters.domain
  if (filters.controlRef) params.controlRef = filters.controlRef
  if (filters.candidateRef) params.candidateRef = filters.candidateRef
  return request<GoldenDriftPageView>({ url: '/llm-configs/route-replays', method: 'get', params })
}

/**
 * One pinned golden annotation pack version (admin mirror of the core
 * contract: the version is append-only and the digest is computed in core).
 */
export interface GoldenPackSummary {
  id: number
  projectId: number
  packName: string
  packVersion: number
  snapshotDigest: string
  requirementTotal: number
  caseTotal: number
  materialDocumentTotal: number
  note: string | null
  createdAt: string
}

export interface GoldenPackPageView {
  rows: GoldenPackSummary[]
  total: number
  page: number
  pageSize: number
}

/** Pin the project's live in-scope entries as the next pack version. */
export function buildGoldenPack(payload: {
  projectId: number
  packName: string
  note?: string | null
}): Promise<GoldenPackSummary> {
  return request<GoldenPackSummary>({ url: '/golden-packs/build', method: 'post', data: payload })
}

/** Paged pack listing for one project, newest-version-first inside each family. */
export function listGoldenPacks(filters: {
  projectId: number
  packName?: string | null
  page: number
  pageSize: number
}): Promise<GoldenPackPageView> {
  const params: Record<string, string | number> = { projectId: filters.projectId, page: filters.page, pageSize: filters.pageSize }
  if (filters.packName) params.packName = filters.packName
  return request<GoldenPackPageView>({ url: '/golden-packs', method: 'get', params })
}
