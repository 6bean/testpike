// Pure model behind the shared reference picker door. Every row list is
// mapped here (not inside the component) so the token shapes stay testable
// in a DOM-free runner and the door itself stays thin. Token building is
// delegated to the single source (referenceForms) — this module must never
// re-declare brace patterns or namespace whitelists.
import { referenceToken, type ReferenceSource } from './referenceForms'

export type { ReferenceSource }

export interface PickerRow {
  /** Reference key fed into the single-source token builder. */
  key: string
  label: string
  sub?: string
}

export interface SessionRow extends PickerRow {
  id: number
}

/**
 * Build the canonical token for a picked row, or null when the save gate
 * would reject it (or the source has no textual form — login states bind
 * through the script role scope instead).
 */
export function insertableToken(source: ReferenceSource, key: string): string | null {
  try {
    return referenceToken(source, key)
  } catch {
    return null
  }
}

function uniqueRows<T extends PickerRow>(rows: T[]): T[] {
  const seen = new Set<string>()
  return rows.filter((row) => {
    if (seen.has(row.key)) return false
    seen.add(row.key)
    return true
  })
}

/** ENV keys live inside each environment's config document. */
export function envRows(envs: { name?: string; configJson?: string | null }[]): PickerRow[] {
  const rows: PickerRow[] = []
  for (const env of envs) {
    if (!env.configJson) continue
    let parsed: unknown
    try {
      parsed = JSON.parse(env.configJson)
    } catch {
      // A malformed config document is an environment-data problem, not a
      // picker error: skip it rather than offering unresolvable keys.
      continue
    }
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) continue
    for (const key of Object.keys(parsed as Record<string, unknown>)) {
      rows.push({ key, label: key, sub: env.name })
    }
  }
  return uniqueRows(rows.filter((row) => insertableToken('ENV', row.key) !== null))
}

/** DATA keys are factory names; only gate-acceptable names can be inserted. */
export function dataRows(items: { name: string }[]): PickerRow[] {
  const rows = items.map((item) => ({ key: item.name, label: item.name }))
  return uniqueRows(rows.filter((row) => insertableToken('DATA', row.key) !== null))
}

/** CRED keys are the credential reference keys shown by the credentials list. */
export function credRows(items: { credKey: string; name?: string }[]): PickerRow[] {
  const rows = items.map((item) => ({ key: item.credKey, label: item.name || item.credKey }))
  return uniqueRows(rows.filter((row) => insertableToken('CRED', row.key) !== null))
}

/** VAR keys come from the host step tree's visible variables, no endpoint. */
export function varRows(vars: string[]): PickerRow[] {
  const rows = vars.map((name) => ({ key: name.trim(), label: name.trim() }))
  return uniqueRows(rows.filter((row) => row.key && insertableToken('VAR', row.key) !== null))
}

/** ELEM keys are ledger element names; the owning page rides along as sub. */
export function elemRows(groups: { pageKey: string; elements: { name: string }[] }[]): PickerRow[] {
  const rows: PickerRow[] = []
  for (const group of groups) {
    for (const element of group.elements ?? []) {
      rows.push({ key: element.name, label: element.name, sub: group.pageKey })
    }
  }
  return uniqueRows(rows.filter((row) => insertableToken('ELEM', row.key) !== null))
}

/** SESSION rows carry the ledger id for the bind intent; no token exists. */
export function sessionRows(rows: { id: number; stateName: string }[]): SessionRow[] {
  return uniqueRows(rows.map((row) => ({ key: row.stateName, label: row.stateName, id: row.id })))
}

/** Remote sources whose row lists arrive through live list doors. */
type RemoteSource = 'ENV' | 'DATA' | 'CRED' | 'SESSION' | 'ELEM'

/**
 * Tabs to render. A tab only appears when its source can actually offer a
 * row: confirmed-empty lists stay off screen, sources the probe has not
 * resolved yet (still loading, or the read failed) stay visible so a failed
 * read never masquerades as an empty source. Step-scoped tabs follow the
 * step: VAR only with step variables, GLOBAL/RUN only with such variables.
 */
export function visibleTabs(
  options: {
    varCount: number
    globalKeys: string[]
    runKeys: string[]
    /** Row counts from the same list doors the tabs render (no count API). */
    remoteCounts?: Partial<Record<RemoteSource, number>>
  },
  allow?: ReferenceSource[],
): ReferenceSource[] {
  const shown = (source: RemoteSource) => (options.remoteCounts?.[source] ?? 1) > 0
  const tabs: ReferenceSource[] = []
  if (shown('ENV')) tabs.push('ENV')
  if (shown('DATA')) tabs.push('DATA')
  if (shown('CRED')) tabs.push('CRED')
  if (options.varCount > 0) tabs.push('VAR')
  if (shown('SESSION')) tabs.push('SESSION')
  if (shown('ELEM')) tabs.push('ELEM')
  if (options.globalKeys.length > 0) tabs.push('GLOBAL')
  if (options.runKeys.length > 0) tabs.push('RUN')
  return allow ? tabs.filter((tab) => allow.includes(tab)) : tabs
}

/** Case-insensitive narrowing over key, label and the page/env hint. */
export function filterRows(rows: PickerRow[], keyword: string): PickerRow[] {
  const kw = keyword.trim().toLowerCase()
  if (!kw) return rows
  return rows.filter(
    (row) =>
      row.key.toLowerCase().includes(kw) ||
      row.label.toLowerCase().includes(kw) ||
      (row.sub ?? '').toLowerCase().includes(kw),
  )
}
