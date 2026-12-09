/**
 * Dashboard stat-card copy contract (segment D).
 *
 * Pins the three formerly flagged shapes on the workbench counter cards:
 * one locked word for the defect concept (asserted below), no second synonym,
 * no decorative glyph in helper lines, and one uniform trailing arrow
 * because all three cards are clickable in every state.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

const root = resolve(__dirname, '../..')
const zhSrc = readFileSync(resolve(root, 'src/utils/locales/zh-CN.ts'), 'utf8')
const enSrc = readFileSync(resolve(root, 'src/utils/locales/en-US.ts'), 'utf8')

/** Read one single-quoted locale value line by key (keys here are unique). */
function value(src: string, key: string): string {
  const m = src.match(new RegExp(`^\\s*${key}: '(.*)',`, 'm'))
  expect(m, `locale key ${key}`).not.toBeNull()
  return m![1]
}

const HINT_KEYS = [
  'hintReviewGo',
  'hintReviewIdle',
  'hintTaskGo',
  'hintTaskIdle',
  'hintDefectGo',
  'hintDefectIdle',
]

describe('dashboard stat-card copy', () => {
  it('helper lines carry no decorative glyph in either locale', () => {
    for (const key of HINT_KEYS) {
      expect(value(zhSrc, key), key).not.toContain('✦')
      expect(value(enSrc, key), key).not.toContain('✦')
    }
  })

  it('all six helper lines end with the navigation arrow (cards are clickable in every state)', () => {
    for (const key of HINT_KEYS) {
      expect(value(zhSrc, key), key).toMatch(/→$/)
      expect(value(enSrc, key), key).toMatch(/→$/)
    }
  })

  it('defect helper wording locks the one zh term shared with the card title', () => {
    expect(value(zhSrc, 'unclosedDefect')).toContain('未关闭') // no-cjk-keep: card title under test
    expect(value(zhSrc, 'hintDefectGo')).toContain('未关闭') // no-cjk-keep: helper line under test
    expect(value(zhSrc, 'hintDefectIdle')).toContain('未关闭') // no-cjk-keep: helper line under test
    expect(value(zhSrc, 'hintDefectGo')).not.toContain('未闭环') // no-cjk-keep: forbidden synonym value under test
    expect(value(zhSrc, 'hintDefectIdle')).not.toContain('闭环') // no-cjk-keep: forbidden synonym value under test
  })

  it('favorites empty hint is a complete sentence in both locales', () => {
    expect(value(zhSrc, 'noFavoriteHint')).toContain('点击星标') // no-cjk-keep: helper sentence under test
    expect(value(zhSrc, 'noFavoriteHint')).toContain('。') // no-cjk-keep: sentence break under test
    expect(value(enSrc, 'noFavoriteHint')).toMatch(/click the star/i)
    expect(value(enSrc, 'noFavoriteHint')).toMatch(/^[A-Z]/)
  })
})
