// Single source for the canonical textual shape of reference insertions.
// Every token produced here uses the canonical colon grammar accepted by the
// backend save gate in common ActionJsonValidator (placeholder whitelist with
// the GLOBAL:/RUN: heads). The legacy dot heads global./RUN. remain parseable
// forever but are never produced. The frontend contract test mirrors that
// pattern; the picker component must not invent token shapes outside this module.

/** Picker sources. SESSION has no textual placeholder — a login state is
 * bound through the script role scope, so requesting a token for it fails. */
export type ReferenceSource =
  | 'ENV'
  | 'DATA'
  | 'CRED'
  | 'VAR'
  | 'ELEM'
  | 'GLOBAL'
  | 'RUN'
  | 'SESSION'

const SIMPLE_KEY = /^[A-Za-z_][A-Za-z0-9_]*$/
const VAR_KEY = /^[A-Za-z0-9_][A-Za-z0-9_.\-]*$/
const SCOPED_KEY = /^[A-Za-z0-9_\u4e00-\u9fa5][A-Za-z0-9_\u4e00-\u9fa5._\-]*$/

// Double-brace textual form only; inner token follows the whitelist branch of
// its namespace head. Mirrors the Java gate so pre-save checks and the real
// gate never disagree.
const ALLOWED_TOKEN =
  /^(?:(?:ENV|DATA|CRED):[A-Za-z_][A-Za-z0-9_]*|PACK:[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)*|VAR:[A-Za-z0-9_][A-Za-z0-9_.\-]*|ELEM:\S.*|(?:GLOBAL|RUN):[A-Za-z0-9_\u4e00-\u9fa5][A-Za-z0-9_\u4e00-\u9fa5._\-]*|(?:global|RUN)\.[A-Za-z0-9_\u4e00-\u9fa5][A-Za-z0-9_\u4e00-\u9fa5._\-]*)$/

function requireKey(source: ReferenceSource, key: string, shape: RegExp): string {
  const trimmed = key.trim()
  if (!trimmed) {
    throw new Error(`reference key is blank for source ${source}`)
  }
  if (!shape.test(trimmed)) {
    throw new Error(`reference key ${trimmed} violates the accepted shape for source ${source}`)
  }
  return trimmed
}

/** Build the canonical double-brace token inserted by the reference picker. */
export function referenceToken(source: ReferenceSource, key: string): string {
  switch (source) {
    case 'ENV':
    case 'DATA':
    case 'CRED':
      return `{{${source}:${requireKey(source, key, SIMPLE_KEY)}}}`
    case 'VAR':
      return `{{VAR:${requireKey(source, key, VAR_KEY)}}}`
    case 'ELEM': {
      const trimmed = key.trim()
      if (!trimmed || /^\s/.test(key)) {
        throw new Error(`reference key is blank for source ${source}`)
      }
      return `{{ELEM:${trimmed}}}`
    }
    case 'GLOBAL':
      return `{{GLOBAL:${requireKey(source, key, SCOPED_KEY)}}}`
    case 'RUN':
      return `{{RUN:${requireKey(source, key, SCOPED_KEY)}}}`
    case 'SESSION':
      throw new Error('login states bind through the script role scope; no textual token exists')
  }
}

/** True when a whole string is exactly one allowed reference token,
 * used by save-time pre-checks before the payload reaches the backend gate. */
export function isAllowedReferenceToken(text: string): boolean {
  const m = /^\{\{([^{}]+)\}\}$/.exec(text)
  if (!m) return false
  return ALLOWED_TOKEN.test(m[1])
}
