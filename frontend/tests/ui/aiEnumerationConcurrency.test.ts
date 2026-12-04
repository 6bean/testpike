/**
 * Enumeration concurrency window contract: the pre-submit enumeration pass
 * may keep up to `concurrency` requirement rows in flight so a 30-row plan
 * never spends 30 sequential model round-trips before the cost-confirm
 * dialog appears. Three invariants the serial pass already had must survive
 * the wider window: the bound is never exceeded, a failed row is recorded
 * without aborting the rest, and every settled row emits exactly one stream
 * event. Default width stays 1 (legacy serial shape). The page reads the
 * width from the shared batch defaults door — no page-local constant, no
 * second config channel (single source discipline).
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

import {
  enumeratePreviewPlan,
  scenarioPreviewWidth,
  type PreviewRunStep,
  type PreviewStepEvent,
} from '@/utils/aiScenarioSelection'

const SRC = new URL('../../src', import.meta.url).pathname
const genView = readFileSync(`${SRC}/views/ai/AiGenerateView.vue`, 'utf8')
const aiApi = readFileSync(`${SRC}/api/ai.ts`, 'utf8')

function step(seq: number): PreviewRunStep {
  return { batchId: 9, seq, projectId: 7, requirementText: `r${seq}`, priority: 1 }
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

describe('enumeration concurrency window', () => {
  it('keeps at most the declared width in flight while still covering the whole plan', async () => {
    let inFlight = 0
    let maxInFlight = 0
    const events: PreviewStepEvent[] = []
    const steps = Array.from({ length: 9 }, (_, i) => step(i))
    const outcome = await enumeratePreviewPlan(
      steps,
      async (s) => {
        inFlight += 1
        maxInFlight = Math.max(maxInFlight, inFlight)
        await sleep(5)
        inFlight -= 1
        return s.seq
      },
      (e) => events.push(e),
      3,
    )
    expect(outcome.completed).toBe(9)
    expect(events).toHaveLength(9)
    // the window actually opens, and never overshoots the declared bound
    expect(maxInFlight).toBeGreaterThan(1)
    expect(maxInFlight).toBeLessThanOrEqual(3)
  })

  it('stays one row at a time when no width is given (legacy default)', async () => {
    let inFlight = 0
    let maxInFlight = 0
    await enumeratePreviewPlan(Array.from({ length: 4 }, (_, i) => step(i)), async (s) => {
      inFlight += 1
      maxInFlight = Math.max(maxInFlight, inFlight)
      await sleep(2)
      inFlight -= 1
      return s.seq
    })
    expect(maxInFlight).toBe(1)
  })

  it('a failed row never aborts the remaining rows under a wide window', async () => {
    const events: PreviewStepEvent[] = []
    const steps = Array.from({ length: 6 }, (_, i) => step(i))
    const outcome = await enumeratePreviewPlan(
      steps,
      async (s) => {
        await sleep(2)
        if (s.seq === 2) throw new Error('boom')
        return s.seq
      },
      (e) => events.push(e),
      4,
    )
    expect(outcome.completed).toBe(5)
    expect(outcome.failures.map((f) => f.seq)).toEqual([2])
    expect(events).toHaveLength(6)
    expect(events.filter((e) => e.status === 'failed').map((e) => e.message)).toEqual(['boom'])
  })

  it('the view reads the width from the shared defaults door and hands it to the single source', () => {
    expect(aiApi).toContain('scenarioConcurrency?: number')
    expect(genView).toMatch(/const scenarioConcurrency = ref\(1\)/)
    const fn = genView.match(/async function startScenarioPreview\([^)]*\)[\s\S]*?\n}/)
    expect(fn, 'startScenarioPreview present').not.toBeNull()
    expect(fn![0]).toMatch(
      /enumeratePreviewPlan\([\s\S]*scenarioPreviewWidth\([\s\S]*scenarioConcurrency\.value[\s\S]*scenarioConcurrencyMax\.value\s*\)/,
    )
    const mount = genView.match(/getAiBatchLimit\(\)[\s\S]*?\.catch\(\(\) => undefined\)/)
    expect(mount, 'limit echo present').not.toBeNull()
    expect(mount![0]).toContain('scenarioConcurrency')
    expect(mount![0]).toContain('scenarioConcurrencyMax')
  })
})

describe('adaptive enumeration width (row count raised toward the ceiling)', () => {
  it('opens the window to the row count when the plan is small', () => {
    expect(scenarioPreviewWidth(2, 3, 8)).toBe(2)
    expect(scenarioPreviewWidth(5, 3, 8)).toBe(5)
  })

  it('never exceeds the ceiling and never drops below the base width', () => {
    expect(scenarioPreviewWidth(30, 3, 8)).toBe(8)
    expect(scenarioPreviewWidth(30, 1, 16)).toBe(16)
    expect(scenarioPreviewWidth(0, 3, 8)).toBe(1)
  })

  it('a ceiling below the base width is lifted to the base (ceiling must cover the base)', () => {
    expect(scenarioPreviewWidth(30, 4, 2)).toBe(4)
  })

  it('unreadable inputs degrade to a single lane instead of NaN lanes', () => {
    expect(scenarioPreviewWidth(Number.NaN, Number.NaN, Number.NaN)).toBe(1)
    expect(scenarioPreviewWidth(9, 3, Number.NaN)).toBe(3)
  })
})
