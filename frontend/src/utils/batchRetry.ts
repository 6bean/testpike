/**
 * Failed-row selection and bounded retry for the AI batch generation list.
 *
 * A batch can fail ten rows in a row; the operator needs to pick a subset and
 * re-queue it, watch the receipt move 1/K … K/K, and stop halfway without
 * losing either the rows already accepted or the selection of the ones not yet
 * sent. This module is the single source for that contract:
 * - only rows still in the failed state are selectable; an id that left the
 *   failed state (retried, cancelled, finished) is silently pruned so a stale
 *   tick can never re-queue work that has moved on,
 * - select-all is all-or-none over the currently failed rows,
 * - the retry pass reuses the shared fault-tolerant worker pool (one
 *   implementation for both the scenario enumeration and this pass) with the
 *   server's batch concurrency as the window, and reports every settled row as
 *   it settles.
 */
import { runFaultTolerantPass } from './faultTolerantPass'

/** Wire status of one batch row (mirror of the AI task state vocabulary). */
export const BATCH_FAILED_STATUS = 4

/** Minimal row shape this module needs; the batch view's items satisfy it. */
export interface BatchRetryRow {
  taskId: number
  status: number
}

/** Default window when the server value is unreadable. */
const RETRY_DEFAULT_WIDTH = 3
/** Hot ceiling: one browser page never fans out wider than this on retry. */
const RETRY_MAX_WIDTH = 8

/** Task ids currently in the failed state, in list order. */
export function failedTaskIds(rows: BatchRetryRow[]): number[] {
  return rows.filter((row) => row.status === BATCH_FAILED_STATUS).map((row) => row.taskId)
}

/** Tick one row's selection. Rows outside the failed set can never be selected. */
export function toggleFailedSelection(selected: number[], taskId: number, failedIds: number[]): number[] {
  if (!failedIds.includes(taskId)) return selected.filter((id) => id !== taskId)
  return selected.includes(taskId) ? selected.filter((id) => id !== taskId) : [...selected, taskId]
}

/** All-or-none toggle over the failed rows: partial selection fills up, full clears. */
export function selectAllFailed(selected: number[], failedIds: number[]): number[] {
  const covered = failedIds.every((id) => selected.includes(id))
  return covered && failedIds.length > 0 ? [] : [...failedIds]
}

/** Drop ids that are no longer failed (the row moved on) and any foreign id. */
export function pruneRetrySelection(selected: number[], failedIds: number[]): number[] {
  return selected.filter((id) => failedIds.includes(id))
}

/**
 * Retry window derived from the server's batch concurrency value: operators
 * tune one knob, this face follows it. Unreadable input falls back to the
 * default instead of NaN lanes; the ceiling keeps one page from fanning out
 * unboundedly when the server advertises a very large batch.
 */
export function retryWidth(serverWidth: number, total: number): number {
  const base = Number.isFinite(serverWidth) && serverWidth >= 1 ? Math.floor(serverWidth) : RETRY_DEFAULT_WIDTH
  return Math.max(1, Math.min(base, RETRY_MAX_WIDTH, Math.max(1, total)))
}

/** One settled retry reported while the pass runs (per-row receipt). */
export interface RetrySettleEvent {
  taskId: number
  /** rows settled so far, 1 … total */
  settled: number
  total: number
  ok: boolean
  message?: string
}

export interface RetryPassOutcome {
  /** rows the server accepted back into the queue */
  submitted: number
  /** rows whose re-queue call failed */
  failed: number
  /** ids that could not be re-queued, in list order */
  failedIds: number[]
  stopped: boolean
  remaining: number
}

/**
 * Re-queue the given task ids through the shared fault-tolerant pass. A call
 * that fails is reported per row and does not stop the rest; a stop cuts the
 * claiming of new rows and leaves the rest for a later pass (the caller keeps
 * the selection of those rows).
 */
export async function runRetryPass(
  taskIds: number[],
  retryOne: (taskId: number) => Promise<unknown>,
  onSettled?: (event: RetrySettleEvent) => void,
  width = RETRY_DEFAULT_WIDTH,
  signal?: AbortSignal,
): Promise<RetryPassOutcome> {
  let settled = 0
  const outcome = await runFaultTolerantPass(
    taskIds,
    retryOne,
    (event) => {
      settled += 1
      onSettled?.({
        taskId: taskIds[event.index],
        settled,
        total: event.total,
        ok: event.status === 'success',
        message: event.message,
      })
    },
    width,
    signal,
  )
  return {
    submitted: outcome.completed,
    failed: outcome.failures.length,
    failedIds: outcome.failures.map((failure) => taskIds[failure.index]),
    stopped: outcome.stopped,
    remaining: outcome.remaining,
  }
}
