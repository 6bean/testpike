/**
 * Error-key dictionary coverage contract.
 *
 * Every stable message key the backend may emit through
 * `ServiceException.withMessageKey("...")` must resolve in BOTH locale
 * dictionaries, otherwise the api-layer choke point silently falls back to
 * the raw backend sentence and users on the other language see foreign text.
 * This test scans the four backend modules the copy-localization chain owns
 * (core/admin/api/common; ai-service is another chain's construction face and
 * is deliberately out of this contract) and reports the full gap list at once.
 *
 * Known-gap policy: none. The list must stay empty — a new backend key
 * without its zh/en sentences fails this suite in the same batch.
 */
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, resolve } from 'node:path'
import zhLocale from '@/utils/locales/zh-CN'
import enLocale from '@/utils/locales/en-US'

const REPO_ROOT = resolve(__dirname, '../../..')
const BACKEND_DIRS = [
  'core/src/main/java',
  'admin/src/main/java',
  'api/src/main/java',
  'common/src/main/java',
]

const KEY_PATTERN = /withMessageKey\(\s*"([a-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)"/g

// A key may also be chosen between two literals inside the argument list, so
// the scan additionally collects every key-shaped literal inside a
// withMessageKey(...) span, but only when the first argument is not already a
// plain literal (that case is covered by KEY_PATTERN above). Without that
// guard, parameter copy such as a configuration key name would be mistaken
// for a message key. Three segments minimum keeps file names such as
// "index.html" out of the corpus.
const SPAN_KEY_PATTERN = /"([a-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+){2,})"/g
const DIRECT_FIRST_ARG = /^\s*"/
const CALL_MARKER = 'withMessageKey('
// Payload refusals (honest-miss answers, refused stores) never throw, so
// their key rides a carrier record instead of an exception. The scan must
// follow those carriers too, otherwise a keyed payload drifts out of the
// dictionaries with no failing contract.
const PAYLOAD_CARRIER_MARKER = 'new MockRefusalReason('

function keySpans(src: string, marker: string = CALL_MARKER): string[] {
  const collected: string[] = []
  let from = 0
  for (;;) {
    const start = src.indexOf(marker, from)
    if (start < 0) return collected
    let i = start + marker.length
    let depth = 1
    let inString = false
    let escaped = false
    let end = -1
    for (; i < src.length; i++) {
      const ch = src[i]
      if (inString) {
        if (escaped) escaped = false
        else if (ch === '\\') escaped = true
        else if (ch === '"') inString = false
        continue
      }
      if (ch === '"') inString = true
      else if (ch === '(') depth++
      else if (ch === ')') {
        depth--
        if (depth === 0) { end = i; break }
      }
    }
    if (end < 0) return collected
    const span = src.slice(start + marker.length, end)
    if (!DIRECT_FIRST_ARG.test(span)) {
      for (const match of span.matchAll(SPAN_KEY_PATTERN)) {
        collected.push(match[1])
      }
    }
    from = end + 1
  }
}

function javaFiles(dir: string): string[] {
  const found: string[] = []
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry)
    if (statSync(full).isDirectory()) {
      found.push(...javaFiles(full))
    } else if (entry.endsWith('.java')) {
      found.push(full)
    }
  }
  return found
}

function collectBackendKeys(): Set<string> {
  const keys = new Set<string>()
  for (const rel of BACKEND_DIRS) {
    const abs = resolve(REPO_ROOT, rel)
    for (const file of javaFiles(abs)) {
      const src = readFileSync(file, 'utf-8')
      for (const match of src.matchAll(KEY_PATTERN)) {
        keys.add(match[1])
      }
      for (const key of keySpans(src)) {
        keys.add(key)
      }
      for (const key of keySpans(src, PAYLOAD_CARRIER_MARKER)) {
        keys.add(key)
      }
    }
  }
  return keys
}

function lookup(tree: unknown, dottedKey: string): unknown {
  let node: unknown = tree
  for (const part of dottedKey.split('.')) {
    if (node === null || typeof node !== 'object') return undefined
    node = (node as Record<string, unknown>)[part]
  }
  return node
}

const PLACEHOLDER = /\{(\d+)\}/g

function placeholders(text: string): string[] {
  // The contract pins the placeholder SET: one sentence may repeat a
  // positional value legitimately, as long as both sides use the same values.
  return [...new Set([...text.matchAll(PLACEHOLDER)].map((m) => m[1]))].sort()
}

describe('error-key dictionary coverage', () => {
  const keys = [...collectBackendKeys()].sort()

  it('scans a non-trivial backend key corpus (probe self-check)', () => {
    // A broken walker must never report "all covered" — require the scan to
    // have found the known seeded families before trusting the gap verdict.
    expect(keys.length).toBeGreaterThan(300)
    expect(keys).toContain('config.write.duplicateKey')
    // Underscored segments must stay in the corpus too: this family was
    // silently skipped by the old pattern, so the scan would not notice.
    expect(keys).toContain('explore.evidence.no_screenshot')
    // Branch-selected keys must stay in the corpus too, otherwise a typo in
    // one of the two literals would never be caught by this suite.
    expect(keys).toContain('appauto.engine.err.deviceKindDimUnsupported')
    // The API request validator family must join the corpus as soon as its
    // sites are keyed; the dictionary lookups below guard zh and en texts.
    expect(keys).toContain('apitest.reorder.err.membershipChanged')
    // The document image-link family joins the corpus with the same guard.
    expect(keys).toContain('document.imageLink.cross_project_pair')
    // The MCP server registry family joins the corpus with the same guard.
    expect(keys).toContain('mcp.server.name_conflict')
    // The monitor target registry family joins the corpus with the same guard.
    expect(keys).toContain('monitor.target.name_conflict')
    // The report center family joins the corpus with the same guard.
    expect(keys).toContain('report.export.rows_over_limit')
    // Payload refusals join through their carrier record; without this probe a
    // silently empty carrier branch would report full coverage.
    expect(keys).toContain('mock.runtime.fallback_budget_zero')
    expect(keys).toContain('mock.runtime.fallback_channel_unavailable')
    // The Mock space lifecycle family joins the corpus with the same guard.
    expect(keys).toContain('mock.space.retire_blocked')
    expect(keys).toContain('mock.space.key_taken')
    // The requirement management family joins the corpus with the same guard.
    expect(keys).toContain('requirement.create.title_invalid')
    expect(keys).toContain('requirement.link.case_project_mismatch')
    // The login-state session family joins the corpus with the same guard.
    expect(keys).toContain('session.resolve.state_missing')
    expect(keys).toContain('session.header.no_cookie_replay')
    // The delete-request approval family joins the corpus with the same guard.
    expect(keys).toContain('delreq.create.duplicate_pending')
    expect(keys).toContain('delreq.query.not_found')
    // The MCP knowledge-sync subscription family joins the corpus with the same guard.
    expect(keys).toContain('mcp.sync.create.name_duplicate')
    expect(keys).toContain('mcp.sync.row.not_found')
    // The project lifecycle family joins the corpus with the same guard.
    expect(keys).toContain('project.create.code_duplicate')
    expect(keys).toContain('project.purge.referenced')
    // The webElement ledger families join the corpus with the same guard.
    expect(keys).toContain('webElement.anchor.none_provided')
    expect(keys).toContain('webElement.write.name_clash')
    // The release-candidate family joins the corpus with the same guard.
    expect(keys).toContain('cluster.candidate.version_conflict')
    expect(keys).toContain('cluster.candidate.state_replaced')
    // The document-set family joins the corpus with the same guard.
    expect(keys).toContain('document.docset.assign_cross_project')
    expect(keys).toContain('document.docset.name_too_long')
    // The change-analysis family joins the corpus with the same guard.
    expect(keys).toContain('document.changeAnalysis.already_handled')
    expect(keys).toContain('document.changeAnalysis.get_not_found')
    // The API-token family joins the corpus with the same guard.
    expect(keys).toContain('token.api.scope_item_invalid')
    expect(keys).toContain('token.api.project_scope_too_long')
    // The AI-task family joins the corpus with the same guard.
    expect(keys).toContain('ai.task.start_reject')
    expect(keys).toContain('ai.task.model_name_too_long')
    // The login-recipe payload contract family joins the corpus.
    expect(keys).toContain('asset.loginRecipe.env_profile_app_variant_only')
    expect(keys).toContain('asset.loginRecipe.credential_plaintext')
    // The industry-plugin domain family joins the corpus with the same guard.
    expect(keys).toContain('plugin.upload.builtin_name_reserved')
    expect(keys).toContain('plugin.update.revision_stale')
    // The defect retest/link families join the corpus with the same guard.
    expect(keys).toContain('defect.retest.case_missing')
    expect(keys).toContain('defect.link.status_invalid')
    // The apitest collection family joins the corpus with the same guard.
    expect(keys).toContain('apitest.collection.err.projectRequired')
    expect(keys).toContain('apitest.collection.err.duplicateName')
    // The Gatling engine family joins the corpus with the same guard.
    expect(keys).toContain('perf.engine.mix_combination_unsupported')
    expect(keys).toContain('perf.engine.runtime_missing')
    // The login-exemption declaration family joins the corpus with the same guard.
    expect(keys).toContain('session.exempt.kind_blank')
    expect(keys).toContain('session.exempt.accounts_over_limit')
    // The login-state ledger CRUD family joins the corpus with the same guard.
    expect(keys).toContain('session.ledger.name_conflict')
    expect(keys).toContain('session.ledger.sort_unsupported')
    // The contract-change analysis family joins the corpus with the same guard.
    expect(keys).toContain('spec.change.no_prev_version')
    expect(keys).toContain('spec.change.note_required')
  })

  it('every backend message key resolves in the zh-CN dictionary', () => {
    const missing = keys.filter((k) => {
      const v = lookup(zhLocale.errors, k)
      return typeof v !== 'string' || v.trim() === ''
    })
    expect(missing.join('\n')).toBe('')
  })

  it('every backend message key resolves in the en-US dictionary', () => {
    const missing = keys.filter((k) => {
      const v = lookup(enLocale.errors, k)
      return typeof v !== 'string' || v.trim() === ''
    })
    expect(missing.join('\n')).toBe('')
  })

  it('every display-copy label key resolves in both dictionaries', () => {
    // Backend refusals may interpolate a field label or a screen name. Those
    // travel as `fields.*` keys and are resolved by the api-layer renderer, so
    // the same both-locale coverage rule applies to them.
    const labelKeys = new Set<string>()
    const pattern = /"(fields\.[a-z0-9_]+(?:\.[a-z0-9_]+)+)"/g
    for (const rel of BACKEND_DIRS) {
      for (const file of javaFiles(resolve(REPO_ROOT, rel))) {
        const src = readFileSync(file, 'utf-8')
        for (const match of src.matchAll(pattern)) labelKeys.add(match[1])
      }
    }
    const corpus = [...labelKeys].sort()
    // Probe self-check: a broken walker must not report full coverage.
    expect(corpus).toContain('fields.mock.space_name')
    expect(corpus).toContain('fields.entry.mock_spaces')
    const missing: string[] = []
    for (const key of corpus) {
      for (const [locale, tree] of [['zh-CN', zhLocale], ['en-US', enLocale]] as const) {
        const value = lookup(tree, key)
        if (typeof value !== 'string' || value.trim() === '') missing.push(`${key} [${locale}]`)
      }
    }
    expect(missing.join('\n')).toBe('')
  })

  it('zh and en sentences of one key interpolate the same positional set', () => {
    const mismatched: string[] = []
    for (const key of keys) {
      const zh = lookup(zhLocale.errors, key)
      const en = lookup(enLocale.errors, key)
      if (typeof zh !== 'string' || typeof en !== 'string') continue
      if (placeholders(zh).join(',') !== placeholders(en).join(',')) {
        mismatched.push(`${key} zh={${placeholders(zh).join(',')}} en={${placeholders(en).join(',')}}`)
      }
    }
    expect(mismatched.join('\n')).toBe('')
  })

  it('every error sentence renders through the message compiler', () => {
    // A value the compiler cannot parse (a raw JSON example, or a doubled
    // escape brace) makes the renderer fall back to the raw backend sentence,
    // so the key looks covered while users see foreign text. Render the whole
    // corpus instead of trusting that a string exists.
    const collect = (tree: Record<string, unknown>, prefix = ''): string[] => {
      const out: string[] = []
      for (const [name, value] of Object.entries(tree)) {
        const path = prefix ? `${prefix}.${name}` : name
        if (typeof value === 'string') out.push(path)
        else if (value && typeof value === 'object') {
          out.push(...collect(value as Record<string, unknown>, path))
        }
      }
      return out
    }
    const broken: string[] = []
    const locales = [['zh-CN', zhLocale], ['en-US', enLocale]] as const
    for (const [locale, dictionary] of locales) {
      const errors = dictionary.errors as Record<string, unknown>
      const probe = createI18n({
        legacy: false,
        locale,
        messages: { [locale]: { errors } },
      })
      for (const key of collect(errors)) {
        const raw = lookup(errors, key)
        if (typeof raw !== 'string') continue
        const full = 'errors.' + key
        const params: (string | number)[] = []
        for (const slot of raw.matchAll(/\{(\d+)\}/g)) params[Number(slot[1])] = 'V'
        let text = ''
        try {
          text = String(probe.global.t(full, params))
        } catch (compileError) {
          broken.push(`${full} [${locale}] threw ${String(compileError).slice(0, 60)}`)
          continue
        }
        if (text === full || /\{\d+\}/.test(text) || text.includes("{'{'")) {
          broken.push(`${full} [${locale}] -> ${text.slice(0, 70)}`)
        }
      }
    }
    expect(broken.join('\n')).toBe('')
  })
})
