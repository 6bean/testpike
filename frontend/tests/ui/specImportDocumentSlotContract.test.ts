/**
 * Spec-wizard document slot contract (upload format extension batch):
 * the file tab accepts the document family (.md/.txt/.docx/.pdf) and routes
 * those files to the SHARED document upload door with category TEST_SPEC,
 * then rides the existing AI extraction path (extract-from-document +
 * shared tail window). No second parser implementation is allowed (R40).
 * Guard family mirrors specImportTailWiringContract.test.ts (same shape).
 */
import { describe, expect, it } from 'vitest'
import { readSource as read } from './contractSources'

const viewSrc = read('../../src/views/apitest/SpecImportWizard.vue')
const catalogSrc = read(
  '../../../common/src/main/java/com/sixbean/testpike/common/storage/UploadFormatCatalog.java')

describe('契约向导文档槽：doc 族文件自动建文档接提取链', () => {
  it('文件槽 accept 覆盖契约三后缀与文档族四后缀', () => {
    expect(viewSrc).toContain('accept=".json,.yaml,.yml,.txt,.md,.docx,.pdf"')
  })

  it('文档族判定与绕行门在位，复用共享 uploadDocument 与 TEST_SPEC 类别（零新解析实现）', () => {
    expect(viewSrc).toContain('function isDocumentSlotFile(')
    expect(viewSrc).toContain("from '@/api/document'")
    expect(viewSrc).toMatch(/uploadDocument\(props\.projectId,\s*fileRef\.value,\s*'TEST_SPEC'\)/)
    // the detour happens on the file tab before any direct spec upload
    expect(viewSrc).toMatch(/sourceTab\.value === 'file'[\s\S]{0,200}isDocumentSlotFile/)
  })

  it('建文档后走现有 extract-from-document 回执路（pickedDocId + onExtract 复用）', () => {
    expect(viewSrc).toMatch(/pickedDocId\.value = doc\.id[\s\S]{0,120}await onExtract\(\)/)
  })

  it('SPEC_IMPORT 目录行同批注记文档族绕行去向（单源登记账）', () => {
    const start = catalogSrc.indexOf('m.put(UploadChannel.SPEC_IMPORT,')
    expect(start, 'SPEC_IMPORT catalog row missing').toBeGreaterThan(-1)
    const block = catalogSrc.slice(Math.max(0, start - 600), start)
    expect(block, 'catalog row must note the document-family detour').toContain('TEST_SPEC')
  })
})
