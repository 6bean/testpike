/**
 * Batch failed-row selection and retry contract.
 *
 * The report behind this file: a batch of thirty rows fails ten in a row and
 * the only doors were one-row retry or one blind "retry every failed row" that
 * ran serially with no progress for minutes. This contract pins:
 * 1. only rows in the failed state are selectable, and an id that leaves the
 *    failed state is pruned instead of re-queued on the next tick;
 * 2. select-all is all-or-none over the currently failed rows;
 * 3. the retry pass runs through a bounded window (the server's batch
 *    concurrency value), reports every settled row 1/K … K/K, survives a
 *    single failing row, and can be stopped halfway — a row cut by the stop is
 *    not reported as a failure and the unsent rows keep their selection.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it, vi } from 'vitest'
import {
  failedTaskIds,
  pruneRetrySelection,
  retryWidth,
  runRetryPass,
  selectAllFailed,
  toggleFailedSelection,
  type RetrySettleEvent,
} from '@/utils/batchRetry'

function rows(...pairs: Array<[number, number]>) {
  return pairs.map(([taskId, status]) => ({ taskId, status }))
}

describe('failed-row selection', () => {
  it('lists only failed rows as selectable', () => {
    expect(failedTaskIds(rows([11, 3], [12, 4], [13, 2], [14, 4]))).toEqual([12, 14])
  })

  it('ticks and unticks a failed row', () => {
    const failed = [12, 14]
    const first = toggleFailedSelection([], 12, failed)
    expect(first).toEqual([12])
    expect(toggleFailedSelection(first, 12, failed)).toEqual([])
  })

  it('ignores ticks on rows that are not failed', () => {
    // A queued row must never be re-queued: an id outside the failed set is
    // dropped from the selection rather than added.
    expect(toggleFailedSelection([12], 13, [12, 14])).toEqual([12])
    expect(toggleFailedSelection([], 13, [12, 14])).toEqual([])
  })

  it('select-all fills a partial selection and clears a full one', () => {
    expect(selectAllFailed([12], [12, 14])).toEqual([12, 14])
    expect(selectAllFailed([12, 14], [12, 14])).toEqual([])
    expect(selectAllFailed([], [])).toEqual([])
  })

  it('prunes rows that left the failed state', () => {
    // After a retry the row goes back to queued; the stale tick must not
    // survive and re-queue work that already moved on.
    expect(pruneRetrySelection([12, 14], [14, 15])).toEqual([14])
  })

  it('derives the retry window from the server batch concurrency', () => {
    expect(retryWidth(3, 10)).toBe(3)
    expect(retryWidth(1, 10)).toBe(1)
    expect(retryWidth(0, 10)).toBe(3) // unreadable falls back to the default
    expect(retryWidth(Number.NaN, 10)).toBe(3)
    expect(retryWidth(64, 10)).toBe(8) // hot ceiling
    expect(retryWidth(4, 2)).toBe(2) // never wider than the work
  })
})

describe('bounded retry pass', () => {
  it('reports every settled row as 1/K … K/K', async () => {
    const events: RetrySettleEvent[] = []
    const outcome = await runRetryPass([21, 22, 23], async () => undefined, (event) => events.push(event), 1)
    expect(outcome.submitted).toBe(3)
    expect(outcome.failed).toBe(0)
    expect(events.map((event) => event.settled)).toEqual([1, 2, 3])
    expect(events.map((event) => event.total)).toEqual([3, 3, 3])
    expect(events.map((event) => event.taskId)).toEqual([21, 22, 23])
    expect(events.every((event) => event.ok)).toBe(true)
  })

  it('never fans out wider than the window', async () => {
    let inFlight = 0
    let peak = 0
    const gate: Array<() => void> = []
    const pass = runRetryPass(
      [1, 2, 3, 4, 5, 6],
      () => new Promise<void>((resolveRow) => {
        inFlight += 1
        peak = Math.max(peak, inFlight)
        gate.push(() => {
          inFlight -= 1
          resolveRow()
        })
      }),
      undefined,
      2,
    )
    // let the pool fill its two lanes, then release them one at a time
    await new Promise((r) => setTimeout(r, 10))
    expect(peak).toBe(2)
    while (gate.length > 0) {
      gate.shift()!()
      await new Promise((r) => setTimeout(r, 0))
    }
    const outcome = await pass
    expect(outcome.submitted).toBe(6)
    expect(peak).toBe(2)
  })

  it('keeps going after a row fails and names the failed ids', async () => {
    const outcome = await runRetryPass(
      [31, 32, 33],
      async (taskId) => {
        if (taskId === 32) throw new Error('network')
        return undefined
      },
      undefined,
      1,
    )
    expect(outcome.submitted).toBe(2)
    expect(outcome.failed).toBe(1)
    expect(outcome.failedIds).toEqual([32])
    expect(outcome.stopped).toBe(false)
  })

  it('cuts the pass on stop without painting the cut as a failure', async () => {
    const controller = new AbortController()
    const events: RetrySettleEvent[] = []
    const outcome = await runRetryPass(
      [41, 42, 43, 44],
      async (taskId) => {
        if (taskId === 42) controller.abort()
        return undefined
      },
      (event) => events.push(event),
      1,
      controller.signal,
    )
    expect(outcome.stopped).toBe(true)
    expect(outcome.failed).toBe(0)
    expect(outcome.submitted).toBe(2)
    expect(outcome.remaining).toBe(2)
    expect(events.every((event) => event.ok)).toBe(true)
  })
})

describe('batch retry face wiring', () => {
  const source = readFileSync(resolve(__dirname, '../../src/views/ai/AiGenerateView.vue'), 'utf8')

  it('runs the retry through the shared bounded pass instead of a serial loop', () => {
    expect(source).toContain("from '@/utils/batchRetry'")
    expect(source).toContain('runRetryPass(')
    // the old shape re-queued every failed row one await at a time
    expect(source).not.toContain('for (const taskId of failedIds)')
  })

  it('offers the row tick, select-all and the stop door on screen', () => {
    expect(source).toContain('data-test="ai-gen-batch-select"')
    expect(source).toContain('data-test="ai-gen-batch-select-all-failed"')
    expect(source).toContain('data-test="ai-gen-batch-retry-progress"')
    expect(source).toContain('data-test="ai-gen-batch-retry-stop"')
  })

  it('prunes the selection against the live failed set', () => {
    expect(source).toContain('pruneRetrySelection(')
  })
})
