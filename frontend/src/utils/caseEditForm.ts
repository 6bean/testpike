/**
 * Single-source model for the case edit form.
 *
 * Both case-edit surfaces (the management-list dialog and the detail page
 * inline editor) render the same full-field form through
 * components/CaseEditForm.vue and build their wire payload here, so the
 * editable field set can never drift apart a second time.
 *
 * Wire semantics follow CaseUpdateInput (core): null fields are not updated;
 * steps non-null fully replaces (empty list clears); tagIds non-null
 * overwrites; assigneeId 0 clears; automationTarget '' clears to the web
 * semantics; appautoEnvProfileId / mockSpaceId 0 clears; version carries the
 * optimistic lock.
 */
import type { CaseItem, CaseStep, CreateCasePayload, UpdateCasePayload } from '@/api/case'
import { isMobileFamilyTarget } from '@/utils/automationTarget'

/** One entry per user-editable case field; the shared form renders exactly these. */
export interface CaseEditFormModel {
  title: string
  precondition: string
  expectedResult: string
  priority: number
  confidence: number
  endType: string
  phase?: number
  automationTarget: string
  appautoEngine: string | null
  appautoEnvProfileId: number | null
  mockSpaceId: number | null
  tagIds: Array<number | string>
  assigneeId?: number
  steps: CaseStep[]
}

export function createCaseEditForm(): CaseEditFormModel {
  return {
    title: '',
    precondition: '',
    expectedResult: '',
    priority: 1,
    confidence: 2,
    endType: 'web',
    phase: undefined,
    automationTarget: 'web',
    appautoEngine: null,
    appautoEnvProfileId: null,
    mockSpaceId: null,
    tagIds: [],
    assigneeId: undefined,
    steps: [],
  }
}

/** Copy every editable field off a server row into the form. One hydration
 *  point for both surfaces: the list dialog previously skipped the automation
 *  trio here (controls visible, values never prefilled), which is exactly the
 *  class of drift this module exists to kill. */
export function hydrateCaseEditForm(form: CaseEditFormModel, src: Partial<CaseItem>): void {
  form.title = src.title ?? ''
  form.precondition = src.precondition ?? ''
  form.expectedResult = src.expectedResult ?? ''
  form.priority = src.priority ?? 1
  form.confidence = src.confidence ?? 2
  form.endType = src.endType ?? 'web'
  form.phase = src.phase ?? undefined
  form.automationTarget = src.automationTarget || 'web'
  form.appautoEngine = src.appautoEngine ?? null
  form.appautoEnvProfileId = src.appautoEnvProfileId ?? null
  form.mockSpaceId = src.mockSpaceId ?? null
  form.tagIds = (src.tags ?? []).map((tag) => tag.id)
  form.assigneeId = src.assigneeId ?? undefined
  form.steps = src.steps?.length
    ? src.steps.map((s) => ({ stepNo: s.stepNo, description: s.description, isAssert: s.isAssert ?? 0 }))
    : []
}

/** Trim blank rows away and renumber, the same normalization both save paths
 *  used before unification. */
export function normalizeCaseSteps(steps: CaseStep[]): CaseStep[] {
  return steps
    .filter((s) => s.description.trim() !== '')
    .map((s, i) => ({ stepNo: i + 1, description: s.description.trim(), isAssert: s.isAssert ?? 0 }))
}

/** Allow-create selects hand back typed strings until they are materialized
 *  as tags; only numeric ids are wire-valid. */
export function numericTagIds(tagIds: Array<number | string>): number[] {
  return tagIds.filter((v): v is number => typeof v === 'number')
}

/** Automation trio diff against the server row (shared by list and detail):
 *  untouched -> send nothing; switched to web -> explicit clear; mobile
 *  family -> explicit values ('' clears the engine, 0 clears the profile). */
export function buildAutomationTargetPayload(
  form: CaseEditFormModel,
  baseline: CaseItem | null,
): Pick<UpdateCasePayload, 'automationTarget' | 'appautoEngine' | 'appautoEnvProfileId'> {
  const server = baseline?.automationTarget || 'web'
  if (form.automationTarget === 'web') {
    return server === 'web' ? {}
      : { automationTarget: 'web', appautoEngine: undefined, appautoEnvProfileId: undefined }
  }
  if (form.automationTarget === server) {
    const engineSame = (baseline?.appautoEngine || null) === form.appautoEngine
    const profileSame = (baseline?.appautoEnvProfileId ?? null) === form.appautoEnvProfileId
    if (engineSame && profileSame) return {}
  }
  return {
    automationTarget: form.automationTarget,
    appautoEngine: form.appautoEngine || '',
    appautoEnvProfileId: form.appautoEnvProfileId ?? 0,
  }
}

/** Field-level update body for PUT /cases/{id}. baseline = the row the form
 *  was hydrated from (its version rides along as the CAS guard). Strings are
 *  sent verbatim so an emptied field actually clears instead of silently
 *  sticking; mockSpaceId keeps the untouched/unbind/rebind tri-state. */
export function buildCaseUpdatePayload(form: CaseEditFormModel, baseline: CaseItem): UpdateCasePayload {
  const assigneeChanged = (baseline.assigneeId ?? undefined) !== form.assigneeId
  const mockSpaceChanged = form.mockSpaceId !== (baseline.mockSpaceId ?? null)
  return {
    title: form.title.trim(),
    precondition: form.precondition.trim(),
    expectedResult: form.expectedResult.trim(),
    priority: form.priority,
    confidence: form.confidence,
    endType: form.endType,
    phase: form.phase,
    steps: normalizeCaseSteps(form.steps),
    tagIds: numericTagIds(form.tagIds),
    assigneeId: assigneeChanged ? form.assigneeId ?? 0 : undefined,
    ...buildAutomationTargetPayload(form, baseline),
    mockSpaceId: mockSpaceChanged ? form.mockSpaceId ?? 0 : null,
    version: baseline.version,
  }
}

/** Create body for POST /cases: no CAS version, clear-sentinels become plain
 *  omits, and the automation trio only rides along for a mobile-family
 *  target (web stays the unset default, same as the previous create chain). */
export function buildCaseCreatePayload(form: CaseEditFormModel, projectId: number): CreateCasePayload {
  const steps = normalizeCaseSteps(form.steps)
  const base: CreateCasePayload = {
    projectId,
    title: form.title.trim(),
    precondition: form.precondition.trim() || undefined,
    expectedResult: form.expectedResult.trim() || undefined,
    priority: form.priority,
    confidence: form.confidence,
    endType: form.endType,
    phase: form.phase,
    steps: steps.length ? steps : undefined,
    tagIds: numericTagIds(form.tagIds),
    assigneeId: form.assigneeId ?? undefined,
    mockSpaceId: form.mockSpaceId ?? undefined,
  }
  if (isMobileFamilyTarget(form.automationTarget)) {
    base.automationTarget = form.automationTarget
    if (form.appautoEngine) base.appautoEngine = form.appautoEngine
    if (form.appautoEnvProfileId) base.appautoEnvProfileId = form.appautoEnvProfileId
  }
  return base
}

/** Anchor-suffix → literal data-test map. Surfaces keep their historical
 *  anchor names (e2e specs pin them verbatim) while one component renders
 *  both; per-surface overrides absorb the two pre-unification spellings. */
export type CaseEditAnchors = ReturnType<typeof caseEditAnchors>

export function caseEditAnchors(prefix: string, overrides: Record<string, string> = {}): Record<string, string> {
  const suffixes = [
    'title', 'precondition', 'expected', 'priority', 'confidence', 'end-type',
    'automation-target', 'appauto-engine-item', 'appauto-profile', 'phase',
    'mock-space-item', 'steps', 'step-row', 'step-grip', 'step-desc',
    'step-insert-ref', 'add-step', 'tags', 'assignee',
  ]
  const map: Record<string, string> = {}
  for (const suffix of suffixes) {
    const key = suffix.replace(/-([a-z])/g, (_, c: string) => c.toUpperCase())
    map[key] = overrides[suffix] ?? `${prefix}-${suffix}`
  }
  return map
}
