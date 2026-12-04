/**
 * AI generate page: adaptive multi-round entry.
 *
 * The adaptive round loop is the third generation mode next to single and
 * batch. This contract pins the user-facing door: the mode switch, the seed
 * form, the long read budget that a multi-round run needs, the progress card
 * anchors, the four terminal reasons in plain words, and both locale tracks.
 * Source-level assertions only (no Element Plus mount here) — the browser
 * journey covers the live behavior.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const view = readFileSync(new URL('../../src/views/ai/AiGenerateView.vue', import.meta.url), 'utf8')
const api = readFileSync(new URL('../../src/api/ai.ts', import.meta.url), 'utf8')
const cap = readFileSync(new URL('../../src/composables/adaptiveRoundCap.ts', import.meta.url), 'utf8')
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')

const zhBlock = zh.slice(zh.indexOf('  aiGenerate: {'))
const enBlock = en.slice(en.indexOf('  aiGenerate: {'))

describe('adaptive multi-round generation entry', () => {
  it('offers the third mode next to single and batch', () => {
    expect(view).toContain('<el-radio-button value="adaptive">')
    expect(view).toContain("t('aiGenerate.modeAdaptive')")
    expect(view).toContain('data-test="ai-gen-adaptive-form"')
    expect(view).toContain('data-test="ai-gen-adaptive-seed"')
    expect(view).toContain('data-test="ai-gen-adaptive-criteria"')
    expect(view).toContain('data-test="ai-gen-adaptive-submit"')
    expect(view).toContain('data-test="ai-gen-adaptive-progress"')
  })

  it('gates submit on the project context and a non-empty seed scenario', () => {
    expect(view).toMatch(/:disabled="[^"]*!projectId[^"]*adaptiveForm\.seedScenario\.trim\(\)/)
  })

  it('posts the whole bridge object on its own long read budget', () => {
    expect(api).toContain("url: '/ai/generate/adaptive-round'")
    for (const field of ['projectId', 'taskId', 'targetType', 'seedScenario', 'acceptanceCriteria']) {
      expect(api).toMatch(new RegExp(`${field}\\??:\\s*(number|string)`))
    }
    const budget = api.match(/ADAPTIVE_ROUND_REQUEST_TIMEOUT_MS = ([\d_]+)/)
    expect(budget).not.toBeNull()
    expect(Number(budget![1].replace(/_/g, ''))).toBeGreaterThanOrEqual(600_000)
    expect(api).toContain('timeout: ADAPTIVE_ROUND_REQUEST_TIMEOUT_MS')
  })

  it('reads the round cap from the server key instead of keeping a local default', () => {
    expect(cap).toContain("'ai.gen.adaptive.max-rounds'")
    expect(cap).toContain("listConfigs('\\u7cfb\\u7edf')")
    expect(view).toContain('loadAdaptiveRoundCap')
    expect(view).toContain('data-test="ai-gen-adaptive-max-rounds"')
  })

  it('maps all four terminal reasons to plain words and names the budget entry', () => {
    for (const key of [
      'adaptiveStopAllCovered',
      'adaptiveStopFlat',
      'adaptiveStopMaxRounds',
      'adaptiveStopBudgetExhausted',
      'adaptiveBudgetWhere',
      'adaptiveRunningText',
      'adaptiveRoundsSummary',
      'adaptiveTranscriptTitle',
      'adaptiveEmptyDesc',
      'adaptiveSeedLabel',
      'adaptiveCriteriaLabel',
      'adaptiveMaxRoundsLabel',
      'adaptiveStartBtn',
    ]) {
      expect(zhBlock).toContain(`${key}:`)
      expect(enBlock).toContain(`${key}:`)
    }
  })

  it('keeps user-visible copy free of internal governance wording', () => {
    for (const block of [zhBlock, enBlock]) {
      expect(block).not.toMatch(/adaptiveStop[A-Za-z]*:\s*'[^']*(收口|棘轮|单源|裁决|落账)/)
      expect(block).not.toMatch(/adaptiveStop[A-Za-z]*:\s*'[^']*(ratchet|single source|adjudicat)/i)
    }
  })
})
