import { nextTick } from 'vue'
import type { LocationQuery } from 'vue-router'

/**
 * Landing focus for flow-guide doors: the chat dock pushes the screen where a
 * use-case transition is performed and carries the case id in the query. The
 * screen that receives it marks the row belonging to that case, brings it into
 * view, and answers honestly when the row is not on screen. One implementation
 * serves every landing screen so the marker, the query key and the reveal step
 * never drift apart.
 */
export const LANDING_CASE_QUERY_KEY = 'caseId'

/** Row marker applied by every landing screen. Styled once in the theme. */
export const LANDING_FOCUS_CLASS = 'landing-focus-row'

export function readLandingCaseId(
  query: LocationQuery | Record<string, unknown> | null | undefined,
): string | null {
  if (!query || typeof query !== 'object') return null
  const raw = (query as Record<string, unknown>)[LANDING_CASE_QUERY_KEY]
  const first = Array.isArray(raw) ? raw[0] : raw
  if (first === null || first === undefined) return null
  const text = String(first).trim()
  return text === '' ? null : text
}

/** Marker class for one row; empty when the row is not the landing target. */
export function landingRowClass(rowCaseId: unknown, landingCaseId: string | null): string {
  if (landingCaseId === null || rowCaseId === null || rowCaseId === undefined) return ''
  return String(rowCaseId) === landingCaseId ? LANDING_FOCUS_CLASS : ''
}

/**
 * Bring the marked row into view. Returns how many rows carry the mark so the
 * caller can tell "revealed" from "the row never rendered" (virtual windows
 * only mount a segment of the list).
 */
export function scrollLandingRowIntoView(root?: ParentNode | null): number {
  const scope = root ?? (typeof document === 'undefined' ? null : document)
  if (!scope) return 0
  const marked = scope.querySelectorAll<HTMLElement>(`.${LANDING_FOCUS_CLASS}`)
  if (marked.length > 0 && typeof marked[0].scrollIntoView === 'function') {
    marked[0].scrollIntoView({ block: 'center' })
  }
  return marked.length
}

/** Wait one paint so the freshly marked row exists, then reveal it. */
export function revealLandingRow(root?: ParentNode | null): Promise<number> {
  return nextTick().then(() => scrollLandingRowIntoView(root))
}
