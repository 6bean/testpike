/**
 * Batch delete contract for the case list page.
 *
 * Posture = disk truth: the page template and the API client are read from
 * disk, so the contract cannot drift with a memory copy.
 *
 * Assertions:
 * 1. the selection bar carries a batch-delete button that sits after every
 *    other batch action (review / assign / edit / ask AI) and before the bar's
 *    cancel, and never rides the .filter-bar-actions trailing slot;
 * 2. the button is disabled from the same owner/admin flag as the single
 *    delete door and names the permission key that grants it;
 * 3. the dialog asks for confirmation with the ticked count and the
 *    recycle-bin semantics before anything is sent;
 * 4. the outcome block reports the moved count plus one line per failed case,
 *    each resolved through the message key the server sends;
 * 5. every locale key the page uses comes from the preset batch-delete key
 *    set, and the API client posts the ticked ids to the batch endpoint.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { SRC, templateOf } from './support/sfcText'

function dialogBlock(tpl: string, anchor: string): string {
  const at = tpl.indexOf(anchor)
  const open = tpl.lastIndexOf('<el-dialog', at)
  const close = tpl.indexOf('</el-dialog>', at)
  return tpl.slice(open, close < 0 ? tpl.length : close)
}

const PRESET_KEYS = [
  'case.batchDelete',
  'case.batchDeleteNone',
  'case.batchDeleteTitle',
  'case.batchDeleteConfirm',
  'case.batchDeleteSuccess',
  'case.batchDeleteFailed',
  'case.batchDeleteForbidden',
]

describe('case list batch delete contract', () => {
  const page = readFileSync(join(SRC, 'views/case/CaseListView.vue'), 'utf8')
  const tpl = templateOf(page)
  const api = readFileSync(join(SRC, 'api/case.ts'), 'utf8')

  it('parks the batch delete button last in the selection bar, outside the filter band', () => {
    const barStart = tpl.indexOf('data-test="case-batch-bar"')
    expect(barStart, 'selection bar must exist').toBeGreaterThan(-1)
    const bar = tpl.slice(barStart, tpl.indexOf('</div>', tpl.indexOf('case-batch-delete', barStart)))
    const order = ['case-batch-pass', 'case-batch-reject', 'case-batch-assign', 'case-batch-edit', 'case-ask-ai', 'case-batch-delete']
    const positions = order.map((anchor) => bar.indexOf(anchor))
    expect(positions.every((p) => p > -1), 'every batch action must be inside the selection bar').toBe(true)
    expect(positions, 'delete sits after the other batch actions').toEqual([...positions].sort((a, b) => a - b))

    const actionsStart = tpl.indexOf('class="filter-bar-actions"')
    const actionsEnd = tpl.indexOf('</div>', actionsStart)
    expect(tpl.slice(actionsStart, actionsEnd)).not.toContain('case-batch-delete')
  })

  it('disables the choice for viewers without delete rights and names the door that grants it', () => {
    const start = tpl.indexOf('case-batch-delete')
    const region = tpl.slice(Math.max(0, start - 900), start + 400)
    expect(region).toContain(':disabled="!canAssign"')
    expect(region).toContain("t('case.batchDeleteForbidden')")
  })

  it('confirms the ticked count and the recycle-bin semantics before sending', () => {
    const dialogStart = tpl.indexOf('data-test="batch-delete-dialog"')
    expect(dialogStart, 'batch delete dialog must exist').toBeGreaterThan(-1)
    const dialog = dialogBlock(tpl, 'data-test="batch-delete-dialog"')
    expect(dialog).toContain("t('case.batchDeleteTitle')")
    expect(dialog).toContain("t('case.batchDeleteConfirm', { n: batchDeleteTargets.length })")
    expect(dialog).toContain('data-test="batch-delete-targets"')
    expect(dialog).toContain('data-test="batch-delete-submit"')
  })

  it('reports the moved count and one line per failed case after the call', () => {
    const dialog = dialogBlock(tpl, 'data-test="batch-delete-dialog"')
    expect(dialog).toContain('data-test="batch-delete-result"')
    expect(dialog).toContain('data-test="batch-delete-counts"')
    expect(dialog).toContain('data-test="batch-delete-failures"')
    expect(dialog).toContain(':data-test="`batch-delete-failure-${f.caseId}`"')
    expect(page).toContain('function batchDeleteFailureText')
    expect(page).toContain('return text === f.messageKey ? f.reason : text')
  })

  it('uses only the preset batch-delete locale keys', () => {
    const used = Array.from(page.matchAll(/t\('(case\.batchDelete[^']*)'/g)).map((m) => m[1])
    expect(used.length, 'page must reference the preset keys').toBeGreaterThan(0)
    const stray = used.filter((key) => !PRESET_KEYS.includes(key))
    expect(stray, 'no invented batch-delete keys').toEqual([])
  })

  it('posts the ticked ids to the batch endpoint through one client call', () => {
    expect(api).toContain("url: '/cases/batch-delete', method: 'post'")
    expect(api).toContain('export function batchDeleteCases(data: { projectId: number; ids: number[]; remark?: string })')
    expect(api).toContain('export interface BatchDeleteCasesResult')
    expect(page).toContain('ids: batchDeleteTargets.value.map((r) => r.id)')
  })
})
