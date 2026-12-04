/**
 * Requirement batch delete contract (frontend segment, admin bridge already landed).
 *
 * Pins, in order of risk:
 * - the api mirror posts one project-pinned request and mirrors the per-row
 *   outcome (`succeeded` + `failed[{id, reason, messageKey}]`) field for field;
 * - the batch-bar button sits AFTER the batch hand-off button in the same
 *   selection bar (R21: last position, never adjacent to a query submit) and
 *   stays visible-but-disabled without the write permission, with the person
 *   who can delete named in the tooltip (R25/R63: no dead click);
 * - a click confirms with the counted selection, a partial outcome opens the
 *   per-row reason list instead of a plain success toast, and the list re-reads
 *   with its filters and page untouched;
 * - every new screen string exists in BOTH locales, equal shape, no internal
 *   governance wording on screen (W6).
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import zhCN from '../../src/utils/locales/zh-CN'
import enUS from '../../src/utils/locales/en-US'
import { lookupLocale } from '../_localeLookup'

const root = resolve(__dirname, '../..')
const viewSrc = readFileSync(resolve(root, 'src/views/requirement/RequirementListView.vue'), 'utf8')
const apiSrc = readFileSync(resolve(root, 'src/api/requirement.ts'), 'utf8')

const NEW_KEYS = [
  'requirement.batchDelete',
  'requirement.batchDeleteNone',
  'requirement.batchDeleteTitle',
  'requirement.batchDeleteConfirm',
  'requirement.batchDeleteSuccess',
  'requirement.batchDeleteFailed',
  'requirement.batchDeleteForbidden',
  'requirement.batchDeleteReasonCol',
]

describe('requirement batch delete', () => {
  it('api mirror posts one project-pinned request and mirrors the per-row outcome', () => {
    expect(apiSrc).toMatch(/export function batchDeleteRequirements\(/)
    expect(apiSrc).toMatch(/url: '\/requirements\/batch-delete'/)
    expect(apiSrc).toMatch(/method: 'post'/)
    expect(apiSrc).toMatch(/data: \{ projectId, ids, remark \}/)
    expect(apiSrc).toMatch(/succeeded: number\[\]/)
    expect(apiSrc).toMatch(/failed: RequirementBatchDeleteFailure\[\]/)
    expect(apiSrc).toMatch(/reason\?: string \| null/)
    expect(apiSrc).toMatch(/messageKey\?: string \| null/)
  })

  it('the delete button rides the batch bar after the hand-off and never becomes a dead click', () => {
    expect(viewSrc).toMatch(/data-test="req-batch-delete"/)
    // Ordering inside the selection bar: hand-off first, delete last.
    const generateAt = viewSrc.indexOf('data-test="req-batch-generate"')
    const deleteAt = viewSrc.indexOf('data-test="req-batch-delete"')
    expect(generateAt).toBeGreaterThan(-1)
    expect(deleteAt).toBeGreaterThan(generateAt)
    // Permission gate: visible but disabled, and the tooltip names who can delete.
    expect(viewSrc).toMatch(/:disabled="!canWrite"\s*\n\s*:loading="batchDeleteLoading"/)
    expect(viewSrc).toMatch(/:content="t\('requirement\.batchDeleteForbidden'\)"/)
  })

  it('confirms with the counted selection and reports partial outcomes per row', () => {
    expect(viewSrc).toMatch(/t\('requirement\.batchDeleteConfirm', \{ n: ids\.length \}\)/)
    expect(viewSrc).toMatch(/t\('requirement\.batchDeleteTitle'\)/)
    expect(viewSrc).toMatch(/data-test="req-batch-delete-result"/)
    expect(viewSrc).toMatch(/data-test="req-batch-delete-failed-table"/)
    expect(viewSrc).toMatch(/row\.reason \|\| row\.messageKey/)
    // Success path clears the selection on both sides, then re-reads the current
    // page with its filters untouched.
    const successPath = viewSrc.slice(viewSrc.indexOf('async function onBatchDelete'))
    expect(successPath).toMatch(
      /reqSelection\.value = \[\]\s*\n\s*reqTableRef\.value\?\.clearSelection\(\)\s*\n\s*await load\(\)/,
    )
  })

  it('locale keys exist in both languages with identical shape and no governance wording', () => {
    for (const key of NEW_KEYS) {
      const zh = lookupLocale(zhCN, key)
      const en = lookupLocale(enUS, key)
      expect(zh, `zh missing ${key}`).toBeTruthy()
      expect(en, `en missing ${key}`).toBeTruthy()
      expect(String(zh)).not.toMatch(/人话|拒件|裁决|单源|棘轮|收口|出账/)
      expect(String(en)).not.toMatch(/plain[- ]language|single source|adjudicat/i)
    }
    // Placeholder names must line up across locales (vue-i18n named params).
    for (const key of ['requirement.batchDeleteConfirm', 'requirement.batchDeleteSuccess', 'requirement.batchDeleteFailed']) {
      const names = (s: unknown) => (String(s).match(/\{(\w+)\}/g) ?? []).sort().join(',')
      expect(names(lookupLocale(zhCN, key))).toBe(names(lookupLocale(enUS, key)))
    }
  })
})
