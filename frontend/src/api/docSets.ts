import { request } from './request'
import type { DocumentView } from './document'

/**
 * Client mirror of the admin document-set bridge (/api/v1/ai/doc-sets/**).
 * A document set bundles several documents (docx/pdf/markdown or standalone
 * pictures) so extraction can run across them as one joint material; grouping
 * counts and set membership are server-side single sources — the page reads
 * these values, it never re-derives them from stale rows.
 */
export interface DocSetView {
  id: number
  projectId: number
  name: string
  note: string | null
  /** documents currently bundled in this set (server count, fresh per call) */
  documentCount: number
  /** member documents already settled as extracted (status 4, server count) */
  extractedCount: number
  /** member documents still running extraction (status 3, server count);
   *  a set with any row here must not launch a second run */
  extractingCount: number
  createdAt: string
  updatedAt: string
}

/** Paged set directory for one project. */
export function listDocSets(
  projectId: number,
  page = 1,
  size = 20,
): Promise<{ list: DocSetView[]; total: number }> {
  return request<{ list: DocSetView[]; total: number }>({ url: '/ai/doc-sets', method: 'get', params: { projectId, page, size } })
}

/** Create a set; the name must be unique inside the project (server refuses dupes). */
export function createDocSet(
  projectId: number,
  name: string,
  note?: string | null,
): Promise<DocSetView> {
  return request<DocSetView>({ url: '/ai/doc-sets', method: 'post', params: { projectId, name, note } })
}

/** Read one set row (the admin door re-checks visibility over its project). */
export function getDocSet(id: number): Promise<DocSetView> {
  return request<DocSetView>({ url: `/ai/doc-sets/${id}`, method: 'get' })
}

/** Rename and/or re-note a set; empty note clears it. */
export function renameDocSet(
  id: number,
  name: string,
  note?: string | null,
): Promise<DocSetView> {
  return request<DocSetView>({ url: `/ai/doc-sets/${id}`, method: 'patch', params: { name, note } })
}

/** Delete a set; bundled documents stay on disk and return to the ungrouped pool. */
export function deleteDocSet(id: number): Promise<void> {
  return request<void>({ url: `/ai/doc-sets/${id}`, method: 'delete' })
}

/** One-click bundling of the checked documents; returns the accepted count. */
export function assignDocsToSet(id: number, documentIds: number[]): Promise<{ assigned: number }> {
  return request<{ assigned: number }>({ url: `/ai/doc-sets/${id}/assign`, method: 'post', data: documentIds })
}

/** Detach the checked documents from their set (project-scoped refusal naming
 *  any row outside the declared project); returns the detached count. */
export function unassignDocsFromSet(
  projectId: number,
  documentIds: number[],
): Promise<{ unassigned: number }> {
  return request<{ unassigned: number }>({ url: '/ai/doc-sets/unassign', method: 'post', params: { projectId }, data: documentIds })
}

/** Joint extraction over the WHOLE set: the admin door validates the set,
 *  dispatches one bundled extraction on the set's main document and mirrors
 *  that row back, so the caller can open the extraction preview directly.
 *  The model hint is optional and forwarded as sent (blank = server pick). */
export function extractDocSet(id: number, modelHint?: string | null): Promise<DocumentView> {
  return request<DocumentView>({ url: `/ai/doc-sets/${id}/extract`, method: 'post', params: { modelHint } })
}
