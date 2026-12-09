/**
 * Single-source eligibility predicate for the case assignee / reviewer member
 * pickers: only testers and test leads may hold a case. Shared by the case
 * edit form (list dialog + detail editor) and the batch-assign dialog so the
 * role gate cannot drift between surfaces (R40).
 */
interface RoleBearer {
  roles?: string[] | null
}

export function filterAssignableMembers<T extends RoleBearer>(list: T[]): T[] {
  return list.filter((m) => (m.roles || []).includes('tester') || (m.roles || []).includes('test_lead'))
}
