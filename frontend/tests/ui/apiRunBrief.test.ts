/**
 * Rail result briefs (last outcome dot per request, pass-rate strip per set).
 *
 * Two contracts:
 * - the pure mappers bucket run statuses into the shared palette and keep the
 *   strip bounded, so a long history never widens the rail row;
 * - the page consumes the brief on selection and renders both surfaces with
 *   their own hooks, in both languages.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  lastBriefByRequest,
  passRateStrip,
  runToneOf,
  setToneOf,
} from '../../src/composables/useApiRunBrief'
import type { RunSetItem, RunSetStepItem } from '../../src/api/apiTest'

const SRC = join(__dirname, '..', '..', 'src')
const viewSrc = readFileSync(join(SRC, 'views', 'apitest', 'ApiTestView.vue'), 'utf8')
const zhSrc = readFileSync(join(SRC, 'utils', 'locales', 'zh-CN.ts'), 'utf8')
const enSrc = readFileSync(join(SRC, 'utils', 'locales', 'en-US.ts'), 'utf8')

function runSet(id: number, status: number): RunSetItem {
  return {
    id,
    collectionId: 7,
    projectId: 1,
    envId: null,
    name: `set-${id}`,
    interruptionMode: 'continue',
    status,
    pinnedJson: '',
    initialVarsJson: '',
    totalSteps: 1,
    passedCount: 0,
    failedCount: 0,
    skippedCount: 0,
  }
}

function step(overrides: Partial<RunSetStepItem>): RunSetStepItem {
  return {
    runId: 100,
    requestId: 1,
    seqNo: 1,
    name: 'row',
    method: 'GET',
    status: 1,
    durationMs: 12,
    errorMsg: null,
    protocol: 'http',
    assertCount: 0,
    ...overrides,
  }
}

describe('run tone buckets', () => {
  it('maps every child status onto the shared palette', () => {
    expect(runToneOf(1)).toBe('passed')
    expect(runToneOf(2)).toBe('failed')
    expect(runToneOf(3)).toBe('error')
    expect(runToneOf(4)).toBe('skipped')
    expect(runToneOf(0)).toBe('running')
  })

  it('treats a missing status as no outcome instead of failing loudly', () => {
    expect(runToneOf(null)).toBe('none')
    expect(runToneOf(undefined)).toBe('none')
  })
})

describe('set tone buckets', () => {
  it('reads the set lifecycle, not the child run enum', () => {
    // 0=queued 1=running 2=done-passed 3=done-with-failures 4=interrupted.
    expect(setToneOf(2)).toBe('passed')
    expect(setToneOf(3)).toBe('failed')
    expect(setToneOf(4)).toBe('skipped')
    expect(setToneOf(1)).toBe('running')
    expect(setToneOf(0)).toBe('running')
  })

  it('treats a missing set status as no outcome', () => {
    expect(setToneOf(null)).toBe('none')
    expect(setToneOf(undefined)).toBe('none')
  })
})

describe('pass-rate strip', () => {
  it('keeps history order (newest first) and caps the width', () => {
    const sets = Array.from({ length: 14 }, (_, index) => runSet(index + 1, index % 2 === 0 ? 2 : 3))
    const strip = passRateStrip(sets, 10)
    expect(strip).toHaveLength(10)
    expect(strip[0]).toBe(2)
    expect(strip[1]).toBe(3)
  })

  it('renders nothing extra for an empty history', () => {
    expect(passRateStrip([])).toEqual([])
  })
})

describe('last outcome per request', () => {
  it('lets a later child run of the same request win', () => {
    const briefs = lastBriefByRequest([
      step({ requestId: 11, runId: 501, status: 2, durationMs: 30 }),
      step({ requestId: 12, runId: 502, status: 1, durationMs: 5 }),
      step({ requestId: 11, runId: 503, status: 1, durationMs: 8 }),
    ])
    expect(Object.keys(briefs).sort()).toEqual(['11', '12'])
    expect(briefs[11]).toEqual({ runId: 503, status: 1, durationMs: 8 })
  })

  it('skips rows that never produced a run', () => {
    const briefs = lastBriefByRequest([
      step({ requestId: 21, runId: 0 as unknown as number }),
      step({ requestId: null as unknown as number, runId: 601 }),
    ])
    expect(briefs).toEqual({})
  })

  it('keeps a null duration rather than inventing a number', () => {
    const briefs = lastBriefByRequest([step({ requestId: 31, runId: 701, durationMs: null })])
    expect(briefs[31].durationMs).toBeNull()
  })
})

describe('page wiring', () => {
  it('loads the brief on selection and renders both surfaces', () => {
    expect(viewSrc).toContain('useApiRunBrief')
    expect(viewSrc).toContain('ensureLoaded')
    expect(viewSrc).toContain('data-test="apitest-collection-passrate"')
    expect(viewSrc).toContain('data-test="apitest-request-last-run"')
  })

  it('paints the strip from the set lifecycle, never the child run enum', () => {
    // A passed set (status 2) shares its number with an assert-failed child
    // run, so the strip must not borrow the child tone mapper.
    expect(viewSrc).toContain('setToneOf(setStatus)')
    expect(viewSrc).toContain('runToneTagType(briefOf(collectionId).steps[row.requestId].status)')
  })

  it('ships the copy in both languages', () => {
    for (const src of [zhSrc, enSrc]) {
      expect(src).toContain('runBrief:')
      expect(src).toContain('recentSets:')
      expect(src).toContain('durationMs:')
    }
  })
})
