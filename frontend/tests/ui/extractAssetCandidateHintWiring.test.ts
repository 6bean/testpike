/**
 * Asset-layer candidate hint wiring (source-as-text contract).
 *
 * Pinned rules for the read-only hint on the extraction preview:
 * - the api layer mirrors the server field as an optional count, so an older
 *   backend that does not echo it degrades to "no hint" instead of NaN;
 * - the dialog renders the line ONLY when the count is above zero and shows the
 *   server number verbatim — the client never re-counts rows on its own page
 *   (the count covers the whole generation, not the current page);
 * - reopening the dialog resets the hint, so a second document never inherits
 *   the previous number;
 * - the copy names what the row looks like and what the reviewer can do, in
 *   both locales.
 */
import { describe, expect, it } from 'vitest'
import apiRaw from '@/api/document.ts?raw'
import viewRaw from '@/views/ai/ExtractPreviewDialog.vue?raw'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const lookup = lookupLocale

describe('asset candidate hint wiring', () => {
  it('api layer mirrors the count as an optional field', () => {
    expect(apiRaw).toMatch(
      /export interface ExtractionPreview \{[\s\S]*?assetCandidates\?: number/,
    )
  })

  it('line renders only above zero and echoes the server count', () => {
    expect(viewRaw).toContain('v-if="assetCandidates > 0"')
    expect(viewRaw).toContain('data-test="extract-asset-candidate-row"')
    expect(viewRaw).toContain('data-test="extract-asset-candidate-tag"')
    expect(viewRaw).toContain("t('document.extractAssetCandidateHint', { count: assetCandidates })")
    // the number comes straight from the response — no page-local recount
    expect(viewRaw).toContain('assetCandidates.value = res.assetCandidates || 0')
    expect(viewRaw).not.toMatch(/assetCandidates\.value\s*\+=/)
  })

  it('reopening the dialog resets the hint', () => {
    expect(viewRaw).toMatch(/dimensionSuggestions\.value = \[\]\s*\n\s*assetCandidates\.value = 0/)
  })

  it('copy says what the rows look like and what to do, in both locales', () => {
    const zh = lookup(zhCN, 'document.extractAssetCandidateHint')
    const en = lookup(enUS, 'document.extractAssetCandidateHint')
    expect(zh).toContain('{count}')
    expect(en).toContain('{count}')
    expect(zh).toContain('元素')
    expect(zh).toContain('核对')
    expect(en.toLowerCase()).toContain('element')
    expect(en.toLowerCase()).toContain('review')
  })
})
