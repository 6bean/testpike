/**
 * Upload dialog submit-guard contract (user report 11-28, doc-set door).
 *
 * The shared upload dialog must accept an optional blocking-guidance message
 * from the host page: when present, the reason renders inside the dialog and
 * the submit door stays shut. Pinned clauses:
 *  1. submitError non-empty -> hint visible with the exact message text;
 *  2. submitError empty -> no hint element at all (other consumers unchanged);
 *  3. the submit button disabled binding folds in the guard (source contract);
 *  4. the document list page wires the set select + inline create door and
 *     passes the chosen set id to the upload API (no second fetch source).
 */
import 'element-plus/dist/index.css'
import { mount, flushPromises } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

import FileUploadDialog from '@/components/FileUploadDialog.vue'
import viewRaw from '@/views/ai/DocumentListView.vue?raw'
import dialogRaw from '@/components/FileUploadDialog.vue?raw'

async function factory(props: Record<string, unknown> = {}) {
  const i18n = createI18n({
    legacy: false,
    locale: 'zh-CN',
    fallbackLocale: 'en-US',
    messages: { 'zh-CN': zhCN, 'en-US': enUS },
    missingWarn: false,
    fallbackWarn: false,
  })
  const wrapper = mount(FileUploadDialog, {
    props: {
      modelValue: true,
      title: '上传文档',
      accept: '.docx,.pdf',
      uploadFn: async () => ({}),
      ...props,
    },
    global: { plugins: [i18n, ElementPlus] },
    attachTo: document.body,
  })
  // el-dialog paints its teleported body lazily — settle the render queue
  // before querying (same contract the doc-set drawer tests rely on).
  await flushPromises()
  const t = (key: string): string => lookupLocale(key, i18n.global)
  return { wrapper, t }
}

describe('FileUploadDialog submit guard', () => {
  it('shows the blocking guidance inside the dialog when set', async () => {
    const { wrapper } = await factory({ submitError: '请先选择文档集' })
    // el-dialog content teleports to body — query the rendered document,
    // same access pattern as the doc-set drawer contract tests.
    const hint = document.querySelector('[data-test="file-upload-hint"]')
    expect(hint).not.toBeNull()
    expect(hint?.textContent?.trim()).toBe('请先选择文档集')
    const submit = document.querySelector('[data-test="file-upload-submit"]') as HTMLButtonElement | null
    expect(submit?.hasAttribute('disabled')).toBe(true)
    wrapper.unmount()
  })

  it('renders no guidance row for hosts that do not use the guard', async () => {
    const { wrapper } = await factory()
    expect(document.querySelector('[data-test="file-upload-hint"]')).toBeNull()
    wrapper.unmount()
  })

  it('folds the guard into the submit disabled binding (single door)', () => {
    // Source contract, tolerant to the selection-slot refactor (single file
    // became the head of a one-element list in the multi-select work): the
    // door must fold in both "nothing selected" and the blocking guidance.
    expect(dialogRaw).toMatch(/:disabled="!(files\.length|file) \|\| !!submitError"/)
    expect(dialogRaw).toContain('submitError?: string')
  })

  it('wires the doc-set door on the document list page', () => {
    expect(viewRaw).toContain('data-test="doc-upload-set-select"')
    expect(viewRaw).toContain('data-test="doc-upload-set-create"')
    expect(viewRaw).toContain(':submit-error="uploadSubmitError"')
    expect(viewRaw).toContain("t('document.uploadSetRequired')")
    // the chosen set flows to the upload API single call, no second channel
    expect(viewRaw).toContain('uploadDocument(projectId.value, file, uploadCategory.value, uploadSetId.value, onProgress)')
    // inline create consumes the docSets API (no duplicate create
    // implementation) — substring form so an alphabetized combined import
    // on the same module never reads as a missing wire
    expect(viewRaw).toContain("from '@/api/docSets'")
    expect(viewRaw).toMatch(/import \{[^}]*\bcreateDocSet\b[^}]*\} from '@\/api\/docSets'/)
    expect(viewRaw).toMatch(/import \{[^}]*\blistDocSets\b[^}]*\} from '@\/api\/docSets'/)
  })

  it('both locales carry the same upload-set key set', () => {
    const keys = ['uploadSet', 'uploadSetCreate', 'uploadSetCreateTitle', 'uploadSetPrompt',
      'uploadSetNameRule', 'uploadSetCreated', 'uploadSetRequired'] as const
    for (const k of keys) {
      expect((zhCN as Record<string, never>).document[k]).toBeTruthy()
      expect((enUS as Record<string, never>).document[k]).toBeTruthy()
    }
  })
})
