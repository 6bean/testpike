/**
 * Addressable state for the API-test workbench.
 *
 * The page keeps these things worth returning to: the picked interface set,
 * the open request, and which workspace pane is in front (editor, process
 * stream, run history). Encoding them in the URL lets a link, a browser
 * refresh or a shared message land on the same screen the sender saw — no
 * second state copy, the router query stays the single addressable source.
 *
 * Shape rules (one target at a time):
 * - picking a set clears the request target (the set's rows change) and
 *   lands back on the editor pane (the old request's run panes are gone);
 * - opening a request keeps the set it belongs to;
 * - the pane key only selects a view; an unknown value falls back to the
 *   editor instead of half-landing on a dead pane;
 * - unknown / non-positive ids are dropped on read (an honest empty screen
 *   beats a request that can never resolve).
 */

export type ApiTestTab = 'form' | 'process' | 'history' | 'results'

export interface ApiTestDeepLink {
  collectionId: number | null
  requestId: number | null
  tab: ApiTestTab
}

export interface ApiTestDeepLinkPatch {
  collectionId?: number | null
  requestId?: number | null
  tab?: ApiTestTab
}

/** Router-query-compatible bag: untouched keys travel verbatim. */
export type ApiTestQuery = Record<string, string | null | (string | null)[]>

const KEY_COLLECTION = 'collectionId'
const KEY_REQUEST = 'requestId'
const KEY_TAB = 'tab'

const TAB_FORM: ApiTestTab = 'form'
const KNOWN_TABS: readonly string[] = [TAB_FORM, 'process', 'history', 'results']

function readPositive(query: Record<string, unknown>, key: string): number | null {
  const raw = query[key]
  const value = Number(Array.isArray(raw) ? raw[0] : raw)
  return Number.isInteger(value) && value > 0 ? value : null
}

function readTab(query: Record<string, unknown>): ApiTestTab {
  const raw = query[KEY_TAB]
  const value = Array.isArray(raw) ? raw[0] : raw
  return typeof value === 'string' && KNOWN_TABS.includes(value) ? (value as ApiTestTab) : TAB_FORM
}

/** Read the addressable state out of a router query object. */
export function parseApiTestDeepLink(query: Record<string, unknown>): ApiTestDeepLink {
  return {
    collectionId: readPositive(query, KEY_COLLECTION),
    requestId: readPositive(query, KEY_REQUEST),
    tab: readTab(query),
  }
}

function writeKey(out: ApiTestQuery, key: string, value: number | null): void {
  if (value === null) delete out[key]
  else out[key] = String(value)
}

/** The editor pane is the default view: keeping it out of the URL keeps links short. */
function writeTab(out: ApiTestQuery, tab: ApiTestTab): void {
  if (tab === TAB_FORM) delete out[KEY_TAB]
  else out[KEY_TAB] = tab
}

/**
 * Merge a patch into the current query. Untouched review-only keys
 * (`requestId` survives a set pick only when it is not being replaced)
 * are preserved; everything else in the query travels verbatim so an
 * unrelated deep link (projectCode, keyword, demo collection) is never
 * silently dropped.
 */
export function applyApiTestDeepLink(
  base: ApiTestQuery,
  patch: ApiTestDeepLinkPatch,
): ApiTestQuery {
  const out: ApiTestQuery = { ...base }
  if ('collectionId' in patch) {
    writeKey(out, KEY_COLLECTION, patch.collectionId ?? null)
    // A set switch always changes the visible rows: the old request target
    // cannot survive it, and its run panes have nothing left to show.
    if (patch.collectionId !== undefined) {
      delete out[KEY_REQUEST]
      writeTab(out, TAB_FORM)
    }
  }
  if ('requestId' in patch) {
    writeKey(out, KEY_REQUEST, patch.requestId ?? null)
  }
  // Written last so an explicit pane pick in the same patch always wins.
  if ('tab' in patch) {
    writeTab(out, patch.tab ?? TAB_FORM)
  }
  return out
}
