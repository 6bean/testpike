/**
 * Structural view over one recorded run exchange.
 *
 * The executor records three snapshot columns (request / response / assertions)
 * and the admin bridge hands them over as plain text. This module turns the
 * request payload and the assertion rows into display rows; the run console's
 * detail drawer and the upcoming draft preview both feed this same view, so the
 * two faces can never drift.
 *
 * Judgement never happens here: `passed` is echoed from the snapshot verbatim.
 * The executor is the single place that decides a row's outcome (no second
 * judge, no client-side re-matching).
 */

export interface ExchangeHeaderRow {
  name: string
  value: string
}

export interface ExchangeRequestView {
  method: string
  url: string
  headers: ExchangeHeaderRow[]
  bodyText: string
  /** true = the payload was not a JSON object; the drawer shows the raw text. */
  parseFailed: boolean
}

export interface ExchangeAssertionRow {
  index: number
  type: string
  /** Locating operand of the row (JsonPath, header name, saved variable). */
  target: string
  op: string
  expectText: string
  actualText: string
  passed: boolean
}

function asRecord(raw: string): Record<string, unknown> | null {
  const trimmed = (raw ?? '').trim()
  if (!trimmed.startsWith('{')) return null
  try {
    const parsed: unknown = JSON.parse(trimmed)
    if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) return null
    return parsed as Record<string, unknown>
  } catch {
    return null
  }
}

/** Header map -> rows in recorded order; values keep whatever the snapshot
 *  carried (masked stays masked, this module never restores anything). */
function headerRows(source: unknown): ExchangeHeaderRow[] {
  if (source === null || typeof source !== 'object' || Array.isArray(source)) return []
  return Object.entries(source as Record<string, unknown>).map(([name, value]) => ({
    name,
    value: typeof value === 'string' ? value : JSON.stringify(value),
  }))
}

function bodyTextOf(source: unknown): string {
  if (source === null || source === undefined) return ''
  if (typeof source === 'string') return source
  return JSON.stringify(source, null, 2)
}

export function parseRequestView(raw: string): ExchangeRequestView {
  const record = asRecord(raw)
  if (!record) {
    return { method: '', url: '', headers: [], bodyText: (raw ?? '').trim(), parseFailed: true }
  }
  return {
    method: String(record.method ?? ''),
    url: String(record.url ?? ''),
    headers: headerRows(record.headers),
    bodyText: bodyTextOf(record.body),
    parseFailed: false,
  }
}

function valueText(value: unknown): string {
  if (value === null || value === undefined) return ''
  if (typeof value === 'string') return value
  return JSON.stringify(value)
}

/** Locating operand per row type, mirroring the executor's own keys. */
function targetOf(row: Record<string, unknown>): string {
  const type = String(row.type ?? '')
  if (type === 'body') return String(row.path ?? '')
  if (type === 'header') return String(row.name ?? '')
  if (type === 'extract') {
    const saved = String(row.saveAs ?? '')
    const named = String(row.name ?? row.path ?? '')
    return [named, saved].filter((part) => part !== '').join(' -> ')
  }
  if (type === 'schema') {
    const via = String(row.via ?? '')
    const code = row.code
    return [via, code === null || code === undefined ? '' : `${code}`]
      .filter((part) => part !== '')
      .join(' / ')
  }
  return ''
}

function assertionRows(raw: string): ExchangeAssertionRow[] {
  const trimmed = (raw ?? '').trim()
  if (trimmed === '') return []
  let parsed: unknown
  try {
    parsed = JSON.parse(trimmed)
  } catch {
    return []
  }
  if (!Array.isArray(parsed)) return []
  return parsed
    .filter((item): item is Record<string, unknown> => item !== null && typeof item === 'object')
    .map((row, index) => ({
      index: index + 1,
      type: String(row.type ?? ''),
      target: targetOf(row),
      op: String(row.op ?? ''),
      expectText: valueText(row.expect),
      actualText: valueText(row.actual),
      passed: row.passed === true,
    }))
}

/** Assertion payload -> table rows. A payload that is not a JSON array yields
 *  no rows (the drawer then shows the raw text, honestly, instead of an empty
 *  table that would read as "no assertions were recorded"). */
export function parseAssertionRows(raw: string): ExchangeAssertionRow[] {
  return assertionRows(raw)
}

/** true when the assertion payload is present but not a JSON array — the drawer
 *  keeps the raw text block in that case so nothing is silently swallowed. */
export function assertionPayloadUnstructured(raw: string): boolean {
  const trimmed = (raw ?? '').trim()
  if (trimmed === '') return false
  try {
    return !Array.isArray(JSON.parse(trimmed))
  } catch {
    return true
  }
}

/** One scalar leaf of a recorded response body, addressed by JSONPath. */
export interface ExchangeJsonField {
  /** JsonPath of the leaf (`$.data.id`, `$.items[0].name`). */
  path: string
  /** Leaf rendered the way an assertion `expect` carries it: strings raw,
   *  numbers / booleans / null as their JSON literal. */
  valueText: string
  /** Zero-based line index inside `ExchangeResponseView.lines`. */
  lineIndex: number
}

/** Line-oriented view of a response body: the assertion side highlights a line
 *  by its Path, and the response side offers the same line as an assertion
 *  template — both read this one model, so the two directions cannot disagree. */
export interface ExchangeResponseView {
  lines: string[]
  fields: ExchangeJsonField[]
  /** true = the body is not JSON text; it is shown verbatim with no fields. */
  parseFailed: boolean
}

function scalarText(value: unknown): string {
  if (value === null || value === undefined) return 'null'
  return typeof value === 'string' ? value : JSON.stringify(value)
}

/** Display literal keeps JSON quoting (a string leaf stays quoted on screen);
 *  the assertion `expect` carries the bare value, which is why the two differ. */
function displayText(value: unknown): string {
  if (value === undefined) return 'null'
  return JSON.stringify(value)
}

function childPath(parent: string, key: string): string {
  return /^[A-Za-z_$][\w$]*$/.test(key) ? `${parent}.${key}` : `${parent}[${JSON.stringify(key)}]`
}

function buildView(raw: string): ExchangeResponseView {
  const trimmed = (raw ?? '').trim()
  if (trimmed === '') return { lines: [], fields: [], parseFailed: false }
  let parsed: unknown
  try {
    parsed = JSON.parse(trimmed)
  } catch {
    return { lines: (raw ?? '').split('\n'), fields: [], parseFailed: true }
  }
  const lines: string[] = []
  const fields: ExchangeJsonField[] = []

  function walk(value: unknown, path: string, depth: number, prefix: string, trailingComma: boolean): void {
    const pad = ' '.repeat(depth * 2)
    const comma = trailingComma ? ',' : ''
    const composite = value !== null && typeof value === 'object'
      && (Array.isArray(value) ? value.length > 0 : Object.keys(value as Record<string, unknown>).length > 0)
    if (!composite) {
      const text = value !== null && typeof value === 'object'
        ? (Array.isArray(value) ? '[]' : '{}')
        : displayText(value)
      lines.push(pad + prefix + text + comma)
      if (value === null || typeof value !== 'object') {
        fields.push({ path, valueText: scalarText(value), lineIndex: lines.length - 1 })
      }
      return
    }
    const isArray = Array.isArray(value)
    lines.push(pad + prefix + (isArray ? '[' : '{'))
    const entries: Array<[string, unknown]> = isArray
      ? (value as unknown[]).map((item, index) => [String(index), item])
      : Object.entries(value as Record<string, unknown>)
    entries.forEach(([key, item], index) => {
      const itemPath = isArray ? `${path}[${key}]` : childPath(path, key)
      const itemPrefix = isArray ? '' : `${JSON.stringify(key)}: `
      walk(item, itemPath, depth + 1, itemPrefix, index < entries.length - 1)
    })
    lines.push(pad + (isArray ? ']' : '}') + comma)
  }

  walk(parsed, '$', 0, '', false)
  return { lines, fields, parseFailed: false }
}

/** Response payload -> display lines plus addressable scalar leaves. */
export function buildResponseView(raw: string): ExchangeResponseView {
  return buildView(raw)
}

