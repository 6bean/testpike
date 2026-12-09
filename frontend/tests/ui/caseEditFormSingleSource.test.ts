/**
 * Single-source guard for the case editors.
 *
 * History: the management-list dialog and the detail page carried two
 * hand-written edit forms whose field sets drifted (the dialog rendered the
 * automation controls but never sent them on edit; the detail editor had no
 * tags/assignee). Both surfaces now render components/CaseEditForm.vue and
 * build payloads through utils/caseEditForm.ts. This spec pins:
 *  1. payload semantics per core CaseUpdateInput (null = untouched),
 *  2. full hydration of all fourteen editable fields,
 *  3. the wiring contract: no view may hand-write case edit form items again,
 *     with a synthetic leak as the negative control (detector must fire).
 */
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  buildCaseCreatePayload,
  buildCaseUpdatePayload,
  caseEditAnchors,
  createCaseEditForm,
  hydrateCaseEditForm,
} from '@/utils/caseEditForm'

const ROOT = resolve(__dirname, '../..')

function rowFixture(over: Record<string, unknown> = {}) {
  return {
    id: 7, caseNo: 'TC-007', projectId: 1, title: 'old-title', precondition: 'old-pre',
    expectedResult: 'old-expected', priority: 1, confidence: 2, endType: 'mobile',
    status: 1, phase: 2, tags: [{ id: 11, name: 'smoke' }], assigneeId: 42,
    automationTarget: 'app', appautoEngine: 'APPIUM', appautoEnvProfileId: 9,
    mockSpaceId: 5, version: 3, steps: [{ stepNo: 1, description: 'old-step', isAssert: 0 }],
    ...over,
  } as never
}

function formFromRow(over: Record<string, unknown> = {}) {
  const form = createCaseEditForm()
  hydrateCaseEditForm(form, rowFixture(over))
  return form
}

describe('hydrateCaseEditForm — fourteen fields, none skipped', () => {
  it('copies every editable field off the server row', () => {
    const form = formFromRow()
    expect(form.title).toBe('old-title')
    expect(form.precondition).toBe('old-pre')
    expect(form.expectedResult).toBe('old-expected')
    expect(form.priority).toBe(1)
    expect(form.confidence).toBe(2)
    expect(form.endType).toBe('mobile')
    expect(form.phase).toBe(2)
    expect(form.automationTarget).toBe('app')
    expect(form.appautoEngine).toBe('APPIUM')
    expect(form.appautoEnvProfileId).toBe(9)
    expect(form.mockSpaceId).toBe(5)
    expect(form.tagIds).toEqual([11])
    expect(form.assigneeId).toBe(42)
    expect(form.steps).toEqual([{ stepNo: 1, description: 'old-step', isAssert: 0 }])
  })

  it('defaults a null automation target to the web semantics', () => {
    expect(formFromRow({ automationTarget: null }).automationTarget).toBe('web')
  })
})

describe('buildCaseUpdatePayload — field-level semantics (null = untouched)', () => {
  it('untouched form sends no automation/mock/assignee deltas', () => {
    const baseline = rowFixture()
    const payload = buildCaseUpdatePayload(formFromRow(), baseline as never)
    expect(payload.automationTarget).toBeUndefined()
    expect(payload.appautoEngine).toBeUndefined()
    expect(payload.appautoEnvProfileId).toBeUndefined()
    expect(payload.mockSpaceId).toBeNull()
    expect(payload.assigneeId).toBeUndefined()
    expect(payload.version).toBe(3)
  })

  it('automation trio: switching target sends explicit values', () => {
    const baseline = rowFixture()
    const payload = buildCaseUpdatePayload(formFromRow({ automationTarget: 'mp' }), baseline as never)
    expect(payload.automationTarget).toBe('mp')
    expect(payload.appautoEngine).toBe('APPIUM')
    expect(payload.appautoEnvProfileId).toBe(9)
  })

  it('automation trio: switching back to web clears the slot', () => {
    const baseline = rowFixture()
    const payload = buildCaseUpdatePayload(formFromRow({ automationTarget: 'web' }), baseline as never)
    expect(payload.automationTarget).toBe('web')
    expect(payload.appautoEnvProfileId).toBeUndefined()
  })

  it('the regression this unification fixes: a dialog save persists target/engine/profile', () => {
    // Old dialog bug: keys were visible in the UI but the edit payload dropped
    // them entirely. The builder must carry a user-changed engine now.
    const baseline = rowFixture()
    const payload = buildCaseUpdatePayload(formFromRow({ appautoEngine: 'MOBILEWRIGHT' }), baseline as never)
    expect(payload.appautoEngine).toBe('MOBILEWRIGHT')
  })

  it('mock binding tri-state: untouched null / unbind 0 / rebind id', () => {
    const baseline = rowFixture()
    expect(buildCaseUpdatePayload(formFromRow(), baseline as never).mockSpaceId).toBeNull()
    expect(buildCaseUpdatePayload(formFromRow({ mockSpaceId: null }), baseline as never).mockSpaceId).toBe(0)
    expect(buildCaseUpdatePayload(formFromRow({ mockSpaceId: 6 }), baseline as never).mockSpaceId).toBe(6)
  })

  it('assignee: changed sends value or 0-clear sentinel; untouched sends nothing', () => {
    const baseline = rowFixture()
    expect(buildCaseUpdatePayload(formFromRow({ assigneeId: undefined }), baseline as never).assigneeId).toBe(0)
    expect(buildCaseUpdatePayload(formFromRow({ assigneeId: 43 }), baseline as never).assigneeId).toBe(43)
  })

  it('steps are always re-sent normalized; an emptied editor clears them', () => {
    const baseline = rowFixture()
    const payload = buildCaseUpdatePayload(formFromRow({ steps: [{ stepNo: 1, description: '  ', isAssert: 0 }] }), baseline as never)
    expect(payload.steps).toEqual([])
    const kept = buildCaseUpdatePayload(formFromRow({
      steps: [{ stepNo: 1, description: ' click A ', isAssert: 1 }, { stepNo: 2, description: '', isAssert: 0 }],
    }), baseline as never)
    expect(kept.steps).toEqual([{ stepNo: 1, description: 'click A', isAssert: 1 }])
  })

  it('tag allow-create leftovers (typed strings) never reach the wire', () => {
    const baseline = rowFixture()
    const payload = buildCaseUpdatePayload(formFromRow({ tagIds: [11, 'new-tag'] }), baseline as never)
    expect(payload.tagIds).toEqual([11])
  })

  it('emptied strings clear instead of sticking', () => {
    const baseline = rowFixture()
    const payload = buildCaseUpdatePayload(formFromRow({ precondition: '' }), baseline as never)
    expect(payload.precondition).toBe('')
  })
})

describe('buildCaseCreatePayload — create semantics', () => {
  it('web target omits the automation trio', () => {
    const payload = buildCaseCreatePayload(formFromRow({ automationTarget: 'web' }), 1)
    expect(payload.automationTarget).toBeUndefined()
    expect(payload.appautoEngine).toBeUndefined()
    expect(payload.projectId).toBe(1)
  })

  it('mobile-family target rides along with engine and profile', () => {
    const payload = buildCaseCreatePayload(formFromRow({ automationTarget: 'harmony', appautoEngine: 'HMNEXTAUTO' }), 1)
    expect(payload.automationTarget).toBe('harmony')
    expect(payload.appautoEngine).toBe('HMNEXTAUTO')
    expect(payload.appautoEnvProfileId).toBe(9)
  })
})

describe('anchors keep the historical spellings both e2e suites pin', () => {
  it('detail surface keeps every legacy anchor', () => {
    const detail = caseEditAnchors('detail-edit')
    expect(detail.title).toBe('detail-edit-title')
    expect(detail.mockSpaceItem).toBe('detail-edit-mock-space-item')
    expect(detail.stepInsertRef).toBe('detail-edit-step-insert-ref')
    expect(detail.addStep).toBe('detail-edit-add-step')
  })

  it('list surface keeps its legacy anchors including the two odd spellings', () => {
    const list = caseEditAnchors('case-create', {
      'appauto-profile': 'case-create-env-profile',
      'add-step': 'case-add-step',
    })
    expect(list.title).toBe('case-create-title')
    expect(list.automationTarget).toBe('case-create-automation-target')
    expect(list.phase).toBe('case-create-phase')
    expect(list.assignee).toBe('case-create-assignee')
    expect(list.appautoProfile).toBe('case-create-env-profile')
    expect(list.addStep).toBe('case-add-step')
  })
})

describe('single-source wiring — neither view may hand-write the form again', () => {
  // Negative control: the detector fires on a synthetic leak, proving it is
  // not an idle wheel (iron rule: exclusion branches need hit fixtures).
  const LEAK_FIXTURE = `<el-form-item :label="t('case.title')"><el-input v-model="x.title" /></el-form-item>`

  function leakedFormItems(source: string): string[] {
    const out: string[] = []
    for (const field of ['case.title', 'case.expectedResult', 'case.steps', 'case.mockSpaceLabel', 'case.assignFormLabel']) {
      const re = new RegExp(`<el-form-item[^>]*:label="t\\('${field.replace('.', '\\.')}'\\)`)
      if (re.test(source)) out.push(field)
    }
    return out
  }

  it('detector fires on a synthetic hand-written form', () => {
    expect(leakedFormItems(LEAK_FIXTURE)).toEqual(['case.title'])
  })

  it('CaseListView renders only the shared editor', () => {
    const view = readFileSync(resolve(ROOT, 'src/views/case/CaseListView.vue'), 'utf-8')
    expect(view).toContain('<CaseEditForm')
    expect(leakedFormItems(view)).toEqual([])
  })

  it('CaseDetailView renders only the shared editor', () => {
    const view = readFileSync(resolve(ROOT, 'src/views/case/CaseDetailView.vue'), 'utf-8')
    expect(view).toContain('<CaseEditForm')
    expect(leakedFormItems(view)).toEqual([])
  })

  it('both surfaces feed the same fourteen-key model', () => {
    expect(Object.keys(createCaseEditForm()).sort()).toEqual([
      'appautoEngine', 'appautoEnvProfileId', 'assigneeId', 'automationTarget', 'confidence',
      'endType', 'expectedResult', 'mockSpaceId', 'phase', 'precondition', 'priority',
      'steps', 'tagIds', 'title',
    ].sort())
  })
})
