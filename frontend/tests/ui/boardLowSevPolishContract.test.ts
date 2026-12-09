/**
 * Board low-severity polish contract (E7 family from the workbench re-score).
 *
 * Pins the four low-severity findings the re-score left open after E6:
 * - the bell badge explains its number on hover (unread notifications), so a
 *   stray digit no longer reads as an unlabelled red dot;
 * - the unclosed-defects stat card carries a priority badge when the count is
 *   positive, so the urgent card is visually ahead of the resting cards;
 * - the favorites empty state names objects with the exact menu words, so a
 *   newcomer can find every page the sentence points at;
 * - light-theme subtitle text keeps AA contrast: the hint line drops the
 *   stacked opacity and the welcome subtitle reads in the primary text color.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'

const root = resolve(__dirname, '../..')
const layoutSrc = readFileSync(resolve(root, 'src/layouts/MainLayout.vue'), 'utf8')
const dashSrc = readFileSync(resolve(root, 'src/views/DashboardView.vue'), 'utf8')

/** Extract the scoped style block out of a single-file component source. */
function styleBlock(src: string): string {
  const start = src.indexOf('<style')
  expect(start, 'scoped style block missing').toBeGreaterThan(-1)
  return src.slice(start)
}

describe('board low-severity polish contract (E7 findings)', () => {
  it('explains the bell badge number as unread notifications on hover', () => {
    const tip = layoutSrc.indexOf('data-test="notif-unread-tooltip"')
    const bell = layoutSrc.indexOf('data-test="notif-bell"')
    expect(tip, 'unread tooltip wrapper missing').toBeGreaterThan(-1)
    expect(bell, 'bell anchor moved').toBeGreaterThan(tip)
    const zh = String((zhCN as any).layout.notifUnreadTip)
    const en = String((enUS as any).layout.notifUnreadTip)
    expect(zh).toContain('{n}')
    expect(zh).toContain('未读通知')  // no-cjk-keep: asserts zh UI copy literal
    expect(en.toLowerCase()).toContain('unread')
    const zhIdle = String((zhCN as any).layout.notifNoUnread)
    const enIdle = String((enUS as any).layout.notifNoUnread)
    expect(zhIdle.length).toBeGreaterThan(0)
    expect(enIdle.toLowerCase()).toContain('unread')
  })

  it('marks the unclosed-defects card as the priority card while defects stay open', () => {
    const badge = dashSrc.indexOf('data-test="defect-priority-badge"')
    expect(badge, 'priority badge missing on the defect card').toBeGreaterThan(-1)
    const head = dashSrc.slice(0, badge)
    expect(head, 'badge must gate on the unclosed defect count').toContain(
      'overview.unclosedDefectCount > 0'
    )
    const zh = String((zhCN as any).dashboard.priorityBadge)
    const en = String((enUS as any).dashboard.priorityBadge)
    expect(zh).toContain('优先')  // no-cjk-keep: asserts zh UI copy literal
    expect(en.toLowerCase()).toContain('handle')
    const css = styleBlock(dashSrc)
    const pill = css.match(/\.defect-priority-badge\s*\{[^}]*\}/)
    expect(pill, 'priority badge style rule missing').not.toBeNull()
    expect(pill![0]).toContain('border-radius')
    expect(pill![0], 'badge reuses the solid pill form, never a dashed outline').not.toContain('dashed')
  })

  it('names every favoriteable object with its exact menu label in both languages', () => {
    // Only pages that really host the star may be named: the Requirement Points
    // page keeps the favorite entity type in the API but ships no star on its
    // list yet (favoriteEmptyStateTruth pins that split), and a named page the
    // user cannot favorite from is a dead end (R63).
    const menuZh = [
      String((zhCN as any).layout.cases),
      String((zhCN as any).layout.defects),
      String((zhCN as any).layout.projects),
    ]
    const menuEn = [
      String((enUS as any).layout.cases),
      String((enUS as any).layout.defects),
      String((enUS as any).layout.projects),
    ]
    const hintZh = String((zhCN as any).favorite.noFavoriteHint)
    const hintEn = String((enUS as any).favorite.noFavoriteHint)
    for (const label of menuZh) {
      expect(hintZh, `favorite hint must quote the menu label ${label}`).toContain(label)
    }
    for (const label of menuEn) {
      expect(hintEn, `favorite hint must name the menu label "${label}"`).toContain(label)
    }
  })

  it('keeps light-theme subtitle text readable: no stacked opacity on hints', () => {
    const css = styleBlock(dashSrc)
    const hint = css.match(/\.stat-hint\s*\{[^}]*\}/)
    expect(hint, 'stat hint rule missing').not.toBeNull()
    expect(hint![0], 'opacity on top of the secondary color breaks AA').not.toContain('opacity')
    const sub = css.match(/\.welcome-sub\s*\{[^}]*\}/)
    expect(sub, 'welcome subtitle rule missing').not.toBeNull()
    expect(sub![0], 'subtitle must read in the primary text color on the light card').toContain(
      'var(--tp-text-primary)'
    )
  })
})
