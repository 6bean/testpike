/**
 * Single-request run ledger decoding (api-testing workbench).
 *
 * The ledger codes are owned by core (`ApiRunResultFinalizer.mapStatus`):
 * 0 = queued, 1 = passed, 2 = assertion failed, 3 = execution error,
 * 4 = skipped (an unsatisfied precondition is an honest skip, not a verdict).
 *
 * Two rules this module exists to keep single-sourced on the page:
 * - an unknown code is displayed verbatim instead of being relabelled as
 *   "queued" (a newer server status must never look like a stall), and the
 *   poll stops on it rather than hammering the endpoint forever;
 * - "in flight" is exactly queued/running, which is the only condition the
 *   bounded poll keeps its timer alive for.
 */

export type ApiRunTagType = 'info' | 'success' | 'danger' | 'warning'

export interface ApiRunStatusMeta {
  status: number | null | undefined
  /** locale key for the badge text; `raw` codes also render the number. */
  labelKey: string
  tagType: ApiRunTagType
  /** no further server state is expected — the poll can stop. */
  terminal: boolean
  /** unrecognised server code: show the number next to the honest label. */
  raw: boolean
}

const KNOWN: Record<number, Omit<ApiRunStatusMeta, 'status'>> = {
  0: { labelKey: 'apitest.run.status.queued', tagType: 'info', terminal: false, raw: false },
  1: { labelKey: 'apitest.run.status.passed', tagType: 'success', terminal: true, raw: false },
  2: { labelKey: 'apitest.run.status.assertFailed', tagType: 'danger', terminal: true, raw: false },
  3: { labelKey: 'apitest.run.status.executionError', tagType: 'danger', terminal: true, raw: false },
  4: { labelKey: 'apitest.run.status.skipped', tagType: 'warning', terminal: true, raw: false },
}

/** A missing code (row not read yet) reads as queued-but-not-claiming: no
 *  number, no verdict, and the poll keeps waiting for the first real state. */
export function apiRunStatusMeta(status: number | null | undefined): ApiRunStatusMeta {
  if (typeof status !== 'number' || !Number.isFinite(status)) {
    return { status, labelKey: 'apitest.run.status.unknown', tagType: 'info', terminal: false, raw: true }
  }
  const known = KNOWN[status]
  if (known) return { status, ...known }
  return { status, labelKey: 'apitest.run.status.unknown', tagType: 'info', terminal: true, raw: true }
}

/** The single-run ledger has no separate "running" state: a dispatched run
 *  stays at queued (0) until the write-back lands one of the verdict codes, so
 *  queued is the only state worth polling. */
export function apiRunInFlight(status: number | null | undefined): boolean {
  return status === 0
}

/** Bounded poll cadence: fast enough to feel live, cheap enough for a page
 *  that may sit open. The window stops on any terminal state (see meta). */
export const RUN_POLL_INTERVAL_MS = 2000

/** Hard stop for the bounded poll: a run that never reaches a terminal state
 *  ends on an honest timeout line instead of a silent spinner. */
export const RUN_POLL_BUDGET_MS = 180000
