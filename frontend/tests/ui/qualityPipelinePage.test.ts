import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'
import { journeyGroups } from '../../src/config/menuStructure'

// Layout contract for the read-only AI pipeline quality overview (XF batch).
// The producing services own the numbers; this page only maps metric machine
// keys, units and states through the language files — so the contract below
// pins that every machine word the door can answer has screen wording in both
// locales, and that the scope / URL-state posture is wired.

const VIEW = resolve(__dirname, '../../src/views/quality/PipelineQualityView.vue')
const API = resolve(__dirname, '../../src/api/quality.ts')
const ROUTES = resolve(__dirname, '../../src/router/routes.ts')

const METRICS = [
  'doc_fidelity',
  'element_anchor_coverage',
  'dialog_grounding_injection',
  'judge_agreement',
  'golden_route_pass_rate',
  'intent_selection_pass_rate',
  'mutation_kill_rate',
  'llm_cost_amount',
  'llm_call_count',
  'llm_latency_avg',
  'llm_latency_p95',
]
const STATES = ['OK', 'NO_DATA', 'AWAITING_SOURCE', 'BREACH']
const INSIGHT_KEYS = [
  'noSampleRatio',
  'alertTitle',
  'alertEmpty',
  'alertNoData',
  'alertCompare',
  'alertActualOnly',
  'alertRuleOnly',
  'trendTitle',
  'trendMetricColumn',
  'trendEmpty',
]

function allLeaves() {
  return journeyGroups.flatMap((g) => g.items ?? [])
}

describe('quality pipeline overview layout contract', () => {
  it('every account metric key has a name and a hint in zh and en', () => {
    for (const m of METRICS) {
      expect(typeof (zhCN as any).quality.metrics[m], `zh 缺指标名 ${m}`).toBe('string')
      expect(typeof (zhCN as any).quality.metricHints[m], `zh 缺指标释义 ${m}`).toBe('string')
      expect(typeof (enUS as any).quality.metrics[m], `en 缺指标名 ${m}`).toBe('string')
      expect(typeof (enUS as any).quality.metricHints[m], `en 缺指标释义 ${m}`).toBe('string')
    }
  })

  it('every machine state word maps to screen wording in both locales', () => {
    for (const s of STATES) {
      expect(typeof (zhCN as any).quality.states[s], `zh 缺状态词 ${s}`).toBe('string')
      expect(typeof (enUS as any).quality.states[s], `en 缺状态词 ${s}`).toBe('string')
    }
  })

  it('view wires the door, the scope switch and the URL page state', () => {
    const src = readFileSync(VIEW, 'utf8')
    expect(src).toContain('getQualityPipeline')
    // R25: whole-platform only for admins, honestly disabled otherwise.
    expect(src).toContain(':disabled="!auth.isAdmin"')
    // F group: scope and month restore from the URL query.
    expect(src).toContain('scope: scope.value, month: month.value')
    // S family: bounded tile grid, never an unbounded inline list.
    expect(src).toContain('data-test="quality-grid"')
  })

  it('api mirror points at the read-only door', () => {
    const src = readFileSync(API, 'utf8')
    expect(src).toContain("url: '/quality/pipeline'")
    expect(src).toContain("url: '/quality/insight'")
    expect(src).toContain("method: 'get'")
  })

  it('trend and alert sections are wired with machine words over locale', () => {
    const src = readFileSync(VIEW, 'utf8')
    expect(src).toContain('getQualityInsight')
    // Trend is a month table with inline bars: no new chart paradigm.
    expect(src).toContain('data-test="quality-trend"')
    expect(src).toContain('trend-table')
    expect(src).not.toContain('ECharts')
    // Alert rows and both empty states exist with stable anchors.
    expect(src).toContain('data-test="quality-alerts"')
    expect(src).toContain('data-test="quality-alerts-empty"')
    expect(src).toContain('data-test="quality-trend-empty"')
    // 0 / 0 honesty: a ratio with no sample says so instead of a bare zero.
    expect(src).toContain("t('quality.noSampleRatio')")
    for (const k of INSIGHT_KEYS) {
      expect(typeof (zhCN as any).quality[k], `zh 缺趋势/告警文案 ${k}`).toBe('string')
      expect(typeof (enUS as any).quality[k], `en 缺趋势/告警文案 ${k}`).toBe('string')
    }
  })

  it('fidelity tile discloses its accounting basis on screen and on hover', () => {
    const zh = (zhCN as any).quality
    const en = (enUS as any).quality
    expect(typeof zh.caliberNotes.doc_fidelity).toBe('string')
    expect(zh.caliberNotes.doc_fidelity.length).toBeGreaterThan(8)
    expect(typeof en.caliberNotes.doc_fidelity).toBe('string')
    // Hover note carries the three disclosure elements: numerator makeup,
    // why the reading can pass 100%, and a live cross-check route.
    expect(zh.caliberTips.doc_fidelity).toContain('分子')
    expect(zh.caliberTips.doc_fidelity).toContain('分母')
    expect(zh.caliberTips.doc_fidelity).toContain('100%')
    expect(zh.caliberTips.doc_fidelity).toContain('需求提取')
    expect(en.caliberTips.doc_fidelity).toContain('Numerator')
    expect(en.caliberTips.doc_fidelity).toContain('Denominator')
    expect(en.caliberTips.doc_fidelity).toContain('100%')
    expect(en.caliberTips.doc_fidelity).toContain('Extraction')
    const src = readFileSync(VIEW, 'utf8')
    expect(src).toContain('quality-caliber-')
    expect(src).toContain('caliberNotes')
    expect(src).toContain('caliberTips')
  })

  it('route and menu leaf exist, follow the header scope and carry help', () => {
    expect(readFileSync(ROUTES, 'utf8')).toContain("path: 'quality'")
    const leaf = allLeaves().find((l) => l.path === '/quality')
    expect(leaf, '菜单缺 /quality 叶').toBeTruthy()
    expect(leaf!.helpDomain).toBeTruthy()
    expect(leaf!.helpTipKey.startsWith('layout.leafHelp.')).toBe(true)
    expect(typeof (zhCN as any).layout.leafHelp.qualityPipeline).toBe('string')
    expect(typeof (enUS as any).layout.leafHelp.qualityPipeline).toBe('string')
    // The route carries no static perm: the backend door adjudicates the scope
    // per user (same posture as /cost).
  })
})
