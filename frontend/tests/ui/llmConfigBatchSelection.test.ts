/**
 * Model-access list batch-selection contract (list-face remediation).
 *
 * Pins the site-wide selection-state rules (reserve across page changes, cancel
 * clears both the table instance and the picked array, the bar count derives
 * from the picked collection), one shared row-payload source for the in-cell
 * switch and the batch status write, and the two formerly confusable column
 * labels renamed to the two distinct concepts (display name vs provider model id).
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

const root = resolve(__dirname, '../..')
const viewSrc = readFileSync(resolve(root, 'src/views/system/LlmConfigListView.vue'), 'utf8')
const zhSrc = readFileSync(resolve(root, 'src/utils/locales/zh-CN.ts'), 'utf8')
const enSrc = readFileSync(resolve(root, 'src/utils/locales/en-US.ts'), 'utf8')

/** Extract the llmConfig locale group (ends at the next two-space-indented close). */
function llmGroup(src: string): string {
  const start = src.indexOf('llmConfig: {')
  if (start < 0) throw new Error('llmConfig group not found')
  const end = src.indexOf('\n  },', start)
  return src.slice(start, end)
}

describe('llm config list selection state', () => {
  it('has a reserve-selection column on the row-key table', () => {
    const column = viewSrc.match(/<el-table-column[^>]*type="selection"[^>]*>/)
    expect(column, 'selection column not found').not.toBeNull()
    expect(column![0]).toContain('reserve-selection')
    expect(viewSrc).toContain('row-key="id"')
  })

  it('derives the batch bar count from the picked collection only', () => {
    expect(viewSrc).toContain('selection.length > 0')
    expect(viewSrc).not.toMatch(/const\s+\w*[Cc]ount\w*\s*=\s*ref<number>\(0\)/)
  })

  it('cancel clears the table instance and the picked array together', () => {
    expect(viewSrc).toMatch(/function clearLlmSelection\(\): void \{[\s\S]*?selection\.value = \[\]/)
    expect(viewSrc).toMatch(/function clearLlmSelection\(\): void \{[\s\S]*?clearSelection\(\)/)
    expect(viewSrc).toContain('@click="clearLlmSelection"')
    expect(viewSrc).toContain("t('common.clearSelection')")
  })

  it('drops the checks after every batch outcome path', () => {
    const statusBlock = viewSrc.slice(viewSrc.indexOf('async function batchSetStatus'))
    expect(statusBlock).toContain('clearLlmSelection()')
    const deleteBlock = viewSrc.slice(viewSrc.indexOf('async function onBatchDelete'))
    expect(deleteBlock).toContain('clearLlmSelection()')
  })

  it('batch delete rides one forced confirmation naming the count', () => {
    const deleteBlock = viewSrc.slice(viewSrc.indexOf('async function onBatchDelete'))
    expect(deleteBlock).toContain('ElMessageBox.confirm')
    expect(deleteBlock).toContain("t('llmConfig.batchDeleteConfirm'")
  })

  it('in-cell switch and batch share one payload builder', () => {
    expect(viewSrc).toContain('function buildSavePayload(')
    expect(viewSrc).toMatch(/async function toggleStatus[\s\S]*?buildSavePayload\(/)
    expect(viewSrc).toMatch(/async function batchSetStatus[\s\S]*?buildSavePayload\(/)
  })

  it('names the two formerly confusable columns by their concepts', () => {
    expect(viewSrc).toContain("key: 'name', labelKey: 'llmConfig.formName'")
    expect(viewSrc).toContain("key: 'modelName', labelKey: 'llmConfig.colModelName'")
    // The old single-word label is gone from this page group (other domains keep
    // their own colModel keys, so the check must be scoped to the group).
    expect(llmGroup(zhSrc)).not.toContain('colModel:')
    expect(llmGroup(enSrc)).not.toContain('colModel:')
  })

  it('carries the batch verbs and result words in both locales', () => {
    for (const key of ['batchStart', 'batchStop', 'batchDelete', 'batchDeleteConfirm', 'batchStarted', 'batchStopped', 'batchDeleted', 'batchPartial']) {
      expect(llmGroup(zhSrc), `zh missing llmConfig.${key}`).toContain(`${key}:`)
      expect(llmGroup(enSrc), `en missing llmConfig.${key}`).toContain(`${key}:`)
    }
  })
})
