/**
 * Variant-expansion doors contract (eval-set page).
 * Locks the four facts the front-end part owes the operator:
 * - a closed model-driven strategy stays visible but unselectable and its
 *   hint names the exact parameter key (strategyDoorState, bidirectional:
 *   an open row must NOT be gated — R43 hit-case discipline);
 * - the switch guidance names the settings path literal in both locales,
 *   identical to the path the server refusal sentences use;
 * - zh/en carry the same variant key set with matching {placeholders}
 *   (R82 bilingual symmetry, locale files are the copy single source);
 * - the page wires both doors through the shared tail base: the wizard and
 *   the ledger mount TaskTailDrawer (no second replay chain, R40/R62), the
 *   ledger row keeps process-detail replay and rollback (R67/R78), and no
 *   on-screen copy tells the operator to refresh manually.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { strategyDoorState } from '../../src/api/evalSet'
import type { VariantStrategy } from '../../src/api/evalSet'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'

const wizard = readFileSync(new URL('../../src/views/judge/VariantExpandWizardDialog.vue', import.meta.url), 'utf8')
const ledger = readFileSync(new URL('../../src/views/judge/VariantBatchesDialog.vue', import.meta.url), 'utf8')
const page = readFileSync(new URL('../../src/views/judge/EvalSetListView.vue', import.meta.url), 'utf8')

function strategy(over: Partial<VariantStrategy>): VariantStrategy {
  return { code: 'synonym-rewrite', kind: 'llm', description: 'x',
    enabledKey: 'ai.judge.variant.synonym-rewrite.enabled', enabled: true, ...over }
}

function section(locale: typeof zhCN, name: string): Record<string, unknown> {
  const judge = (locale as Record<string, any>).judge
  const evalset = judge.evalset
  if (name.includes('.')) {
    return name.split('.').reduce<Record<string, unknown>>((acc, k) => (acc?.[k] as Record<string, unknown>) ?? {}, evalset)
  }
  return evalset[name] as Record<string, unknown>
}

const PLACEHOLDER_RE = /\{(\w+)\}/g

describe('variant-expansion doors contract', () => {
  it('gates only closed rows and names the exact switch key', () => {
    const open = strategyDoorState(strategy({ enabled: true }))
    expect(open.disabled).toBe(false)
    expect(open.hintText).toBeNull()
    const closed = strategyDoorState(strategy({ enabled: false }))
    expect(closed.disabled).toBe(true)
    expect(closed.hintText).toBe('ai.judge.variant.synonym-rewrite.enabled')
    // Deterministic rows never carry a key: an off state is impossible,
    // so the hint must degrade without crashing on a null key.
    const deterministic = strategyDoorState(strategy({ kind: 'deterministic', enabledKey: null, enabled: true }))
    expect(deterministic.disabled).toBe(false)
  })

  it('switch guidance names the settings path in both locales', () => {
    for (const [locale, expected] of [[zhCN, '系统设置 - 参数配置'], [enUS, 'System settings - Parameter configuration']] as const) { // no-cjk-keep: zh path literal is the tested screen value itself
      const off = section(locale, 'variantExpand.strategyOff') as string
      expect(off).toContain(expected)
      expect(off).toContain('{key}')
    }
  })

  it('zh and en expose the identical variant key set with matching placeholders', () => {
    for (const group of ['variantExpand', 'variantBatches'] as const) {
      const zh = section(zhCN, group)
      const en = section(enUS, group)
      const zhKeys = Object.keys(zh).sort()
      expect(Object.keys(en).sort()).toEqual(zhKeys)
      for (const k of zhKeys) {
        const zv = zh[k] as string
        const ev = en[k] as string
        expect(typeof zv).toBe('string')
        expect(zv.length).toBeGreaterThan(0)
        expect(ev.length).toBeGreaterThan(0)
        const ph = (s: string) => [...s.matchAll(PLACEHOLDER_RE)].map((m) => m[1]).sort().join(',')
        expect(ph(ev)).toBe(ph(zv))
      }
    }
    // Entry buttons exist in both locales too.
    expect((zhCN as any).judge.evalset.variantBtn.length).toBeGreaterThan(0)
    expect((enUS as any).judge.evalset.variantBtn.length).toBeGreaterThan(0)
  })

  it('both doors ride the shared tail base and no on-screen copy demands a manual refresh', () => {
    for (const src of [wizard, ledger]) {
      expect(src).toContain('TaskTailDrawer')
      expect(src).toContain('useTailReplayDoor')
    }
    // R62 word guard over the up-screen carrier (locale values, not comments).
    for (const locale of [zhCN, enUS] as const) {
      for (const group of ['variantExpand', 'variantBatches'] as const) {
        for (const v of Object.values(section(locale, group))) {
          expect(String(v)).not.toMatch(/手动刷新|manual(ly)? ?refresh/i) // no-cjk-keep: forbidden-word guard tests CJK screen copy itself
        }
      }
    }
    // Ledger rows keep the revisit + rollback doors (R67/R78 verbs).
    expect(ledger).toContain('removeVariantBatch')
    expect(ledger).toContain('replayBtn')
    // The page wires the entry buttons to the two doors.
    expect(page).toContain('evalset-variant-btn')
    expect(page).toContain('evalset-variant-batches-btn')
  })
})
