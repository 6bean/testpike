/**
 * Stage0 scenario-preview run contract .
 *
 * The 30-row enumeration runs row by row against the server and one row can
 * legitimately take tens of seconds (the server forwards with a 360s budget).
 * Two regressions this contract pins shut:
 * 1. the enumeration call must carry its OWN long read timeout — the global
 * axios default (30s) stays untouched for every other endpoint;
 * 2. one failing row must NOT abort the plan — every remaining row keeps
 * enumerating, failures are returned for the caller to present honestly
 * (partial state visible, never silently swallowed).
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { describe, expect, it, vi } from 'vitest'

const requestCalls: Array<Record<string, unknown>> = []
/**
 * Per-row transport seam: the stalled-transport cases below need a row that
 * never answers on its own (it only dies when the abort signal fires), which no
 * real axios call can be made to do deterministically inside a unit test.
 * Everything else keeps the plain resolve-one behaviour.
 */
const requestBehavior: { impl: ((config: Record<string, unknown>) => Promise<unknown>) | null } = { impl: null }
import { localeStampedHeadersMock } from '../fixtures/requestMock'
vi.mock('@/api/request', () => ({
  ...localeStampedHeadersMock,
  request: vi.fn((config: Record<string, unknown>) => {
    requestCalls.push(config)
    return requestBehavior.impl ? requestBehavior.impl(config) : Promise.resolve(1)
  }),
}))

import { ht } from '@/utils/dictLabel'
import {
  SCENARIO_PREVIEW_REQUEST_TIMEOUT_MS,
  buildPreviewRunPlan,
  enumeratePreviewPlan,
  type PreviewRunStep,
} from '@/utils/aiScenarioSelection'
import { runScenarioPreview } from '@/api/ai'

function hangUntilAborted(config: Record<string, unknown>): Promise<unknown> {
  return new Promise((_resolve, reject) => {
    const signal = config.signal as AbortSignal
    signal.addEventListener('abort', () => reject(new Error('transport aborted')))
  })
}

function step(seq: number): PreviewRunStep {
  return { batchId: 9, seq, projectId: 7, requirementText: `r${seq}`, priority: 1 }
}

describe('scenario preview per-call timeout', () => {
  it('sends every enumeration row with an explicit long read timeout', async () => {
    await runScenarioPreview({ batchId: 1, seq: 0, projectId: 7, requirementText: '登录支持短信验证码', priority: 1 })
    expect(requestCalls).toHaveLength(1)
    const cfg = requestCalls[0]
    expect(cfg.url).toBe('/ai/batch/scenario-preview')
    expect(cfg.method).toBe('post')
    expect(SCENARIO_PREVIEW_REQUEST_TIMEOUT_MS).toBeGreaterThanOrEqual(120_000)
    expect(cfg.timeout).toBe(SCENARIO_PREVIEW_REQUEST_TIMEOUT_MS)
  })

  it('leaves the global axios default at 30s (scoped override only)', () => {
    const src = readFileSync(fileURLToPath(new URL('../../src/api/request.ts', import.meta.url)), 'utf8')
    expect(src).toMatch(/timeout:\s*30000,/)
  })
})

describe('scenario preview per-row fault tolerance', () => {
  it('keeps enumerating after a failed row and records the failure plainly', async () => {
    const seen: number[] = []
    const outcome = await enumeratePreviewPlan([step(0), step(1), step(2)], async (s) => {
      seen.push(s.seq)
      if (s.seq === 1) throw new Error('请求超时')
      return s.seq
    })
    expect(seen).toEqual([0, 1, 2])
    expect(outcome.completed).toBe(2)
    expect(outcome.failures).toEqual([{ seq: 1, message: '请求超时' }])
  })

  it('reports zero failures on the happy path', async () => {
    const outcome = await enumeratePreviewPlan([step(0), step(1)], async () => 0)
    expect(outcome).toEqual({ completed: 2, failures: [], stopped: false, remaining: 0 })
  })

  it('wraps non-Error throws so the partial state still carries a message', async () => {
    const outcome = await enumeratePreviewPlan([step(0)], () => Promise.reject('bare-reason'))
    expect(outcome.completed).toBe(0)
    expect(outcome.failures).toEqual([{ seq: 0, message: 'bare-reason' }])
  })

  it('plans from the filled rows so the enumeration order stays stable', () => {
    const plan = buildPreviewRunPlan(
      [{ text: ' 第一行 ' }, { text: '   ' }, { text: '第二行' }],
      { batchId: 3, projectId: 7, priorityOf: () => 1 },
    )
    expect(plan.map((s) => s.seq)).toEqual([0, 1])
    expect(plan.map((s) => s.requirementText)).toEqual(['第一行', '第二行'])
  })
})

/**
 * Per-step progress events (pre-submit enumeration visibility). The batch
 * submit path runs the enumeration before the cost-confirm dialog appears,
 * so without a per-step stream the right panel has nothing to render for
 * the whole blind window. The pass must report every settled row — success
 * and failure alike — with elapsed time, before the pass resolves, so the
 * caller can paint a live tail window (progress badge i/N, monotonic
 * counters, honest failure reasons).
 */
describe('scenario preview progress events', () => {
  it('emits one success event per settled row before the pass resolves', async () => {
    const events: import('@/utils/aiScenarioSelection').PreviewStepEvent[] = []
    const runOrder: string[] = []
    const outcome = await enumeratePreviewPlan(
      [step(0), step(1), step(2)],
      async (s) => {
        runOrder.push(`run${s.seq}`)
        return s.seq
      },
      (event) => {
        events.push(event)
        runOrder.push(`done${event.seq}`)
      },
    )
    expect(outcome.completed).toBe(3)
    expect(events.map((e) => e.seq)).toEqual([0, 1, 2])
    expect(events.every((e) => e.status === 'success')).toBe(true)
    // every event lands while its own row is the newest started one:
    // the stream is per-step, not a single flush at the end of the pass
    expect(runOrder).toEqual(['run0', 'done0', 'run1', 'done1', 'run2', 'done2'])
  })

  it('carries duration and total on every event', async () => {
    const events: import('@/utils/aiScenarioSelection').PreviewStepEvent[] = []
    await enumeratePreviewPlan([step(0), step(1)], async (s) => s.seq, (e) => events.push(e))
    expect(events).toHaveLength(2)
    for (const e of events) {
      expect(e.total).toBe(2)
      expect(typeof e.durationMs).toBe('number')
      expect(e.durationMs).toBeGreaterThanOrEqual(0)
    }
  })

  it('records failed rows in the same stream with the plain reason', async () => {
    const events: import('@/utils/aiScenarioSelection').PreviewStepEvent[] = []
    const outcome = await enumeratePreviewPlan(
      [step(0), step(1), step(2)],
      async (s) => {
        if (s.seq === 1) throw new Error('boom')
        return s.seq
      },
      (e) => events.push(e),
    )
    expect(outcome.completed).toBe(2)
    expect(events.map((e) => e.status)).toEqual(['success', 'failed', 'success'])
    expect(events[1].message).toBe('boom')
  })

  it('keeps the progress stream monotonic while a hung row eventually fails', async () => {
    vi.useFakeTimers()
    requestBehavior.impl = (config) => {
      const seq = (config.data as { seq: number }).seq
      return seq === 1 ? hangUntilAborted(config) : Promise.resolve(seq)
    }
    try {
      const events: import('@/utils/aiScenarioSelection').PreviewStepEvent[] = []
      const pending = enumeratePreviewPlan([step(0), step(1), step(2)], runScenarioPreview, (e) => events.push(e))
      await vi.advanceTimersByTimeAsync(0)
      // row 0 already settled before the pass ends: the caller can paint i/N mid-run
      expect(events.map((e) => e.seq)).toEqual([0])
      await vi.advanceTimersByTimeAsync(SCENARIO_PREVIEW_REQUEST_TIMEOUT_MS)
      const outcome = await pending
      expect(outcome.completed).toBe(2)
      expect(events.map((e) => e.status)).toEqual(['success', 'failed', 'success'])
      expect(events[1].message).toBe(ht('http.timeout'))
    } finally {
      requestBehavior.impl = null
      vi.useRealTimers()
    }
  })

  it('stays backward compatible when no callback is passed', async () => {
    const outcome = await enumeratePreviewPlan([step(0)], async (s) => s.seq)
    expect(outcome).toEqual({ completed: 1, failures: [], stopped: false, remaining: 0 })
  })
})

/**
 * Hard read deadline . The axios timeout only guards the
 * window before response headers arrive: a row whose body stalls forever never
 * trips it, and one hung row froze a 30-row plan for 31 minutes. So the call
 * must carry its own timer that rejects AND aborts the transport, keeping the
 * per-row fault tolerance of the enumeration loop alive.
 */
describe('scenario preview hard read deadline', () => {
  it('hands the transport an abort signal so a stalled row can be interrupted', async () => {
    await runScenarioPreview(step(0))
    const cfg = requestCalls[requestCalls.length - 1]
    expect(cfg.signal).toBeInstanceOf(AbortSignal)
    expect((cfg.signal as AbortSignal).aborted).toBe(false)
  })

  it('rejects exactly at the read budget and aborts the stalled transport', async () => {
    vi.useFakeTimers()
    requestBehavior.impl = hangUntilAborted
    try {
      let settled = false
      const pending = runScenarioPreview(step(0)).catch((err: unknown) => {
        settled = true
        return err as Error
      })
      await vi.advanceTimersByTimeAsync(SCENARIO_PREVIEW_REQUEST_TIMEOUT_MS - 1)
      expect(settled).toBe(false)
      await vi.advanceTimersByTimeAsync(1)
      expect(settled).toBe(true)
      const err = await pending
      expect(err).toBeInstanceOf(Error)
      expect(err.message).toBe(ht('http.timeout'))
      const cfg = requestCalls[requestCalls.length - 1]
      expect((cfg.signal as AbortSignal).aborted).toBe(true)
    } finally {
      requestBehavior.impl = null
      vi.useRealTimers()
    }
  })

  it('turns one hung row into a recorded failure and keeps enumerating the rest', async () => {
    vi.useFakeTimers()
    requestBehavior.impl = (config) => {
      const seq = (config.data as { seq: number }).seq
      return seq === 0 ? hangUntilAborted(config) : Promise.resolve(seq)
    }
    try {
      const pending = enumeratePreviewPlan([step(0), step(1), step(2)], runScenarioPreview)
      await vi.advanceTimersByTimeAsync(SCENARIO_PREVIEW_REQUEST_TIMEOUT_MS)
      const outcome = await pending
      expect(outcome.completed).toBe(2)
      expect(outcome.failures).toEqual([{ seq: 0, message: ht('http.timeout') }])
    } finally {
      requestBehavior.impl = null
      vi.useRealTimers()
    }
  })
})
