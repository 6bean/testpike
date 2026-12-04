import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { mergeRemoteOptions, mergeRemoteOptionsMulti } from '@/utils/selectorRemote'

/**
 * Plan / batch / training-sample pickers search on the server.
 *
 * Each of the three pickers used to read a capped first page (50 or 200 rows),
 * so a plan, batch or sample that fell outside it could not be chosen at all.
 * The plan and batch doors already accept a keyword; the training-sample door
 * had to gain one. This contract pins the wiring on the three surfaces and the
 * behaviour a narrowed page must keep: picked rows survive (labels never
 * vanish) and a stale page never overwrites a newer one.
 */

const root = resolve(__dirname, '../../src')
const defectSrc = readFileSync(resolve(root, 'views/defect/DefectListView.vue'), 'utf8')
const evalSrc = readFileSync(resolve(root, 'views/judge/EvalSetListView.vue'), 'utf8')
const trainingApiSrc = readFileSync(resolve(root, 'api/trainingSample.ts'), 'utf8')

describe('plan picker searches on the server', () => {
  it('sends the typed keyword and keeps the picked plan visible', () => {
    expect(defectSrc).toContain('import { mergeRemoteOptions }')
    expect(defectSrc).toContain(':remote-method="onPlanRemoteSearch"')
    expect(defectSrc).toContain('keyword: planKeyword.value.trim() || undefined')
    expect(defectSrc).toContain('mergeRemoteOptions(')
    // Out-of-order responses must not overwrite a newer page.
    expect(defectSrc).toMatch(/if \(seq !== planSearchSeq\) return/)
  })
})

describe('evaluation set pickers search on the server', () => {
  it('the training-sample ledger door carries a keyword', () => {
    expect(trainingApiSrc).toContain('keyword?: string')
    expect(trainingApiSrc).toContain('keyword: q.keyword')
  })

  it('the batch picker sends the keyword and merges the picked batch', () => {
    expect(evalSrc).toContain(':remote-method="onBatchRemoteSearch"')
    expect(evalSrc).toContain('keyword: batchKeyword.value.trim() || undefined')
    expect(evalSrc).toContain('mergeRemoteOptions(')
    expect(evalSrc).toMatch(/if \(seq !== batchSearchSeq\) return/)
  })

  it('the training picker searches remotely and keeps every chosen sample', () => {
    expect(evalSrc).toContain(':remote-method="onTrainingRemoteSearch"')
    expect(evalSrc).toContain('keyword: trainingKeyword.value.trim() || undefined')
    expect(evalSrc).toContain('mergeRemoteOptionsMulti(')
    expect(evalSrc).toMatch(/if \(seq !== trainingSearchSeq\) return/)
  })
})

describe('multi-select option merge', () => {
  it('carries every chosen row that fell outside the fresh page, ids unique', () => {
    const picked = [
      { id: 7, name: 'kept-a' },
      { id: 9, name: 'kept-b' },
    ]
    const fresh = [
      { id: 3, name: 'new-c' },
      { id: 7, name: 'kept-a' },
    ]
    const merged = mergeRemoteOptionsMulti(fresh, [7, 9], picked)
    expect(merged.map((x) => x.id)).toEqual([9, 3, 7])
    expect(new Set(merged.map((x) => x.id)).size).toBe(merged.length)
  })

  it('ignores ids that were never seen (nothing invented)', () => {
    const merged = mergeRemoteOptionsMulti([{ id: 3 }], [42], [])
    expect(merged.map((x) => x.id)).toEqual([3])
  })

  it('single merge still keeps the picked row in front', () => {
    const merged = mergeRemoteOptions([{ id: 3 }], 7, [{ id: 7 }])
    expect(merged.map((x) => x.id)).toEqual([7, 3])
  })
})
