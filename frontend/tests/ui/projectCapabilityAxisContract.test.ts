/**
 * Contract test: the frontend capability judge and the backend guard answer the
 * SAME authorization question for "assign executor" and "review / pass selected".
 *
 * The reported defect had two faces: the backend refused a granted account
 * (403) while the frontend showed a live button. Both faces came from one root
 * cause — the two authorization axes (granted `perm:*` keys vs. the project
 * member role) were judged differently on each side. This suite pins the fix:
 *
 *  1. every key the frontend judge accepts exists in the backend single source
 *     (`common/.../rbac/PermissionCatalog.java`), so a grant can never name a
 *     key the frontend does not know (and vice versa);
 *  2. the truth table of the judge is the ruling: capability key → allowed,
 *     project owner/manager role → allowed, neither → refused, admin first;
 *  3. both page surfaces bind their button availability to that judge instead of
 *     a page-local comparison.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import {
  AUTO_ASSIGN_CAPABILITY_KEY,
  CASE_ASSIGN_CAPABILITY_KEYS,
  CASE_REVIEW_CAPABILITY_KEYS,
  PROJECT_ROLE_OWNER,
  canAssignCase,
  canAutoAssignCase,
  canReviewAssignedCase,
  canReviewCase,
  capabilitySubject,
  type CapabilitySubject,
} from '@/utils/capabilityGate'

const REPO = new URL('../../../', import.meta.url)
const CATALOG_SRC = readFileSync(
  new URL('common/src/main/java/com/sixbean/testpike/common/rbac/PermissionCatalog.java', REPO),
  'utf8',
)
const GUARD_SRC = readFileSync(
  new URL(
    'admin/src/main/java/com/sixbean/testpike/admin/project/app/component/ProjectAccessGuard.java',
    REPO,
  ),
  'utf8',
)
const PLAN_DETAIL_VIEW = readFileSync(new URL('frontend/src/views/plan/PlanDetailView.vue', REPO), 'utf8')
const REVIEW_VIEW = readFileSync(new URL('frontend/src/views/review/ReviewWorkbenchView.vue', REPO), 'utf8')

/** Neutral subject: signed in, no granted keys, not a project member. */
function subject(overrides: Partial<CapabilitySubject> = {}): CapabilitySubject {
  return { isAdmin: false, perms: [], projectRole: 0, ...overrides }
}

describe('capability axis single source (frontend ⇄ backend catalog)', () => {
  it('every frontend capability key is a registered catalog entry', () => {
    const keys = [...CASE_ASSIGN_CAPABILITY_KEYS, ...CASE_REVIEW_CAPABILITY_KEYS, AUTO_ASSIGN_CAPABILITY_KEY]
    expect(keys.length).toBeGreaterThan(0)
    for (const key of keys) {
      expect(CATALOG_SRC).toContain(`"${key}"`)
    }
  })

  it('the guard consumes the same capability keys from the catalog, never ad-hoc literals', () => {
    expect(GUARD_SRC).toContain('PermissionCatalog.CASE_ASSIGN.key()')
    expect(GUARD_SRC).toContain('PermissionCatalog.CASE_REVIEW.key()')
    // The capability sets are read from the enum: no perm: literal may appear in the guard.
    expect(GUARD_SRC).not.toMatch(/"perm:[a-z]/)
  })

  it('the assign and review doors both ask the capability axis before the project role', () => {
    const assign = GUARD_SRC.slice(GUARD_SRC.indexOf('assertCanAssignCase'), GUARD_SRC.indexOf('assertCanWriteRequirement'))
    expect(assign).toContain('holdsAnyCapability')
    const review = GUARD_SRC.slice(GUARD_SRC.indexOf('assertCanReview'), GUARD_SRC.indexOf('assertCanBackfillDefectStatus'))
    expect(review).toContain('holdsAnyCapability')
    expect(review).toContain('memberRole')
  })
})

describe('assign door truth table', () => {
  it('refuses when neither the capability key nor the project role is granted', () => {
    expect(canAssignCase(subject())).toBe(false)
  })

  it('allows when only the assign capability key is granted', () => {
    expect(canAssignCase(subject({ perms: ['perm:case:case-assign'] }))).toBe(true)
  })

  it('allows when only the auto-assign capability key is granted', () => {
    expect(canAssignCase(subject({ perms: [AUTO_ASSIGN_CAPABILITY_KEY] }))).toBe(true)
  })

  it('allows when only the project owner/manager role is granted', () => {
    expect(canAssignCase(subject({ projectRole: PROJECT_ROLE_OWNER }))).toBe(true)
  })

  it('refuses a plain project member without the key (same answer as the backend guard)', () => {
    expect(canAssignCase(subject({ projectRole: 1 }))).toBe(false)
  })

  it('allows the system administrator without key or membership', () => {
    expect(canAssignCase(subject({ isAdmin: true }))).toBe(true)
  })

  it('auto-assign needs its own key: the project role alone does not open that door', () => {
    expect(canAutoAssignCase(subject({ projectRole: PROJECT_ROLE_OWNER }))).toBe(false)
    expect(canAutoAssignCase(subject({ perms: [AUTO_ASSIGN_CAPABILITY_KEY] }))).toBe(true)
    expect(canAutoAssignCase(subject({ isAdmin: true }))).toBe(true)
  })
})

describe('review door truth table', () => {
  it('refuses when neither the capability key nor the project role is granted', () => {
    expect(canReviewCase(subject())).toBe(false)
  })

  it('allows when only the review capability key is granted', () => {
    expect(canReviewCase(subject({ perms: ['perm:review:case-review'] }))).toBe(true)
  })

  it('allows when only the project owner/manager role is granted', () => {
    expect(canReviewCase(subject({ projectRole: PROJECT_ROLE_OWNER }))).toBe(true)
  })

  it('allows the system administrator without key or membership', () => {
    expect(canReviewCase(subject({ isAdmin: true }))).toBe(true)
  })

  it('keeps the assigned-reviewer lane for a plain member on their own case', () => {
    const member = subject({ projectRole: 1 })
    expect(canReviewAssignedCase(member, 501, 501)).toBe(true)
    expect(canReviewAssignedCase(member, 502, 501)).toBe(false)
    expect(canReviewAssignedCase(subject({ projectRole: 0 }), 501, 501)).toBe(false)
  })
})

describe('capabilitySubject reads the login snapshot', () => {
  it('picks the project role of the project under view, 0 when not a member', () => {
    const auth = {
      isAdmin: false,
      perms: ['perm:case:case-assign'],
      projects: [
        { projectId: 7, role: 2 },
        { projectId: 9, role: 1 },
      ],
    }
    expect(capabilitySubject(auth, 7).projectRole).toBe(PROJECT_ROLE_OWNER)
    expect(capabilitySubject(auth, 9).projectRole).toBe(1)
    expect(capabilitySubject(auth, 99).projectRole).toBe(0)
    expect(capabilitySubject(auth, null).projectRole).toBe(0)
  })

  it('carries the granted keys verbatim so the judge sees the same list as /me/permissions', () => {
    const auth = { isAdmin: false, perms: ['perm:review:case-review'], projects: [] }
    expect(capabilitySubject(auth, 7).perms).toEqual(['perm:review:case-review'])
    expect(canReviewCase(capabilitySubject(auth, 7))).toBe(true)
  })
})

describe('page surfaces bind their buttons to the shared judge', () => {
  it('plan detail disables "assign executor" through the shared judge', () => {
    expect(PLAN_DETAIL_VIEW).toContain("from '@/utils/capabilityGate'")
    const block = PLAN_DETAIL_VIEW.slice(
      PLAN_DETAIL_VIEW.indexOf('plan-detail-assign') - 400,
      PLAN_DETAIL_VIEW.indexOf('plan-detail-assign') + 400,
    )
    expect(block).toContain(':disabled="!canAssign"')
    expect(PLAN_DETAIL_VIEW).toContain('canAssignCase(capabilitySubject(')
  })

  it('review workbench gates "pass selected" and auto-assign on the shared judge', () => {
    expect(REVIEW_VIEW).toContain("from '@/utils/capabilityGate'")
    const batch = REVIEW_VIEW.slice(
      REVIEW_VIEW.indexOf('review-batch-pass') - 400,
      REVIEW_VIEW.indexOf('review-batch-pass') + 400,
    )
    expect(batch).toContain(':disabled="batchPassTargets.length === 0 || !canReview"')
    expect(REVIEW_VIEW).toContain('canReviewCase(capability.value)')
    expect(REVIEW_VIEW).toContain('canAutoAssignCase(capability.value)')
  })

  it('no page keeps the page-local role-only comparison that caused the live-button 403', () => {
    expect(REVIEW_VIEW).not.toContain('p?.role === 2')
  })
})
