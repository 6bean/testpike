/**
 * Plan edit door.
 *
 * The plan api layer mirrored get + update for plans, and the backend allows
 * updating draft plans only (published plans lock scope/people/criteria), but
 * the list page could only create, publish, generate batches and delete — an
 * existing draft plan could not be renamed or re-scoped without deleting it.
 * This contract pins the closing half:
 * 1. the list wizard consumes the get and update doors of the plan api layer;
 * 2. a row edit action opens the wizard with the row id, disabled outside draft;
 * 3. edit mode saves through the update endpoint (create path stays intact);
 * 4. the detail page routes draft plans back to the list wizard pre-filled;
 * 5. both locale files ship the key family (dual-track, no hard-coded Chinese).
 */
import { describe, expect, it } from 'vitest'
import apiRaw from '@/api/plan.ts?raw'
import listRaw from '@/views/plan/PlanListView.vue?raw'
import detailRaw from '@/views/plan/PlanDetailView.vue?raw'
import zhRaw from '@/utils/locales/zh-CN.ts?raw'
import enRaw from '@/utils/locales/en-US.ts?raw'

describe('plan edit door', () => {
  it('keeps the get and update doors in the plan api layer', () => {
    expect(apiRaw).toMatch(/export function getPlan\(id: number\)/)
    expect(apiRaw).toMatch(/export function updatePlan\(id: number, payload: PlanCreatePayload\)/)
    expect(apiRaw).toContain('`/plans/${id}`')
  })

  it('consumes both doors from the list wizard', () => {
    expect(listRaw).toContain('getPlan,')
    expect(listRaw).toContain('updatePlan,')
    expect(listRaw).toMatch(/applyPlanToForm\(await getPlan\(editId\)\)/)
  })

  it('offers a row edit action limited to draft plans', () => {
    expect(listRaw).toMatch(/key: "edit", label: t\("plan\.edit"\), disabled: row\.status !== 1/)
    expect(listRaw).toMatch(/key === "edit"\) void openWizard\(row\)/)
  })

  it('saves edit mode through the update door and keeps the create path', () => {
    expect(listRaw).toMatch(/if \(editingId\.value !== null\) \{[\s\S]{0,200}updatePlan\(editingId\.value, form\)/)
    expect(listRaw).toContain('createPlan(form)')
  })

  it('routes draft plans from the detail page to the pre-filled list wizard', () => {
    expect(detailRaw).toContain('data-test="plan-detail-edit"')
    expect(detailRaw).toMatch(/query: \{ edit: String\(planId\) \}/)
    expect(listRaw).toMatch(/const raw = route\.query\.edit/)
  })

  it('ships the key family in both locale files', () => {
    for (const key of ['editTitle:', 'confirmSave:', 'updateOk:', 'saveFail:', 'editNeedsProject:', "    edit: '"]) {
      expect(zhRaw).toContain(key)
      expect(enRaw).toContain(key)
    }
  })
})
