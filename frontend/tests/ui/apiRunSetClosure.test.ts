/**
 * Run-with-predecessors contract (api-testing workbench, dependency closure).
 *
 * Evidence defended: core and the admin bridge already carry the closure read
 * and the closure launch (`GET /api/v1/apitest/run-sets/closures`,
 * `POST /api/v1/apitest/run-sets/closure-runs`), and the workbench has to turn
 * them into one honest click:
 *
 * 1. the two doors hit the admin bridge with the exact wire shape the
 *    controller declares — never the internal core path, never a renamed field;
 * 2. the one-click gate keeps three rules pure: open keys block the launch
 *    (a literal placeholder would be sent otherwise), a positive extra count
 *    rides on the button so the click never hides how many interfaces run, and
 *    an absent hint stays neutral (the click recomputes before launching).
 */
import { describe, expect, it, vi } from 'vitest'

const requestCalls: Array<Record<string, unknown>> = []
import { localeStampedHeadersMock } from '../fixtures/requestMock'
vi.mock('@/api/request', () => ({
  ...localeStampedHeadersMock,
  request: vi.fn((config: Record<string, unknown>) => {
    requestCalls.push(config)
    return Promise.resolve(null)
  }),
}))

import { createClosureRunSet, getRunSetClosure, type RunSetClosureView } from '@/api/apiTest'
import { closureRunGate } from '@/utils/apiClosureRun'

const closure = (overrides: Partial<RunSetClosureView> = {}): RunSetClosureView => ({
  collectionId: 9,
  requestId: 41,
  predecessors: [],
  missingKeys: [],
  extraRuns: 0,
  ...overrides,
})

describe('dependency-closure doors', () => {
  it('reads the closure of one request for the open collection', async () => {
    await getRunSetClosure(9, 41)
    expect(requestCalls.at(-1)).toMatchObject({
      url: '/apitest/run-sets/closures',
      method: 'get',
      params: { collectionId: 9, requestId: 41 },
    })
  })

  it('launches the closure run with the pinned payload untouched', async () => {
    const payload = {
      collectionId: 9,
      envId: 3,
      name: '',
      interruptionMode: 'STOP_ON_ASSERT_FAIL',
      requestId: 41,
    }
    await createClosureRunSet(payload)
    expect(requestCalls.at(-1)).toMatchObject({
      url: '/apitest/run-sets/closure-runs',
      method: 'post',
      data: payload,
    })
  })
})

describe('run-with-predecessors gate', () => {
  it('blocks the one-click when a referenced key has no source and names it', () => {
    const gate = closureRunGate(closure({ missingKeys: ['orderNo'], extraRuns: 2 }))
    expect(gate.blocked).toBe(true)
    expect(gate.missingKeys).toEqual(['orderNo'])
  })

  it('carries the extra-run count so one click never hides the ride-alongs', () => {
    const gate = closureRunGate(closure({ extraRuns: 3 }))
    expect(gate.blocked).toBe(false)
    expect(gate.extraRuns).toBe(3)
  })

  it('stays neutral before the closure is known (the click recomputes)', () => {
    const gate = closureRunGate(null)
    expect(gate.blocked).toBe(false)
    expect(gate.extraRuns).toBe(0)
    expect(gate.missingKeys).toEqual([])
  })
})
