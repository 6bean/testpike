import { request } from './request'




export interface ApiTokenItem {
  id: number
  name: string
  
  scopes: string
  fingerprint: string
  
  revoked: number
  lastUsedAt: string | null
  expiresAt: string | null
  /** GA1 pinned project ids ("3,12" ascending form); null/empty = unrestricted */
  projectScope: string | null
  /** Tool allowlist ("a.b,c.d" comma form); null = full scope-expanded set (write face stores blank as null) */
  tools: string | null
}


export interface ApiTokenCreated {
  id: number
  plaintext: string
}


export interface ApiTokenCreateRequest {
  name: string
  scopes: string
  expiresAt?: string | null
  /** GA1 comma-separated numeric project ids to pin the token to;
   *  null/blank = unrestricted. Core owns validation and normalization. */
  projectScope?: string | null
  /** Comma-separated registered tool names; null/omitted = full scope-expanded set. */
  tools?: string | null
}


export function listApiTokens(): Promise<ApiTokenItem[]> {
  return request<ApiTokenItem[]>({ url: '/api-tokens', method: 'get' })
}


export function createApiToken(input: ApiTokenCreateRequest): Promise<ApiTokenCreated> {
  return request<ApiTokenCreated>({ url: '/api-tokens', method: 'post', data: input })
}


export function revokeApiToken(id: number): Promise<void> {
  return request<void>({ url: `/api-tokens/${id}/revoke`, method: 'delete' })
}

/** Mirrors admin ApiTokenUpdateRequest: the secret is never addressable on
 *  this face (rotation is a dedicated verb), validation authority is core. */
export interface ApiTokenUpdateRequest {
  name: string
  scopes: string
  expiresAt?: string | null
  projectScope?: string | null
  /** Comma-separated pinned tool names; null/omitted = full scope-expanded set. */
  tools?: string | null
}

/** Mirrors admin ApiTokenUsageView (GA3 roll-up); p95 is null until the
 *  token has a latency sample, passed through honestly. */
export interface ApiTokenUsage {
  tokenId: number
  calls: number
  failures: number
  p95DurationMs: number | null
}

/** Fresh authoritative read of one token row (owner ∪ admin gate decided in core). */
export function getApiTokenDetail(id: number): Promise<ApiTokenItem> {
  return request<ApiTokenItem>({ url: `/api-tokens/${id}`, method: 'get' })
}

/** Second edit of name/scopes/project-pin/expiry; returns the stored row. */
export function updateApiToken(id: number, input: ApiTokenUpdateRequest): Promise<ApiTokenItem> {
  return request<ApiTokenItem>({ url: `/api-tokens/${id}`, method: 'put', data: input })
}

/** Reissues the secret in place; the returned plaintext is one-time only. */
export function rotateApiToken(id: number): Promise<ApiTokenCreated> {
  return request<ApiTokenCreated>({ url: `/api-tokens/${id}/rotate`, method: 'post' })
}

/** GA3 usage roll-up (single source read of the pre-existing usage endpoint). */
export function getApiTokenUsage(id: number): Promise<ApiTokenUsage> {
  return request<ApiTokenUsage>({ url: `/api-tokens/${id}/usage`, method: 'get' })
}

/** One registered MCP tool offered as a pin option (admin bridge reads the core registry). */
export interface McpToolCatalogItem {
  capabilityKey: string
  description: string
  requiredScope: string
  writeTool: boolean
  confirmMode: string
}

/** Allowlist options for the token form; single source = core tool registry. */
export function getMcpToolCatalog(): Promise<McpToolCatalogItem[]> {
  return request<McpToolCatalogItem[]>({ url: '/api-tokens/mcp-tool-catalog', method: 'get' })
}

/** Known scope presets (families in api McpToolCatalog; the backend does
 *  not lock the enum — any mcp.* prefixed scope can be issued, the select is
 *  allow-create, and core normalizeScopes owns the authoritative validation).
 *  The four new scopes (doc/gen/script/exec) are declared by the external-agent
 *  tool batch; listing them here only surfaces them in the picker. */
export const API_TOKEN_SCOPE_PRESETS = [
  'mcp.read',
  'mcp.case',
  'mcp.mock',
  'mcp.doc',
  'mcp.gen',
  'mcp.script',
  'mcp.exec',
  'mcp.review',
  'mcp.requirement',
]

/** i18n key explaining what each preset scope grants. The locale files own the
 *  wording (single source for copy); this map only binds scope -> description. */
export const API_TOKEN_SCOPE_DESC_KEYS: Record<string, string> = {
  'mcp.read': 'apiToken.scopeDescRead',
  'mcp.case': 'apiToken.scopeDescCase',
  'mcp.mock': 'apiToken.scopeDescMock',
  'mcp.doc': 'apiToken.scopeDescDoc',
  'mcp.gen': 'apiToken.scopeDescGen',
  'mcp.script': 'apiToken.scopeDescScript',
  'mcp.exec': 'apiToken.scopeDescExec',
  'mcp.review': 'apiToken.scopeDescReview',
  'mcp.requirement': 'apiToken.scopeDescRequirement',
}
