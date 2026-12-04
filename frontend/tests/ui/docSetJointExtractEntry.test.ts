/**
 * Joint-extraction entry wiring contract (source-as-text).
 *
 * Pinned rules (whole-set joint extraction from the document list):
 *  - the doc-sets api mirror carries the set-level extract door verbatim
 *    (POST /ai/doc-sets/{id}/extract, optional modelHint param) and returns
 *    the set's main document row, so the page can open the preview on it;
 *  - the document list books ONE joint-extract button on the batch bar, and
 *    it is gated: enabled only when the checked rows share a single set and
 *    there are at least two of them (joint extraction is a whole-set run);
 *  - the disabled tooltip names the missing condition with the literal entry
 *    path (which documents to check), never a generic error;
 *  - a double click can never fire two POSTs (single in-flight gate), and a
 *    successful dispatch opens the extraction preview of the main document
 *    returned by the server;
 *  - outcome toasts (success names the set, failure keeps the server reason)
 *    exist in both locales with the same key set.
 */
import { describe, expect, it } from 'vitest'
import apiRaw from '@/api/docSets.ts?raw'
import viewRaw from '@/views/ai/DocumentListView.vue?raw'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const lookup = lookupLocale

describe('joint-extraction entry wiring', () => {
  it('api layer mirrors the set-level extract door', () => {
    expect(apiRaw).toMatch(/export function extractDocSet\(\s*id: number/)
    expect(apiRaw).toContain('/ai/doc-sets/${id}/extract')
    expect(apiRaw).toMatch(/method: 'post'/)
    expect(apiRaw).toMatch(/params: \{ modelHint \}/)
    expect(apiRaw).toMatch(/import type \{ DocumentView \} from '\.\/document'/)
    expect(apiRaw).toMatch(/Promise<DocumentView>/)
  })

  it('batch bar books one joint-extract button behind a same-set double-row gate', () => {
    expect(viewRaw).toContain('data-test="doc-set-joint-extract-btn"')
    expect(viewRaw).toMatch(/:disabled="jointExtractSetId === null"/)
    expect(viewRaw).toMatch(/const jointExtractSetId = computed\(/)
    expect(viewRaw).toMatch(/length >= 2/)
  })

  it('in-flight gate blocks a second submit and success opens the preview of the returned row', () => {
    expect(viewRaw).toMatch(/jointExtractBusy\.value\) return/)
    expect(viewRaw).toMatch(/:loading="jointExtractBusy"/)
    expect(viewRaw).toMatch(/await extractDocSet\(/)
    expect(viewRaw).toMatch(/openExtract\(primary\)/)
  })

  it('entry keys exist in both locales and the refusal copy names the literal path', () => {
    const keys = ['extractJoint', 'extractJointTip', 'extractJointNeedOneSet', 'extractJointOk', 'extractJointFail']
    for (const k of keys) {
      const zh = lookup(zhCN, `document.${k}`)
      const en = lookup(enUS, `document.${k}`)
      expect(zh, `zh-CN missing document.${k}`).toBeTruthy()
      expect(en, `en-US missing document.${k}`).toBeTruthy()
    }
    const tipZh = lookup(zhCN, 'document.extractJointTip') as string
    const needZh = lookup(zhCN, 'document.extractJointNeedOneSet') as string
    expect(tipZh + needZh).toContain('文档集')
  })

  it('tooltip binds the guide copy and the import list carries the new api fn', () => {
    expect(viewRaw).toMatch(/:content="selectedRows\.length >= 2 \? t\('document\.extractJointNeedOneSet'\) : t\('document\.extractJointTip'\)"/)
    expect(viewRaw).toMatch(/extractDocSet,.*from '@\/api\/docSets'|unassignDocsFromSet, extractDocSet|createDocSet, extractDocSet|listDocSets, extractDocSet/)
  })
})
