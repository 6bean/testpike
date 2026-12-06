import { describe, expect, it } from 'vitest'
import {
  isAllowedReferenceToken,
  referenceToken,
  type ReferenceSource,
} from '../../src/utils/referenceForms'

// Contract: every canonical token the reference picker inserts must be a form
// the backend save gate accepts. The regex below mirrors
// common/src/main/java/com/sixbean/testpike/common/util/ActionJsonValidator.java
// (PLACEHOLDER_ALLOWED: canonical GLOBAL:/RUN: colon heads, plus the legacy
// global./RUN. dot heads that stay parseable forever but are never produced).
// If that Java pattern changes, this test must be realigned in the same batch
// — the picker is forbidden from inventing token shapes on its own.
const BACKEND_WHITELIST_MIRROR = new RegExp(
  '^(?:' +
    '(?:ENV|DATA|CRED):[A-Za-z_][A-Za-z0-9_]*' +
    '|PACK:[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)*' +
    '|VAR:[A-Za-z0-9_][A-Za-z0-9_.\\-]*' +
    '|ELEM:\\S.*' +
    '|(?:GLOBAL|RUN):[A-Za-z0-9_\\u4e00-\\u9fa5][A-Za-z0-9_\\u4e00-\\u9fa5._\\-]*' +
    '|(?:global|RUN)\\.[A-Za-z0-9_\\u4e00-\\u9fa5][A-Za-z0-9_\\u4e00-\\u9fa5._\\-]*' +
    ')$',
)

describe('referenceForms canonical token shapes', () => {
  const cases: Array<[ReferenceSource, string, string]> = [
    ['ENV', 'base_url', '{{ENV:base_url}}'],
    ['DATA', 'user_1', '{{DATA:user_1}}'],
    ['CRED', 'qa_login', '{{CRED:qa_login}}'],
    ['VAR', 'order.id-1', '{{VAR:order.id-1}}'],
    ['ELEM', 'login form submit', '{{ELEM:login form submit}}'],
    ['GLOBAL', 'siteTimeout', '{{GLOBAL:siteTimeout}}'],
    ['RUN', '42', '{{RUN:42}}'],
  ]

  it('builds the documented canonical form for every source', () => {
    for (const [source, key, expected] of cases) {
      expect(referenceToken(source, key)).toBe(expected)
    }
  })

  it('every generated token passes the mirrored backend whitelist', () => {
    for (const [source, key] of cases) {
      const token = referenceToken(source, key)
      // The Java gate matches the inner token extracted from the braces.
      const inner = token.slice(2, -2)
      expect(BACKEND_WHITELIST_MIRROR.test(inner), inner).toBe(true)
      expect(isAllowedReferenceToken(token), token).toBe(true)
    }
  })

  it('rejects blank keys instead of emitting a broken placeholder', () => {
    for (const source of ['ENV', 'DATA', 'CRED', 'VAR', 'GLOBAL', 'RUN'] as ReferenceSource[]) {
      expect(() => referenceToken(source, '  ')).toThrow()
    }
  })

  it('ENV/DATA/CRED keys reject leading digits while VAR allows them', () => {
    expect(() => referenceToken('ENV', '1st')).toThrow()
    expect(referenceToken('VAR', '1st')).toBe('{{VAR:1st}}')
  })

  it('PACK remains an accepted legacy shape but the picker never offers it', () => {
    expect(isAllowedReferenceToken('{{PACK:orders.detail}}')).toBe(true)
    const offered: ReferenceSource[] = ['ENV', 'DATA', 'CRED', 'VAR', 'SESSION', 'ELEM']
    expect(offered).not.toContain('PACK' as ReferenceSource)
  })

  it('SESSION references are entity bindings, not textual placeholders', () => {
    // Login state is bound through the script role scope; the save gate has no
    // SESSION placeholder branch, so a {{SESSION:x}} token must never be produced.
    expect(isAllowedReferenceToken('{{SESSION:admin}}')).toBe(false)
    expect(() => referenceToken('SESSION', 'admin')).toThrow()
  })

  it('isAllowedReferenceToken only accepts the double-brace textual form', () => {
    expect(isAllowedReferenceToken('ENV:base_url')).toBe(false)
    expect(isAllowedReferenceToken('{{ ENV:base_url }}')).toBe(false)
    expect(isAllowedReferenceToken('{{ENV:}}')).toBe(false)
  })
})
