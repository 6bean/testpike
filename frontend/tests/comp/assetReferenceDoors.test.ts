/**
 * Wiring contract of the two remaining shared-reference doors (R78 facade
 * pairing):
 *  1) the mock space's bounded rule window — the docs page reads through
 *     /mock/spaces/{id}/stubs/page (page/pageSize) instead of the unbounded
 *     list, keeps the window total truthful, and still resolves a ?tryStub=
 *     deep link that points at a row outside the rendered window;
 *  2) the consumer direction of the shared-asset ledger — the pool page shows
 *     what the header project itself references, paged through
 *     /shared-assets/references/by-consumer with an honest missing-context
 *     branch (no silent empty table).
 */
import { describe, expect, it, vi } from 'vitest'
import { requestModuleMock } from '../fixtures/requestMock'

const request = vi.fn()
vi.mock('@/api/request', () => requestModuleMock({ request: (...args: unknown[]) => request(...args) }))

import { pageStubs } from '@/api/mock'
import { referencesByConsumer } from '@/api/sharedAsset'
import mockDocs from '@/views/mock/MockDocsView.vue?raw'
import assetPool from '@/views/asset/AssetPoolView.vue?raw'

describe('mock space rule window door', () => {
  it('asks core for one bounded window and keeps the window total', async () => {
    request.mockResolvedValueOnce({ list: [{ id: 1 }], total: 120 })
    const out = await pageStubs(7, 2, 50)
    expect(out.total).toBe(120)
    expect(out.list).toHaveLength(1)
    const call = request.mock.calls[0][0] as { url: string; method: string; params: Record<string, number> }
    expect(call.url).toBe('/mock/spaces/7/stubs/page')
    expect(call.method).toBe('get')
    expect(call.params).toEqual({ page: 2, pageSize: 50 })
  })

  it('treats a missing window as an honest empty page', async () => {
    request.mockResolvedValueOnce({})
    const out = await pageStubs(7, 1, 50)
    expect(out.list ?? []).toEqual([])
  })

  it('renders the bounded window with a pager and a truthful total', () => {
    expect(mockDocs).toContain('pageStubs(')
    expect(mockDocs).toContain('data-test="mock-docs-stub-pagination"')
    expect(mockDocs).toContain(':total="stubTotal"')
    // the unbounded list survives only as the deep-link resolver
    const consumeAt = mockDocs.indexOf('async function consumeTryStub(')
    const nextFn = mockDocs.indexOf('async function loadStubs(')
    expect(consumeAt).toBeGreaterThan(-1)
    expect(mockDocs.slice(consumeAt, nextFn)).toContain('listStubs(')
    // out-of-window deep links jump to the hosting page instead of a silent miss
    expect(mockDocs).toContain('stubPage.value = hostPage')
  })

  it('pages every list at 20 rows by default with a size picker', () => {
    // the reading shape is fixed by the page size, not by how many rows happen
    // to exist: 20 rows a page out of the box, 20/50/100 on demand.
    expect(mockDocs).toContain('const stubPageSize = ref(20)')
    expect(mockDocs).toContain('const STUB_PAGE_SIZES = [20, 50, 100]')
    expect(mockDocs).toContain(':page-sizes="STUB_PAGE_SIZES"')
    expect(mockDocs).toContain('layout="total, sizes, prev, pager, next"')
    expect(mockDocs).toContain('@size-change="onStubPageSizeChange"')
    // the pager must not hide itself on a small space (it used to appear only
    // when the total exceeded the loaded window, which read as "no pagination")
    // scope the check to the pager block itself: the search-window hint above
    // legitimately compares the same two numbers
    const pagerAt = mockDocs.indexOf('data-test="mock-docs-stub-pagination"')
    expect(pagerAt).toBeGreaterThan(-1)
    const pagerBlock = mockDocs.slice(Math.max(0, pagerAt - 320), pagerAt)
    expect(pagerBlock).toContain('v-if="stubTotal > 0"')
    expect(pagerBlock).not.toContain('stubTotal > stubs.length')
    // the window size travels to the paged door instead of a hard-coded 50
    expect(mockDocs).toContain('pageStubs(spaceId.value, stubPage.value, stubPageSize.value)')
    expect(mockDocs).not.toContain('STUB_PAGE_SIZE =')
  })

  it('collapsed groups still show the necessary column values', () => {
    // reading a space must not require expanding every group: the collapsed
    // state renders the key columns with their values.
    expect(mockDocs).toContain('data-test="mock-docs-collapsed-table"')
    for (const key of ['colMethod', 'colPath', 'colMatch', 'colStatus', 'colSource', 'colPriority', 'colResponse']) {
      expect(mockDocs).toContain(`t('mockDocs.${key}')`)
    }
    expect(mockDocs).toContain('v-if="!expandedGroups[g.key]"')
  })
})

describe('shared asset consumer-direction door', () => {
  it('asks the bridge for the header project’s pins', async () => {
    request.mockResolvedValueOnce({ list: [{ id: 9 }], total: 3 })
    const out = await referencesByConsumer({ consumerProjectId: 11, page: 1, size: 20 })
    expect(out.total).toBe(3)
    const call = request.mock.calls[0][0] as { url: string; method: string; params: Record<string, number> }
    expect(call.url).toBe('/shared-assets/references/by-consumer')
    expect(call.method).toBe('get')
    expect(call.params).toEqual({ consumerProjectId: 11, page: 1, size: 20 })
  })

  it('wires the panel to the header context with paging and an honest refusal', () => {
    expect(assetPool).toContain('referencesByConsumer({')
    expect(assetPool).toContain('data-test="asset-consumer-table"')
    expect(assetPool).toContain('data-test="asset-consumer-pagination"')
    expect(assetPool).toContain('data-test="asset-consumer-need-project"')
    // the consumer project never becomes a page-local selector
    expect(assetPool).not.toContain('data-test="asset-consumer-project-select"')
    // paging resets when the header project changes
    const watchAt = assetPool.indexOf('watch(projectId, () => {')
    expect(watchAt).toBeGreaterThan(-1)
    expect(assetPool.slice(watchAt, watchAt + 160)).toContain('reloadConsumer')
  })
})
