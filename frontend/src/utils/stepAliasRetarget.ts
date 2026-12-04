import type { StepAliasItem } from '@/api/apiTest'

/**
 * Pool-key follow plan for saved step aliases.
 *
 * An extract assertion row writes its captured value into a pool key (saveAs),
 * and a registered alias is bound to that key. When the user renames the key in
 * the builder, the alias would silently dangle (its display name stops showing
 * up and role references point at a key nobody writes any more). The page
 * therefore re-points the alias at the new key on save, which is exactly the
 * "retarget" shape the update door carries.
 *
 * Matching is set-based rather than index-based: inserting or deleting a row
 * shifts indexes and must never look like a rename. Vanished keys and fresh
 * keys are paired in document order; a fresh key that another alias already
 * targets is left alone (no silent double binding).
 */

export interface PoolRowShape {
  type?: unknown
  saveAs?: unknown
}

export interface StepAliasRetarget {
  id: number
  aliasName: string
  from: string
  to: string
}

function extractPoolKeys(rows: readonly PoolRowShape[]): string[] {
  const keys: string[] = []
  for (const row of rows) {
    if (row === null || typeof row !== 'object') continue
    if (String(row.type ?? '') !== 'extract') continue
    const key = typeof row.saveAs === 'string' ? row.saveAs.trim() : ''
    if (key !== '' && !keys.includes(key)) keys.push(key)
  }
  return keys
}

export function stepAliasRetargetPlan(
  before: readonly PoolRowShape[],
  after: readonly PoolRowShape[],
  aliases: readonly StepAliasItem[],
): StepAliasRetarget[] {
  const beforeKeys = extractPoolKeys(before)
  const afterKeys = extractPoolKeys(after)
  const afterSet = new Set(afterKeys)
  const beforeSet = new Set(beforeKeys)

  const vanished = beforeKeys.filter((key) => !afterSet.has(key))
  const fresh = afterKeys.filter((key) => !beforeSet.has(key))
  if (vanished.length === 0 || fresh.length === 0) return []

  const claimed = new Set<string>()
  for (const alias of aliases) claimed.add(alias.target)

  const plans: StepAliasRetarget[] = []
  const pairCount = Math.min(vanished.length, fresh.length)
  for (let i = 0; i < pairCount; i += 1) {
    const from = vanished[i]
    const to = fresh[i]
    if (claimed.has(to)) continue
    const alias = aliases.find((a) => a.target === from)
    if (!alias) continue
    claimed.delete(from)
    claimed.add(to)
    plans.push({ id: alias.id, aliasName: alias.aliasName, from, to })
  }
  return plans
}
