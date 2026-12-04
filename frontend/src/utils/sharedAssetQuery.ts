/**
 * Query and hint rules for the shared-asset picker, kept as pure functions so
 * the behaviour is testable without a DOM (R40: one source for the rules —
 * the component only binds them to Element Plus).
 *
 * Rules:
 *  - the first page is always read with the picker's page size (default 200)
 *    and page 1; a blank keyword is omitted rather than sent as an empty term;
 *  - a typed keyword is trimmed before it goes to the server, and an
 *    all-whitespace term behaves like no keyword;
 *  - while loading, no hint is shown (the select's loading state covers it);
 *  - a keyword with zero rows reports "no match";
 *  - a first page shorter than the total reports how many of how many are
 *    shown, so rows beyond the page are never silently dropped.
 */

export interface SharedAssetQuery {
  kind?: string
  keyword?: string
  page: number
  size: number
}

export interface SharedAssetQueryInput {
  kind?: string
  keyword?: string
  pageSize?: number
}

export type SharedAssetPickerHint = 'none' | 'no-match' | 'truncated'

export interface SharedAssetHintInput {
  loading: boolean
  keyword: string
  shown: number
  total: number
}

export const SHARED_ASSET_PAGE_SIZE = 200

export function buildSharedAssetQuery(input: SharedAssetQueryInput): SharedAssetQuery {
  const keyword = (input.keyword ?? '').trim()
  return {
    kind: input.kind || undefined,
    keyword: keyword || undefined,
    page: 1,
    size: input.pageSize && input.pageSize > 0 ? input.pageSize : SHARED_ASSET_PAGE_SIZE,
  }
}

export function sharedAssetPickerHint(input: SharedAssetHintInput): SharedAssetPickerHint {
  if (input.loading) return 'none'
  const keyword = input.keyword.trim()
  if (keyword) {
    return input.shown > 0 ? 'none' : 'no-match'
  }
  return input.total > input.shown ? 'truncated' : 'none'
}
