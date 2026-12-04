import { describe, expect, it } from 'vitest'
import {
  buildCollectionRailRows,
  toggleCollapsedCollection,
} from '../../src/utils/collectionRailTree'
import type { ApiCollectionItem } from '../../src/api/apiTest'

function col(id: number, name: string, children: ApiCollectionItem[] = []): ApiCollectionItem {
  return {
    id,
    projectId: 1,
    parentId: children.length > 0 ? 0 : 0,
    name,
    tags: '',
    children,
  } as ApiCollectionItem
}

describe('collection rail tree rows', () => {
  it('keeps a flat segment in server order at depth 0', () => {
    const rows = buildCollectionRailRows([col(1, 'orders'), col(2, 'users')], '', new Set())
    expect(rows.map((r) => [r.collection.id, r.depth])).toEqual([
      [1, 0],
      [2, 0],
    ])
    expect(rows.every((r) => r.hasChildren === false && r.matched === false)).toBe(true)
  })

  it('shows children one level under an expanded parent', () => {
    const rows = buildCollectionRailRows(
      [col(1, 'orders', [col(11, 'create'), col(12, 'cancel')]), col(2, 'users')],
      '',
      new Set(),
    )
    expect(rows.map((r) => [r.collection.id, r.depth, r.parentId])).toEqual([
      [1, 0, null],
      [11, 1, 1],
      [12, 1, 1],
      [2, 0, null],
    ])
    expect(rows[0].hasChildren).toBe(true)
    expect(rows[0].collapsed).toBe(false)
  })

  it('hides children of a collapsed parent but keeps the parent row', () => {
    const rows = buildCollectionRailRows(
      [col(1, 'orders', [col(11, 'create')])],
      '',
      new Set([1]),
    )
    expect(rows.map((r) => r.collection.id)).toEqual([1])
    expect(rows[0].collapsed).toBe(true)
    expect(rows[0].hasChildren).toBe(true)
  })

  it('keeps a parent with all its children when the parent name matches, and marks only name matches', () => {
    const rows = buildCollectionRailRows(
      [col(1, 'Order APIs', [col(11, 'create'), col(12, 'order-cancel')])],
      'order',
      new Set([1]),
    )
    expect(rows.map((r) => [r.collection.id, r.depth, r.matched])).toEqual([
      [1, 0, true],
      [11, 1, false],
      [12, 1, true],
    ])
    // search always reveals matches, even against a collapsed rail
    expect(rows[0].collapsed).toBe(false)
  })

  it('keeps the parent as context when only a child matches', () => {
    const rows = buildCollectionRailRows(
      [col(1, 'orders', [col(11, 'create'), col(12, 'cancel')]), col(2, 'users')],
      'cancel',
      new Set([1]),
    )
    expect(rows.map((r) => [r.collection.id, r.depth, r.matched])).toEqual([
      [1, 0, false],
      [12, 1, true],
    ])
  })

  it('returns no rows when nothing matches', () => {
    const rows = buildCollectionRailRows([col(1, 'orders', [col(11, 'create')])], 'zzz', new Set())
    expect(rows).toEqual([])
  })

  it('trims and lowercases the keyword', () => {
    const rows = buildCollectionRailRows([col(1, 'ORDERS')], '  ord  ', new Set())
    expect(rows.map((r) => r.collection.id)).toEqual([1])
  })
})

describe('collapsed set toggle', () => {
  it('adds then removes an id without mutating the input set', () => {
    const base = new Set<number>([1])
    const closed = toggleCollapsedCollection(base, 2)
    expect(Array.from(closed).sort()).toEqual([1, 2])
    expect(Array.from(base)).toEqual([1])
    const reopened = toggleCollapsedCollection(closed, 1)
    expect(Array.from(reopened)).toEqual([2])
  })
})
