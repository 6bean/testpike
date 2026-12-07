/**
 * Unassigned queue jump contract (board-face in-place filtering, half 1).
 *
 * The workbench card tells the reviewer "N of them unassigned"; until now that
 * line was prose only and the reviewer had to find the unassigned cases by
 * hand. This pins the closed loop:
 * - the dashboard hint is the door itself: clicking it lands on the review
 *   queue with the unassigned filter armed (and the click never leaks to the
 *   surrounding stat card, which would navigate without the parameter);
 * - the queue consumes `?unassigned=1` by switching its single query source to
 *   the existing server-side unassigned channel (assigneeId=0 — the same rule
 *   the counter probe already uses, so no second endpoint, R40);
 * - the armed state is visible and honest: a closable filter tag names the
 *   segment, clearing it (or the reset button) restores the "assigned to me"
 *   view and strips the stale query from the URL;
 * - a second landing while the page is already open re-arms through the route
 *   watcher instead of being ignored.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const root = resolve(__dirname, '../..')
const dashSrc = readFileSync(resolve(root, 'src/views/DashboardView.vue'), 'utf8')
const benchSrc = readFileSync(resolve(root, 'src/views/review/ReviewWorkbenchView.vue'), 'utf8')

function templateBlock(src: string): string {
  const start = src.indexOf('<template>')
  const end = src.indexOf('</template>')
  expect(start, 'template block missing').toBeGreaterThan(-1)
  expect(end, 'template block not closed').toBeGreaterThan(start)
  return src.slice(start, end)
}

describe('dashboard unassigned hint is a working door', () => {
  it('the hint carries the jump click and keeps the counter text', () => {
    const template = templateBlock(dashSrc)
    // The opening tag's v-if expression itself contains ">", so locate the
    // element by its stable anchor and read the attribute run around it.
    const idx = template.indexOf('data-test="review-unassigned-hint"')
    expect(idx, 'unassigned hint element not found').toBeGreaterThan(-1)
    const open = template.slice(template.lastIndexOf('<div', idx), template.indexOf('>', idx) + 1)
    expect(open).toContain('class="unassigned-hint')
    expect(open).toContain('@click.stop')
    expect(open).toContain('/review?unassigned=1')
    // @click.stop must own the click: the surrounding stat card still has its
    // own plain navigation, and a leaking click would land without the filter.
    const card = template.match(/<div class="page-card stat-card clickable"[^>]*data-test="todo-review-card"[^>]*@click="goTodo\('\/review'\)">/)
    expect(card, 'review stat card plain navigation changed unexpectedly').not.toBeNull()
  })
})

describe('review queue consumes the unassigned landing', () => {
  it('single query source routes the armed state through the assigneeId=0 channel', () => {
    expect(benchSrc).toMatch(/const unassignedOnly = ref\(route\.query\.unassigned === '1'\)/)
    expect(benchSrc).toMatch(/assigneeId: unassignedOnly\.value \? 0 : myUserId\.value/)
    // The counter probe keeps using the same server channel (no new endpoint).
    expect(benchSrc).toMatch(/listCases\(\{ projectId: projectId\.value, status: 1, assigneeId: 0, page: 1, size: 1 \}\)/)
  })

  it('the armed filter is visible as a closable tag that clears state, query and page', () => {
    // Asserted over the whole component source: the page template nests
    // slot-level <template> blocks, so a first-</template> window would cut
    // the filter bar off. Positive presence checks need no such window.
    expect(benchSrc).toMatch(/data-test="review-unassigned-filter"/)
    expect(benchSrc).toMatch(/closable/)
    expect(benchSrc).toMatch(/@close="closeUnassignedFilter"/)
    const closer = benchSrc.match(/function closeUnassignedFilter\(\): void \{[\s\S]*?\n\}/)
    expect(closer, 'closeUnassignedFilter missing').not.toBeNull()
    expect(closer![0]).toContain('unassignedOnly.value = false')
    expect(closer![0]).toContain('router.replace')
    expect(closer![0]).toContain('load(1)')
  })

  it('reset clears the armed segment too, and a fresh landing re-arms while mounted', () => {
    const onReset = benchSrc.match(/function onReset\(\): void \{[\s\S]*?\n\}/)
    expect(onReset, 'onReset missing').not.toBeNull()
    expect(onReset![0]).toContain('unassignedOnly.value = false')
    expect(benchSrc).toMatch(/watch\(\s*\(\) => route\.query\.unassigned,/)
  })

  it('the filter tag label exists in both locale tracks', () => {
    expect(lookupLocale(zhCN, 'review.unassignedFilterTag'), 'zh key missing').toBeTruthy()
    expect(lookupLocale(enUS, 'review.unassignedFilterTag'), 'en key missing').toBeTruthy()
    const zh = String(lookupLocale(zhCN, 'review.unassignedFilterTag'))
    const en = String(lookupLocale(enUS, 'review.unassignedFilterTag'))
    // Same parameter shape on both tracks, otherwise one locale renders {n} raw.
    expect(zh).toContain('{n}')
    expect(en).toContain('{n}')
  })
})
