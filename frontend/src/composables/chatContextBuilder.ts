/**
 * Page-context builder for the AI chat dock .
 *
 * The dock opens over any page; the session it creates carries a whitelist
 * context so the assistant knows WHERE the user is asking from. Only
 * navigation identifiers ride in (adjudication §context-whitelist):
 * route path, the session's own project segment, one object pointer and one
 * execution id. Filter values, tab names, keyword searches and everything
 * else on the URL never enter the prompt — the server re-validates the same
 * rules at the door, this module is the assembly point on the client side.
 */

import { allMenuLeaves } from '@/config/menuStructure'

/** Query keys that name a single business object the page is focused on. */
const OBJECT_QUERY_KEYS = [
  'objectId',
  'caseId',
  'defectId',
  'requirementId',
  'requestId',
  'runId',
  'batchId',
  'taskId',
  'suiteId',
  'planId',
  'spaceId',
  'scenarioId',
  'docId',
] as const

/**
 * Help-domain code of the asking page (page-anchor grounding ).
 * The menu leaf table is the ONLY route→domain source; detail routes
 * that no leaf names honestly resolve to null (no server-side copy of
 * the mapping, no guessed domain).
 */
export function resolvePageHelpDomain(routePath: string): string | null {
  const leaf = allMenuLeaves.find((m) => m.path === routePath)
  const domain = leaf ? leaf.helpDomain : ''
  return typeof domain === 'string' && domain !== '' ? domain : null
}

function scalarId(raw: unknown): string | number | null {
  if (typeof raw === 'string' && raw !== '') return raw
  if (typeof raw === 'number' && Number.isFinite(raw)) return raw
  return null
}

/**
 * Build the context_json string for a new chat session. Returns "{}" only
 * when even the route is missing; projectId always accompanies the segment the
 * header selected (the core door refuses a mismatch).
 *
 * `explicitExecutionId` is the badge deep-link pointer : the id
 * came from the row the user clicked, not from the URL. A query executionId
 * still wins — the page's own address is the fresher statement of focus.
 */
export function buildPageContext(
  routePath: string,
  query: Record<string, unknown>,
  projectId: number,
  explicitExecutionId?: number | string | null,
  pageTitle?: string | null,
): string {
  const context: Record<string, string | number> = {
    route: routePath,
    projectId,
  }
  // Page-anchor grounding pair: the help domain the asking page belongs to
  // plus its display name. Core whitelists both as scalar keys and refuses
  // off-ledger domains; the retrieval side routes them into the page's own
  // help chapters. An un-named route carries neither key (old shape).
  const helpDomain = resolvePageHelpDomain(routePath)
  if (helpDomain !== null) {
    context.helpDomain = helpDomain
  }
  if (typeof pageTitle === 'string' && pageTitle.trim() !== '') {
    context.pageTitle = pageTitle.trim()
  }
  for (const key of OBJECT_QUERY_KEYS) {
    const id = scalarId(query[key])
    if (id !== null) {
      context.objectId = id
      break
    }
  }
  const executionId = scalarId(query['executionId']) ?? scalarId(explicitExecutionId ?? null)
  if (executionId !== null) {
    context.executionId = executionId
  }
  return JSON.stringify(context)
}
