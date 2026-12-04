/**
 * Oversized-document guidance contract (KB-REBUILD-OVERSIZE, R63 three
 * elements): when the rebuild result carries skipped rows, the result dialog
 * must name the skipped documents, explain the cause and give the literal
 * repair entry — in both locales, through i18n keys only.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const page = readFileSync(new URL('../../src/views/knowledge/KnowledgeDocListView.vue', import.meta.url), 'utf8')
const api = readFileSync(new URL('../../src/api/knowledge.ts', import.meta.url), 'utf8')
const zh = readFileSync(new URL('../../src/utils/locales/zh-CN.ts', import.meta.url), 'utf8')
const en = readFileSync(new URL('../../src/utils/locales/en-US.ts', import.meta.url), 'utf8')

describe('knowledge rebuild oversize guidance', () => {
  it('api model carries the skipped rows', () => {
    expect(api).toContain('export interface KnowledgeOversizedSkip')
    expect(api).toContain('skippedOversized: KnowledgeOversizedSkip[]')
  })

  it('result dialog renders skip count and per-document rows through anchors', () => {
    expect(page).toContain('data-test="kb-rebuild-skipped-count"')
    expect(page).toContain('data-test="kb-rebuild-skipped-tip"')
    expect(page).toContain('data-test="kb-rebuild-skipped-row"')
    expect(page).toContain("t('knowledge.rebuildSkipped')")
    expect(page).toContain("t('knowledge.rebuildSkippedTip', { count:")
  })

  it('zh guidance names cause, effect and the literal repair path', () => {
    expect(zh).toContain('单篇输入上限') // no-cjk-keep: asserted copy is the user-visible zh guidance itself
    expect(zh).toContain('「知识库台账」') // no-cjk-keep: literal repair-path screen wording under test
    expect(zh).toContain('「重建向量」') // no-cjk-keep: literal repair-action screen wording under test
  })

  it('en guidance mirrors the same three elements', () => {
    expect(en).toContain('single-document input cap')
    expect(en).toContain('Knowledge Ledger')
    expect(en).toContain('Rebuild Vectors')
  })
})
