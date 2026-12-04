/**
 * Review-queue near-duplicate cluster panel contract.
 *
 * Locks three facts:
 *  - the panel keeps view state only: a closed panel never calls the endpoint,
 *    and a second opening while a request is in flight joins it (one request
 *    per opening, no burst);
 *  - the grouping rule stays server-side (the api mirror just carries the
 *    server projection; the page never re-derives a cluster);
 *  - the panel is a read-only view: a member row links to the existing case
 *    detail route, and no write action is introduced here.
 */
import { readFileSync } from 'node:fs'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const api = vi.hoisted(() => ({ listSimilarClusters: vi.fn() }))
vi.mock('@/api/case', () => ({ listSimilarClusters: api.listSimilarClusters }))

import { useCaseNearDuplicateClusters } from '@/composables/useCaseNearDuplicateClusters'

const apiSrc = readFileSync(new URL('../../src/api/case.ts', import.meta.url), 'utf8')
const page = readFileSync(new URL('../../src/views/review/ReviewWorkbenchView.vue', import.meta.url), 'utf8')
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')

const QUERY = { projectId: 7, status: 1 }

const CLUSTER = {
  representative: { id: 11, caseNo: 'TC-11', title: 'Login with valid credentials', status: 1 },
  members: [
    { id: 11, caseNo: 'TC-11', title: 'Login with valid credentials', status: 1 },
    { id: 12, caseNo: 'TC-12', title: 'Login with valid credential', status: 1 },
  ],
  size: 2,
}

describe('near-duplicate cluster panel state', () => {
  beforeEach(() => {
    api.listSimilarClusters.mockReset()
  })

  it('a closed panel asks for nothing', async () => {
    const panel = useCaseNearDuplicateClusters()
    await panel.setOpen(false, QUERY)
    expect(panel.open.value).toBe(false)
    expect(api.listSimilarClusters).not.toHaveBeenCalled()
  })

  it('opening reads the clusters exactly once and keeps the payload as returned', async () => {
    api.listSimilarClusters.mockResolvedValue([CLUSTER])
    const panel = useCaseNearDuplicateClusters()
    await panel.setOpen(true, QUERY)
    expect(api.listSimilarClusters).toHaveBeenCalledTimes(1)
    expect(api.listSimilarClusters).toHaveBeenCalledWith(QUERY)
    expect(panel.open.value).toBe(true)
    expect(panel.loading.value).toBe(false)
    expect(panel.clusters.value).toHaveLength(1)
    expect(panel.clusters.value[0].representative.caseNo).toBe('TC-11')
    expect(panel.clusters.value[0].size).toBe(2)
  })

  it('two openings in a row share the in-flight request instead of doubling it', async () => {
    api.listSimilarClusters.mockResolvedValue([CLUSTER])
    const panel = useCaseNearDuplicateClusters()
    await Promise.all([panel.setOpen(true, QUERY), panel.setOpen(true, QUERY)])
    expect(api.listSimilarClusters).toHaveBeenCalledTimes(1)
  })

  it('closing drops the rows without a second call, and reopening reads again', async () => {
    api.listSimilarClusters.mockResolvedValue([CLUSTER])
    const panel = useCaseNearDuplicateClusters()
    await panel.setOpen(true, QUERY)
    await panel.setOpen(false, QUERY)
    expect(panel.clusters.value).toHaveLength(0)
    expect(api.listSimilarClusters).toHaveBeenCalledTimes(1)
    await panel.setOpen(true, QUERY)
    expect(api.listSimilarClusters).toHaveBeenCalledTimes(2)
  })

  it('a screening change re-reads only while the panel stays open', async () => {
    api.listSimilarClusters.mockResolvedValue([CLUSTER])
    const panel = useCaseNearDuplicateClusters()
    await panel.reload(QUERY)
    expect(api.listSimilarClusters).not.toHaveBeenCalled()
    await panel.setOpen(true, QUERY)
    await panel.reload({ projectId: 7, status: 2 })
    expect(api.listSimilarClusters).toHaveBeenCalledTimes(2)
    expect(api.listSimilarClusters).toHaveBeenLastCalledWith({ projectId: 7, status: 2 })
  })

  it('a failed read says so and shows no stale rows', async () => {
    api.listSimilarClusters.mockRejectedValue(new Error('boom'))
    const panel = useCaseNearDuplicateClusters()
    await panel.setOpen(true, QUERY)
    expect(panel.failed.value).toBe(true)
    expect(panel.clusters.value).toHaveLength(0)
    expect(panel.loading.value).toBe(false)
  })
})

describe('near-duplicate cluster wiring', () => {
  it('the api mirror carries the server projection and the read-only path', () => {
    expect(apiSrc).toMatch(/export interface CaseCluster \{/)
    expect(apiSrc).toMatch(/representative: CaseClusterMember/)
    expect(apiSrc).toMatch(/members: CaseClusterMember\[\]/)
    expect(apiSrc).toMatch(/url: '\/cases\/similar-clusters', method: 'get'/)
  })

  it('the toggle rides the filter-bar trailing slot and the panel is rendered from composable state', () => {
    const trailingSlot = page.indexOf('filter-bar-actions')
    const toggle = page.indexOf('data-test="review-cluster-toggle"')
    expect(trailingSlot).toBeGreaterThanOrEqual(0)
    expect(toggle).toBeGreaterThan(trailingSlot)
    expect(page).toContain('useCaseNearDuplicateClusters()')
    expect(page).toContain('data-test="review-cluster-panel"')
    expect(page).toContain("t('review.clusterEmpty')")
    expect(page).toContain('data-test="review-cluster-size"')
  })

  it('members open the existing case detail route and add no write action', () => {
    expect(page).toContain('router.push(`/cases/${m.id}`)')
    const panelStart = page.indexOf('data-test="review-cluster-panel"')
    const panelBlock = page.slice(page.lastIndexOf('<div', panelStart), page.indexOf('class="workbench-split"'))
    expect(panelBlock).not.toMatch(/reviewCase|batchReview|deleteCase|updateCase/)
  })

  it('both locales carry every panel label', () => {
    const keys = [
      'clusterToggle', 'clusterTitle', 'clusterHint', 'clusterLoading',
      'clusterFailed', 'clusterEmpty', 'clusterSize', 'clusterExpand',
      'clusterCollapse', 'clusterView',
    ]
    for (const key of keys) {
      expect(zh).toMatch(new RegExp(`^\\s{4}${key}:`, 'm'))
      expect(en).toMatch(new RegExp(`^\\s{4}${key}:`, 'm'))
    }
  })
})
