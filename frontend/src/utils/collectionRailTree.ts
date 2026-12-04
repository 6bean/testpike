import type { ApiCollectionItem } from '../api/apiTest'

/**
 * One rendered row of the API-test collection rail.
 *
 * The rail is a two-level tree (a collection may carry sub-collections), but
 * the visible list must stay ONE flat, windowed row source: the shared
 * windowed-list virtualiser slices a flat array, so nesting is expressed as
 * depth + parentId on the row instead of nested <ul> elements.
 */
export interface CollectionRailRow {
  collection: ApiCollectionItem
  /** 0 = top-level collection, 1 = sub-collection. */
  depth: number
  /** Parent collection id for a sub-collection row, null at depth 0. */
  parentId: number | null
  /** True when this row's own name matched the active keyword. */
  matched: boolean
  /** True when the row owns sub-collections (caret available). */
  hasChildren: boolean
  /** True when this row's sub-collections are currently folded away. */
  collapsed: boolean
}

function matches(name: string, keyword: string): boolean {
  return name.toLowerCase().includes(keyword)
}

/**
 * Flatten the collection forest into the rail's visible rows.
 *
 * - No keyword: every top-level collection in server order, each followed by
 *   its sub-collections unless the user folded that parent away.
 * - Keyword: a top-level match keeps the whole branch visible (the children
 *   are the context of the set), a child-only match keeps just the parent as
 *   context plus the matching children. Search always reveals what it matched,
 *   so folding state is ignored while a keyword is active.
 */
export function buildCollectionRailRows(
  collections: ApiCollectionItem[],
  keyword: string,
  collapsedIds: ReadonlySet<number>,
): CollectionRailRow[] {
  const kw = keyword.trim().toLowerCase()
  const rows: CollectionRailRow[] = []
  for (const c of collections) {
    const children = c.children ?? []
    if (kw === '') {
      const collapsed = children.length > 0 && collapsedIds.has(c.id)
      rows.push({
        collection: c,
        depth: 0,
        parentId: null,
        matched: false,
        hasChildren: children.length > 0,
        collapsed,
      })
      if (!collapsed) {
        for (const child of children) {
          rows.push({
            collection: child,
            depth: 1,
            parentId: c.id,
            matched: false,
            hasChildren: (child.children ?? []).length > 0,
            collapsed: false,
          })
        }
      }
      continue
    }
    const parentHit = matches(c.name, kw)
    const childHits = children.filter((child) => matches(child.name, kw))
    if (!parentHit && childHits.length === 0) continue
    rows.push({
      collection: c,
      depth: 0,
      parentId: null,
      matched: parentHit,
      hasChildren: children.length > 0,
      collapsed: false,
    })
    const visibleChildren = parentHit ? children : childHits
    for (const child of visibleChildren) {
      rows.push({
        collection: child,
        depth: 1,
        parentId: c.id,
        matched: matches(child.name, kw),
        hasChildren: (child.children ?? []).length > 0,
        collapsed: false,
      })
    }
  }
  return rows
}

/** Fold/unfold one parent without mutating the caller's set (reactive-safe). */
export function toggleCollapsedCollection(
  collapsedIds: ReadonlySet<number>,
  id: number,
): Set<number> {
  const next = new Set(collapsedIds)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  return next
}
