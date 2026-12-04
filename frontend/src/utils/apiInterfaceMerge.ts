/**
 * Dual-source rows for the API-test interface table.
 *
 * "This collection" renders the stored request rows as they are. "All
 * interfaces" uses the contract endpoint list of the anchored spec as the
 * spine and folds in the request rows of the current collection by their
 * normalized contract key — both sides carry the key from the same server
 * source (the save chain writes it, the inventory query reads it), so the
 * page never re-normalizes paths on its own.
 *
 * Endpoint rows nobody has a request for stay visible in a not-created
 * state (the row offers the create action); every row is deterministic so
 * search and windowing keep a stable identity.
 */

export interface InterfaceEndpointRow {
  endpointKey: string
  method: string
  path: string
  title: string | null
  deprecated: boolean
  /** Requests already created against this endpoint anywhere in the project. */
  requestsCreated: number
}

export interface InterfaceRequestRow {
  id: number
  name: string
  method: string
  urlPath: string
  contractEndpointKey: string | null
}

export interface InterfaceTableRow {
  /** Stable identity: the request id when present, else the endpoint key. */
  rowKey: string
  method: string
  urlPath: string
  title: string | null
  requestId: number | null
  requestName: string | null
  endpointKey: string | null
  deprecated: boolean
  /** Endpoint with no request anywhere in the project — the row invites the create action. */
  needsRequest: boolean
}

function endpointOf(
  endpoints: Map<string, InterfaceEndpointRow>,
  key: string | null,
): InterfaceEndpointRow | null {
  if (key === null || key === '') return null
  return endpoints.get(key) ?? null
}

/**
 * Merge the stored requests of one collection with the endpoint rows of the
 * anchored contract. Requests keep their user-maintained order; endpoints
 * without a matching request follow in endpoint-key order.
 */
export function mergeInterfaceRows(
  requests: InterfaceRequestRow[],
  endpoints: InterfaceEndpointRow[],
): InterfaceTableRow[] {
  const byKey = new Map<string, InterfaceEndpointRow>()
  endpoints.forEach((endpoint) => {
    if (endpoint.endpointKey) byKey.set(endpoint.endpointKey, endpoint)
  })

  const matched = new Set<string>()
  const rows: InterfaceTableRow[] = requests.map((request) => {
    const endpoint = endpointOf(byKey, request.contractEndpointKey)
    if (endpoint !== null) matched.add(endpoint.endpointKey)
    return {
      rowKey: `req:${request.id}`,
      method: request.method,
      urlPath: request.urlPath,
      title: endpoint?.title ?? null,
      requestId: request.id,
      requestName: request.name,
      endpointKey: request.contractEndpointKey,
      deprecated: endpoint?.deprecated ?? false,
      needsRequest: false,
    }
  })

  const orphanEndpoints = endpoints
    .filter((endpoint) => endpoint.endpointKey && !matched.has(endpoint.endpointKey))
    .slice()
    .sort((left, right) => left.endpointKey.localeCompare(right.endpointKey))

  orphanEndpoints.forEach((endpoint) => {
    rows.push({
      rowKey: `ep:${endpoint.endpointKey}`,
      method: endpoint.method,
      urlPath: endpoint.path,
      title: endpoint.title,
      requestId: null,
      requestName: null,
      endpointKey: endpoint.endpointKey,
      deprecated: endpoint.deprecated,
      needsRequest: endpoint.requestsCreated === 0,
    })
  })

  return rows
}

/**
 * Row of one stored request in the plain collection lens (no contract spine).
 * The collection mode and the merge mode share this shape, so a row keeps the
 * same identity and fields whichever lens renders it.
 */
export function collectionRowOf(request: InterfaceRequestRow): InterfaceTableRow {
  return {
    rowKey: `req:${request.id}`,
    method: request.method,
    urlPath: request.urlPath,
    title: null,
    requestId: request.id,
    requestName: request.name,
    endpointKey: request.contractEndpointKey,
    deprecated: false,
    needsRequest: false,
  }
}

/** Search filter shared by both sources (method, path and title match). */
export function filterInterfaceRows(
  rows: InterfaceTableRow[],
  keyword: string,
): InterfaceTableRow[] {
  const needle = keyword.trim().toLowerCase()
  if (!needle) return rows
  return rows.filter((row) => {
    const haystack = [row.method, row.urlPath, row.title ?? '', row.requestName ?? '']
      .join(' ')
      .toLowerCase()
    return haystack.includes(needle)
  })
}
