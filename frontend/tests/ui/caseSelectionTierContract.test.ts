/**
 * Case-selection surfaces must ride one shared remote-search piece.
 *
 * The SE ruling (three search rules) puts large option sources on the
 * server-search tier: a selector that preloads one capped page silently hides
 * every case past that page, so a project at the worst-case scale cannot reach
 * its later cases. This contract pins the shared piece and its two consumers:
 * - the shared piece keeps the remote hook and the load-more footer, so the
 *   tier cannot regress to a silent single page;
 * - the application screens (step healing, AI samples) render the shared piece
 *   with their own data-test hooks instead of rebuilding a capped el-select;
 * - the matrix report narrows to app-target cases, and that narrowing rides the
 *   shared piece's automation-target passthrough (server-side filter) instead of
 *   a one-page preload that would hide every app case past the first page.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const root = new URL('../../src/', import.meta.url)
const read = (p: string): string => readFileSync(new URL(p, root), 'utf8')

const shared = read('components/CaseSelect.vue')
const consumers = [
  ['views/appauto/StepHealingView.vue', 'step-healing-case-select'],
  ['views/appauto/AiSampleBoardView.vue', 'ai-samples-case-select'],
  ['views/appauto/MatrixReportView.vue', 'matrix-report-case-select'],
  ['views/defect/DefectListView.vue', 'defect-form-case'],
  ['views/plan/PlanDetailView.vue', 'deviation-case'],
] as const

describe('case selection tier contract', () => {
  it('shared piece keeps server search, on-demand paging and the target passthrough', () => {
    expect(shared).toMatch(/^\s*remote$/m)
    expect(shared).toMatch(/:remote-method="onRemote"/)
    expect(shared).toMatch(/@click="loadMore"/)
    expect(shared).toMatch(/hasMore/)
    // The automation-target narrowing must ride the server query, not a client-side filter.
    expect(shared).toMatch(/automationTarget\?: string/)
    expect(shared).toMatch(/automationTarget: props\.automationTarget/)
  })

  it.each(consumers)('%s renders the shared piece', (file, testId) => {
    const src = read(file)
    expect(src).toMatch(/import CaseSelect from '@\/components\/CaseSelect\.vue'/)
    expect(src).toContain(`data-test="${testId}"`)
    expect(src).toMatch(/<CaseSelect/)
  })

  it.each(consumers)('%s no longer preloads a fixed case page', (file) => {
    const src = read(file)
    expect(src).not.toMatch(/listCases\(/)
    expect(src).not.toMatch(/caseOptions/)
    expect(src).not.toMatch(/casesLoading/)
  })

  it('the matrix report narrows app-target cases through the shared piece', () => {
    const matrix = read('views/appauto/MatrixReportView.vue')
    // Registered narrowing: only application-target cases can have a device
    // matrix, so the filter belongs server-side; a capped single page here would
    // hide every later app case of a large project.
    expect(matrix).toMatch(/automation-target="app"/)
  })
})
