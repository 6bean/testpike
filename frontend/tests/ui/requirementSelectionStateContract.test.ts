/**
 * Requirement list selection-state contract (list-selection policy, frontend segment).
 *
 * Pins the three rules the static gate checks, plus the user-visible cancel:
 * - the selection column carries reserve-selection, so a page change keeps the
 *   checked rows instead of dropping them while the picked array still holds them;
 * - cancel (and a successful batch delete) clears the table instance as well as
 *   the picked array — clearing one side only resurrects stale checks later;
 * - the count on the batch bar derives from the picked collection, never from an
 *   independent counter that can drift from the real selection.
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

const root = resolve(__dirname, '../..')
const viewSrc = readFileSync(resolve(root, 'src/views/requirement/RequirementListView.vue'), 'utf8')

describe('requirement list selection state', () => {
  it('keeps the checked rows across page changes', () => {
    const selectionColumn = viewSrc.match(/<el-table-column[^>]*type="selection"[^>]*>/)
    expect(selectionColumn, 'selection column not found').not.toBeNull()
    expect(selectionColumn![0]).toContain('reserve-selection')
    expect(viewSrc).toContain('row-key="id"')
  })

  it('clears the table instance and the picked array on cancel', () => {
    expect(viewSrc).toMatch(/function clearReqSelection\(\): void \{[\s\S]*?reqSelection\.value = \[\]/)
    expect(viewSrc).toMatch(/function clearReqSelection\(\): void \{[\s\S]*?clearSelection\(\)/)
    expect(viewSrc).toContain('@click="clearReqSelection"')
    expect(viewSrc).toContain('data-test="req-clear-selection-btn"')
  })

  it('drops the table checks after a successful batch delete', () => {
    const deleteBlock = viewSrc.slice(viewSrc.indexOf('async function onBatchDelete'))
    expect(deleteBlock).toContain('clearSelection()')
  })

  it('applies the same rules to the case picker inside the link dialog', () => {
    const candidateColumn = viewSrc.match(/<el-table-column[^>]*type="selection"[^>]*width="40"[^>]*>/)
    expect(candidateColumn, 'candidate selection column not found').not.toBeNull()
    expect(candidateColumn![0]).toContain('reserve-selection')
    const openLink = viewSrc.slice(viewSrc.indexOf('async function openLinkDialog'))
    expect(openLink).toContain('reqCandidateTableRef.value?.clearSelection()')
  })

  it('derives the batch bar count from the picked collection', () => {
    expect(viewSrc).toContain('reqSelection.length')
    expect(viewSrc).not.toMatch(/const\s+\w*[Cc]ount\w*\s*=\s*ref<number>\(0\)/)
  })
})
