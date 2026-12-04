/**
 * Upload read-back split, single source for both upload branches.
 *
 * The upload endpoints hand back the row as committed by the accepted write:
 * parsing is asynchronous, so a healthy file arrives at status 0 and only a
 * later read shows 1 (parsed) or 2 (failed). The reviewer-facing meaning:
 *   0 -> parsing in progress (follow it, never report a failure)
 *   1 -> landed, nothing to say
 *   2 -> real failure, the row carries the reason when the parser produced one
 */
export interface UploadedDocLike {
  name: string
  status: number
  errorMsg?: string | null
}

export interface UploadFailure {
  name: string
  /** parser reason when present; blank lets the caller apply its own copy */
  reason: string
}

export interface UploadOutcome {
  parsing: UploadedDocLike[]
  landed: UploadedDocLike[]
  failed: UploadFailure[]
}

export function classifyUploadOutcome(docs: UploadedDocLike[]): UploadOutcome {
  const outcome: UploadOutcome = { parsing: [], landed: [], failed: [] }
  for (const doc of docs) {
    if (doc.status === 2) {
      outcome.failed.push({ name: doc.name, reason: doc.errorMsg || '' })
    } else if (doc.status === 1) {
      outcome.landed.push(doc)
    } else {
      // 0 = parsing, and any unknown value is treated as not yet settled:
      // neither success nor failure may be claimed on the spot.
      outcome.parsing.push(doc)
    }
  }
  return outcome
}
