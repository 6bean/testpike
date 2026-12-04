import { request, type PageResult } from './request'




export interface ScriptRepairView {
  id: number
  projectId: number
  caseId: number
  sourceTaskId: number | null
  trialTaskId: number | null
  round: number
  proposalSummary: string | null
  outcome: number
  outcomeLabel: string
  failNote: string | null
  createdAt: string
}


export function listScriptRepairs(params: {
  caseId?: number
  projectId?: number
  page?: number
  size?: number
}): Promise<PageResult<ScriptRepairView>> {
  return request<PageResult<ScriptRepairView>>({ url: '/script-repairs', method: 'get', params })
}

/** One process step of a case's repair face (mirror of the core ledger row). */
export interface ScriptRepairEventView {
  /** Strictly increasing ledger row id (the replay cursor). */
  cursor: number
  /** Viewer filter domain: thinking / step / error / ask. */
  level: string
  summary: string
  /** Machine-readable part: question card body on ask frames, answer on the resume frame. */
  detail: string | null
  landedAt: string
}

/**
 * Question-card window of one case's repair face. Replaying the last seen
 * cursor returns the same next window, so the panel appends without duplicates.
 */
export function listRepairProcessEvents(
  caseId: number,
  cursor: number,
  limit?: number,
): Promise<ScriptRepairEventView[]> {
  const params: Record<string, number> = { cursor }
  if (limit !== undefined) params.limit = limit
  return request<ScriptRepairEventView[]>({
    url: `/script-repairs/cases/${caseId}/process-events`,
    method: 'get',
    params,
  })
}

/** Books the operator's answer to the repair question card and resumes the round. */
export function answerScriptRepair(caseId: number, answer: string): Promise<boolean> {
  return request<boolean>({
    url: '/script-repairs/answer',
    method: 'post',
    data: { caseId, answer },
  })
}
