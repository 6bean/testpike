/**
 * Merge-candidate hint wiring (read-only echo of the server's near-duplicate groups).
 *
 * Pinned rules:
 * - the api layer mirrors the server field as an optional list, so an older
 *   backend that does not echo it degrades to "no hint" instead of a crash;
 * - the admin bridge view carries both the source-shape count and the merge
 *   groups (a mirror that drops a field hides the hint silently);
 * - the dialog renders the line only when groups exist and shows the server
 *   group count verbatim — no page-local re-clustering;
 * - reopening the dialog resets the hint;
 * - the copy names what the groups mean and that nothing is folded without
 *   the reviewer, in both locales.
 */
import { describe, expect, it } from 'vitest'
import apiRaw from '@/api/document.ts?raw'
import viewRaw from '@/views/ai/ExtractPreviewDialog.vue?raw'
import bridgeRaw from '../../../admin/src/main/java/com/sixbean/testpike/admin/ai/api/dto/ExtractionPreviewView.java?raw'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const lookup = lookupLocale

describe('merge candidate hint wiring', () => {
  it('api layer mirrors the groups as an optional list', () => {
    expect(apiRaw).toMatch(
      /export interface ExtractionMergeGroup \{\s*representativeId: number\s*representativeTitle: string\s*memberIds: number\[\]/,
    )
    expect(apiRaw).toMatch(
      /export interface ExtractionPreview \{[\s\S]*?mergeCandidateGroups\?: ExtractionMergeGroup\[\]/,
    )
  })

  it('admin bridge view carries both preview scopes', () => {
    expect(bridgeRaw).toContain('int assetCandidates')
    expect(bridgeRaw).toContain('List<ExtractionMergeGroupView> mergeCandidateGroups')
  })

  it('line renders only with groups and echoes the server count', () => {
    expect(viewRaw).toContain('v-if="mergeGroups.length > 0"')
    expect(viewRaw).toContain('data-test="extract-merge-candidate-row"')
    expect(viewRaw).toContain("t('document.extractMergeCandidateHint', { count: mergeGroups.length })")
    expect(viewRaw).toContain('mergeGroups.value = res.mergeCandidateGroups || []')
  })

  it('reopening the dialog resets the hint', () => {
    expect(viewRaw).toMatch(/assetCandidates\.value = 0\s*\n\s*mergeGroups\.value = \[\]/)
  })

  it('copy names the groups and the reviewer decision, in both locales', () => {
    const zh = lookup(zhCN, 'document.extractMergeCandidateHint')
    const en = lookup(enUS, 'document.extractMergeCandidateHint')
    expect(zh).toContain('{count}')
    expect(en).toContain('{count}')
    expect(zh).toContain('重复')
    expect(zh).toContain('核对')
    expect(en.toLowerCase()).toContain('duplicate')
    expect(en.toLowerCase()).toContain('review')
  })
})
