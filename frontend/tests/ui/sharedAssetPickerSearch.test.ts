/**
 * Shared-asset picker query and hint rules (user report: pickers showed only
 * whatever one preloaded page contained, silently dropping the rest).
 *
 * The four contracts the screen promises, tested on the pure module the
 * component consumes (no DOM needed — vitest runs in the node environment):
 *  1) first open reads page 1 with the picker's size (200 by default);
 *  2) a typed keyword is trimmed and forwarded as the server-side term, a
 *     blank term is omitted, and the kind filter rides along;
 *  3) a first page shorter than the total says "N of M shown" so the rows
 *     beyond the page are never silently dropped;
 *  4) a keyword that matches nothing says so, and no hint is painted while
 *     the request is still in flight.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  SHARED_ASSET_PAGE_SIZE,
  buildSharedAssetQuery,
  sharedAssetPickerHint,
} from '@/utils/sharedAssetQuery'

const COMPONENT = readFileSync(
  join(__dirname, '..', '..', 'src', 'components', 'SharedAssetPicker.vue'),
  'utf8',
)

describe('shared-asset query', () => {
  it('first open asks for page 1 with the 200-row default size', () => {
    expect(SHARED_ASSET_PAGE_SIZE).toBe(200)
    expect(buildSharedAssetQuery({})).toEqual({
      kind: undefined,
      keyword: undefined,
      page: 1,
      size: 200,
    })
  })

  it('forwards the trimmed keyword and the kind filter', () => {
    expect(buildSharedAssetQuery({ kind: 'step', keyword: '  login page  ', pageSize: 50 })).toEqual({
      kind: 'step',
      keyword: 'login page',
      page: 1,
      size: 50,
    })
    expect(buildSharedAssetQuery({ keyword: '   ' })).toEqual({
      kind: undefined,
      keyword: undefined,
      page: 1,
      size: 200,
    })
    expect(buildSharedAssetQuery({ pageSize: 0 }).size).toBe(200)
  })
})

describe('shared-asset picker hint', () => {
  it('reports how many of the total are shown when the page is truncated', () => {
    expect(sharedAssetPickerHint({ loading: false, keyword: '', shown: 200, total: 640 })).toBe(
      'truncated',
    )
    expect(sharedAssetPickerHint({ loading: false, keyword: '', shown: 200, total: 200 })).toBe(
      'none',
    )
  })

  it('reports no match for a keyword with zero rows, and stays quiet while loading', () => {
    expect(sharedAssetPickerHint({ loading: false, keyword: 'zzz', shown: 0, total: 0 })).toBe(
      'no-match',
    )
    expect(sharedAssetPickerHint({ loading: false, keyword: 'login', shown: 3, total: 3 })).toBe(
      'none',
    )
    expect(sharedAssetPickerHint({ loading: true, keyword: 'zzz', shown: 0, total: 0 })).toBe('none')
    expect(sharedAssetPickerHint({ loading: true, keyword: '', shown: 200, total: 640 })).toBe(
      'none',
    )
  })
})

describe('single source', () => {
  it('the component consumes the shared rules instead of inlining them', () => {
    expect(COMPONENT).toContain("from '@/utils/sharedAssetQuery'")
    expect(COMPONENT).toContain('buildSharedAssetQuery(')
    expect(COMPONENT).toContain('sharedAssetPickerHint(')
    expect(COMPONENT).not.toContain('total.value > rows.value.length')
    expect(COMPONENT).not.toContain('term.trim()')
  })
})
