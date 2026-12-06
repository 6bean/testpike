import { request, type PageResult } from './request'




export interface KnowledgeDocItem {
  id: number
  
  projectId: number
  
  packId: number
  
  sourceType: string
  
  sourceRef: number | null
  title: string
  content: string
  /** ACTIVE/INACTIVE */
  status: string
  createdAt: string
  updatedAt: string
}


export const KNOWLEDGE_SOURCE_KEYS: Record<string, string> = {
  TEST_CASE: 'knowledge.srcTestCase',
  FEEDBACK: 'knowledge.srcFeedback',
  STYLE: 'knowledge.srcStyle',
  TEST_SPEC: 'knowledge.srcTestSpec',
  DDL_DICT: 'knowledge.srcDdlDict',
  PACK_KNOWLEDGE: 'knowledge.srcPack',
  TERM: 'knowledge.srcTerm',
}


export const KNOWLEDGE_STATUS_KEYS: Record<string, string> = {
  ACTIVE: 'knowledge.stActive',
  INACTIVE: 'knowledge.stInactive',
}


export interface KnowledgeOversizedSkip {
  docId: number
  title: string
  contentChars: number
}

export interface KnowledgeRebuildResult {
  repairedDocIds: number[]
  orphanDeletedDocIds: number[]
  ledgerActiveRows: number
  vectorRowsAfter: number
  /** Documents whose content, vectors and embedding signature all matched, so
   *  the run reused their vectors instead of embedding them again. */
  skippedUnchanged: number
  /** Documents whose owning project no longer exists: they were left out of
   *  this run and reported as one count instead of one warning per document. */
  orphanSkipped: number
  skippedOversized: KnowledgeOversizedSkip[]
}

/** Snapshot of one background rebuild run: RUNNING / DONE / FAILED, with the
 *  summary present only once the run reached DONE. */
export interface KnowledgeRebuildRun {
  runToken: string
  status: string
  message: string | null
  result: KnowledgeRebuildResult | null
}

/** One progress frame of a rebuild run (mirrors the shared process-event row;
 *  the row id is the replay cursor and level is the viewer's filter value). */
export interface KnowledgeRebuildEvent {
  cursor: number
  level: string
  summary: string
  detail: string | null
  landedAt: string
}

export interface KnowledgeDocQuery {
  projectId?: number | null
  sourceType?: string
  status?: string
  page?: number
  size?: number
  sortBy?: string
  sortDir?: string
}

/**
 * The optional sort pair orders through the core column whitelist (single gate). */
export function listKnowledgeDocs(q: KnowledgeDocQuery): Promise<PageResult<KnowledgeDocItem>> {
  return request<PageResult<KnowledgeDocItem>>({
    url: '/knowledge/docs',
    method: 'get',
    params: {
      projectId: q.projectId ?? undefined,
      sourceType: q.sourceType || undefined,
      status: q.status || undefined,
      page: q.page,
      size: q.size,
      sortBy: q.sortBy || undefined,
      sortDir: q.sortDir || undefined,
    },
  })
}


/** Starts a full vector rebuild as a background run. The answer arrives at
 *  once with the run token; a second start answers the run already in flight
 *  instead of doubling the embedding work. `forceAll` re-embeds every document
 *  even when its content and embedding signature are unchanged. */
export function startKnowledgeRebuild(forceAll = false): Promise<KnowledgeRebuildRun> {
  return request<KnowledgeRebuildRun>({
    url: '/knowledge/rebuild',
    method: 'post',
    params: { forceAll },
  })
}

/** Snapshot of one rebuild run (null when the token is unknown or superseded). */
export function getKnowledgeRebuildRun(runToken: string): Promise<KnowledgeRebuildRun | null> {
  return request<KnowledgeRebuildRun | null>({
    url: `/knowledge/rebuild/runs/${runToken}`,
    method: 'get',
  })
}

/** One cursor window of a rebuild run's progress frames, ascending. */
export function fetchKnowledgeRebuildEvents(
  runToken: string,
  cursor: number,
): Promise<KnowledgeRebuildEvent[]> {
  return request<KnowledgeRebuildEvent[]>({
    url: '/knowledge/rebuild/events',
    method: 'get',
    params: { runToken, cursor },
  })
}


export interface KnowledgeChunkItemDetail {
  chunkId: string
  chunkIndex: number
  content: string
  
  metadata: Record<string, unknown>
}


export interface KnowledgeDocDetail extends KnowledgeDocItem {
  
  hitCount: number
  chunks: KnowledgeChunkItemDetail[]
}


export interface KnowledgeHitItem {
  id: number
  taskId: number | null
  
  taskTitle: string | null
  scene: string
  chunkIds: string[]
  createdAt: string
}


export function getKnowledgeDoc(id: number): Promise<KnowledgeDocDetail> {
  return request<KnowledgeDocDetail>({ url: `/knowledge/docs/${id}`, method: 'get' })
}


export function listKnowledgeDocHits(id: number, limit = 20): Promise<KnowledgeHitItem[]> {
  return request<KnowledgeHitItem[]>({
    url: `/knowledge/docs/${id}/hits`,
    method: 'get',
    params: { limit },
  })
}
