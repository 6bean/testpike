/**
 * Plan wizard door: create must never turn into an edit fetch.
 *
 * A bare `@click="openWizard"` hands the DOM event to the first parameter, so
 * the create click used to enter the edit branch with `row.id === undefined`
 * and put GET /plans/undefined on the wire (500, wizard never opened). This
 * contract pins the closing half:
 * 1. the pure row-id picker treats an event/stale shape as "create";
 * 2. both create buttons call the handler with no arguments;
 * 3. the wizard edits through the picked id only;
 * 4. the same bare-binding mistake stays out of the AI preview button.
 */
import { describe, expect, it } from 'vitest'
import { planWizardEditId } from '@/utils/planWizardTarget'
import listRaw from '@/views/plan/PlanListView.vue?raw'
import aiRaw from '@/views/ai/AiGenerateView.vue?raw'

describe('plan wizard target', () => {
  it('treats a click event as create, never as a row', () => {
    // A real MouseEvent carries no id; a bare handler passes exactly that.
    const event = { type: 'click', target: {}, isTrusted: true }
    expect(planWizardEditId(event)).toBeNull()
    expect(planWizardEditId(null)).toBeNull()
    expect(planWizardEditId(undefined)).toBeNull()
    expect(planWizardEditId({})).toBeNull()
    expect(planWizardEditId({ id: undefined })).toBeNull()
    expect(planWizardEditId({ id: null })).toBeNull()
  })

  it('rejects ids that would still break the path', () => {
    expect(planWizardEditId({ id: 0 })).toBeNull()
    expect(planWizardEditId({ id: -3 })).toBeNull()
    expect(planWizardEditId({ id: '' })).toBeNull()
    expect(planWizardEditId({ id: 'abc' })).toBeNull()
    expect(planWizardEditId({ id: 'undefined' })).toBeNull()
    expect(planWizardEditId({ id: Number.NaN })).toBeNull()
  })

  it('keeps a real row id for the edit branch', () => {
    expect(planWizardEditId({ id: 8378 })).toBe(8378)
    expect(planWizardEditId({ id: '8378' })).toBe(8378)
  })

  it('binds both create buttons with an explicit empty call', () => {
    expect(listRaw).toContain('data-test="plan-create-btn" @click="openWizard()"')
    expect(listRaw).toContain('data-test="plan-empty-create" @click="openWizard()"')
    expect(listRaw).not.toMatch(/@click="openWizard"(?!\()/)
  })

  it('edits through the picked id, not through the raw argument', () => {
    expect(listRaw).toContain('const editId = planWizardEditId(row)')
    expect(listRaw).toMatch(/applyPlanToForm\(await getPlan\(editId\)\)/)
    expect(listRaw).not.toMatch(/getPlan\(row\.id\)/)
  })

  it('keeps the bare handler out of the AI preview button', () => {
    expect(aiRaw).toContain('@click="startScenarioPreview()"')
    expect(aiRaw).not.toMatch(/@click="startScenarioPreview"(?!\()/)
    expect(aiRaw).toContain('const batchId = resume === true &&')
  })
})
