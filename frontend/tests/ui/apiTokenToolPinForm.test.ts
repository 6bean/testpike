/**
 * API token tool-pin form contract (reported gap 3, frontend face).
 * Locks the four facts the token page owes the per-token tool allowlist:
 * - the api mirror carries tools on the row and both request shapes, and exposes
 * the registry catalog read (single source = core tool registry via the bridge);
 * - the dialog exposes the two-mode radio (full scope set vs selected-only) with
 * grouped checkboxes, the three selection actions (select all visible / select
 * by domain / clear all) and a live selected-count echo;
 * - submitting selected-only with zero checks is blocked on the page, because
 * the write face stores blank as "no pin" and a silent widen would be unsafe;
 * - the detail drawer echoes the pinned count instead of hiding the pin.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'

const api = readFileSync(new URL('../../src/api/apiToken.ts', import.meta.url), 'utf8')
const page = readFileSync(new URL('../../src/views/token/ApiTokenView.vue', import.meta.url), 'utf8')

const PIN_KEYS = [
  'colTools', 'toolsModeAll', 'toolsModePinned', 'toolsSearchPh', 'toolsSelectAllVisible',
  'toolsSelectByDomain', 'toolsClearAll', 'toolsSelectedCount', 'toolsWriteTag', 'toolsEmpty',
  'toolsHintAll', 'toolsHintPinned', 'toolsNeedOne', 'toolsCatalogFailed', 'toolsDetailAll',
  'toolsDetailPinned',
]

describe('api-token tool pin form contract', () => {
  it('mirrors tools on both api shapes and exposes the catalog read', () => {
    expect(/ApiTokenItem[\s\S]*?tools:/.test(api), 'row mirror').toBe(true)
    expect(/ApiTokenCreateRequest[\s\S]*?tools\?:/.test(api), 'create mirror').toBe(true)
    expect(/ApiTokenUpdateRequest[\s\S]*?tools\?:/.test(api), 'update mirror').toBe(true)
    expect(api, 'catalog read via bridge').toContain('/api-tokens/mcp-tool-catalog')
  })

  it('renders the two-mode radio, grouped checkboxes, three actions and the count echo', () => {
    expect(page).toContain('token-tools-mode')
    expect(page).toContain('token-tool-pin')
    expect(page).toContain('token-tools-all-visible')
    expect(page).toContain('token-tools-by-domain')
    expect(page).toContain('token-tools-clear')
    expect(page).toContain('token-tools-count')
    expect(page, 'grouped by registry domain').toContain('toolGroups')
    expect(page, 'instant search').toContain('token-tools-search')
  })

  it('blocks an empty selected-only submit and joins names for the wire', () => {
    expect(page, 'empty pin blocked before submit').toMatch(/toolsMode === 'pinned' && form\.pinnedTools\.length === 0/)
    expect(page, 'comma-joined names or null').toMatch(/tools:\s*form\.toolsMode === 'pinned' \? form\.pinnedTools\.join\(','\) : null/)
  })

  it('echoes the pinned count in the detail drawer', () => {
    expect(page).toContain('token-detail-tools')
    expect(page).toContain('token-detail-tools-count')
  })

  it('carries every pin key in both locales', () => {
    for (const key of PIN_KEYS) {
      expect((zhCN.apiToken as Record<string, unknown>)[key], `zh ${key}`).toBeTruthy()
      expect((enUS.apiToken as Record<string, unknown>)[key], `en ${key}`).toBeTruthy()
    }
  })
})
