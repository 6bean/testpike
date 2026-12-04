/**
 * Wiring contract of the per-hop process tail on the collection-run drawer
 * (R62/R67 revisit door). Two halves:
 *  1) the read door decoder — one cursor window over the admin bridge, rows
 *     unwrapped from the page envelope, an empty/absent window answer is a
 *     valid [] and never an error;
 *  2) the view mirror gate — the drawer consumes the shared replay base
 *     (useTailReplayDoor) and the shared windowed drawer, so no second pump
 *     or decoder copy appears on this face (R40), and the per-hop door is a
 *     one-click button on every hop row.
 * Mounting the whole drawer would drag the collection/defect API graph in;
 * the api half runs for real and the wiring half reads the source, which is
 * the shape the sibling tail-door spectra use.
 */
import { describe, expect, it, vi } from 'vitest'
import { requestModuleMock } from '../fixtures/requestMock'

const request = vi.fn()
vi.mock('@/api/request', () => requestModuleMock({ request: (...args: unknown[]) => request(...args) }))

import { listRunProcessEvents } from '@/api/apiTest'
import viewRaw from '@/views/apitest/RunSetDetailDrawer.vue?raw'

function rows(n: number) {
  return Array.from({ length: n }, (_, i) => ({
    cursor: i + 1,
    level: 'step',
    summary: `row-${i + 1}`,
    detail: null,
    landedAt: '2026-11-30T10:00:00',
  }))
}

describe('api run process tail door', () => {
  it('reads the guarded cursor window and unwraps the page envelope', async () => {
    request.mockResolvedValueOnce({ events: rows(2) })
    const out = await listRunProcessEvents(9, 0)
    expect(out).toHaveLength(2)
    expect(out[0].cursor).toBe(1)
    const call = request.mock.calls[0][0] as { url: string; method: string; params: Record<string, number> }
    expect(call.url).toBe('/apitest/runs/9/process-events')
    expect(call.method).toBe('get')
    expect(call.params).toEqual({ cursor: 0 })
  })

  it('forwards an explicit limit and treats a frame-less window as empty', async () => {
    request.mockResolvedValueOnce({ events: [] })
    expect(await listRunProcessEvents(12, 40, 50)).toEqual([])
    const call = request.mock.calls[0][0] as { params: Record<string, number> }
    expect(call.params).toEqual({ cursor: 40, limit: 50 })

    request.mockResolvedValueOnce({} as never)
    expect(await listRunProcessEvents(12, 0)).toEqual([])
  })

  it('reuses the shared replay base and the shared windowed drawer (no second copy)', () => {
    expect(viewRaw).toContain('useTailReplayDoor(')
    expect(viewRaw).toContain('listRunProcessEvents(')
    expect(viewRaw).toContain('TaskTailDrawer')
    // single base: the raw pump is never instantiated on this face
    expect(viewRaw).not.toContain('useTestRunTail(')
    // per-hop door present on every hop row, and the drawer is bound through
    // the shared prop set (windowed, capped, heartbeat-carrying)
    expect(viewRaw).toContain('data-test="apitest-runset-process-detail"')
    expect(viewRaw).toContain('data-test="apitest-run-process-tail"')
    expect(viewRaw).toContain('v-bind="stepTailProps"')
    // a hop that is still queued/running follows; a settled hop replays
    expect(viewRaw).toMatch(/step\.status === 0 \|\| step\.status === 1/)
    // retention pointer rides the run-tail cap key, not a page-local knob
    expect(viewRaw).toContain('apitest.run.history-frame-cap')
  })
})
