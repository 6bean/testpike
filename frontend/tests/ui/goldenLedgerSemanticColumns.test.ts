/**
 * Golden replay ledger: exact vs semantic comparison columns (semantic
 * comparison axis ruling). The ledger must present both readings side by side:
 *  - the exact triple stays visible as the audit column (historical verdicts
 *    stay comparable, so it must not be replaced by the semantic triple);
 *  - the semantic triple renders in its own column and falls back to the
 *    placeholder when the embedding route was unavailable or the row predates
 *    the axis (honest absence, never a zero that looks measured);
 *  - the API mirror carries all six pipeline numbers, otherwise the admin
 *    bridge silently blanks the new columns on the page;
 *  - both locale tracks carry the two column captions (user-visible copy
 *    follows the interface language).
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const view = readFileSync(new URL('../../src/views/system/LlmConfigListView.vue', import.meta.url), 'utf8')
const api = readFileSync(new URL('../../src/api/llmConfig.ts', import.meta.url), 'utf8')
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')

describe('golden ledger semantic comparison columns', () => {
  it('mirrors all six pipeline numbers on the verdict row', () => {
    for (const field of [
      'recallPercent',
      'precisionPercent',
      'hallucinationPercent',
      'semanticRecallPercent',
      'semanticPrecisionPercent',
      'semanticHallucinationPercent',
    ]) {
      expect(api).toMatch(new RegExp(`${field}:\\s*number[^\\n]*null`))
    }
  })

  it('renders the exact triple and the semantic triple as two separate ledger columns', () => {
    expect(view).toContain('data-test="golden-ledger-exact-cell"')
    expect(view).toContain('data-test="golden-ledger-semantic-cell"')
    // the exact reading stays on the page as the audit column
    expect(view).toContain("t('llmConfig.ledgerColExact')")
    expect(view).toContain("t('llmConfig.ledgerColSemantic')")
    expect(view).toContain("t('llmConfig.ledgerColDrift')")
  })

  it('keeps the exact column fed by the exact triple and the semantic column by the semantic triple', () => {
    const exactBlock = view.slice(
      view.indexOf('data-test="golden-ledger-exact-cell"'),
      view.indexOf('data-test="golden-ledger-exact-cell"') + 400,
    )
    expect(exactBlock).toContain('row.recallPercent')
    const semanticBlock = view.slice(
      view.indexOf('data-test="golden-ledger-semantic-cell"'),
      view.indexOf('data-test="golden-ledger-semantic-cell"') + 400,
    )
    expect(semanticBlock).toContain('row.semanticRecallPercent')
  })

  it('marks an absent triple with the placeholder instead of a measured zero', () => {
    expect(view).toContain('function tripleText')
    const helper = view.slice(view.indexOf('function tripleText'), view.indexOf('function tripleText') + 400)
    expect(helper).toContain("'—'")
    expect(helper).toContain('== null')
  })

  it('carries both column captions on both locale tracks', () => {
    for (const track of [zh, en]) {
      expect(track).toMatch(/ledgerColExact:\s*'[^']+'/)
      expect(track).toMatch(/ledgerColSemantic:\s*'[^']+'/)
    }
  })
})
