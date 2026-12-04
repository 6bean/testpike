/**
 * Wiring contract for the deleted-source-document annotation on the requirement
 * ledger.
 *
 * Clauses:
 * 1. the admin door mirror carries the three-state answer (api/requirement.ts);
 * 2. the row renders a tag only when the server answered "the anchor document is
 *    gone" - a null answer (not probed) must not paint the tag;
 * 3. the tag names the document and routes to a real fix (re-upload, or keep
 *    maintaining by hand), and both locale tracks carry the same keys.
 */
import { describe, expect, it } from 'vitest'

import requirementApiRaw from '@/api/requirement.ts?raw'
import requirementViewRaw from '@/views/requirement/RequirementListView.vue?raw'
import zhRaw from '@/utils/locales/zh-CN.ts?raw'
import enRaw from '@/utils/locales/en-US.ts?raw'

describe('requirement source document missing annotation', () => {
  it('mirrors the three-state field on the row type', () => {
    expect(requirementApiRaw).toMatch(/sourceDocumentMissing\?: boolean \| null/)
  })

  it('renders the tag only for a true answer and names the document', () => {
    expect(requirementViewRaw).toMatch(/v-if="row\.sourceDocumentMissing === true"/)
    expect(requirementViewRaw).toContain('data-test="req-source-missing"')
    expect(requirementViewRaw).toContain("t('requirement.sourceDocumentMissingTag')")
    expect(requirementViewRaw).toMatch(/sourceDocumentMissingTip\(/)
  })

  it('carries the tag and the fix route on both locale tracks', () => {
    for (const raw of [zhRaw, enRaw]) {
      expect(raw).toMatch(/sourceDocumentMissingTag: '/)
      expect(raw).toMatch(/sourceDocumentMissingHint: '/)
    }
    expect(zhRaw).toMatch(/sourceDocumentMissingHint: '[^']*\{docId\}/)
    expect(enRaw).toMatch(/sourceDocumentMissingHint: '[^']*\{docId\}/)
  })
})
