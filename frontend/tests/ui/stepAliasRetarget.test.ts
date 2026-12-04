/**
 * Pool-key follow contract for saved step aliases.
 *
 * An alias is bound to the extract pool key it names. Renaming that key in the
 * builder must not leave the alias pointing at a key nobody writes any more, so
 * the page re-points the alias on save through the update door. Shapes pinned:
 *  1. a straight key rename produces exactly one retarget, old key -> new key;
 *  2. inserting (or deleting) a row is not a rename and never fires;
 *  3. a fresh key that another alias already targets is left alone;
 *  4. non-extract rows and keys without a saved alias produce nothing;
 *  5. the page wires the plan to the update door (zero call sites before this
 *     contract existed, so the assertion has teeth).
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import { stepAliasRetargetPlan } from '@/utils/stepAliasRetarget'
import type { StepAliasItem } from '@/api/apiTest'

const SRC = new URL('../../src', import.meta.url).pathname

function aliasRow(id: number, aliasName: string, target: string, kind = 'path'): StepAliasItem {
  return { id, projectId: 1, aliasName, kind, target, ownerRef: null }
}

describe('step alias retarget plan (pool key rename follows)', () => {
  it('re-points a saved alias when its key is renamed', () => {
    const before = [{ type: 'extract', saveAs: 'TOKEN' }]
    const after = [{ type: 'extract', saveAs: 'ACCESS_TOKEN' }]
    const plan = stepAliasRetargetPlan(before, after, [aliasRow(7, 'orderNo', 'TOKEN')])
    expect(plan).toEqual([{ id: 7, aliasName: 'orderNo', from: 'TOKEN', to: 'ACCESS_TOKEN' }])
  })

  it('does not treat an inserted row as a rename', () => {
    const before = [{ type: 'extract', saveAs: 'TOKEN' }]
    const after = [{ type: 'extract', saveAs: 'ORDER_ID' }, { type: 'extract', saveAs: 'TOKEN' }]
    const plan = stepAliasRetargetPlan(before, after, [aliasRow(7, 'orderNo', 'TOKEN')])
    expect(plan).toEqual([])
  })

  it('skips a fresh key that another alias already targets', () => {
    const before = [{ type: 'extract', saveAs: 'TOKEN' }]
    const after = [{ type: 'extract', saveAs: 'ACCESS_TOKEN' }]
    const plan = stepAliasRetargetPlan(before, after, [
      aliasRow(7, 'orderNo', 'TOKEN'),
      aliasRow(8, 'authToken', 'ACCESS_TOKEN'),
    ])
    expect(plan).toEqual([])
  })

  it('ignores non-extract rows and keys without a saved alias', () => {
    const before = [
      { type: 'status', saveAs: 'TOKEN' },
      { type: 'extract', saveAs: 'ORDER_ID' },
    ]
    const after = [
      { type: 'status', saveAs: 'STATUS' },
      { type: 'extract', saveAs: 'ORDER_NO' },
    ]
    expect(stepAliasRetargetPlan(before, after, [])).toEqual([])
    expect(stepAliasRetargetPlan(before, after, [aliasRow(9, 'x', 'OTHER')])).toEqual([])
  })

  it('pairs several renames in document order and never double-binds a key', () => {
    const before = [
      { type: 'extract', saveAs: 'A' },
      { type: 'extract', saveAs: 'B' },
    ]
    const after = [
      { type: 'extract', saveAs: 'A2' },
      { type: 'extract', saveAs: 'B2' },
    ]
    const plan = stepAliasRetargetPlan(before, after, [aliasRow(1, 'a', 'A'), aliasRow(2, 'b', 'B')])
    expect(plan).toEqual([
      { id: 1, aliasName: 'a', from: 'A', to: 'A2' },
      { id: 2, aliasName: 'b', from: 'B', to: 'B2' },
    ])
  })

  it('wires the plan to the alias update door on save', () => {
    const view = readFileSync(`${SRC}/views/apitest/ApiTestView.vue`, 'utf8')
    expect(view).toContain('stepAliasRetargetPlan')
    expect(view).toContain('updateStepAlias(')
  })
})
