/**
 * Capability gate — the frontend mirror of the backend authorization axes.
 *
 * Two axes exist in this product and they are NOT the same surface:
 *  - the capability axis: the `perm:*` permission keys an administrator grants
 *    on the Roles page (the same keys `/api/v1/me/permissions` returns and the
 *    backend `@RequirePermission` / `ProjectAccessGuard` check);
 *  - the project axis: the account's member role inside one project
 *    (1 = member, 2 = owner/manager).
 *
 * The backend ruling is capability-first with the project role as the in-project
 * fallback (administrator first). This module is the ONE frontend judge for that
 * rule, so a green button can never end in a 403 again: the keys below are the
 * same catalog entries `ProjectAccessGuard` accepts, pinned by
 * `tests/ui/projectCapabilityAxisContract.test.ts` against the Java catalog.
 */

/** Capability keys that authorize assigning an executor (case list single /
 * batch assign, and the execution-plan assign dialog). Mirror of
 * `ProjectAccessGuard#assignCapabilityKeys()`. */
export const CASE_ASSIGN_CAPABILITY_KEYS = ['perm:case:case-assign', 'perm:review:auto-assign'] as const

/** Capability keys that authorize a review decision (pass / need change /
 * reject, review lock, batch pass). Mirror of
 * `ProjectAccessGuard#reviewCapabilityKeys()`. */
export const CASE_REVIEW_CAPABILITY_KEYS = ['perm:review:case-review'] as const

/** The auto-assign load balancer is its own door on the backend: the endpoint
 * carries `@RequirePermission(perm:review:auto-assign)` in addition to the
 * assignment guard, so this key alone opens it (no project-role fallback —
 * holding the project owner role never satisfied the key check). */
export const AUTO_ASSIGN_CAPABILITY_KEY = 'perm:review:auto-assign' as const

/** Everything the frontend needs to answer the same question the backend asks. */
export interface CapabilitySubject {
  /** System administrator role: highest priority, needs no membership and no key. */
  isAdmin: boolean
  /** Granted permission keys of the signed-in account (may be empty while loading). */
  perms: readonly string[]
  /** Member role of the signed-in account inside the project under view (0 = not a member). */
  projectRole: number
}

/** Role value a project owner/manager carries (mirrors the backend `role >= 2`). */
export const PROJECT_ROLE_OWNER = 2

function holdsAnyKey(perms: readonly string[] | undefined, keys: readonly string[]): boolean {
  if (!perms || perms.length === 0) return false
  return keys.some((k) => perms.includes(k))
}

/** Assignment door: administrator, granted assign capability key, or project owner/manager. */
export function canAssignCase(subject: CapabilitySubject): boolean {
  if (subject.isAdmin) return true
  if (holdsAnyKey(subject.perms, CASE_ASSIGN_CAPABILITY_KEYS)) return true
  return subject.projectRole >= PROJECT_ROLE_OWNER
}

/** Review decision door: administrator, granted review capability key, or project owner/manager.
 * The row-level assignee lane (a plain member reviewing the case assigned to them) is a
 * per-row question and lives in {@link canReviewAssignedCase}. */
export function canReviewCase(subject: CapabilitySubject): boolean {
  if (subject.isAdmin) return true
  if (holdsAnyKey(subject.perms, CASE_REVIEW_CAPABILITY_KEYS)) return true
  return subject.projectRole >= PROJECT_ROLE_OWNER
}

/** Row-level review door: the project owner/manager, a capability holder, or the assigned
 * reviewer of that very case (the lane the backend `assertCanReview` keeps for member role 1). */
export function canReviewAssignedCase(
  subject: CapabilitySubject,
  assigneeId: number | null | undefined,
  userId: number | null | undefined,
): boolean {
  if (canReviewCase(subject)) return true
  if (subject.projectRole < 1) return false
  return !!assigneeId && !!userId && assigneeId === userId
}

/** Auto-assign door: administrator or the load-balancer capability key. */
export function canAutoAssignCase(subject: CapabilitySubject): boolean {
  return subject.isAdmin || holdsAnyKey(subject.perms, [AUTO_ASSIGN_CAPABILITY_KEY])
}

/** Build the subject from the auth store snapshot plus the project under view. */
export function capabilitySubject(
  auth: { isAdmin: boolean; perms: readonly string[]; projects?: readonly { projectId: number; role?: number }[] },
  projectId: number | null | undefined,
): CapabilitySubject {
  const brief = projectId ? auth.projects?.find((p) => p.projectId === projectId) : undefined
  return { isAdmin: !!auth.isAdmin, perms: auth.perms ?? [], projectRole: brief?.role ?? 0 }
}
