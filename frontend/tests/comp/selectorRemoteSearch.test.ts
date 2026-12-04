/**
 * Large-picker remote search contract (display scale iron law, selector tier 2).
 *
 * Version chains and run histories grow with iteration; both compare pickers
 * used to fetch the unbounded list once. The contract frozen here:
 * 1. both read doors carry a server-side keyword (plus a bounded limit, and the
 *    run door also narrows by mark so the golden baseline stays addressable
 *    outside the first window);
 * 2. the page passes the keyword through and keeps the chosen row's label via
 *    the single merge helper (selectorRemote), never a second implementation;
 * 3. mergeRemoteOptions itself carries a selected row that fell out of the
 *    fresh page in front of it, and invents nothing for unknown ids.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest'

const requestMock = vi.hoisted(() => vi.fn())
vi.mock('@/api/request', async (importOriginal) => ({
  ...(await importOriginal<Record<string, unknown>>()),
  request: requestMock,
  postMultipart: vi.fn(),
}))

import { listPerfRuns } from '@/api/perf'
import { listApiSpecHistory } from '@/api/apiSpec'
import { mergeRemoteOptions, mergeRemoteOptionsMulti } from '@/utils/selectorRemote'
import perfReportRaw from '@/views/perf/PerfReportView.vue?raw'
import apiInventoryRaw from '@/views/apitest/ApiInventoryView.vue?raw'

describe('large picker remote search', () => {
  beforeEach(() => {
    requestMock.mockReset()
    requestMock.mockResolvedValue([])
  })

  it('run history door carries keyword, bounded limit and mark', async () => {
    await listPerfRuns(4, 9, 'run 12', 50, 'GOLDEN')
    expect(requestMock).toHaveBeenCalledTimes(1)
    const arg = requestMock.mock.calls[0][0]
    expect(arg.url).toBe('/perf/runs')
    expect(arg.params).toMatchObject({
      projectId: 4, scenarioId: 9, keyword: 'run 12', limit: 50, mark: 'GOLDEN',
    })
  })

  it('spec version history door carries keyword and bounded limit', async () => {
    await listApiSpecHistory(4, 'order-cn', 'v3', 50)
    expect(requestMock).toHaveBeenCalledTimes(1)
    const arg = requestMock.mock.calls[0][0]
    expect(arg.url).toBe('/api-specs/history')
    expect(arg.params).toMatchObject({
      projectId: 4, name: 'order-cn', keyword: 'v3', limit: 50,
    })
  })

  it('default calls stay unpinned so existing callers keep the whole chain', async () => {
    await listPerfRuns(4, 9)
    await listApiSpecHistory(4, 'order-cn')
    for (const [arg] of requestMock.mock.calls) {
      expect(arg.params.keyword).toBeFalsy()
      expect(arg.params.limit).toBeFalsy()
    }
  })

  it('run report picker searches server-side and keeps the chosen label', () => {
    expect(perfReportRaw).toContain('mergeRemoteOptions')
    expect(perfReportRaw).toContain('remote-method')
    expect(perfReportRaw).toContain('listPerfRuns(props.projectId, props.scenarioId, candidateKeyword.value, 50)')
    expect(perfReportRaw).toContain("listPerfRuns(props.projectId, props.scenarioId, undefined, 1, 'GOLDEN')")
  })

  it('inventory compare pickers search server-side through the same helper', () => {
    expect(apiInventoryRaw).toContain('mergeRemoteOptions')
    expect(apiInventoryRaw).toContain('remote-method')
    expect(apiInventoryRaw).toMatch(/listApiSpecHistory\([^)]*keyword/)
  })
})

describe('mergeRemoteOptions', () => {
  it('carries the selected row ahead of the narrowed page', () => {
    const page = [{ id: 2, label: 'b' }, { id: 3, label: 'c' }]
    const previous = [{ id: 1, label: 'a' }, { id: 2, label: 'b' }]
    expect(mergeRemoteOptions(page, 1, previous).map((r) => r.id)).toEqual([1, 2, 3])
  })

  it('invents nothing for an unknown selection and dedupes ids', () => {
    const page = [{ id: 2 }, { id: 2 }, { id: 3 }]
    expect(mergeRemoteOptions(page, 99, []).map((r) => r.id)).toEqual([2, 3])
    expect(mergeRemoteOptions(page, null, []).map((r) => r.id)).toEqual([2, 3])
  })

  it('multi variant carries every chosen row that fell out', () => {
    const page = [{ id: 3 }, { id: 4 }]
    const previous = [{ id: 1 }, { id: 2 }, { id: 3 }]
    expect(mergeRemoteOptionsMulti(page, [1, 2], previous).map((r) => r.id)).toEqual([1, 2, 3, 4])
  })
})
