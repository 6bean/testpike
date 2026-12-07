/**
 * Workbench board reachability contract (board-face vision remediation).
 *
 * Pins three board-face shapes the re-score flagged:
 * - the journey card foot line carries the primary text color (the secondary
 *   token dropped it under WCAG AA on the dark elevated card), and the
 *   progress bar plus foot sit in one bottom block pinned to the card bottom
 *   so every card in a grid row ends on the same lines;
 * - the device guide panel renders above that bottom block (it is step-level
 *   context, never allowed to push the foot out of alignment);
 * - favorites/recent rows are windowed: rows past the fixed cap stay behind
 *   an explicit expand door with the hidden count named, so long ledgers are
 *   reachable without blind scrolling inside the fixed-height panel.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const root = resolve(__dirname, '../..')
const journeySrc = readFileSync(resolve(root, 'src/components/JourneyCardsRow.vue'), 'utf8')
const favSrc = readFileSync(resolve(root, 'src/components/FavoriteSection.vue'), 'utf8')

/** Extract the scoped style block out of a single-file component source. */
function styleBlock(src: string): string {
  const start = src.indexOf('<style')
  expect(start, 'scoped style block missing').toBeGreaterThan(-1)
  return src.slice(start)
}

/** Extract the template section (between <template> and </template>). */
function templateBlock(src: string): string {
  const start = src.indexOf('<template>')
  const end = src.indexOf('</template>')
  expect(start, 'template block missing').toBeGreaterThan(-1)
  expect(end, 'template block not closed').toBeGreaterThan(start)
  return src.slice(start, end)
}

describe('journey card foot contrast and row alignment', () => {
  it('foot line drops the secondary-text class and pins the primary token in style', () => {
    const template = templateBlock(journeySrc)
    const foot = template.match(/<div class="journey-card-foot[^"]*"[^>]*>/)
    expect(foot, 'foot line not found').not.toBeNull()
    expect(foot![0]).not.toContain('text-secondary')
    const style = styleBlock(journeySrc)
    const footRule = style.match(/\.journey-card-foot\s*\{[^}]*\}/)
    expect(footRule, '.journey-card-foot rule missing').not.toBeNull()
    expect(footRule![0]).toContain('var(--tp-text-primary)')
  })

  it('progress and foot share one bottom block pinned to the card bottom', () => {
    const template = templateBlock(journeySrc)
    const bottomRule = styleBlock(journeySrc).match(/\.journey-card-bottom\s*\{[^}]*\}/)
    expect(bottomRule, '.journey-card-bottom rule missing').not.toBeNull()
    expect(bottomRule![0]).toContain('margin-top: auto')
    const progress = template.indexOf('el-progress')
    const foot = template.indexOf('journey-card-foot')
    const bottom = template.indexOf('journey-card-bottom')
    expect(bottom, 'bottom wrapper anchor missing in template').toBeGreaterThan(-1)
    expect(bottom).toBeLessThan(progress)
    expect(progress).toBeLessThan(foot)
  })

  it('device guide renders above the bottom block (foot never shifts below it)', () => {
    const template = templateBlock(journeySrc)
    expect(template.indexOf('journey-device-guide')).toBeLessThan(template.indexOf('journey-card-bottom'))
  })
})

describe('favorites and recent row windowing', () => {
  it('a fixed row cap drives both lists through one shared window helper', () => {
    expect(favSrc).toMatch(/const SHOW_LIMIT = \d+/)
    const m = favSrc.match(/const SHOW_LIMIT = (\d+)/)
    expect(m).not.toBeNull()
    const cap = Number(m![1])
    expect(cap).toBeGreaterThanOrEqual(5)
    expect(cap).toBeLessThanOrEqual(12)
    // One window function reused by both sections (R40: no second copy).
    const fn = favSrc.match(/function windowed[A-Za-z]*\(/)
    expect(fn, 'shared window helper missing').not.toBeNull()
    const uses = favSrc.match(/windowed\w*\(/g) ?? []
    expect(uses.length).toBeGreaterThanOrEqual(3) // declaration + two call sites
  })

  it('expand doors exist for both lists, only when rows exceed the cap, and name the hidden count', () => {
    const template = templateBlock(favSrc)
    expect(template).toContain('data-test="favorite-more"')
    expect(template).toContain('data-test="recent-more"')
    expect(template).toContain('> SHOW_LIMIT')
    expect(template).toContain("favorite.showMore")
    expect(template).toContain("favorite.collapseList")
    expect(favSrc).toContain('hiddenFavorites')
    expect(favSrc).toContain('hiddenRecent')
  })

  it('expand state toggles per list and never collapses the inner scroll bound', () => {
    expect(favSrc).toMatch(/favExpanded\.value = !favExpanded\.value/)
    expect(favSrc).toMatch(/recentExpanded\.value = !recentExpanded\.value/)
    const style = styleBlock(favSrc)
    expect(style).toMatch(/\.fav-list\s*\{[^}]*max-height/s)
  })

  it('showMore/collapseList keys resolve in both locales with the {n} parameter kept', () => {
    const lookup = lookupLocale
    const zh = lookup(zhCN, 'favorite.showMore')
    const en = lookup(enUS, 'favorite.showMore')
    expect(zh, 'favorite.showMore zh missing').toBeTruthy()
    expect(en, 'favorite.showMore en missing').toBeTruthy()
    expect(zh).toContain('{n}')
    expect(en).toContain('{n}')
    expect(lookup(zhCN, 'favorite.collapseList')).toBeTruthy()
    expect(lookup(enUS, 'favorite.collapseList')).toBeTruthy()
  })
})
