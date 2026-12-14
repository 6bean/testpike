/**
 * Document delete scope contract: deleting a document always removes its
 * knowledge copies and lets the operator choose whether derived requirement
 * points and their linked cases go too. The API mirrors the delete query
 * flags plus the impact preview door, the dialog keeps the knowledge option
 * fixed checked (not uncheckable), and both locale faces carry the same keys.
 */
import { describe, expect, it } from 'vitest'
import zh from '@/utils/locales/zh-CN'
import en from '@/utils/locales/en-US'
import { readTestSource } from './autoFollowWiringShared'

const apiSrc = readTestSource('../../src/api/document.ts')
const viewSrc = readTestSource('../../src/views/ai/DocumentListView.vue')

describe('document delete api carries the scope flags and impact preview', () => {
  it('reads the impact preview from the deletion-impact door', () => {
    expect(apiSrc).toMatch(/url: `\/ai\/documents\/\$\{id\}\/deletion-impact`/)
    expect(apiSrc).toContain('requirementCount')
    expect(apiSrc).toContain('caseCount')
    expect(apiSrc).toContain('knowledgeCount')
  })
  it('forwards both optional delete flags as query params', () => {
    expect(apiSrc).toMatch(/deleteRequirements: options\?\.deleteRequirements \? true : false/)
    expect(apiSrc).toMatch(/deleteCases: options\?\.deleteCases \? true : false/)
  })
})

describe('document delete dialog keeps knowledge mandatory and offers the choices', () => {
  it('mounts the dedicated delete dialog with its hooks', () => {
    expect(viewSrc).toContain('data-test="doc-delete-dialog"')
    expect(viewSrc).toContain('data-test="doc-delete-confirm"')
    expect(viewSrc).toContain('data-test="doc-delete-requirements"')
    expect(viewSrc).toContain('data-test="doc-delete-cases"')
  })
  it('pins the knowledge checkbox checked and disabled', () => {
    expect(viewSrc).toMatch(/<el-checkbox :model-value="true" disabled data-test="doc-delete-knowledge">/)
  })
  it('loads the impact on open and sends the chosen flags on confirm', () => {
    expect(viewSrc).toContain('getDocumentDeletionImpact(row.id)')
    expect(viewSrc).toMatch(/deleteDocument\(deleteTarget\.value\.id,\s*\{/)
    expect(viewSrc).toContain('deleteRequirements: deleteOptions.deleteRequirements')
    expect(viewSrc).toContain('deleteCases: deleteOptions.deleteCases')
  })
  it('row delete action opens the dialog instead of a plain message box', () => {
    expect(viewSrc).toMatch(/else if \(key === 'delete'\) removeDoc\(row\)/)
  })
})

describe('document delete locale faces stay symmetric', () => {
  const zhDoc = (zh as Record<string, Record<string, unknown>>).document as Record<string, string>
  const enDoc = (en as Record<string, Record<string, unknown>>).document as Record<string, string>
  const keys = [
    'deleteConfirm',
    'deleteKnowledgeOption',
    'deleteRequirementOption',
    'deleteCaseOption',
    'deleteAutoNote',
    'deleteUnlinkNote',
    'deleteImpactFail',
  ]

  it('carries every delete-scope key in both languages', () => {
    for (const key of keys) {
      expect(zhDoc[key], `zh missing ${key}`).toBeTruthy()
      expect(enDoc[key], `en missing ${key}`).toBeTruthy()
    }
  })

  it('says knowledge always leaves and marks the option required', () => {
    expect(zhDoc.deleteKnowledgeOption).toContain('必选')
    expect(zhDoc.deleteConfirm).toContain('知识库')
    expect(enDoc.deleteKnowledgeOption).toContain('required')
    expect(enDoc.deleteConfirm).toContain('knowledge-base')
  })

  it('keeps internal governance wording off the screen values', () => {
    const banned = /(人话|拒件|裁决|单源|棘轮|落章|出账|收口|plain-language|single source|adjudicat)/
    for (const key of keys) {
      expect(banned.test(zhDoc[key])).toBe(false)
      expect(banned.test(enDoc[key])).toBe(false)
    }
  })
})
