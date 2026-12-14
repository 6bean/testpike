/**
 * Cost confirmation dialog body contract (intlify warning cleanup).
 *
 * vue-i18n logs "[intlify] Detected HTML in ... message. Recommend not using
 * HTML messages to avoid XSS" for every message value carrying tags, and the
 * warning kept showing up in E2E collectors on the batch cost gate. The fix
 * has two halves this contract pins:
 * 1) locale values of the cost-gate family stay plain sentences in BOTH
 *    dictionaries — no HTML tags, no leading "\n" concatenation leftovers
 *    (line structure now comes from rendered blocks, not from escapes);
 * 2) the view composes the dialog body as element rows (one row per fact
 *    group) and never enables dangerouslyUseHTMLString for this dialog.
 */
import { describe, expect, it } from 'vitest'
import zhLocale from '@/utils/locales/zh-CN'
import enLocale from '@/utils/locales/en-US'
import viewSource from '@/views/ai/AiGenerateView.vue?raw'

const HTML_TAG = /<\/?[a-zA-Z][^>]*>/

const COST_GATE_KEYS = [
  'confirmBodyA',
  'confirmBodyB',
  'confirmBodyC',
  'confirmAutoLine',
  'confirmAutoFailedLine',
  'confirmScenarioLine',
] as const

describe('ai-generate cost gate dialog body', () => {
  it.each(COST_GATE_KEYS)('aiGenerate.%s is plain text in zh and en', (key) => {
    const zh = (zhLocale as Record<string, any>).aiGenerate?.[key]
    const en = (enLocale as Record<string, any>).aiGenerate?.[key]
    expect(typeof zh, `aiGenerate.${key} missing in zh`).toBe('string')
    expect(typeof en, `aiGenerate.${key} missing in en`).toBe('string')
    expect(HTML_TAG.test(zh), `zh aiGenerate.${key} carries an HTML tag: ${zh}`).toBe(false)
    expect(HTML_TAG.test(en), `en aiGenerate.${key} carries an HTML tag: ${en}`).toBe(false)
    expect(zh.startsWith('\n'), `zh aiGenerate.${key} keeps a concatenation leftover`).toBe(false)
    expect(en.startsWith('\n'), `en aiGenerate.${key} keeps a concatenation leftover`).toBe(false)
  })

  it('dialog body is rendered as element rows without raw-HTML mode', () => {
    expect(viewSource.includes('dangerouslyUseHTMLString')).toBe(false)
    expect(viewSource.includes('batch-confirm-body')).toBe(true)
  })
})
