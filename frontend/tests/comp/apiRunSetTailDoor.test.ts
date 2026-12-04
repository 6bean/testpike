/**
 * Wiring contract of the set-level process tail on the collection-run drawer
 * (R62/R67 revisit door, set anchor). Two halves:
 *  1) the read door decoder — one cursor window over the admin bridge on
 *     /apitest/run-sets/{id}/process-events, rows unwrapped from the page
 *     envelope, an empty/absent window answer is a valid [] and never an
 *     error;
 *  2) the view mirror gate — the drawer opens the set tail through the same
 *     shared replay base and windowed drawer as the per-hop door (no second
 *     pump, R40), and the two tails close each other so they never stack.
 */
import { describe, expect, it, vi } from 'vitest'
import { requestModuleMock } from '../fixtures/requestMock'

const request = vi.fn()
vi.mock('@/api/request', () => requestModuleMock({ request: (...args: unknown[]) => request(...args) }))

import { listRunSetProcessEvents } from '@/api/apiTest'
import viewRaw from '@/views/apitest/RunSetDetailDrawer.vue?raw'

function rows(n: number) {
  return Array.from({ length: n }, (_, i) => ({
    cursor: i + 1,
    level: 'step',
    summary: `set-row-${i + 1}`,
    detail: null,
    landedAt: '2026-12-01T01:00:00',
  }))
}

describe('api run-set process tail door', () => {
  it('reads the guarded set cursor window and unwraps the page envelope', async () => {
    request.mockResolvedValueOnce({ events: rows(3) })
    const out = await listRunSetProcessEvents(31, 0)
    expect(out).toHaveLength(3)
    expect(out[2].cursor).toBe(3)
    const call = request.mock.calls[0][0] as { url: string; method: string; params: Record<string, number> }
    expect(call.url).toBe('/apitest/run-sets/31/process-events')
    expect(call.method).toBe('get')
    expect(call.params).toEqual({ cursor: 0 })
  })

  it('forwards an explicit limit and treats a frame-less window as empty', async () => {
    request.mockResolvedValueOnce({ events: [] })
    expect(await listRunSetProcessEvents(31, 8, 20)).toEqual([])
    const call = request.mock.calls[0][0] as { params: Record<string, number> }
    expect(call.params).toEqual({ cursor: 8, limit: 20 })

    request.mockResolvedValueOnce({} as never)
    expect(await listRunSetProcessEvents(31, 0)).toEqual([])
  })

  it('wires the set tail through the shared base and closes the peer tail', () => {
    expect(viewRaw).toContain('listRunSetProcessEvents(')
    expect(viewRaw).toContain('data-test="apitest-runset-set-process-detail"')
    expect(viewRaw).toContain('data-test="apitest-run-set-tail"')
    expect(viewRaw).toContain('v-bind="setTailProps"')
    // single base: the raw pump is never instantiated on this face
    expect(viewRaw).not.toContain('useTestRunTail(')
    // a set that is still queued/running follows; a settled set replays
    expect(viewRaw).toContain('set.status === 0 || set.status === 1')
    // the two tails are mutually exclusive windows: each opener closes the peer
    const setOpen = viewRaw.indexOf('function openSetTail(')
    const stepOpen = viewRaw.indexOf('function openStepTail(')
    expect(setOpen).toBeGreaterThan(-1)
    expect(stepOpen).toBeGreaterThan(-1)
    expect(viewRaw.slice(setOpen, stepOpen > setOpen ? stepOpen : setOpen + 400)).toContain('closeStepTail()')
    expect(viewRaw.slice(stepOpen, stepOpen + 200)).toContain('closeSetTail()')
  })
})
