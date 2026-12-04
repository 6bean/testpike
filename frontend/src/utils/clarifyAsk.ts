/**
 * Folding of a run's clarify frames into the question card a long-task face
 * renders.
 *
 * Every server body that can park on a question (the exploration loop and the
 * generation stage-1 tool loop) writes the same frame layout through one
 * bridge: an `ask` level frame whose detail carries `kind=clarify-ask` plus
 * the card body, and later a `clarify-answer` summary frame when the run
 * resumes. The newest of the two kinds decides the whole state, so one
 * function serves every face — a second copy would drift from the frames the
 * card was built from.
 *
 * Everything read here is persisted text written by another process: a
 * drifted or broken detail reads as "no card" instead of a guessed question.
 */
import type { ClarifyCard } from '@/composables/chatDockReducer'
import type { ExtractionEvent } from '@/api/taskEvents'

/** Summary of the answer frame written by the server answer door; mirrors the
 *  server constant, so a face never re-derives the resume moment from
 *  timestamps or run status. */
export const CLARIFY_ANSWER_FRAME_SUMMARY = 'clarify-answer'

const ASK_FRAME_LEVEL = 'ask'
const ASK_DETAIL_KIND = 'clarify-ask'

function isAskFrame(row: ExtractionEvent): boolean {
  if (row.level !== ASK_FRAME_LEVEL || !row.detail) return false
  try {
    const parsed = JSON.parse(row.detail) as { kind?: unknown }
    return parsed?.kind === ASK_DETAIL_KIND
  } catch {
    return false
  }
}

function readCard(row: ExtractionEvent): ClarifyCard | null {
  if (!row.detail) return null
  let parsed: { question?: unknown; options?: unknown; slot?: unknown }
  try {
    parsed = JSON.parse(row.detail) as typeof parsed
  } catch {
    return null
  }
  const question = typeof parsed.question === 'string' ? parsed.question.trim() : ''
  const options = Array.isArray(parsed.options)
    ? parsed.options.filter((o): o is string => typeof o === 'string' && o.trim() !== '').map((o) => o.trim())
    : []
  if (question === '' || options.length < 2) return null
  const missingSlot = typeof parsed.slot === 'string' ? parsed.slot.trim() : ''
  return { question, options, missingSlot }
}

/**
 * Card of the question the run is currently parked on, or null when the run is
 * not parked (no ask frame yet, or the answer frame already landed).
 */
export function latestClarifyAsk(events: ExtractionEvent[]): ClarifyCard | null {
  for (let i = events.length - 1; i >= 0; i -= 1) {
    const row = events[i]
    if (row.summary === CLARIFY_ANSWER_FRAME_SUMMARY) return null
    if (isAskFrame(row)) return readCard(row)
  }
  return null
}

/**
 * Scoped form for an aggregate ledger: when one drawer merges the rows of
 * several runs (each tagged with its source id in `scope`), the card of one
 * run is folded from that run's rows only — a neighbouring run's question
 * must never surface under the wrong progress row.
 */
export function latestClarifyAskForScope(
  events: ExtractionEvent[],
  scope: string | number,
): ClarifyCard | null {
  const key = String(scope)
  return latestClarifyAsk(events.filter((row) => String(row.scope ?? '') === key))
}
