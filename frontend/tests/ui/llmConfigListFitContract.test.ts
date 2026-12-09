/**
 * LLM config list fit contract (vision remediation, list fit face).
 * The list face must fit 1440/1280 viewports without columns hiding behind the
 * sticky action column, and the dashboard counters must not contradict colors:
 *  - useColumnConfig carries a per-column defaultVisible (saved user config wins,
 *    so existing users are untouched) and reset() returns to those defaults;
 *  - the default-visible width budget (data columns + selection 42 + action 104)
 *    stays <= 1120 px so nothing is clipped at 1440-wide windows;
 *  - the low-signal columns (description, masked key) start hidden and stay
 *    reachable through the column-settings popover;
 *  - dashboard todo cards tint the icon by the counter value (zero = success
 *    green, matching the stat-zero number, instead of a permanent red/orange);
 *  - search placeholder is short enough for the 240px box, the replay-ledger
 *    door opens with a verb, and the status switch names its action for
 *    assistive technology (aria-label), bilingual.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { nextTick } from 'vue'
import { useColumnConfig, type ColumnDef } from '../../src/composables/useColumnConfig'
import zhCopy from '../../src/utils/locales/zh-CN'
import enCopy from '../../src/utils/locales/en-US'

const page = readFileSync(new URL('../../src/views/system/LlmConfigListView.vue', import.meta.url), 'utf8')
const piece = readFileSync(new URL('../../src/composables/useColumnConfig.ts', import.meta.url), 'utf8')
const dash = readFileSync(new URL('../../src/views/DashboardView.vue', import.meta.url), 'utf8')
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')
const theme = readFileSync(new URL('../../src/styles/theme.scss', import.meta.url), 'utf8')
const zhCfg = (zhCopy as unknown as Record<string, Record<string, string>>).llmConfig
const enCfg = (enCopy as unknown as Record<string, Record<string, string>>).llmConfig

interface ParsedDef {
  key: string
  labelKey: string
  width: number | null
  defaultVisible: boolean
}

/** Read the LLM_COLUMNS declarations out of the page source. */
function parseColumnDefs(): ParsedDef[] {
  const body = page.match(/const LLM_COLUMNS: ColumnDef\[\] = \[([\s\S]*?)\n\]/)
  if (!body) throw new Error('LLM_COLUMNS block not found')
  const entries: ParsedDef[] = []
  for (const m of body[1].matchAll(/\{[^}]*\}/g)) {
    const item = m[0]
    const key = item.match(/key: '([^']+)'/)
    if (!key) continue
    const width = item.match(/width: (\d+)/)
    const label = item.match(/labelKey: '([^']+)'/)
    entries.push({
      key: key[1],
      labelKey: label ? label[1] : '',
      width: width ? Number(width[1]) : null,
      defaultVisible: !/defaultVisible: false/.test(item),
    })
  }
  return entries
}

function parseFlexMin(): Record<string, number> {
  const m = page.match(/const LLM_FLEX_MIN: Record<string, number> = \{([^}]+)\}/)
  if (!m) throw new Error('LLM_FLEX_MIN block not found')
  const out: Record<string, number> = {}
  for (const pair of m[1].matchAll(/(\w+): (\d+)/g)) out[pair[1]] = Number(pair[2])
  return out
}

function actionColWidth(): number {
  const m = page.match(/:label="t\('common.action'\)" width="(\d+)" fixed="right"/)
  if (!m) throw new Error('locked action column not found')
  return Number(m[1])
}

describe('useColumnConfig defaultVisible', () => {
  it('declares the optional default and honours it when no saved config exists', () => {
    expect(piece).toContain('defaultVisible?: boolean')
    expect(piece).toContain('visible: st ? st.visible : (def.defaultVisible ?? true)')
  })

  it('reset returns each column to its declared default, not force-visible', () => {
    expect(piece).toMatch(/function reset\(\)[\s\S]*?visible: d\.defaultVisible \?\? true/)
  })

  it('behavior: hidden by default, saved user choice wins over the default', async () => {
    const store = new Map<string, string>()
    ;(globalThis as Record<string, unknown>).localStorage = {
      getItem: (k: string) => store.get(k) ?? null,
      setItem: (k: string, v: string) => void store.set(k, v),
      removeItem: (k: string) => void store.delete(k),
    }
    const defs: ColumnDef[] = [
      { key: 'a', labelKey: 'x.a', width: 100 },
      { key: 'b', labelKey: 'x.b', width: 100, defaultVisible: false },
    ]
    const fresh = useColumnConfig('fit-contract-a', defs)
    expect(fresh.state.columns.find((c) => c.key === 'b')!.visible).toBe(false)
    expect(fresh.visibleColumns.value.map((c) => c.key)).toEqual(['a'])
    fresh.reset()
    expect(fresh.state.columns.find((c) => c.key === 'b')!.visible).toBe(false)
    // A stored config that shows b must survive the default (old users untouched).
    store.set(
      'tp-colcfg-fit-contract-b',
      JSON.stringify({ columns: [{ key: 'b', visible: true, width: 120, fixed: null }], density: 'default' }),
    )
    const saved = useColumnConfig('fit-contract-b', defs)
    expect(saved.state.columns.find((c) => c.key === 'b')!.visible).toBe(true)
    expect(saved.state.columns.find((c) => c.key === 'b')!.width).toBe(120)
    await nextTick()
  })
})

describe('LLM list width budget (1440/1280 fit)', () => {
  it('starts description and masked key hidden, restorable via column settings', () => {
    const defs = parseColumnDefs()
    for (const key of ['description', 'apiKeyMasked']) {
      expect(defs.find((d) => d.key === key)!.defaultVisible, key).toBe(false)
    }
  })

  it('keeps fixed widths at the contracted numbers', () => {
    const defs = parseColumnDefs()
    const widths = Object.fromEntries(defs.map((d) => [d.key, d.width]))
    expect(widths.modelType).toBe(100)
    // Segment D reclaimed the 1280 tail (38px overflow): the two low-glyph
    // columns lost 8/6 px; the 1440 budget assertion below re-sums live.
    expect(widths.provider).toBe(94)
    // Segment F widened the counter column so the bilingual header keeps its
    // (tokens) unit on one line (the fit assertion below re-sums the whole budget).
    expect(widths.promptLimitTokens).toBe(196)
    expect(widths.status).toBe(78)
    expect(actionColWidth()).toBe(104)
  })

  it('keeps flexible min widths at the contracted numbers', () => {
    const flex = parseFlexMin()
    expect(flex.name).toBe(150)
    expect(flex.modelName).toBe(130)
    expect(flex.baseUrl).toBe(180)
  })

  it('default-visible total (incl. selection 42 + action 104) stays <= 1120', () => {
    const flex = parseFlexMin()
    const total =
      parseColumnDefs()
        .filter((d) => d.defaultVisible)
        .reduce((sum, d) => sum + (d.width ?? flex[d.key] ?? 0), 0) + 42 + actionColWidth()
    expect(total).toBeLessThanOrEqual(1120)
  })
})

describe('dashboard stat icons follow the counter', () => {
  it('review card icon tint depends on pendingReviewCount', () => {
    expect(dash).toContain(
      `:color="(overview?.pendingReviewCount ?? 1) > 0 ? 'var(--tp-warning)' : 'var(--tp-success)'"`,
    )
  })

  it('defect card icon tint depends on unclosedDefectCount', () => {
    expect(dash).toContain(
      `:color="(overview?.unclosedDefectCount ?? 1) > 0 ? 'var(--tp-danger)' : 'var(--tp-success)'"`,
    )
  })
})

describe('locale fit and honest affordances', () => {
  it('search placeholder spells header words in full and fits its measured box', () => {
    expect(zh).toContain(`searchPh: '搜索显示名称/模型标识/供应商'`) // no-cjk-keep: asserted copy is the user-visible zh placeholder itself
    expect(en).toContain(`searchPh: 'Search Display Name / Model ID / Provider'`)
    const box = page.match(/style="width: (\d+)px"[\s\S]{0,90}?data-test="llm-search-input"/)
    expect(box, 'search input must declare an explicit pixel width').toBeTruthy()
    const width = Number(box![1])
    // Chrome budget: prefix icon plus the clearable slot on the right.
    expect(headerWidth(zhCfg.searchPh) + 26, 'zh placeholder clipped in its box').toBeLessThanOrEqual(width)
    expect(headerWidth(enCfg.searchPh) + 26, 'en placeholder clipped in its box').toBeLessThanOrEqual(width)
  })

  it('replay ledger door opens with a verb; the dialog keeps a noun title', () => {
    expect(zh).toContain(`goldenLedger: '查看回放台账'`) // no-cjk-keep: asserted copy is the user-visible zh button label itself
    expect(en).toContain(`goldenLedger: 'View Replay Ledger'`)
    expect(zh).toContain(`goldenLedgerTitle: '回放台账'`) // no-cjk-keep: asserted copy is the user-visible zh dialog title itself
    expect(en).toContain(`goldenLedgerTitle: 'Replay Ledger'`)
    expect(page).toContain(`:title="t('llmConfig.goldenLedgerTitle')"`)
  })

  it('status switch names enable/disable for assistive tech', () => {
    expect(page).toContain(
      `:aria-label="row.status === 1 ? t('llmConfig.switchToOffHint') : t('llmConfig.switchToOnHint')"`,
    )
  })
})

/**
 * Segment E5 (list fit family): headers read on a single line, free-text cells are
 * truncated with a tooltip instead of breaking the row height, and the status
 * switch says what stops happening before the user clicks it.
 */
describe('list headers stop wrapping (single source)', () => {
  it('defines the header nowrap rule once in the theme and never in the page', () => {
    expect(theme).toContain('.tp-table-header-nowrap th.el-table__cell > .cell { white-space: nowrap; }')
    expect((theme.match(/tp-table-header-nowrap/g) ?? []).length).toBe(1)
    expect(page).not.toMatch(/white-space:\s*nowrap/)
  })

  it('binds the nowrap class on the config table', () => {
    const tag = page.match(/<el-table[^>]*data-test="llm-table"[^>]*>/)
    expect(tag, 'config table tag not found').toBeTruthy()
    expect(tag![0]).toContain('tp-table-header-nowrap')
  })

  it('gives every column a box wide enough for its own header label (zh + en)', () => {
    const defs = parseColumnDefs()
    const flex = parseFlexMin()
    for (const def of defs) {
      const box = def.width ?? flex[def.key]
      expect(box, `${def.key} has no width or flex min`).toBeTruthy()
      const segment = def.labelKey.split('.').pop()!
      for (const [language, table] of [['zh', zhCfg], ['en', enCfg]] as const) {
        const label = table[segment]
        expect(label, `${def.key}: ${language} label '${segment}' is missing`).toBeTruthy()
        expect(headerWidth(label!), `${def.key}: ${language} header "${label}" needs more than ${box}px`)
          .toBeLessThanOrEqual(box!)
      }
    }
  })
})

describe('free-text columns truncate instead of wrapping', () => {
  function parseTruncateKeys(): Set<string> {
    const block = page.match(/const LLM_TRUNCATE_KEYS = new Set\(\[([^\]]*)\]\)/)
    if (!block) throw new Error('LLM_TRUNCATE_KEYS set not found')
    return new Set([...block[1].matchAll(/'([^']+)'/g)].map((m) => m[1]))
  }

  it('lists every text column in one key set and binds the set in the template', () => {
    const keys = parseTruncateKeys()
    for (const key of ['name', 'modelName', 'provider', 'baseUrl', 'description']) {
      expect(keys.has(key), key).toBe(true)
    }
    // The switch/tag/key columns must stay out: they render widgets, not text.
    for (const key of ['status', 'modelType', 'apiKeyMasked', 'promptLimitTokens']) {
      expect(keys.has(key), key).toBe(false)
    }
    expect(page).toContain(':show-overflow-tooltip="LLM_TRUNCATE_KEYS.has(col.key)"')
  })

  it('keeps the provider and endpoint boxes narrow while the tooltip carries the full value', () => {
    const widths = Object.fromEntries(parseColumnDefs().map((d) => [d.key, d.width]))
    expect(widths.provider).toBeLessThanOrEqual(110)
    expect(parseFlexMin().baseUrl).toBeGreaterThanOrEqual(180)
  })
})

describe('status switch names the consequence of the click', () => {
  it('says what changes for the model, in both languages', () => {
    expect(zhCfg.switchToOnHint).toContain('启用后') // no-cjk-keep: asserted copy is the user-visible zh switch hint itself
    expect(zhCfg.switchToOffHint).toContain('停用后') // no-cjk-keep: asserted copy is the user-visible zh switch hint itself
    expect(enCfg.switchToOnHint).toMatch(/once enabled/i)
    expect(enCfg.switchToOffHint).toMatch(/once disabled/i)
    // The old verb-only copy must not come back.
    expect(zhCfg.switchToOffHint).not.toBe('点击停用该模型') // no-cjk-keep: retired zh copy under test is itself user-visible text
    expect(enCfg.switchToOffHint).not.toBe('Click to disable this model')
  })

  it('still tells the user how to undo the change', () => {
    expect(zhCfg.switchToOffHint).toContain('启用') // no-cjk-keep: asserted copy is the user-visible zh switch hint itself
    expect(enCfg.switchToOffHint).toMatch(/enable it again/i)
  })
})

/** Estimated single-line header width: CJK glyphs 14px, latin/digits 8px, 24px cell padding. */
function headerWidth(text: string): number {
  let px = 0
  for (const ch of text) px += /[\u2e80-\u9fff\uf900-\ufaff\uff00-\uffef]/.test(ch) ? 14 : 8
  return px + 24
}

/**
 * Vision remediation follow-up (list face rescore round): three confirmed
 * findings must stay fixed.
 *  - the search placeholder spells every filterable column exactly as its
 *    table header does (one word per concept, no "id" short form);
 *  - the pager exposes a jump-to-page entry for the worst-case scale budget;
 *  - the status switch carries its own on/off wording inside the knob so the
 *    state reads on screen, not only through tooltip or aria channels.
 */
describe('llm config list rescore contracts', () => {
  it('search placeholder reuses the exact header labels', () => {
    expect(enCfg.searchPh).toContain(enCfg.colModelName)
    expect(enCfg.searchPh).toContain(enCfg.colProvider)
    expect(enCfg.searchPh).toContain(enCfg.formName)
    expect(zhCfg.searchPh).toContain(zhCfg.colModelName)
    expect(zhCfg.searchPh).toContain(zhCfg.colProvider)
    expect(zhCfg.searchPh).toContain(zhCfg.formName)
  })

  it('pagination bar offers a jump-to-page entry', () => {
    expect(page).toMatch(/layout="total, sizes, prev, pager, next, jumper"/)
  })

  it('status switch shows on/off wording inline and keeps locale coverage', () => {
    expect(page).toContain('inline-prompt')
    expect(page).toContain(":active-text=\"t('llmConfig.statusOnShort')\"")
    expect(page).toContain(":inactive-text=\"t('llmConfig.statusOffShort')\"")
    expect(enCfg.statusOnShort).toBeTruthy()
    expect(enCfg.statusOffShort).toBeTruthy()
    expect(zhCfg.statusOnShort).toBeTruthy()
    expect(zhCfg.statusOffShort).toBeTruthy()
  })
})
