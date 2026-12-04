/**
 * Landing focus contract (flow-guide doors → target screen).
 *
 * The chat dock's guide chips push the screen where a case transition is
 * performed and carry the case id in the query. The receiving screen must mark
 * the row that belongs to that case and reveal it, and must answer honestly
 * (cause + working door) when the row is not on screen — otherwise the door is a
 * dead end and the user re-searches by hand.
 *
 * Disk truth = source text: one shared piece owns the query key, the row marker
 * and the reveal step; both landing screens consume it instead of forking their
 * own marker.
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it, vi } from 'vitest'

import {
  LANDING_CASE_QUERY_KEY,
  LANDING_FOCUS_CLASS,
  landingRowClass,
  readLandingCaseId,
  scrollLandingRowIntoView,
} from '../../src/composables/landingRowFocus'

const SRC = join(__dirname, '../../src')
const zh = readFileSync(join(SRC, 'utils/locales/zh-CN.ts'), 'utf8')
const en = readFileSync(join(SRC, 'utils/locales/en-US.ts'), 'utf8')
const theme = readFileSync(join(SRC, 'styles/theme.scss'), 'utf8')
const caseList = readFileSync(join(SRC, 'views/case/CaseListView.vue'), 'utf8')
const executionCenter = readFileSync(join(SRC, 'views/execution/ExecutionCenterView.vue'), 'utf8')

describe('landing query reader', () => {
  it('keeps the single query key the flow-guide doors carry', () => {
    expect(LANDING_CASE_QUERY_KEY).toBe('caseId')
  })

  it('reads a plain string id', () => {
    expect(readLandingCaseId({ caseId: '4628' })).toBe('4628')
  })

  it('reads the first entry of a repeated parameter', () => {
    expect(readLandingCaseId({ caseId: ['4628', '9001'] })).toBe('4628')
  })

  it('normalises numbers and trims blanks', () => {
    expect(readLandingCaseId({ caseId: 4628 })).toBe('4628')
    expect(readLandingCaseId({ caseId: '  4628 ' })).toBe('4628')
  })

  it('answers null for absent, empty and non-object queries', () => {
    expect(readLandingCaseId(undefined)).toBeNull()
    expect(readLandingCaseId(null)).toBeNull()
    expect(readLandingCaseId({})).toBeNull()
    expect(readLandingCaseId({ caseId: '' })).toBeNull()
    expect(readLandingCaseId({ caseId: '   ' })).toBeNull()
    expect(readLandingCaseId({ caseId: null })).toBeNull()
    expect(readLandingCaseId('caseId=1' as unknown as Record<string, unknown>)).toBeNull()
  })
})

describe('row marker', () => {
  it('marks only the carried case, comparing as text', () => {
    expect(landingRowClass(4628, '4628')).toBe(LANDING_FOCUS_CLASS)
    expect(landingRowClass('4628', '4628')).toBe(LANDING_FOCUS_CLASS)
    expect(landingRowClass(4629, '4628')).toBe('')
  })

  it('marks nothing without a landing id or a row id', () => {
    expect(landingRowClass(4628, null)).toBe('')
    expect(landingRowClass(null, '4628')).toBe('')
    expect(landingRowClass(undefined, '4628')).toBe('')
  })
})

describe('reveal step', () => {
  it('scrolls the first marked row into view and counts the marks', () => {
    const scrollIntoView = vi.fn()
    const first = { scrollIntoView }
    const root = {
      querySelectorAll: (selector: string) => {
        expect(selector).toBe(`.${LANDING_FOCUS_CLASS}`)
        return [first]
      },
    } as unknown as ParentNode
    expect(scrollLandingRowIntoView(root)).toBe(1)
    expect(scrollIntoView).toHaveBeenCalledTimes(1)
  })

  it('reports zero when no row carries the mark (nothing is invented)', () => {
    const root = { querySelectorAll: () => [] } as unknown as ParentNode
    expect(scrollLandingRowIntoView(root)).toBe(0)
  })

  it('stays silent without a document (server-side / unit contexts)', () => {
    expect(scrollLandingRowIntoView(null)).toBe(0)
  })
})

describe('landing screens consume the shared piece', () => {
  it('case list marks the carried row through the shared helper', () => {
    expect(caseList).toContain("from '@/composables/landingRowFocus'")
    expect(caseList).toContain('readLandingCaseId(route.query)')
    expect(caseList).toContain('landingRowClass(row.id, landingCaseId.value)')
    expect(caseList).toContain('revealLandingRow()')
    // The honest branch offers the detail door, never a bare "not found" toast.
    expect(caseList).toContain('case.landingCaseOpenDetail')
    expect(caseList).toContain("router.push(`/cases/${id}`)")
    // No second marker implementation may grow inside the page.
    expect(caseList.includes('landing-focus-row')).toBe(false)
  })

  it('execution centre marks every run row of the carried case', () => {
    expect(executionCenter).toContain("from '@/composables/landingRowFocus'")
    expect(executionCenter).toContain('readLandingCaseId(route.query)')
    expect(executionCenter).toContain('landingRowClass(row.caseId, landingCaseId.value)')
    expect(executionCenter).toContain('revealLandingRow()')
    expect(executionCenter).toContain('exec.landingCaseOpenDetail')
    expect(executionCenter.includes('landing-focus-row')).toBe(false)
  })

  it('the marker is styled once in the theme, with fixed columns covered', () => {
    expect(theme).toContain('.el-table .landing-focus-row > td.el-table__cell')
    expect(theme).toContain('.el-table .landing-focus-row > td.el-table__cell.el-table-fixed-column--left')
  })

  it('both languages carry every landing sentence', () => {
    for (const key of ['landingCaseMissingTitle', 'landingCaseMissing', 'landingCaseOpenDetail']) {
      expect(zh).toContain(`${key}:`)
      expect(en).toContain(`${key}:`)
    }
    for (const key of ['landingCaseNoRunTitle', 'landingCaseNoRun', 'landingCaseOpenDetail']) {
      expect(zh).toContain(`${key}:`)
      expect(en).toContain(`${key}:`)
    }
  })
})
