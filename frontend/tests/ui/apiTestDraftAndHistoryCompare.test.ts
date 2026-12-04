/**
 * Draft autosave + history compare view (information-first rail).
 *
 * Contracts:
 * - the draft key is scoped per project and interface (the unsaved row shares
 *   one slot), and a stored draft only matters while it differs from the row
 *   the server handed back;
 * - a malformed record is dropped instead of resurfacing as a restore prompt;
 * - the compare pane lists exactly the changed leaves the core diff returns,
 *   and the page defaults to it with both languages keyed.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  clearDraft,
  DRAFT_KEY_PREFIX,
  draftDiffers,
  draftKeyFor,
  emptyDraftFields,
  readDraft,
  writeDraft,
  type ApiTestDraftFields,
} from '../../src/composables/useApiTestDraft'
import { changedEntries } from '../../src/composables/useRunHistoryCompare'
import type { ResponseCompareView } from '../../src/api/apiTest'

const SRC = join(__dirname, '..', '..', 'src')
const viewSrc = readFileSync(join(SRC, 'views', 'apitest', 'ApiTestView.vue'), 'utf8')
const zhSrc = readFileSync(join(SRC, 'utils', 'locales', 'zh-CN.ts'), 'utf8')
const enSrc = readFileSync(join(SRC, 'utils', 'locales', 'en-US.ts'), 'utf8')

function memoryStorage(seed: Record<string, string> = {}) {
  const map = new Map<string, string>(Object.entries(seed))
  return {
    getItem: (key: string) => (map.has(key) ? map.get(key)! : null),
    setItem: (key: string, value: string) => void map.set(key, value),
    removeItem: (key: string) => void map.delete(key),
    dump: () => Object.fromEntries(map.entries()),
  }
}

function fields(overrides: Partial<ApiTestDraftFields> = {}): ApiTestDraftFields {
  return { ...emptyDraftFields(), ...overrides }
}

describe('draft key scoping', () => {
  it('keys saved rows by interface and keeps one new-row slot per project', () => {
    expect(draftKeyFor(3, 42)).toBe(`${DRAFT_KEY_PREFIX}:3:42`)
    expect(draftKeyFor(3, null)).toBe(`${DRAFT_KEY_PREFIX}:3:new`)
    expect(draftKeyFor(null, 42)).toBeNull()
    expect(draftKeyFor(3, 42)).not.toBe(draftKeyFor(4, 42))
  })
})

describe('draftDiffers', () => {
  it('follows every editor field and treats a missing side as different', () => {
    expect(draftDiffers(fields(), fields())).toBe(false)
    expect(draftDiffers(fields({ body: '{"a":1}' }), fields())).toBe(true)
    expect(draftDiffers(fields({ auth: '{"type":"bearer"}' }), fields())).toBe(true)
    expect(draftDiffers(null, fields())).toBe(true)
  })
})

describe('draft storage', () => {
  it('round-trips and clears one record', () => {
    const storage = memoryStorage()
    const key = draftKeyFor(1, 9)
    writeDraft(key, fields({ name: 'draft-name' }), storage, 1_700_000_000_000)
    const stored = readDraft(key, storage)
    expect(stored?.fields.name).toBe('draft-name')
    expect(stored?.savedAt).toBe(1_700_000_000_000)
    clearDraft(key, storage)
    expect(readDraft(key, storage)).toBeNull()
  })

  it('drops a malformed record instead of offering a phantom restore', () => {
    const key = draftKeyFor(1, 9)!
    const storage = memoryStorage({ [key]: '{"savedAt":"nope","fields":{"body":1}}' })
    expect(readDraft(key, storage)).toBeNull()
    expect(storage.getItem(key)).toBeNull()
  })
})

describe('history compare view', () => {
  it('lists the changed leaves of the core diff as-is', () => {
    const view: ResponseCompareView = {
      mode: 'JSON',
      leftTruncated: false,
      rightTruncated: false,
      leftSha256: 'a',
      rightSha256: 'b',
      entries: [
        { path: '$.data.id', kind: 'VALUE_CHANGED', leftType: 'number', rightType: 'number', leftSummary: '1', rightSummary: '2' },
        { path: '$.data.name', kind: 'ADDED', leftType: 'null', rightType: 'string', leftSummary: null, rightSummary: '"x"' },
      ],
    }
    expect(changedEntries(view)).toHaveLength(2)
    expect(changedEntries(null)).toEqual([])
  })

  it('the page defaults to the compare view and keys both languages', () => {
    expect(viewSrc).toMatch(/const historyView = ref<'compare' \| 'list'>\('compare'\)/)
    expect(viewSrc).toContain('data-test="apitest-history-view-toggle"')
    expect(viewSrc).toContain('data-test="apitest-run-compare-list"')
    expect(viewSrc).toContain('data-test="apitest-draft-restore"')
    expect(viewSrc).toMatch(/loadRunCompare\(runs\[1\]\.id, runs\[0\]\.id\)/)
    for (const key of ['historyViewCompare', 'compareSummary', 'draftRestoreFound', 'draftRestoreApply', 'draftRestoreDiscard']) {
      expect(zhSrc).toContain(`${key}:`)
      expect(enSrc).toContain(`${key}:`)
    }
  })
})
