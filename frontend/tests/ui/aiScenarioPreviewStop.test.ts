/**
 * Scenario-preview stop contract.
 *
 * A 30-row enumeration can run for ten minutes; the operator must be able to
 * abandon it without losing what already landed. This contract pins the three
 * promises of the stop path:
 * 1. firing the stop signal ends the claiming of new rows (no further calls);
 * 2. a row dropped mid-flight by the stop is NOT reported as a failure — the
 *    cut was deliberate, painting it as a provider error sends the operator
 *    hunting a fault that never happened;
 * 3. the outcome says plainly how many rows were left, so the panel can offer
 *    to carry on instead of resending duplicates.
 */
import { describe, expect, it, vi } from 'vitest'

const requestCalls: Array<Record<string, unknown>> = []
import { localeStampedHeadersMock } from '../fixtures/requestMock'
vi.mock('@/api/request', () => ({
  ...localeStampedHeadersMock,
  // Transport seam: a row only answers when its own signal fires, which is
  // exactly the shape of a row cut off by the operator's stop.
  request: vi.fn((config: Record<string, unknown>) => {
    requestCalls.push(config)
    return new Promise((_resolve, reject) => {
      const signal = config.signal as AbortSignal
      signal.addEventListener('abort', () => reject(new Error('aborted')), { once: true })
    })
  }),
}))

import { enumeratePreviewPlan, type PreviewRunStep } from '@/utils/aiScenarioSelection'
import { runScenarioPreview } from '@/api/ai'

function step(seq: number): PreviewRunStep {
  return { batchId: 1, seq, projectId: 1, requirementText: `row-${seq}`, priority: 1 }
}

describe('scenario preview stop', () => {
  it('stops claiming new rows and leaves the tail counted as remaining', async () => {
    const controller = new AbortController()
    const started: number[] = []
    const outcome = await enumeratePreviewPlan(
      [step(0), step(1), step(2), step(3)],
      async (s) => {
        started.push(s.seq)
        // the operator stops while the first row is still running
        if (s.seq === 0) controller.abort()
        return s.seq
      },
      undefined,
      1,
      controller.signal,
    )
    expect(started).toEqual([0])
    expect(outcome.stopped).toBe(true)
    // the row in flight when the stop fired still settled normally — only the
    // rows never claimed count as remaining
    expect(outcome.completed).toBe(1)
    expect(outcome.failures).toEqual([])
    expect(outcome.remaining).toBe(3)
  })

  it('does not count a row cut off by the stop as a failure', async () => {
    const controller = new AbortController()
    const outcome = await enumeratePreviewPlan(
      [step(0), step(1)],
      async (s) => {
        if (s.seq === 1) {
          controller.abort()
          throw new DOMException('The operation was aborted', 'AbortError')
        }
        return s.seq
      },
      undefined,
      1,
      controller.signal,
    )
    expect(outcome.stopped).toBe(true)
    expect(outcome.completed).toBe(1)
    expect(outcome.failures).toEqual([])
    expect(outcome.remaining).toBe(1)
  })

  it('keeps the historic shape when no stop signal is passed', async () => {
    const outcome = await enumeratePreviewPlan([step(0), step(1)], async () => 0)
    expect(outcome.stopped).toBe(false)
    expect(outcome.remaining).toBe(0)
  })

  it('reports a real failure as a failure when the pass runs to the end', async () => {
    const controller = new AbortController()
    const outcome = await enumeratePreviewPlan(
      [step(0), step(1)],
      async (s) => {
        if (s.seq === 0) throw new Error('provider said no')
        return s.seq
      },
      undefined,
      1,
      controller.signal,
    )
    expect(outcome.stopped).toBe(false)
    expect(outcome.failures).toHaveLength(1)
    expect(outcome.remaining).toBe(0)
  })

  it('forwards an operator stop to the in-flight row request', async () => {
    const controller = new AbortController()
    const pending = runScenarioPreview(
      { batchId: 1, seq: 0, projectId: 1, requirementText: 'row', priority: 1 },
      controller.signal,
    ).catch((err: unknown) => err)
    expect(requestCalls).toHaveLength(1)
    const rowSignal = requestCalls[0].signal as AbortSignal
    expect(rowSignal.aborted).toBe(false)
    controller.abort()
    const err = await pending
    expect(rowSignal.aborted).toBe(true)
    expect(err).toBeInstanceOf(Error)
  })
})
