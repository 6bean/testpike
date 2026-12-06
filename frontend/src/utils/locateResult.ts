/**
 * Per-anchor report of one element locate test, read from the run record.
 *
 * The executor answers one detail object carrying the ordered anchor rows
 * (`viewport`, `anchors[]`, `firstHitIndex`, `dropped`, `hitCount`). The report
 * is found by shape — the object with an `anchors` array — not by step
 * position, so unrelated steps ahead of it change nothing. A missing or
 * unreadable timeline answers an empty report: the caller shows the honest
 * "no per-anchor result" pointer instead of fabricating rows.
 */
import { parseStepsTimeline, type ExecTask } from '@/api/executor'

/** One anchor outcome as the executor reported it. */
export interface LocateAnchorRow {
  type: string
  value: string
  hit: boolean
  candidates: number
  elapsedMs: number
  /** Executor reason code (empty on a hit); the page maps it to a sentence. */
  reason: string
}

export interface LocateReport {
  rows: LocateAnchorRow[]
  /** Anchors left untried because of the per-run cap. */
  dropped: number
}

function safeJson(raw: string): unknown {
  try {
    return JSON.parse(raw)
  } catch {
    return null
  }
}

/** What the settled tail proves about one locate run: an error frame ends the
 *  run without a report, a terminal frame means the run record carries the
 *  rows, anything else left the run unfinished as far as this window saw. */
export type LocateSettleState = 'error' | 'sealed' | 'open'

/** Reads the settle state of a followed run from its frames. */
export function locateSettleState(events: Array<{ level: string }>): LocateSettleState {
  for (let i = events.length - 1; i >= 0; i--) {
    if (events[i].level === 'error') return 'error'
    if (events[i].level === 'terminal') return 'sealed'
  }
  return 'open'
}

/** Reads the anchor report out of an execution record's step timeline. */
export function parseLocateReport(task: ExecTask | null): LocateReport {
  for (const step of parseStepsTimeline(task)) {
    const raw = (step as unknown as { detail?: unknown }).detail
    const parsed = typeof raw === 'string' ? safeJson(raw) : raw
    if (!parsed || typeof parsed !== 'object') continue
    const anchors = (parsed as { anchors?: unknown }).anchors
    if (!Array.isArray(anchors)) continue
    return {
      rows: anchors.filter((row): row is Record<string, unknown> => !!row && typeof row === 'object').map((row) => ({
        type: String(row.type ?? ''),
        value: String(row.value ?? ''),
        hit: row.hit === true,
        candidates: Number(row.candidates ?? 0),
        elapsedMs: Number(row.elapsedMs ?? 0),
        reason: String(row.reason ?? ''),
      })),
      dropped: Number((parsed as { dropped?: unknown }).dropped ?? 0),
    }
  }
  return { rows: [], dropped: 0 }
}
