/**
 * Upload facade contract: the file-picker accept set and the on-screen copy
 * must speak exactly the format set the extraction chain accepts. Guards the
 * door where the advertised list silently drifts behind the real whitelist.
 */
import { describe, expect, it } from 'vitest'

import { DOC_ACCEPT } from '@/api/document'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'

describe('docUploadFacade', () => {
  const accepted = ['.md', '.markdown', '.pdf', '.docx', '.xlsx', '.pptx']

  it('accept set covers every format the office converter chain supports', () => {
    for (const suffix of accepted) {
      expect(DOC_ACCEPT.split(',').map((s) => s.trim())).toContain(suffix)
    }
  })

  it('upload tip names the office formats in both locales', () => {
    const zh = (zhCN as any).uploadDialog.docTip as string
    const en = (enUS as any).uploadDialog.docTip as string
    for (const token of ['.docx', '.xlsx', '.pptx']) {
      expect(zh).toContain(token)
      expect(en).toContain(token)
    }
    // Legacy OLE2 guidance keeps the user one step ahead of the refusal.
    expect(zh).toContain('另存')
    expect(en).toContain('re-save')
  })

  it('empty state lists the expanded document family', () => {
    expect((zhCN as any).document.emptyNoData).toContain('Word')
    expect((enUS as any).document.emptyNoData).toContain('Excel')
  })
})
