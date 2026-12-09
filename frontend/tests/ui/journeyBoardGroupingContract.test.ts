/**
 * Board grouping contract (E6 family from the workbench re-score).
 *
 * Pins the seven board-face shapes the vision findings named:
 * - the header groups context selectors apart from the action icons behind a
 *   divider, so a stray click cannot land on the project switcher;
 * - the journey section subtitle sits clearly below the title in size;
 * - the device-not-connected guide states the consequence, not just the status;
 * - the need-device step pill uses the shared solid form plus a status dot
 *   instead of a dashed outline clashing with the resting pills;
 * - the journey progress bar labels done/total so 0/2 and 0/1 stay tellable
 *   apart, with a stronger track on both themes;
 * - the journey copy uses one execution verb across the product (the menu
 *   family says "execution", the card copy must not say the casual synonym);
 * - the sidebar menu keeps a scrollable area so the last leaf is reachable.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'

const root = resolve(__dirname, '../..')
const layoutSrc = readFileSync(resolve(root, 'src/layouts/MainLayout.vue'), 'utf8')
const journeySrc = readFileSync(resolve(root, 'src/components/JourneyCardsRow.vue'), 'utf8')

/** Extract the scoped style block out of a single-file component source. */
function styleBlock(src: string): string {
  const start = src.indexOf('<style')
  expect(start, 'scoped style block missing').toBeGreaterThan(-1)
  return src.slice(start)
}

describe('board grouping contract (E6 findings)', () => {
  it('wraps the header context selectors in one group separated from the icon cluster', () => {
    const open = layoutSrc.indexOf('class="header-ctx-group"')
    expect(open, 'context group wrapper missing in the header').toBeGreaterThan(-1)
    const program = layoutSrc.indexOf('data-test="program-ctx-select"')
    const project = layoutSrc.indexOf('data-test="project-ctx-trigger"')
    const search = layoutSrc.indexOf('data-test="global-search-trigger"')
    expect(program, 'program switcher anchor moved').toBeGreaterThan(open)
    expect(project).toBeGreaterThan(open)
    expect(search, 'icon cluster must stay outside the context group').toBeGreaterThan(project)
    expect(styleBlock(layoutSrc)).toMatch(/\.header-ctx-group\s*\{[^}]*border-right:/)
  })

  it('keeps the journey subtitle a clear step below the section title', () => {
    const m = journeySrc.match(/\.journey-hint\s*\{[^}]*font-size:\s*(\d+)px/)
    expect(m, 'journey hint font-size rule missing').not.toBeNull()
    expect(Number(m![1])).toBeLessThanOrEqual(11)
  })

  it('states what unlocking requires and what it grants, in both languages', () => {
    const zh = String(zhCN.journey.deviceGuideReason)
    const en = String(enUS.journey.deviceGuideReason)
    expect(zh).toContain('接入后')  // no-cjk-keep: asserts zh UI copy literal
    expect(zh).toContain('预约')  // no-cjk-keep: asserts zh UI copy literal
    expect(en.toLowerCase()).toContain('unlock')
  })

  it('renders the need-device pill in the shared solid form with a status dot', () => {
    const css = styleBlock(journeySrc)
    expect(css, 'dashed outline clashes with the resting pill shape').not.toContain('dashed')
    expect(css).toMatch(/&\.step-need-device::before\s*\{[^}]*border-radius:\s*50%/)
  })

  it('labels the progress bar with done/total and lifts the track contrast', () => {
    expect(journeySrc, 'raw empty bars cannot tell 0/2 from 0/1').not.toContain(':show-text="false"')
    expect(journeySrc).toContain('progressLabel')
    expect(styleBlock(journeySrc)).toMatch(/\.el-progress-bar__outer/)
  })

  it('uses the product execution verb across all journey copy (zh face)', () => {
    const casual = /跑/  // no-cjk-keep: zh execution-verb probe target
    for (const [key, value] of Object.entries(zhCN.journey)) {
      expect(casual.test(String(value)), `journey.${key} breaks the shared verb`).toBe(false)
    }
  })

  it('keeps the sidebar menu scrollable so the last leaf stays reachable', () => {
    expect(styleBlock(layoutSrc)).toMatch(/\.layout-menu\s*\{[^}]*overflow-y:\s*auto/)
  })
})
