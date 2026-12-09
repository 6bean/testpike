/**
 * Vision polish contract for the model-access faces (r20 re-score mediums).
 *
 * Pins the shapes the r20 vision pass named after the E-family segments landed:
 * - dialog: the group divider hugs its fields (tight vertical rhythm) and the
 *   form items share one reduced bottom margin, so the long create form fits
 *   a short viewport instead of sprawling;
 * - dialog: the prompt-limit hint states default and over-limit behavior in
 *   one short line instead of a paragraph next to the input;
 * - list: the prompt-limit column declares its unit in the header (tokens)
 *   with a column width that keeps both locale headers unwrapped;
 * - board: the done/total fraction is told once (on the progress bar, per the
 *   earlier reachability decision) and the foot line carries only the action;
 * - board: the device-guide toggle reads as one more step pill (same radius
 *   and outline family) instead of a taller extra band that misaligns the row;
 * - board: the favorites/recent row and the projects/activity row split 12/12
 *   so the two bottom cards stay equal-width and equal-height.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'

const root = resolve(__dirname, '../..')
const llmSrc = readFileSync(resolve(root, 'src/views/system/LlmConfigListView.vue'), 'utf8')
const journeySrc = readFileSync(resolve(root, 'src/components/JourneyCardsRow.vue'), 'utf8')
const dashboardSrc = readFileSync(resolve(root, 'src/views/DashboardView.vue'), 'utf8')
const favoriteSrc = readFileSync(resolve(root, 'src/components/FavoriteSection.vue'), 'utf8')

/** Extract the scoped style block out of a single-file component source. */
function styleBlock(src: string): string {
  const start = src.indexOf('<style')
  expect(start, 'scoped style block missing').toBeGreaterThan(-1)
  return src.slice(start)
}

/** Pull one CSS rule body out of a style block by selector. */
function rule(style: string, selector: string): string {
  const m = style.match(new RegExp(`${selector.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\s*\\{([^}]*)\\}`))
  expect(m, `style rule for ${selector} missing`).not.toBeNull()
  return m![1]
}

describe('dialog vertical rhythm (vision re-score mediums)', () => {
  it('divider keeps zero top margin and a ten-pixel gap to its fields', () => {
    const body = rule(styleBlock(llmSrc), '.llm-form-divider')
    expect(body).toMatch(/margin:\s*0 0 10px/)
  })

  it('dialog form items share one reduced bottom margin through a form class', () => {
    expect(llmSrc).toContain('class="llm-form"')
    const deep = styleBlock(llmSrc).match(/\.llm-form\s+:deep\(\.el-form-item\)\s*\{([^}]*)\}/)
    expect(deep, 'reduced form-item spacing rule missing').not.toBeNull()
    expect(deep![1]).toMatch(/margin-bottom:\s*14px/)
  })
})

describe('prompt-limit hint and unit (vision re-score mediums)', () => {
  it('zh hint states default and over-limit behavior in one short line', () => {
    const zh = String((zhCN as Record<string, Record<string, string>>).llmConfig.hintPromptLimit)
    expect(zh.length, `zh hint still too long: ${zh}`).toBeLessThanOrEqual(34)
    expect(zh).toContain('1048576') // no-cjk-keep: locale value under test
    expect(zh).toContain('压缩') // no-cjk-keep: over-limit behavior token
    expect(zh).toContain('报错') // no-cjk-keep: failure consequence token
  })

  it('en hint keeps the same facts within one brief line', () => {
    const en = String((enUS as Record<string, Record<string, string>>).llmConfig.hintPromptLimit)
    expect(en.length, `en hint still too long: ${en}`).toBeLessThanOrEqual(92)
    expect(en).toContain('1048576')
    expect(en.toLowerCase()).toContain('compacted')
  })

  it('column header declares the unit on both locales', () => {
    const zh = String((zhCN as Record<string, Record<string, string>>).llmConfig.colPromptLimit)
    const en = String((enUS as Record<string, Record<string, string>>).llmConfig.colPromptLimit)
    expect(zh).toContain('(tokens)') // no-cjk-keep: unit token asserted by this contract
    expect(en).toContain('(tokens)')
  })

  it('column width fits the longest bilingual header without wrapping', () => {
    const m = llmSrc.match(/\{ key: 'promptLimitTokens', labelKey: 'llmConfig\.colPromptLimit', width: (\d+) \}/)
    expect(m, 'prompt-limit column entry not found').not.toBeNull()
    const width = Number(m![1])
    // Measured budget: CJK glyphs 14px, latin 8px, plus 24px cell padding.
    const zhW = 5 * 14 + '(tokens)'.length * 8 + 24
    const enW = 'Prompt Limit (tokens)'.length * 8 + 24
    expect(width).toBeGreaterThanOrEqual(Math.max(zhW, enW))
  })
})

describe('board fraction dedupe and guide chip (vision re-score mediums)', () => {
  it('foot line carries only the action, the fraction lives on the bar', () => {
    const body = journeySrc.match(/function footText\([\s\S]*?\n\}/)
    expect(body, 'footText not found').not.toBeNull()
    expect(body![0]).not.toContain('doneSteps')
    expect(body![0]).not.toMatch(/\$\{.*totalSteps/)
    expect(body![0]).toContain('goActionKey')
    expect(journeySrc).toContain('progressLabel')
  })

  it('device-guide toggle follows the step-pill outline family', () => {
    const style = styleBlock(journeySrc)
    expect(rule(style, '.journey-device-guide')).toMatch(/margin-top:\s*0/)
    const toggle = rule(style, '.guide-toggle')
    expect(toggle).toMatch(/border:\s*1px solid var\(--tp-warning\)/)
    expect(toggle).toMatch(/border-radius:\s*10px/)
    expect(toggle).toMatch(/padding:\s*2px 8px/)
  })
})

describe('bottom rows split equally (vision re-score mediums)', () => {
  it('projects/activity row uses two equal twelve-column halves', () => {
    const start = dashboardSrc.indexOf('class="bottom-row"')
    expect(start, 'bottom row not found').toBeGreaterThan(-1)
    const end = dashboardSrc.indexOf('</el-row>', start)
    const cols = [...dashboardSrc.slice(start, end).matchAll(/:sm="(\d+)"/g)].map((m) => m[1])
    expect(cols).toEqual(['12', '12'])
  })

  it('favorites/recent row uses two equal twelve-column halves', () => {
    const start = favoriteSrc.indexOf('class="fav-row"')
    expect(start, 'favorite row not found').toBeGreaterThan(-1)
    const end = favoriteSrc.indexOf('</el-row>', start)
    const cols = [...favoriteSrc.slice(start, end).matchAll(/:sm="(\d+)"/g)].map((m) => m[1])
    expect(cols).toEqual(['12', '12'])
  })

  it('cards inside each row stretch to the shared row height', () => {
    expect(rule(styleBlock(favoriteSrc), '.fav-row .section-card')).toMatch(/height:\s*100%/)
    expect(rule(styleBlock(dashboardSrc), '.bottom-row .section-card')).toMatch(/height:\s*100%/)
  })
})
