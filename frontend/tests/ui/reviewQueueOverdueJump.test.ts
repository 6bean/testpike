/**
 * Overdue queue jump contract (board-face in-place filtering, door half 2).
 *
 * The dashboard badge reads "Overdue {n}" but until now it was prose: the
 * reviewer could not open the counted rows. This pins the closed loop, in the
 * exact shape the unassigned door already proved (r1495):
 * - the badge is the door itself: clicking lands on the review queue with the
 *   overdue segment armed, and the click never leaks to the surrounding stat
 *   card (which would navigate without the parameter);
 * - the queue consumes `?overdue=1` through the existing server-side channel
 *   (CaseQuery.overdueOnly, same CaseOverdueFilter single source as the badge
 *   count), so the opened rows equal the counted rows (R63 no fake door, R40
 *   no second query path);
 * - the armed state must not double-write the status filter: the server
 *   predicate already carries status IN (1,2), so the landing clears the
 *   status select instead of stacking a second condition;
 * - the armed segment is visible and honest: a closable tag names it with the
 *   same-channel count, clearing it (or reset) restores the default queue and
 *   strips the stale query from the URL;
 * - a second landing while the page is open re-arms through the route watcher.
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
const caseApiSrc = readFileSync(resolve(root, 'src/api/case.ts'), 'utf8')

function templateBlock(src: string): string {
  const start = src.indexOf('<template>')
  const end = src.indexOf('</template>')
  expect(start, 'template block missing').toBeGreaterThan(-1)
  expect(end, 'template block not closed').toBeGreaterThan(start)
  return src.slice(start, end)
}

describe('dashboard overdue badge is a working door', () => {
  it('the badge carries the jump click and keeps the counter text', () => {
    const template = templateBlock(dashSrc)
    const idx = template.indexOf('data-test="review-overdue-badge"')
    expect(idx, 'overdue badge element not found').toBeGreaterThan(-1)
    const open = template.slice(template.lastIndexOf('<div', idx), template.indexOf('>', idx) + 1)
    expect(open).toContain('class="overdue-badge')
    expect(open).toContain('@click.stop')
    expect(open).toContain('/review?overdue=1')
    // The surrounding stat card keeps its own plain navigation; a leaking
    // click would land on the queue without the armed segment.
    const card = template.match(/<div class="page-card stat-card clickable"[^>]*data-test="todo-review-card"[^>]*@click="goTodo\('\/review'\)">/)
    expect(card, 'review stat card plain navigation changed unexpectedly').not.toBeNull()
  })
})

describe('review queue consumes the overdue landing', () => {
  it('the api mirror carries the overdue flag', () => {
    expect(caseApiSrc).toMatch(/overdue\?: boolean/)
  })

  it('single query source routes the armed state through the overdueOnly channel', () => {
    expect(benchSrc).toMatch(/const overdueOnly = ref\(route\.query\.overdue === '1'\)/)
    expect(benchSrc).toMatch(/overdue: overdueOnly\.value \? true : undefined/)
    // No double status write while the segment is armed (server predicate
    // already carries status IN (1,2)).
    expect(benchSrc).toMatch(/status: overdueOnly\.value \? undefined : filters\.status/)
    // The chip counter probe reuses the same server channel (no new endpoint).
    expect(benchSrc).toMatch(/listCases\(\{ projectId: projectId\.value, assigneeId: myUserId\.value, overdue: true, page: 1, size: 1 \}\)/)
  })

  it('the armed filter is visible as a closable tag that clears state, query and page', () => {
    expect(benchSrc).toMatch(/data-test="review-overdue-filter"/)
    expect(benchSrc).toMatch(/@close="closeOverdueFilter"/)
    const closer = benchSrc.match(/function closeOverdueFilter\(\): void \{[\s\S]*?\n\}/)
    expect(closer, 'closeOverdueFilter missing').not.toBeNull()
    expect(closer![0]).toContain('overdueOnly.value = false')
    expect(closer![0]).toContain('router.replace')
    expect(closer![0]).toContain('load(1)')
  })

  it('reset clears the armed segment too, and a fresh landing re-arms while mounted', () => {
    const onReset = benchSrc.match(/function onReset\(\): void \{[\s\S]*?\n\}/)
    expect(onReset, 'onReset missing').not.toBeNull()
    expect(onReset![0]).toContain('overdueOnly.value = false')
    expect(benchSrc).toMatch(/watch\(\s*\(\) => route\.query\.overdue,/)
    // Landing while mounted must drop a stale status pick (no double write).
    const overdueWatch = benchSrc.match(/watch\(\s*\(\) => route\.query\.overdue,[\s\S]*?\n\),?\n/)
    expect(overdueWatch, 'overdue route watcher missing').not.toBeNull()
    expect(overdueWatch![0]).toContain('filters.status = undefined')
  })

  it('the filter tag label exists in both locale tracks', () => {
    expect(lookupLocale(zhCN, 'review.overdueFilterTag'), 'zh key missing').toBeTruthy()
    expect(lookupLocale(enUS, 'review.overdueFilterTag'), 'en key missing').toBeTruthy()
    const zh = String(lookupLocale(zhCN, 'review.overdueFilterTag'))
    const en = String(lookupLocale(enUS, 'review.overdueFilterTag'))
    expect(zh).toContain('{n}')
    expect(en).toContain('{n}')
  })
})
