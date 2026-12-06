<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown, ArrowRight, Search } from '@element-plus/icons-vue'
import AssertionBuilder from '@/components/AssertionBuilder.vue'
import OrchestrationBuilder from '@/views/apitest/OrchestrationBuilder.vue'
import AuthFormEditor from '@/views/apitest/AuthFormEditor.vue'
import EmptyState from '@/components/EmptyState.vue'
import ProjectOwnerEcho from '@/components/ProjectOwnerEcho.vue'
import SpecImportWizard from '@/views/apitest/SpecImportWizard.vue'
import SpecSubscriptionPanel from '@/views/apitest/SpecSubscriptionPanel.vue'
import MockStubDirectWizard from '@/components/mock/MockStubDirectWizard.vue'
import RunSetLaunchDialog from '@/views/apitest/RunSetLaunchDialog.vue'
import RunSetDetailDrawer from '@/views/apitest/RunSetDetailDrawer.vue'
import ApiExchangePanel from '@/views/apitest/ApiExchangePanel.vue'
import ApiResultPane from '@/views/apitest/ApiResultPane.vue'
import RequestReorderPanel from '@/views/apitest/RequestReorderPanel.vue'
import ReferencePicker from '@/components/ReferencePicker.vue'
import type { ReferenceSource } from '@/utils/referenceForms'
import { bizErrorMsg } from '@/utils/bizError'
import { applyApiTestDeepLink, parseApiTestDeepLink, type ApiTestQuery, type ApiTestTab } from '@/utils/apiTestDeepLink'
import { loopSummary, preconditionSummary } from '@/utils/orchestrationSummary'
import { HTTP_METHODS, TRANSPORT_PROTOCOLS } from '@/utils/assertionForm'
import { useAuthStore } from '@/stores/auth'
import { useProjectPageContext } from '@/composables/useProjectPageContext'
import { useObjectSync } from '@/composables/useObjectSync'
import { hasQueryScope, lensEmptyCopy, listProjectScope, programIdParam, watchProgramLens } from '@/composables/useProgramLens'
import { FLOW_DEMO_PROJECT_CODE, FLOW_DEMO_COLLECTION_NAME } from '@/config/journeys'
import { useWindowedList } from '@/composables/useWindowedList'
import { useActionHotkeys } from '@/composables/useActionHotkeys'
import {
  clearDraft,
  draftDiffers,
  draftKeyFor,
  emptyDraftFields,
  readDraft,
  useApiTestDraft,
  type ApiTestDraftFields,
  type StoredDraft,
} from '@/composables/useApiTestDraft'
import { useRunHistoryCompare } from '@/composables/useRunHistoryCompare'
import { buildCollectionRailRows, toggleCollapsedCollection } from '@/utils/collectionRailTree'
import {
  RAIL_DEFAULT_WIDTH,
  clampRailWidth,
  readRailWidth,
  writeRailWidth,
  RESULT_PANEL_DEFAULT_PCT,
  clampResultPanelPct,
  readResultPanelPct,
  writeResultPanelPct,
} from '@/composables/useRailWidthPrefs'
import {
  createCollection,
  createDraftRun,
  createRequest,
  createRun,
  createStepAlias,
  deleteCollection,
  deleteRequest,
  getEffectivePreview,
  getRequest,
  getRun,
  getRunExchange,
  listCollections,
  listRunsByRequest,
  rejudgeRun,
  listRequests,
  listStepAliases,
  promoteFlow,
  promoteRequest,
  renameCollection,
  reorderRequests,
  updateRequest,
  updateStepAlias,
  previewRunSet,
  previewDraftRun,
  createClosureRunSet,
  getRunSetClosure,
  type ApiCollectionItem,
  type ApiRequestItem,
  type ApiRunExchange,
  type ApiRunItem,
  type EffectivePreviewItem,
  type RunSetPreviewStep,
  type RunSetClosureView,
  type StepAliasItem,
} from '@/api/apiTest'
import { stepAliasRetargetPlan, type PoolRowShape, type StepAliasRetarget } from '@/utils/stepAliasRetarget'
import { runToneOf, setToneOf, useApiRunBrief, type RunTone } from '@/composables/useApiRunBrief'
import { getProjectEnvs } from '@/api/project'
import { listApiSpecs } from '@/api/apiSpec'
import { pageInventoryEndpoints, type InventoryEndpointItem } from '@/api/apiInventory'
import {
  collectionRowOf,
  filterInterfaceRows,
  mergeInterfaceRows,
  type InterfaceEndpointRow,
  type InterfaceTableRow,
} from '@/utils/apiInterfaceMerge'
import { RUN_POLL_BUDGET_MS, RUN_POLL_INTERVAL_MS, apiRunInFlight, apiRunStatusMeta } from '@/utils/apiRunStatus'
import { closureRunGate } from '@/utils/apiClosureRun'

/**
 * API test workbench (02 §/api/v1/apitest collection+request contract mirror).
 *
 * information-architecture rebuild: the old three-nested-dropdown maze
 * (project -> collection -> request) plus a flat dump of 10+ toolbar buttons
 * is replaced by the Postman/Apifox mental model —
 * left rail = two visible lists (collection cards / request rows of the
 * selected collection), each with its own instant search;
 * right area = the selected request workspace (editor + save, request-level
 * actions live in its header);
 * project-level doors (spec import / subscription / mock bridge) fold into
 * one "data source" dropdown above the rail.
 * Project comes from the global header context (useProjectPageContext —
 * single source, no page-level selector). Value-domain authority stays
 * core-side (SSRF absolute-URL refusal / WS2 assertion-group validation);
 * the page only pre-gates for UX. Errors surface via bizErrorMsg (the
 * interceptor already toasts; catch blocks keep the fallback honest).
 */

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const { projectId, syncToContext, followTick } = useProjectPageContext()

/**
 * case 1: a deep-linked ?projectId that left the visible domain
 * (row deleted / not a member) must be named in plain words instead of
 * silently rendering a create-inducement empty state on top of it.
 * Visibility authority = the /users/me snapshot in the auth store — the
 * same visible-domain source the header prunes against (no second ruling
 * here; server-side enforcement stays ProjectAccessGuard). An unhydrated
 * snapshot (projects empty) never accuses a link: useProjectPageContext
 * already fires one loadMe refresh, and a still-missing id lands here.
 */
const projectInvalid = computed(
  () =>
    projectId.value !== null &&
    auth.projects.length > 0 &&
    !auth.projects.some((p) => p.projectId === projectId.value),
)

/** Doors that need a real project (create entry / data-source menu):
 *  closed both when nothing is picked and when the picked project is gone. */
const projectMissing = computed(() => projectId.value === null || projectInvalid.value)

const collections = ref<ApiCollectionItem[]>([])
const collectionId = ref<number | null>(null)
const requests = ref<ApiRequestItem[]>([])
const requestId = ref<number | null>(null)

/** Collection-pick filter: the rail list is a fully-loaded in-memory set,
 *  so substring filtering client-side is honest (unlike a paged server table). */
const collectionKeyword = ref('')

// Empty-state copy : rail collections follow the header lens;
// the resolver names the segment and the way out, legacy stays verbatim.
const railEmptyCopy = computed(() => lensEmptyCopy({
  translate: t,
  titleKey: 'apitest.lensEmptyTitle',
  emptyKey: collectionKeyword.value.trim() ? 'apitest.collectionNoMatch' : 'apitest.collectionEmpty',
  filtered: collectionKeyword.value.trim() !== '',
}))
/** Folded sub-collection parents (rail-level preference, session only). */
const collapsedCollections = ref<Set<number>>(new Set())

/**
 * Rail rows: the two-level tree flattened into ONE windowed row source
 * (parents + their sub-collections), keyword-filtered with the parent kept as
 * context when only a child matches. Single source of row shape — the rail
 * never re-derives nesting inline.
 */
const railRows = computed(() =>
  buildCollectionRailRows(collections.value, collectionKeyword.value, collapsedCollections.value),
)

const collectionListEl = ref<HTMLElement | null>(null)
const railWindow = useWindowedList(railRows, {
  scroller: () => collectionListEl.value,
  rowPitch: 40,
  buffer: 4,
})
const railVisible = railWindow.visible
const railPadTop = railWindow.padTop
const railPadBottom = railWindow.padBottom

function onCollectionListScroll(): void {
  railWindow.measurePitch()
  railWindow.sync()
}

watch(railRows, () => {
  railWindow.resetWindow()
  railWindow.sync()
})

function toggleCollectionFold(row: { collection: ApiCollectionItem; hasChildren: boolean }): void {
  if (!row.hasChildren) return
  collapsedCollections.value = toggleCollapsedCollection(collapsedCollections.value, row.collection.id)
}

/** Request-pick filter (inventory badge deep link lands ?keyword=<path>):
 *  same in-memory honesty; the box stays editable so users can widen the cut
 *  again — SE rule 2: an active filter is always visible in its own control. */
const requestKeyword = ref(
  typeof route.query.keyword === 'string' ? route.query.keyword : '',
)
// Request-list empty title follows the header lens (MP4-d, same resolver).
const requestEmptyTitle = computed(() =>
  lensEmptyCopy({
    translate: t,
    titleKey: 'apitest.lensEmptyTitle',
    emptyKey: requestKeyword.value.trim() ? 'apitest.requestNoMatch' : 'apitest.requestEmpty',
    filtered: requestKeyword.value.trim() !== '',
  }).title,
)
/**
 * Interface-source lens: "this collection" shows the stored request rows as
 * they are; "all interfaces" takes the contract endpoints of the project's
 * anchored spec as the spine and folds this collection's requests in by the
 * server-written contract key (utils/apiInterfaceMerge). Endpoint rows nobody
 * has a request for stay visible and open the normal create form pre-filled —
 * one create channel only (the workspace form), never a second dialog.
 */
const interfaceSource = ref<'collection' | 'all'>('collection')
const INTERFACE_ENDPOINT_PAGE_SIZE = 100
const endpointRows = ref<InterfaceEndpointRow[]>([])
const endpointTotal = ref(0)
const endpointPageNo = ref(0)
const endpointLoading = ref(false)
const endpointSpecName = ref('')
const endpointError = ref('')

function toEndpointRow(endpoint: InventoryEndpointItem): InterfaceEndpointRow {
  return {
    endpointKey: endpoint.endpointKey,
    method: endpoint.method,
    path: endpoint.path,
    title: endpoint.title,
    deprecated: endpoint.deprecated,
    requestsCreated: endpoint.requestsCreated,
  }
}

/**
 * The table rows follow one shape in both lenses. Collection mode carries the
 * user-maintained order untouched; merge mode keeps that order for matched
 * requests and appends the remaining endpoints in key order.
 */
const interfaceRows = computed<InterfaceTableRow[]>(() => {
  if (interfaceSource.value === 'collection') {
    return requests.value.map((r) =>
      collectionRowOf({
        id: r.id,
        name: r.name,
        method: r.method,
        urlPath: r.urlPath,
        contractEndpointKey: r.contractEndpointKey,
      }),
    )
  }
  return mergeInterfaceRows(
    requests.value.map((r) => ({
      id: r.id,
      name: r.name,
      method: r.method,
      urlPath: r.urlPath,
      contractEndpointKey: r.contractEndpointKey,
    })),
    endpointRows.value,
  )
})

const visibleInterfaceRows = computed(() =>
  filterInterfaceRows(interfaceRows.value, requestKeyword.value),
)

const requestById = computed<Map<number, ApiRequestItem>>(
  () => new Map(requests.value.map((r) => [r.id, r])),
)

function requestMetaOf(row: InterfaceTableRow): ApiRequestItem | null {
  if (row.requestId === null) return null
  return requestById.value.get(row.requestId) ?? null
}

/** Server paging: the endpoint list is paged (PageQueryPolicy cap), so the
 *  spine grows page by page. Worst case (500 endpoints) stays a scroll +
 *  one honest "load more" row instead of a full pull. */
const endpointHasMore = computed(
  () => interfaceSource.value === 'all' && endpointRows.value.length < endpointTotal.value,
)

async function loadEndpointPage(page: number): Promise<void> {
  const project = projectId.value
  if (project === null || !endpointSpecName.value) return
  const res = await pageInventoryEndpoints(
    project,
    endpointSpecName.value,
    page,
    INTERFACE_ENDPOINT_PAGE_SIZE,
  )
  const mapped = res.list.map(toEndpointRow)
  endpointRows.value = page <= 1 ? mapped : endpointRows.value.concat(mapped)
  endpointTotal.value = res.total
  endpointPageNo.value = page
}

async function ensureEndpointSpine(): Promise<void> {
  if (endpointLoading.value) return
  if (endpointRows.value.length > 0) return
  if (projectId.value === null) return
  endpointLoading.value = true
  endpointError.value = ''
  try {
    if (!endpointSpecName.value) {
      const specs = await listApiSpecs({ projectId: projectId.value, page: 1, size: 200 })
      const latest = specs.list[0]
      if (!latest) {
        // Honest empty state: name the cause and the door that fixes it.
        endpointError.value = t('apitest.interfaces.noContract')
        return
      }
      endpointSpecName.value = latest.name
    }
    await loadEndpointPage(1)
  } catch (e) {
    endpointError.value = bizErrorMsg(e, t('apitest.interfaces.loadFailed'))
  } finally {
    endpointLoading.value = false
  }
}

async function loadMoreEndpoints(): Promise<void> {
  if (!endpointHasMore.value || endpointLoading.value) return
  endpointLoading.value = true
  try {
    await loadEndpointPage(endpointPageNo.value + 1)
  } catch (e) {
    endpointError.value = bizErrorMsg(e, t('apitest.interfaces.loadFailed'))
  } finally {
    endpointLoading.value = false
  }
}

const interfaceEmptyTitle = computed(() => {
  if (interfaceSource.value === 'collection') return requestEmptyTitle.value
  return endpointError.value || t('apitest.interfaces.empty')
})
const interfaceEmptyHint = computed(() => {
  if (interfaceSource.value === 'collection') return ''
  return endpointError.value ? '' : t('apitest.interfaces.emptyHint')
})

/** Endpoint row without a request: pre-fill the existing create form (method,
 *  path, name from the endpoint title). The contract key is written by the
 *  server save chain — the page never re-normalizes paths. */
function prefillFromEndpoint(row: InterfaceTableRow): void {
  if (collectionId.value === null) {
    ElMessage.info(t('apitest.interfaces.pickCollectionFirst'))
    return
  }
  newRequest()
  formMethod.value = row.method
  formUrlPath.value = row.urlPath
  formName.value = row.title ?? ''
  ElMessage.info(t('apitest.interfaces.createPrefilled'))
}

function openInterfaceRow(row: InterfaceTableRow): void {
  if (row.requestId !== null) {
    const meta = requestById.value.get(row.requestId)
    if (meta) {
      void openRequest(meta)
      return
    }
  }
  prefillFromEndpoint(row)
}

watch(interfaceSource, (source) => {
  if (source === 'all') void ensureEndpointSpine()
})

watch(projectId, () => {
  endpointRows.value = []
  endpointSpecName.value = ''
  endpointTotal.value = 0
  endpointPageNo.value = 0
  endpointError.value = ''
  if (interfaceSource.value === 'all') void ensureEndpointSpine()
})

/**
 * Worst-scale containment (display-scale iron rule): a 200-request
 * collection paints only the scroll window plus top/bottom pads — the
 * scrollbar stays honest (total height ≈ full source) and the DOM never
 * holds all rows. Scroll state has ONE owner: the box element's
 * scrollTop (useWindowedList derives everything from it; no second
 * copy). The el-table virtualiser (useVirtualRows) does not apply here —
 * these rows are li, not table rows.
 */
const requestListEl = ref<HTMLElement | null>(null)
const reqWindow = useWindowedList(visibleInterfaceRows, {
  scroller: () => requestListEl.value,
  rowPitch: 36,
  buffer: 4,
})
const reqVisible = reqWindow.visible
const reqPadTop = reqWindow.padTop
const reqPadBottom = reqWindow.padBottom

function onRequestListScroll(): void {
  // pitch self-correction before the window math (theme/density drift guard)
  reqWindow.measurePitch()
  reqWindow.sync()
}

// Filter or source change: land the window back on the first match.
watch(visibleInterfaceRows, () => {
  reqWindow.resetWindow()
  reqWindow.sync()
})

/**
 * a: drag-reorder mode for the rail rows. The core door
 * (PUT /apitest/requests/{collectionId}/order) validates the FULL order
 * honestly — stale/foreign/duplicate ids or a partial list get a plain 400
 * — so the entry stays closed while a filter cut is active (submitting the
 * visible subset would trip that gate). The gate is the prevention; the
 * tooltip names the blocking reason instead of failing after the fact.
 */
const reorderOpen = ref(false)
const reorderSaving = ref(false)

const reorderBlockedReason = computed<string>(() => {
  if (collectionId.value === null) return t('apitest.reorder.noCollectionTip')
  if (requests.value.length === 0) return t('apitest.reorder.emptyListTip')
  if (requestKeyword.value.trim() !== '') return t('apitest.reorder.filterTip')
  return ''
})
const reorderDisabled = computed(() => reorderBlockedReason.value !== '')

// A gate that closes under the user's feet (filter typed / collection gone)
// drops the panel immediately — the panel always renders the full list.
watch(reorderDisabled, (blocked) => {
  if (blocked) reorderOpen.value = false
})
watch(collectionId, () => {
  reorderOpen.value = false
})

// Leaving reorder mode remounts the windowed ul — re-land it on the first match.
watch(reorderOpen, (open) => {
  if (!open) {
    reqWindow.resetWindow()
    reqWindow.sync()
  }
})

/** Persist the dragged full order, then re-fetch so rail/preview/execution
 *  all read the same server truth. Failure = interceptor toast with the
 *  core 400 pass-through; the panel stays open for retry (order kept local). */
async function saveRequestOrder(orderedRequestIds: number[]): Promise<void> {
  if (collectionId.value === null) return
  reorderSaving.value = true
  try {
    await reorderRequests(collectionId.value, orderedRequestIds)
    ElMessage.success(t('apitest.reorder.saved'))
    await loadRequests()
    reorderOpen.value = false
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.saveFail')))
  } finally {
    reorderSaving.value = false
  }
}

/**
 * b: the rail "flow" view — the same-source execution order
 * made visible without opening the launch dialog. Row truth comes from
 * previewRunSet (the exact contract the launcher and the runner read:
 * what you see here IS the dispatch order), and the orchestration badges
 * (precondition / loop) join the ALREADY loaded request rows by
 * requestId — zero extra queries per row. Inline chord markers
 * (producer-seq badges, forward-reference warnings) reuse the runSet dep
 * key family so one vocabulary serves both faces.
 * Worst-scale rule: 50–200 hops go through the shared windowed
 * virtualiser plus an instant search box, never a page-level full render.
 * The SVG overlay canvas stays phase 2 (overlay chords would be an
 * unbounded heavy asset — the inline marker shape is what this segment
 * ships honestly).
 */
/** deep-link params (?view=flow&projectCode=..&collectionName=..):
 * the quick-journey card / onboarding overlay land the pane on the factory
 * demo flow. Values resolve against the visible domain (auth.projects = /me
 * snapshot) — an unknown code keeps the honest current segment, never a fake
 * selection . No numeric ids in URLs = survives
 * reinstall id drift. */
const routeProjectCode = typeof route.query.projectCode === 'string' ? route.query.projectCode : ''
const routeCollectionName = typeof route.query.collectionName === 'string' ? route.query.collectionName : ''
const railView = ref<'browse' | 'flow'>(route.query.view === 'flow' ? 'flow' : 'browse')

/** Visible-domain resolution of the demo project code (single source for both
 *  the mount deep link and the empty-state door; null = not visible = honest
 *  refusal, never a force-selection). */
function demoProjectIdFor(code: string): number | null {
  return auth.projects.find((p) => p.projectCode === code)?.projectId ?? null
}

/** Open the seeded demo collection (by name — id drift survives) and switch
 *  the rail to the flow pane. Caller must have loaded collections for the
 *  current project. Returns false when the seed is absent (honest absence).
 *  Row loading stays watcher-driven (railView/collectionId watches pull the
 *  preview) — no manual second call (red line 6 posture: one path). */
async function landOnDemoCollection(name: string): Promise<boolean> {
  const flat = collections.value.flatMap((c) => [c, ...c.children])
  const match = flat.find((c) => c.name === name)
  if (!match) return false
  railView.value = 'flow'
  if (collectionId.value !== match.id) await selectCollection(match)
  return true
}

/** Flow-pane empty-state door: jump the workspace to the factory demo journey
 *  (login -> order -> poll -> paging), through the same page-context single
 *  source a header switch uses. Without a visible demo project the click
 *  answers in plain words instead of silently failing. */
async function openFlowDemoEntry(): Promise<void> {
  const pid = demoProjectIdFor(FLOW_DEMO_PROJECT_CODE)
  if (pid !== null && projectId.value !== pid) {
    projectId.value = pid
    syncToContext()
    await loadStepAliases()
    await loadCollections()
  }
  const landed = await landOnDemoCollection(FLOW_DEMO_COLLECTION_NAME)
  if (!landed) {
    ElMessage.info(t('apitest.flow.demoMissing'))
    return
  }
  void router.replace({
    query: { ...route.query, view: 'flow', projectCode: FLOW_DEMO_PROJECT_CODE, collectionName: FLOW_DEMO_COLLECTION_NAME },
  })
}
const flowSteps = ref<RunSetPreviewStep[]>([])
const flowLoading = ref(false)
const flowError = ref('')
const flowKeyword = ref('')
const flowListEl = ref<HTMLElement | null>(null)

/** requestId -> seq map so dependency badges name the producer's row number. */
const flowSeqById = computed(() => {
  const map = new Map<number, number>()
  flowSteps.value.forEach((s) => map.set(s.requestId, s.seqNo))
  return map
})

const filteredFlowSteps = computed(() => {
  const kw = flowKeyword.value.trim().toLowerCase()
  if (!kw) return flowSteps.value
  return flowSteps.value.filter((s) =>
    `${s.seqNo} ${s.name} ${s.method} ${s.urlPath}`.toLowerCase().includes(kw))
})

const flowWindow = useWindowedList(filteredFlowSteps, {
  scroller: () => flowListEl.value,
  rowPitch: 36,
  buffer: 4,
})
const flowVisible = flowWindow.visible
const flowPadTop = flowWindow.padTop
const flowPadBottom = flowWindow.padBottom

function onFlowListScroll(): void {
  flowWindow.measurePitch()
  flowWindow.sync()
}

watch(filteredFlowSteps, () => {
  flowWindow.resetWindow()
  flowWindow.sync()
})

async function loadFlowView(): Promise<void> {
  if (collectionId.value === null) {
    flowSteps.value = []
    flowError.value = ''
    return
  }
  flowLoading.value = true
  flowError.value = ''
  try {
    flowSteps.value = await previewRunSet(collectionId.value)
  } catch (e) {
    // Honest absence: the failure sentence lands in the pane, never a blank.
    flowSteps.value = []
    flowError.value = bizErrorMsg(e, t('apitest.flow.loadFail'))
  } finally {
    flowLoading.value = false
  }
}

// Switching into flow mode (or into a new collection while in it) pulls the
// preview once; leaving browse clears the stale cut so re-entry re-filters
// from the full set.
watch(railView, (view) => {
  reorderOpen.value = false
  if (view === 'flow') void loadFlowView()
  else flowKeyword.value = ''
})
watch(collectionId, () => {
  if (railView.value === 'flow') void loadFlowView()
})
// A reorder save changed the server order — the flow pane must not keep
// showing the pre-drag rows.
watch(requests, () => {
  if (railView.value === 'flow') void loadFlowView()
})

/**
 * whole-flow promotion entry. The gate reads the pane's own
 * row source (flowSteps — the same list the door will freeze), so what the
 * user sees disabled is exactly what would be refused; prevention lives
 * here, the core 400/409 stays the honest backstop with verbatim copy.
 */
const flowPromoting = ref(false)

const flowPromoteBlockedReason = computed<string>(() => {
  if (collectionId.value === null) return t('apitest.flowPromote.blockedNoCollection')
  if (flowSteps.value.length === 0) return t('apitest.flowPromote.blockedEmpty')
  return ''
})
const flowPromoteDisabled = computed(
  () => flowPromoteBlockedReason.value !== '' || flowPromoting.value,
)

/**
 * Promote the whole rail flow into ONE regression case through the
 * collection-level door (zero request body — order, mapping, fail-closed
 * refusals and badges are all single-sourced in core). Confirm first, then
 * one door call for the entire flow; success names the case number and
 * jumps to the case detail, and the rail reloads so every member badge
 * points at the same case.
 */
async function promoteWholeFlow(): Promise<void> {
  if (collectionId.value === null || flowPromoteDisabled.value) return
  try {
    await ElMessageBox.confirm(
      t('apitest.flowPromote.confirm', {
        name: currentCollectionName.value,
        count: flowSteps.value.length,
      }),
      t('apitest.flowPromote.entry'),
      { type: 'info', confirmButtonText: t('apitest.save'), cancelButtonText: t('common.cancel') },
    )
  } catch {
    return
  }
  flowPromoting.value = true
  try {
    const result = await promoteFlow(collectionId.value)
    await loadRequests()
    ElMessage.success(t('apitest.flowPromote.ok', {
      caseNo: result.caseNo,
      count: result.promotedRequestCount,
    }))
    void router.push(`/cases/${result.caseId}`)
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.flowPromote.fail')))
  } finally {
    flowPromoting.value = false
  }
}

/**
 * requestId -> orchestration badges, derived from the rows already in
 * memory (the summary kernel parses the jsonb texts once per collection
 * load — a per-render JSON.parse in the template would be a second
 * needless pass). Malformed rows simply carry no badge here; the editor
 * is the single place that pinpoints a bad jsonb.
 */
const flowSummaries = computed(() => {
  const map = new Map<number, {
    pre: ReturnType<typeof preconditionSummary>
    loop: ReturnType<typeof loopSummary>
  }>()
  requests.value.forEach((r) => {
    map.set(r.id, { pre: preconditionSummary(r.preconditionJson), loop: loopSummary(r.loopJson) })
  })
  return map
})

function summaryOf(id: number): { pre: ReturnType<typeof preconditionSummary>; loop: ReturnType<typeof loopSummary> } {
  return flowSummaries.value.get(id) ?? { pre: null, loop: null }
}

/** Flow rows are clickable straight into the workspace editor (browse parity). */
function openFlowRequest(id: number): void {
  const row = requests.value.find((r) => r.id === id)
  if (row) openRequest(row)
}

/** Edit form model (save = full PUT; create = POST then back-fill id). */
const formName = ref('')
const formMethod = ref('GET')
/** transport discriminator (http | ws) — vocabulary single-source
 * from utils/assertionForm (mirrors core ApiWsContract); legacy rows load as http. */
const formProtocol = ref('http')
const formUrlPath = ref('')
const formBody = ref('')
const formAssertions = ref('[]')
const builderRef = ref<InstanceType<typeof AssertionBuilder> | null>(null)
/** orchestration rows (precondition/loop jsonb texts, {} = off). */
const formPrecondition = ref('{}')
const formLoop = ref('{}')
const orchestrationRef = ref<InstanceType<typeof OrchestrationBuilder> | null>(null)
/** C-2b: auth row jsonb text ({} = no auth; editor mirrors core AuthFormContract). */
const formAuth = ref('{}')
const authRef = ref<InstanceType<typeof AuthFormEditor> | null>(null)
const saving = ref(false)

/**
 * Draft autosave (D9): the editor mirrors its fields into localStorage while
 * they differ from the saved row. On open, a stored draft that differs from
 * the server content is offered for restore — never applied silently, and a
 * programmatic field fill does not count as a user edit.
 */
const draftWriter = useApiTestDraft()
const pendingDraft = ref<StoredDraft | null>(null)
const formBaseline = ref<ApiTestDraftFields>(emptyDraftFields())
let suppressDraftWatch = false

function currentDraftFields(): ApiTestDraftFields {
  return {
    name: formName.value,
    method: formMethod.value,
    protocol: formProtocol.value,
    urlPath: formUrlPath.value,
    body: formBody.value,
    assertions: formAssertions.value,
    precondition: formPrecondition.value,
    loop: formLoop.value,
    auth: formAuth.value,
  }
}

function draftKeyNow(): string | null {
  return draftKeyFor(projectId.value, requestId.value)
}

/** Read the stored draft for the open row and keep it only when it differs. */
function offerPendingDraft(baseline: ApiTestDraftFields): void {
  const stored = readDraft(draftKeyNow())
  pendingDraft.value = stored && draftDiffers(stored.fields, baseline) ? stored : null
}

function applyPendingDraft(): void {
  const stored = pendingDraft.value
  if (!stored) return
  formName.value = stored.fields.name
  formMethod.value = stored.fields.method
  formProtocol.value = stored.fields.protocol
  formUrlPath.value = stored.fields.urlPath
  formBody.value = stored.fields.body
  formAssertions.value = stored.fields.assertions
  formPrecondition.value = stored.fields.precondition
  formLoop.value = stored.fields.loop
  formAuth.value = stored.fields.auth
  pendingDraft.value = null
}

function discardPendingDraft(): void {
  clearDraft(draftKeyNow())
  pendingDraft.value = null
}

function settleFormBaseline(baseline: ApiTestDraftFields): void {
  suppressDraftWatch = true
  formBaseline.value = baseline
  offerPendingDraft(baseline)
  void nextTick(() => {
    suppressDraftWatch = false
  })
}

watch(
  [formName, formMethod, formProtocol, formUrlPath, formBody, formAssertions, formPrecondition, formLoop, formAuth],
  () => {
    if (suppressDraftWatch || pendingDraft.value) return
    draftWriter.schedule(draftKeyNow(), currentDraftFields(), formBaseline.value)
  },
)

/**
 * final-effective preview. Collapsible section in the request
 * workspace that shows what the dispatch envelope will actually carry after
 * collection defaults merge in. The verdict is fetched from the core resolver
 * through the admin mirror (GET .../effective) — the page never re-implements
 * the merge (red line 6: one interpretation, zero second copy). An unsaved
 * request has no server-side verdict yet, so the toggle stays disabled with a
 * plain-language hint instead of a local guess. Failure posture: the last
 * verdict stays visible while the interceptor toasts the error (a stale
 * preview is honest about which request it was fetched for; the section
 * re-fetches on reopen and resets across request switches).
 */
const effectiveOpen = ref(false)
const effectiveLoading = ref(false)
const effectiveData = ref<EffectivePreviewItem | null>(null)

async function toggleEffective(): Promise<void> {
  if (requestId.value === null) return
  effectiveOpen.value = !effectiveOpen.value
  if (effectiveOpen.value && effectiveData.value === null) {
    await refreshEffective()
  }
}

async function refreshEffective(): Promise<void> {
  if (requestId.value === null) return
  effectiveLoading.value = true
  try {
    effectiveData.value = await getEffectivePreview(requestId.value)
  } catch {
    // Interceptor already toasts; keep the section open with an empty hint.
    effectiveData.value = null
  } finally {
    effectiveLoading.value = false
  }
}

/** Auth verdict → chip label (four-valued source, single vocabulary). */
function effectiveAuthLabel(source: string): string {
  switch (source) {
    case 'request': return t('apitest.effectiveAuthRequest')
    case 'collection': return t('apitest.effectiveAuthCollection')
    case 'none-explicit': return t('apitest.effectiveAuthNoneExplicit')
    default: return t('apitest.effectiveAuthNone')
  }
}

/** Alias entry-1 consumer: project alias table (saveAs pool key -> plain name; H1 isolation). */
const stepAliases = ref<StepAliasItem[]>([])

/** Interface-doc import wizard (P3; in-page dialog, refresh tree after write). */
const importWizardOpen = ref(false)

/** Contract subscription panel (in-page drawer; add/edit/enable/disable of rows). */
const subscriptionOpen = ref(false)

/** Contract-to-mock stub wizard: in-page three-step dialog over the admin
 *  bridge (preview drafts -> select -> import). The entry needs the same
 *  permission key the two bridge doors enforce. */
const stubDirectOpen = ref(false)

async function loadStepAliases(): Promise<void> {
  if (projectId.value === null) {
    stepAliases.value = []
    return
  }
  try {
    stepAliases.value = await listStepAliases(projectId.value)
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.loadFail')))
  }
}

/** Alias entry-1: plain name + this row's saveAs pool key = path alias;
 *  the three-conflict 400 / duplicate 409 plain-word answers pass through core. */
async function onRegisterAlias(payload: { aliasName: string; target: string }): Promise<void> {
  if (projectId.value === null) return
  try {
    await createStepAlias({ projectId: projectId.value, aliasName: payload.aliasName, kind: 'path', target: payload.target })
    ElMessage.success(t('apitest.aliasSaved'))
    await loadStepAliases()
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.aliasSaveFail')))
  }
}

async function loadCollections(): Promise<void> {
  const scope = listProjectScope(projectId.value)
  if (scope === null) {
    collections.value = []
    collectionId.value = null
    requests.value = []
    requestId.value = null
    return
  }
  try {
    collections.value = await listCollections(scope, programIdParam())
    // Keep the picked collection when it still exists in the new segment
    // (header switch to another project invalidates it — reset instead).
    if (collectionId.value !== null && !collections.value.some((c) => c.id === collectionId.value)) {
      collectionId.value = null
      requests.value = []
      requestId.value = null
    }
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.loadFail')))
  }
}

// Header program lens flip = re-scope the collection rail .
// Under a lens the bridge answers a multi-root forest of the program's
// visible projects; detach drops back to the plain project segment. The rail
// is a non-paged door, so "reload" is the whole page-1 posture here.
watchProgramLens(() => void loadCollections(), () => hasQueryScope(projectId.value))

/**
 * Rail result briefs (D9 result-first): one read-only history window per
 * collection feeds the pass-rate strip and the per-request outcome dot.
 */
const { briefOf, ensureLoaded } = useApiRunBrief()

function lastRunDurationText(requestId: number): string {
  const brief = briefOf(collectionId.value).steps[requestId]
  if (!brief || brief.durationMs === null) return t('apitest.run.runBrief.durationUnknown')
  return t('apitest.run.runBrief.durationMs', { ms: brief.durationMs })
}

/** Element Plus tag tone for one run status (shared palette, no page colors). */
function tagTypeOf(tone: RunTone): 'success' | 'danger' | 'warning' | 'info' | 'primary' {
  if (tone === 'passed') return 'success'
  if (tone === 'skipped') return 'info'
  if (tone === 'running') return 'primary'
  if (tone === 'none') return 'info'
  return 'danger'
}

function runToneTagType(status: number): 'success' | 'danger' | 'warning' | 'info' | 'primary' {
  return tagTypeOf(runToneOf(status))
}

async function loadRequests(): Promise<void> {
  if (collectionId.value === null) {
    requests.value = []
    requestId.value = null
    return
  }
  try {
    requests.value = await listRequests(collectionId.value)
    void ensureLoaded(collectionId.value, true)
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.loadFail')))
  }
}

/** Whether the open request carries the "contract changed, review pending" badge. */
const currentContractStale = computed(
  () => requests.value.find((r) => r.id === requestId.value)?.contractStale ?? false,
)

/** Mock twin badge : the diff hit also has contract-derived stubs. */
const currentMockStale = computed(
  () => requests.value.find((r) => r.id === requestId.value)?.mockStale ?? false,
)

/** Promotion badge : the open request already became a regression case. */
const currentPromotedCaseId = computed(
  () => requests.value.find((r) => r.id === requestId.value)?.promotedCaseId ?? null,
)

const promoting = ref(false)

/**
 * Promote the open sandbox request into a regression case ( real chain;
 * all mapping/duplication judgement is core-side — the 409 repeat answer
 * naming the existing case number passes through as plain language).
 * Confirmation first (asset-creating write), badge refresh after.
 */
async function promoteCurrentRequest(): Promise<void> {
  if (requestId.value === null) return
  try {
    await ElMessageBox.confirm(
      t('apitest.promoteConfirm', { name: formName.value }),
      t('apitest.promoteToCase'),
      { type: 'info', confirmButtonText: t('apitest.save'), cancelButtonText: t('common.cancel') },
    )
  } catch {
    return
  }
  promoting.value = true
  try {
    const result = await promoteRequest(requestId.value)
    ElMessage.success(t('apitest.promoteOk', { caseNo: result.caseNo }))
    await loadRequests()
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.promoteFail')))
  } finally {
    promoting.value = false
  }
}

/** Badge click destination: the promoted case detail (double-direction lineage). */
function openPromotedCase(): void {
  if (currentPromotedCaseId.value === null) return
  void router.push(`/cases/${currentPromotedCaseId.value}`)
}

/** Addressable state: the URL carries the picked set, the open request and the
 *  workspace pane, so a refresh, a shared link or a browser back lands on the
 *  same screen. Writing is suppressed while the mount restore is in flight
 *  (restoring must not overwrite the targets it is still landing). */
const activeTab = ref<ApiTestTab>('form')

let restoringDeepLink = false

function syncDeepLink(patch: {
  collectionId?: number | null
  requestId?: number | null
  tab?: ApiTestTab
}): void {
  if (restoringDeepLink) return
  const query = applyApiTestDeepLink(route.query as ApiTestQuery, patch)
  void router.replace({ path: route.path, query })
}

/** Pane switch: addressable, never touches the form fields. The results pane
 *  exists only in the narrow shape; picking it clears the pending badge. */
function onWorkspaceTabChange(name: string | number): void {
  const known: ApiTestTab[] = ['process', 'history', 'results']
  const next = typeof name === 'string' && (known as string[]).includes(name) ? (name as ApiTestTab) : 'form'
  activeTab.value = next
  if (next === 'results') resultBadge.value = false
  syncDeepLink({ tab: next })
}

function openRequest(req: ApiRequestItem): void {
  requestId.value = req.id
  syncDeepLink({ collectionId: collectionId.value ?? req.collectionId, requestId: req.id })
  formName.value = req.name
  formMethod.value = req.method
  formProtocol.value = req.protocol || 'http'
  formUrlPath.value = req.urlPath
  formBody.value = req.bodyText ?? ''
  formAssertions.value = req.assertionsJson ?? '[]'
  formPrecondition.value = req.preconditionJson || '{}'
  formLoop.value = req.loopJson || '{}'
  formAuth.value = req.authJson || '{}'
  // Draft restore offer: baseline is what the server just handed back.
  settleFormBaseline(currentDraftFields())
  effectiveData.value = null
  // The result panel follows the picked request: its own latest run and its
  // own history scoped to the request (a foreign run's rows must never show).
  stopRunPoll()
  currentRun.value = null
  runPollTimedOut.value = false
  runBusy.value = false
  runningRequestId.value = null
  // Land on the request's newest run so the results column opens with content
  // instead of an empty panel that the user has to hunt for.
  void loadRequestRuns(req.id).then(() => {
    if (requestId.value !== req.id || currentRun.value !== null) return
    if (requestRuns.value.length > 0) currentRun.value = requestRuns.value[0]
  })
  // The one-click count follows the open request (cheap read; failure keeps
  // the button neutral instead of blocking).
  void loadClosureHint(req.id)
}

function newRequest(): void {
  requestId.value = null
  formName.value = ''
  formMethod.value = 'GET'
  formProtocol.value = 'http'
  formUrlPath.value = '/'
  formBody.value = ''
  formAssertions.value = '[]'
  formPrecondition.value = '{}'
  formLoop.value = '{}'
  formAuth.value = '{}'
  settleFormBaseline(currentDraftFields())
  effectiveData.value = null
  effectiveOpen.value = false
  closureHint.value = null
}

/** Rail card pick: switch the collection segment and open its first request. */
async function selectCollection(c: ApiCollectionItem): Promise<void> {
  if (collectionId.value === c.id) return
  collectionId.value = c.id
  // A set switch lands on the editor: the previous request's run panes are gone
  // with it (the URL writer drops the stale pane key in the same patch).
  activeTab.value = 'form'
  syncDeepLink({ collectionId: c.id })
  await loadRequests()
  if (requests.value.length > 0) openRequest(requests.value[0])
  else newRequest()
}

/** stage 2: draggable left rail (280~480, ruling allows it).
 * Personal preference lives in localStorage per user (same bucket discipline
 * as the global sidebar) — never a server-side K8 key. */
const railWidth = ref(readRailWidth(auth.user?.userId))

function railResizeStart(e: MouseEvent): void {
  if (e.button !== 0) return
  const startX = e.clientX
  const startW = railWidth.value
  document.body.style.userSelect = 'none'
  document.body.classList.add('is-resizing-ap-rail')
  const onMove = (ev: MouseEvent) => {
    railWidth.value = clampRailWidth(startW + (ev.clientX - startX))
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    document.body.style.userSelect = ''
    document.body.classList.remove('is-resizing-ap-rail')
    writeRailWidth(auth.user?.userId, railWidth.value)
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

/** Double-click the grabber: back to the default width and persist it. */
function railResizeReset(): void {
  railWidth.value = RAIL_DEFAULT_WIDTH
  writeRailWidth(auth.user?.userId, RAIL_DEFAULT_WIDTH)
}

// Re-read the preference when the signed-in user changes mid-session so two
// accounts on one browser never share a rail width.
watch(() => auth.user?.userId, (v) => {
  railWidth.value = readRailWidth(v)
})

/**
 * Three-column shell: the results column sits beside the editor so the
 * change -> run -> read -> change loop closes on one screen. Below 1280px the
 * column folds into a workspace tab and a badge keeps the "new result" signal.
 * The width is a per-user preference, same bucketing as the rail.
 */
const RESULT_NARROW_QUERY = '(max-width: 1279px)'
const resultWidthPct = ref(readResultPanelPct(auth.user?.userId))
const narrowResults = ref(false)
const resultBadge = ref(false)
const panelExchange = ref<ApiRunExchange | null>(null)
const panelExchangeLoading = ref(false)
const panelExchangeError = ref('')
let narrowQuery: MediaQueryList | null = null

function syncNarrowResults(): void {
  narrowResults.value = narrowQuery?.matches ?? false
}

function resultResizeStart(e: MouseEvent): void {
  if (e.button !== 0) return
  const bench = (e.currentTarget as HTMLElement).parentElement
  const benchWidth = bench?.getBoundingClientRect().width ?? 0
  if (benchWidth <= 0) return
  const startX = e.clientX
  const startPct = resultWidthPct.value
  document.body.style.userSelect = 'none'
  document.body.classList.add('is-resizing-ap-result')
  const onMove = (ev: MouseEvent) => {
    resultWidthPct.value = clampResultPanelPct(startPct - ((ev.clientX - startX) / benchWidth) * 100)
  }
  const onUp = () => {
    window.removeEventListener('mousemove', onMove)
    window.removeEventListener('mouseup', onUp)
    document.body.style.userSelect = ''
    document.body.classList.remove('is-resizing-ap-result')
    writeResultPanelPct(auth.user?.userId, resultWidthPct.value)
  }
  window.addEventListener('mousemove', onMove)
  window.addEventListener('mouseup', onUp)
}

function resultResizeReset(): void {
  resultWidthPct.value = RESULT_PANEL_DEFAULT_PCT
  writeResultPanelPct(auth.user?.userId, RESULT_PANEL_DEFAULT_PCT)
}

/**
 * Latest-run snapshot for the results column. Read once per finished run (and
 * once when a request is picked), so the column shows the payloads without the
 * user opening the drawer; an unreadable snapshot keeps the server's sentence.
 */
async function refreshPanelExchange(): Promise<void> {
  const run = currentRun.value
  panelExchangeError.value = ''
  if (run === null) {
    panelExchange.value = null
    panelExchangeLoading.value = false
    return
  }
  panelExchangeLoading.value = true
  try {
    panelExchange.value = await getRunExchange(run.id)
  } catch (e) {
    panelExchangeError.value = bizErrorMsg(e, t('apitest.run.exchangeLoadFail'))
  } finally {
    panelExchangeLoading.value = false
  }
}

/** Wizard write done: refresh the rail tree and the current collection's list
 *  (import products land visibly at once — tell-then-show loop closed). */
async function onImported(): Promise<void> {
  await loadCollections()
  if (collectionId.value === null && collections.value.length > 0) {
    collectionId.value = collections.value[0].id
  }
  if (collectionId.value !== null) {
    await loadRequests()
  }
}

/** New collection: always-on prompt dialog; without a header project the
 *  entry itself is disabled + pointed at the header (ownership-echo rule 2),
 *  so no post-hoc generic "pick a project first" error can happen. */
async function addCollection(): Promise<void> {
  let value = ''
  try {
    const r = await ElMessageBox.prompt(t('apitest.newCollectionPrompt'), t('apitest.newCollection'), {
      inputValue: t('apitest.defaultCollectionName'),
      confirmButtonText: t('apitest.save'),
      cancelButtonText: t('common.cancel'),
    })
    value = r.value.trim()
  } catch {
    // cancel/close = user abandoned, return silently
    return
  }
  if (projectId.value === null) {
    ElMessage.warning(t('apitest.pickProjectFirst'))
    return
  }
  try {
    const created = await createCollection({
      projectId: projectId.value, parentId: 0, name: value, tags: '',
    })
    ElMessage.success(t('apitest.createOk'))
    await loadCollections()
    await selectCollectionAfterCreate(created.id)
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    ElMessage.error(bizErrorMsg(e, t('apitest.saveFail')))
  }
}

/** Land the freshly created collection as the picked segment with an empty editor. */
async function selectCollectionAfterCreate(id: number): Promise<void> {
  collectionId.value = id
  await loadRequests()
  newRequest()
}

/** Every collection row of the rail, sub-collections included (flat lens). */
function allCollections(): ApiCollectionItem[] {
  return collections.value.flatMap((c) => [c, ...(c.children ?? [])])
}

/** Collection rename — the target row's own collection, sub-collections
 *  included (a child's menu must never rename the picked parent). */
async function renameCollectionRow(target?: ApiCollectionItem): Promise<void> {
  const cur = target ?? allCollections().find((c) => c.id === collectionId.value)
  if (!cur) return
  try {
    const { value } = await ElMessageBox.prompt(t('apitest.renameCollectionPrompt'), t('apitest.renameCollection'), {
      inputValue: cur.name,
      confirmButtonText: t('apitest.save'),
      cancelButtonText: t('common.cancel'),
    })
    await renameCollection(cur.id, value.trim(), cur.tags ?? '')
    ElMessage.success(t('apitest.saveOk'))
    await loadCollections()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    ElMessage.error(bizErrorMsg(e, t('apitest.saveFail')))
  }
}

/**
 * collection-defaults editor: the dialog only edits the stored inheritance
 * rows (default headers + default auth block). The merge itself is single-sourced
 * in core (ApiEffectiveDefaultsResolver) — zero second computation on the page.
 */
const defaultsDialogOpen = ref(false)
const defaultsHeaderRows = ref<{ name: string; value: string }[]>([])

/** Shared insert-reference door (single source). The dispatch gate in common
 * StepVariableContract only resolves ENV/DATA/CRED for plain HTTP requests,
 * so this host offers exactly those tabs — an unresolvable tab would be a
 * dead path. Step variables have no scope outside a flow step here. */
const AP_CONSOLE_SOURCES: ReferenceSource[] = ['ENV', 'DATA', 'CRED']
type RefTarget =
  | { kind: 'url' }
  | { kind: 'body' }
  | { kind: 'header'; index: number; part: 'name' | 'value' }
const refTarget = ref<RefTarget | null>(null)
const refPickerVisible = ref(false)
function openReferencePicker(): void {
  refPickerVisible.value = true
}
/** Append the canonical token to the last focused field (focus slot). */
function onReferenceInsert(token: string): void {
  const target = refTarget.value
  if (!target) {
    return
  }
  if (target.kind === 'url') {
    formUrlPath.value = `${formUrlPath.value}${token}`
  } else if (target.kind === 'body') {
    formBody.value = `${formBody.value}${token}`
  } else {
    const row = defaultsHeaderRows.value[target.index]
    if (row) {
      row[target.part] = `${row[target.part]}${token}`
    }
  }
}
const defaultsAuth = ref('{}')
// iron rule 3 baseline: the server values at the moment the defaults
// dialog opened — a landed draft swaps untouched fields to the new value and
// keeps whatever the user already typed (silently overwriting input is the
// data-loss half of the same rule).
const defaultsBaseline = ref<{ headersJson: string; authJson: string } | null>(null)
const defaultsAuthRef = ref<InstanceType<typeof AuthFormEditor> | null>(null)
const defaultsSaving = ref(false)

/** jsonb text -> editable rows; malformed or absent payloads land on the honest
 *  empty list so the editor shows exactly what the server would inherit. */
function parseCollectionHeaderRows(raw?: string | null): { name: string; value: string }[] {
  if (!raw) return []
  try {
    const parsed: unknown = JSON.parse(raw)
    if (!Array.isArray(parsed)) return []
    return parsed.map((r) => ({
      name: String((r as { name?: unknown }).name ?? ''),
      value: String((r as { value?: unknown }).value ?? ''),
    }))
  } catch {
    return []
  }
}

/** Row whose defaults dialog is open (rename/delete elsewhere must not retarget it). */
const defaultsTargetId = ref<number | null>(null)

function openDefaultsFor(target?: ApiCollectionItem): void {
  const cur = target ?? allCollections().find((c) => c.id === collectionId.value)
  if (!cur) return
  defaultsTargetId.value = cur.id
  defaultsHeaderRows.value = parseCollectionHeaderRows(cur.headersJson)
  defaultsAuth.value = cur.authJson || '{}'
  defaultsBaseline.value = { headersJson: cur.headersJson ?? '', authJson: cur.authJson || '{}' }
  defaultsDialogOpen.value = true
}

async function saveCollectionDefaults(): Promise<void> {
  const cur = allCollections().find((c) => c.id === defaultsTargetId.value)
  if (!cur) return
  const authError = defaultsAuthRef.value?.validateAll() ?? null
  if (authError) {
    ElMessage.error(authError)
    return
  }
  const rows = defaultsHeaderRows.value
    .map((r) => ({ name: r.name.trim(), value: r.value }))
    .filter((r) => r.name !== '')
  defaultsSaving.value = true
  try {
    // Name/tags round-tripped verbatim — the four-field PUT wipes omitted tags
    // otherwise (core save gate contract).
    await renameCollection(cur.id, cur.name, cur.tags ?? '', {
      headersJson: JSON.stringify(rows),
      authJson: defaultsAuth.value,
    })
    ElMessage.success(t('apitest.saveOk'))
    defaultsDialogOpen.value = false
    await loadCollections()
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.saveFail')))
  } finally {
    defaultsSaving.value = false
  }
}

async function removeCollectionRow(target?: ApiCollectionItem): Promise<void> {
  const cur = target ?? allCollections().find((c) => c.id === collectionId.value)
  if (!cur) return
  try {
    await ElMessageBox.confirm(t('apitest.deleteCollectionConfirm'), t('apitest.delete'), { type: 'warning' })
    await deleteCollection(cur.id)
    ElMessage.success(t('apitest.deleteOk'))
    // Deleting the picked set — or the parent of the picked sub-set — leaves
    // the workspace on nothing; deleting a sibling keeps the current pick.
    const pick = allCollections().find((c) => c.id === collectionId.value)
    if (cur.id === collectionId.value || pick?.parentId === cur.id) {
      collectionId.value = null
      requests.value = []
      newRequest()
    }
    await loadCollections()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    ElMessage.error(bizErrorMsg(e, t('apitest.saveFail')))
  }
}

/** Assertion jsonb text -> rows for the pool-key follow scan (invalid text = none). */
function assertionRowsOf(raw: string): PoolRowShape[] {
  const parsed = parseJsonText(raw, '[]')
  return Array.isArray(parsed) ? (parsed as PoolRowShape[]) : []
}

/**
 * Re-point saved aliases at renamed pool keys after a successful save: the
 * builder's key is the alias target, so a rename without this leaves the alias
 * pointing at a key nothing writes (its name stops resolving on the row).
 * Failures stay visible instead of pretending the follow happened.
 */
async function retargetAliases(plan: StepAliasRetarget[]): Promise<void> {
  if (plan.length === 0) return
  let applied = 0
  for (const item of plan) {
    try {
      await updateStepAlias(item.id, { target: item.to })
      applied += 1
    } catch {
      // handled once below — a single stale row must not hide the saved key.
    }
  }
  if (applied === 0) {
    ElMessage.warning(t('apitest.aliasFollowFail'))
    return
  }
  await loadStepAliases()
  ElMessage.success(plan.length === 1
    ? t('apitest.aliasFollowed', { name: plan[0].aliasName, key: plan[0].to })
    : t('apitest.aliasFollowedMany', { count: String(applied) }))
}

/** Save request: assertion form pre-gate (validateAll) pinpoints the bad row,
 *  then the core save gate passes plain-language refusals through.
 *  Returns the persisted request id (null = nothing was saved, so a chained
 *  action such as save-and-run must not dispatch). */
async function saveRequest(): Promise<number | null> {
  if (collectionId.value === null) {
    ElMessage.warning(t('apitest.pickCollectionFirst'))
    return null
  }
  const firstError = builderRef.value?.validateAll() ?? null
  if (firstError) {
    ElMessage.error(firstError)
    return null
  }
  const orchestrationError = orchestrationRef.value?.validateAll() ?? null
  if (orchestrationError) {
    ElMessage.error(orchestrationError)
    return null
  }
  const authError = authRef.value?.validateAll() ?? null
  if (authError) {
    ElMessage.error(authError)
    return null
  }
  const payload = {
    collectionId: collectionId.value,
    name: formName.value.trim(),
    method: formMethod.value,
    protocol: formProtocol.value,
    urlPath: formUrlPath.value,
    headersJson: '[]',
    bodyText: formBody.value,
    authJson: formAuth.value,
    assertionsJson: formAssertions.value,
    preconditionJson: formPrecondition.value,
    loopJson: formLoop.value,
  }
  const draftKeyBeforeSave = draftKeyNow()
  const aliasPlan = stepAliasRetargetPlan(
    assertionRowsOf(formBaseline.value.assertions),
    assertionRowsOf(formAssertions.value),
    stepAliases.value,
  )
  saving.value = true
  try {
    const saved = requestId.value === null
      ? await createRequest(payload)
      : await updateRequest(requestId.value, payload)
    ElMessage.success(t('apitest.saveOk'))
    requestId.value = saved.id
    // The saved row is now the baseline; the local draft has served its purpose.
    draftWriter.cancel()
    clearDraft(draftKeyBeforeSave)
    clearDraft(draftKeyFor(projectId.value, saved.id))
    pendingDraft.value = null
    formBaseline.value = currentDraftFields()
    await retargetAliases(aliasPlan)
    // Saving changed the merge inputs — refresh now when the section is open,
    // otherwise the next expand refetches lazily.
    effectiveData.value = null
    if (effectiveOpen.value) await refreshEffective()
    await loadRequests()
    void loadClosureHint(saved.id)
    return saved.id
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.saveFail')))
    return null
  } finally {
    saving.value = false
  }
}

/**
 * Single-request run (immediate test).
 *
 * Three rules the flow keeps:
 * - save first, dispatch second: a failed save never launches (running the
 *   stored definition instead of what the user sees is a false green);
 * - the environment is a real input: with none picked the dispatch is refused
 *   up front with the missing input named and the entry that fixes it, instead
 *   of leaving a queued row that never leaves the queue;
 * - waiting always has a reason and a stop: a bounded poll carries the live
 *   status on the panel, ends on the first terminal state, and gives up with a
 *   plain-word timeout line rather than spinning forever with no words.
 */
const projectEnvs = ref<{ id: number; name: string }[]>([])
const runEnvId = ref<number | null>(null)
const runBusy = ref(false)
const runningRequestId = ref<number | null>(null)
const currentRun = ref<ApiRunItem | null>(null)
const requestRuns = ref<ApiRunItem[]>([])
const runsLoading = ref(false)

/**
 * History defaults to "against the previous run" (D9): the newest two runs are
 * compared through the same compareRuns door the run-set drawer uses, and only
 * the changed leaves are listed. The full row list stays one toggle away.
 */
const historyView = ref<'compare' | 'list'>('compare')
const { state: runCompare, load: loadRunCompare, reset: resetRunCompare } = useRunHistoryCompare()

watch([requestRuns, historyView], () => {
  if (historyView.value !== 'compare') return
  const runs = requestRuns.value
  if (runs.length < 2) {
    resetRunCompare()
    return
  }
  void loadRunCompare(runs[1].id, runs[0].id)
})

function draftSavedClock(stored: StoredDraft): string {
  const at = new Date(stored.savedAt)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(at.getHours())}:${pad(at.getMinutes())}`
}

function diffKindLabel(kind: string): string {
  switch (kind) {
    case 'ADDED': return t('apitest.run.diffAdded')
    case 'REMOVED': return t('apitest.run.diffRemoved')
    case 'TYPE_CHANGED': return t('apitest.run.diffTypeChanged')
    default: return t('apitest.run.diffValueChanged')
  }
}

function diffKindTagType(kind: string): 'success' | 'danger' | 'warning' | 'info' {
  switch (kind) {
    case 'ADDED': return 'success'
    case 'REMOVED': return 'danger'
    case 'TYPE_CHANGED': return 'warning'
    default: return 'info'
  }
}
const runPollTimedOut = ref(false)
let runPollTimer: ReturnType<typeof setTimeout> | null = null

/** Environments are the project's own list; a single one is picked for the
 *  user (a value that can be derived must not be left as a blank field they
 *  have to fill), while a real choice of two or more stays with the user. */
async function loadProjectEnvs(): Promise<void> {
  const pid = projectId.value
  if (pid === null) {
    projectEnvs.value = []
    runEnvId.value = null
    return
  }
  try {
    const envs = await getProjectEnvs(pid)
    projectEnvs.value = envs.map((e) => ({ id: e.id, name: e.name }))
    const stillThere = projectEnvs.value.some((e) => e.id === runEnvId.value)
    if (!stillThere) {
      runEnvId.value = projectEnvs.value.length === 1 ? projectEnvs.value[0].id : null
    }
  } catch {
    // unreadable env list: the dispatch pre-check below names the gap instead
    // of inventing a default environment.
    projectEnvs.value = []
  }
}

const runStatusView = computed(() => apiRunStatusMeta(currentRun.value?.status ?? null))

// Env list follows the header project context (single source) at setup and on
// every switch; the poll timer dies with the page so a left page keeps no work.
watch(projectId, () => { void loadProjectEnvs() }, { immediate: true })

// The results column follows the inspected run: read once per finished run so
// the panel shows the recorded exchange without opening the drawer. Declared
// after `currentRun` exists — a setup-time evaluation of its getter must not
// read the ref before initialisation.
watch(
  () => {
    const run = currentRun.value
    return run === null ? '' : `${run.id}:${run.status}`
  },
  () => {
    const run = currentRun.value
    if (run === null) {
      void refreshPanelExchange()
      return
    }
    if (apiRunInFlight(run.status)) return
    void refreshPanelExchange()
    if (narrowResults.value && activeTab.value !== 'results') resultBadge.value = true
  },
)
onBeforeUnmount(() => {
  stopRunPoll()
  if (narrowQuery !== null) {
    narrowQuery.removeEventListener('change', syncNarrowResults)
    narrowQuery = null
  }
})

function stopRunPoll(): void {
  if (runPollTimer !== null) {
    clearTimeout(runPollTimer)
    runPollTimer = null
  }
}

/** Bounded poll: one read per tick, only while the ledger says queued. */
function pollRun(runId: number, requestIdForHistory: number, deadline: number): void {
  stopRunPoll()
  const tick = async (): Promise<void> => {
    if (Date.now() > deadline) {
      runPollTimedOut.value = true
      runningRequestId.value = null
      runBusy.value = false
      runPollTimer = null
      return
    }
    try {
      const fresh = await getRun(runId)
      currentRun.value = fresh
      if (!apiRunInFlight(fresh.status)) {
        runningRequestId.value = null
        runBusy.value = false
        runPollTimer = null
        await loadRequestRuns(requestIdForHistory)
        return
      }
    } catch {
      // a single unreadable tick never kills the window — the next tick retries
      // and the deadline still ends the run honestly.
    }
    runPollTimer = setTimeout(() => void tick(), RUN_POLL_INTERVAL_MS)
  }
  runPollTimer = setTimeout(() => void tick(), RUN_POLL_INTERVAL_MS)
}

/** Request-level history (newest first); a failed read leaves the previous
 *  window visible instead of blanking it. */
async function loadRequestRuns(id: number | null = requestId.value): Promise<void> {
  if (id === null) {
    requestRuns.value = []
    return
  }
  runsLoading.value = true
  try {
    requestRuns.value = await listRunsByRequest(id)
  } catch {
    // interceptor already reported the read failure
  } finally {
    runsLoading.value = false
  }
}

function openRunRow(run: ApiRunItem): void {
  currentRun.value = run
  runPollTimedOut.value = false
  if (apiRunInFlight(run.status)) {
    runningRequestId.value = run.requestId
    runBusy.value = true
    pollRun(run.id, run.requestId, Date.now() + RUN_POLL_BUDGET_MS)
  }
}

/**
 * Recorded exchange drawer: what this run actually sent and received.
 *
 * The snapshot is read on open instead of eagerly for every history row — the
 * payloads are large and only one row is being inspected. A run whose snapshot
 * is unavailable keeps the server's own sentence on screen (never a blank
 * panel with a generic failure), so the user learns which run to inspect and
 * what to do instead.
 */
const exchangeOpen = ref(false)
const exchangeLoading = ref(false)
const exchangeError = ref('')
const exchange = ref<ApiRunExchange | null>(null)
const exchangeRunId = ref<number | null>(null)

async function openExchange(run: ApiRunItem | null): Promise<void> {
  if (run === null) return
  exchangeRunId.value = run.id
  exchange.value = null
  exchangeError.value = ''
  exchangeOpen.value = true
  exchangeLoading.value = true
  try {
    exchange.value = await getRunExchange(run.id)
  } catch (e) {
    exchangeError.value = bizErrorMsg(e, t('apitest.run.exchangeLoadFail'))
  } finally {
    exchangeLoading.value = false
  }
}

/**
 * Offline re-judge: the edited assertion payload goes to the judge-only door,
 * which replays the executor's own verdict on the recorded response — the
 * request is never sent again. The answer is a new run row, so the history and
 * the results column follow the same path a fresh run takes.
 */
async function submitRejudge(runId: number | null | undefined, assertionsJson: string): Promise<void> {
  if (runId === null || runId === undefined) return
  try {
    const created = await rejudgeRun(runId, assertionsJson)
    ElMessage.success(t('apitest.run.rejudgeQueued'))
    exchangeOpen.value = false
    currentRun.value = created
    await loadRequestRuns(created.requestId)
    if (apiRunInFlight(created.status)) {
      runningRequestId.value = created.requestId
      runBusy.value = true
      pollRun(created.id, created.requestId, Date.now() + RUN_POLL_BUDGET_MS)
    } else {
      runningRequestId.value = null
      runBusy.value = false
    }
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.run.rejudgeFail')))
  }
}

/** Save, then launch: validation and persistence both happen before the
 *  dispatch, so "what I see on screen" is exactly what gets sent. */
async function saveAndRun(): Promise<void> {
  if (runBusy.value) return
  if (runEnvId.value === null) {
    ElMessage.error(projectEnvs.value.length === 0
      ? t('apitest.run.envMissingNone')
      : t('apitest.run.envRequired'))
    return
  }
  const savedId = await saveRequest()
  if (savedId === null) return
  runPollTimedOut.value = false
  runBusy.value = true
  try {
    const created = await createRun({ requestId: savedId, envId: runEnvId.value })
    currentRun.value = created
    runningRequestId.value = savedId
    await loadRequestRuns(savedId)
    if (apiRunInFlight(created.status)) {
      pollRun(created.id, savedId, Date.now() + RUN_POLL_BUDGET_MS)
    } else {
      runningRequestId.value = null
      runBusy.value = false
    }
  } catch (e) {
    runningRequestId.value = null
    runBusy.value = false
    ElMessage.error(bizErrorMsg(e, t('apitest.run.dispatchFail')))
  }
}

/**
 * Run one interface together with its dependency closure (the "run with
 * predecessors" one-click).
 *
 * The closure read answers three questions before anything is queued: which
 * earlier producers the variables need, how many extra interfaces that means,
 * and which keys nobody can supply. Open keys keep the one-click disabled with
 * the key names spelled out — closing them is pool or ordering work, not a
 * retry. A clean closure pins predecessors + target in core (tree order) and
 * lands on the run-set drawer focused on the new ledger, so the process tail
 * and the variable flow are watched in one place.
 */
const closureBusy = ref(false)
const closureHint = ref<RunSetClosureView | null>(null)
const closureGate = computed(() => closureRunGate(closureHint.value))
const runSetFocusId = ref<number | null>(null)

async function loadClosureHint(id: number | null): Promise<void> {
  closureHint.value = null
  if (id === null || collectionId.value === null) return
  const collection = collectionId.value
  try {
    const hint = await getRunSetClosure(collection, id)
    // A late answer for an abandoned request never lands on the open one.
    if (requestId.value !== id || collectionId.value !== collection) return
    closureHint.value = hint
  } catch {
    // The hint is additive: an unreadable graph leaves the one-click free and
    // the click itself recomputes before launching.
  }
}

function openRunSetHistory(): void {
  runSetFocusId.value = null
  runSetDrawerOpen.value = true
}

/**
 * A watched run set reached a terminal state: the rail briefs (pass strip and
 * per-request outcome lamp) re-read silently so the newest outcome shows up
 * without a reload or a second prompt (zero-touch re-read).
 */
function onRunSetSettled(): void {
  void ensureLoaded(collectionId.value, true)
}

async function runWithClosure(): Promise<void> {
  if (closureBusy.value || runBusy.value) return
  if (collectionId.value === null) {
    ElMessage.warning(t('apitest.pickCollectionFirst'))
    return
  }
  if (runEnvId.value === null) {
    ElMessage.error(projectEnvs.value.length === 0
      ? t('apitest.run.envMissingNone')
      : t('apitest.run.envRequired'))
    return
  }
  const savedId = await saveRequest()
  if (savedId === null) return
  closureBusy.value = true
  try {
    const closure = await getRunSetClosure(collectionId.value, savedId)
    closureHint.value = closure
    if (closure.missingKeys.length > 0) {
      ElMessage.error(t('apitest.run.closureMissingKeys', { keys: closure.missingKeys.join(', ') }))
      return
    }
    const created = await createClosureRunSet({
      collectionId: collectionId.value,
      envId: runEnvId.value,
      name: '',
      interruptionMode: 'STOP_ON_ASSERT_FAIL',
      requestId: savedId,
    })
    runSetFocusId.value = created.id
    runSetDrawerOpen.value = true
    ElMessage.success(closure.extraRuns > 0
      ? t('apitest.run.closureStarted', { count: closure.extraRuns })
      : t('apitest.run.closureSoloStarted'))
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('apitest.run.closureFail')))
  } finally {
    closureBusy.value = false
  }
}

/**
 * Draft run & "what will be sent" preview.
 *
 * Both feed the editor's current form into the same server-side assembly a
 * saved run uses, so an unsaved edit can be tried — or inspected — without
 * writing the definition first. The JSON texts are parsed into nodes because
 * the server reads a textual node as one JSON string value.
 */
const draftRunBusy = ref(false)
const previewOpen = ref(false)
const previewLoading = ref(false)
const previewError = ref('')
const previewExchange = ref<ApiRunExchange | null>(null)

function parseJsonText(raw: string, fallback: string): unknown {
  try {
    return JSON.parse(raw)
  } catch {
    return JSON.parse(fallback)
  }
}

function buildDraftJson(): string {
  return JSON.stringify({
    method: formMethod.value,
    urlPath: formUrlPath.value,
    protocol: formProtocol.value,
    headers: [],
    body: formBody.value,
    auth: parseJsonText(formAuth.value, '{}'),
    assertions: parseJsonText(formAssertions.value, '[]'),
    precondition: parseJsonText(formPrecondition.value, '{}'),
    loop: parseJsonText(formLoop.value, '{}'),
  })
}

/** The draft doors anchor on a saved request row; a request that has never
 *  been saved names the fix instead of failing later on the server. */
function draftAnchorReady(): boolean {
  if (requestId.value !== null) return true
  ElMessage.warning(t('apitest.run.draftNeedSaved'))
  return false
}

async function runDraft(): Promise<void> {
  if (draftRunBusy.value || runBusy.value || !draftAnchorReady()) return
  if (runEnvId.value === null) {
    ElMessage.error(projectEnvs.value.length === 0
      ? t('apitest.run.envMissingNone')
      : t('apitest.run.envRequired'))
    return
  }
  runPollTimedOut.value = false
  draftRunBusy.value = true
  runBusy.value = true
  try {
    const created = await createDraftRun({
      requestId: requestId.value as number,
      envId: runEnvId.value,
      draftJson: buildDraftJson(),
    })
    currentRun.value = created
    runningRequestId.value = requestId.value
    await loadRequestRuns(requestId.value)
    if (apiRunInFlight(created.status)) {
      pollRun(created.id, requestId.value as number, Date.now() + RUN_POLL_BUDGET_MS)
    } else {
      runningRequestId.value = null
      runBusy.value = false
    }
  } catch (e) {
    runningRequestId.value = null
    runBusy.value = false
    ElMessage.error(bizErrorMsg(e, t('apitest.run.dispatchFail')))
  } finally {
    draftRunBusy.value = false
  }
}

/** Page hotkeys, kept next to the three actions they fire: R runs the draft,
 *  S saves, Ctrl/⌘+Enter saves and runs. Bare letters stay inert while a
 *  field has focus or a dialog is open (the matcher owns those gates). */
useActionHotkeys([
  { key: 'r', run: () => { void runDraft() }, enabled: () => !runBusy.value && !draftRunBusy.value },
  { key: 's', run: () => { void saveRequest() }, enabled: () => !saving.value },
  { key: 'Enter', ctrlOrMeta: true, run: () => { void saveAndRun() }, enabled: () => !runBusy.value },
])

async function openDraftPreview(target: 'drawer' | 'panel' = 'drawer'): Promise<void> {
  if (!draftAnchorReady()) return
  if (target === 'drawer') previewOpen.value = true
  previewLoading.value = true
  previewError.value = ''
  previewExchange.value = null
  try {
    const preview = await previewDraftRun({
      requestId: requestId.value as number,
      envId: runEnvId.value,
      draftJson: buildDraftJson(),
    })
    previewExchange.value = {
      taskId: 0,
      request: preview.request,
      response: '',
      assertions: preview.assertions,
      truncated: false,
      rawBytes: 0,
    }
  } catch (e) {
    previewError.value = bizErrorMsg(e, t('apitest.run.previewFail'))
  } finally {
    previewLoading.value = false
  }
}

async function removeRequest(): Promise<void> {
  if (requestId.value === null) return
  try {
    await ElMessageBox.confirm(t('apitest.deleteRequestConfirm'), t('apitest.delete'), { type: 'warning' })
    await deleteRequest(requestId.value)
    ElMessage.success(t('apitest.deleteOk'))
    newRequest()
    await loadRequests()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    ElMessage.error(bizErrorMsg(e, t('apitest.deleteFail')))
  }
}

/** Reindent the JSON request body with 2 spaces; an invalid payload is left
 *  untouched with a plain-word toast (no silent rewrite of user text). */
function formatRequestBody(): void {
  const raw = formBody.value.trim()
  if (raw === '') return
  try {
    formBody.value = JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    ElMessage.warning(t('apitest.formatBodyFail'))
  }
}

/** Perf entry: jump to the workbench wizard carrying an asset-reference query
 *  (URL assembly/validation all belong to the wizard + core single point). */
function saveAsPerfScenario(): void {
  if (requestId.value === null || collectionId.value === null || projectId.value === null) return
  void router.push({
    path: '/perf',
    query: {
      upgradeProject: String(projectId.value),
      upgradeCollection: String(collectionId.value),
      upgradeRequest: String(requestId.value),
    },
  })
}

/** §12a item 1 send side: jump to the mock docs page carrying the project pre-filter. */
function jumpToMockDocs(): void {
  if (projectId.value === null) return
  void router.push({ path: '/mock/docs', query: { projectId: projectId.value, source: 'openapi' } })
}

/** Collection-run : launch dialog + result drawer. */
const runSetDialogOpen = ref(false)
const runSetDrawerOpen = ref(false)

const currentCollectionName = computed(() =>
  collections.value.find((c) => c.id === collectionId.value)?.name ?? '')

/** Interface-count badge source: the list payload stays honest — when the
 * server-side count column is absent, the rail shows the loaded size of the
 * picked segment only and renders nothing for the others (never a fake 0). */
function collectionCount(c: ApiCollectionItem): number | null {
  if (typeof c.requestCount === 'number') return c.requestCount
  return c.id === collectionId.value ? requests.value.length : null
}

/** Header context switched the project (or pruned it): reload the whole segment. */
watch(projectId, async (v, old) => {
  if (v === old) return
  collectionId.value = v === null ? null : collectionId.value
  await loadStepAliases()
  await loadCollections()
  if (collectionId.value !== null) await loadRequests()
})

// followTick bump = the header drove a project switch (deep-link/prune):
// reload so the rail follows the context instead of the stale segment.
watch(followTick, async () => {
  await loadStepAliases()
  await loadCollections()
  if (collectionId.value !== null) await loadRequests()
})

onMounted(async () => {
  // Narrow viewport folds the results column into a workspace tab; the media
  // query listener is the single switch (no resize handler, no polling).
  if (typeof window.matchMedia === 'function') {
    narrowQuery = window.matchMedia(RESULT_NARROW_QUERY)
    syncNarrowResults()
    narrowQuery.addEventListener('change', syncNarrowResults)
  }
  // the factory demo deep link resolves BEFORE the segment loads.
  // projectCode -> visible-domain project (auth.projects = /me snapshot: a
  // code the user cannot see is ignored, never force-selected — zero privilege
  // widening), landed through the page-context single source (syncToContext).
  const demoPid = routeProjectCode ? demoProjectIdFor(routeProjectCode) : null
  if (demoPid !== null && projectId.value !== demoPid) {
    projectId.value = demoPid
    syncToContext()
  }
  await loadStepAliases()
  await loadCollections()
  // addressable state: a collectionId in the URL wins over the auto-first pick
  // (a shared or refreshed link belongs on the set it names). The restore
  // window suppresses the writer so landing the set cannot drop the request
  // target this same link carries.
  const deepLink = parseApiTestDeepLink(route.query as Record<string, unknown>)
  // The pane key is standalone: it addresses a view, not a target, so it can
  // land before (and independently of) the set/request restore below.
  activeTab.value = deepLink.tab
  if (deepLink.collectionId !== null && collectionId.value === null) {
    const flatRail = collections.value.flatMap((c) => [c, ...c.children])
    const targetSet = flatRail.find((c) => c.id === deepLink.collectionId)
    if (targetSet) {
      restoringDeepLink = true
      try {
        await selectCollection(targetSet)
      } finally {
        restoringDeepLink = false
      }
    }
  }
  // collectionName lands the rail on the seeded demo collection (flat = the
  // two-level tree the rail already renders). Missing seed = honest absence:
  // auto-first stays, the empty-state pointer offers the same door again.
  if (routeCollectionName) {
    const landed = await landOnDemoCollection(routeCollectionName)
    if (landed) return
  }
  if (collections.value.length > 0 && collectionId.value === null) {
    await selectCollection(collections.value[0])
  }
  // origin jump: a promoted case links back to its exact source request —
  // the auto-first rule would open the wrong one, so a query requestId wins
  // and relocates the collection selection to the request's owning collection.
  const qr = Number(Array.isArray(route.query.requestId) ? route.query.requestId[0] : route.query.requestId)
  if (Number.isInteger(qr) && qr > 0) {
    try {
      const req = await getRequest(qr)
      const flat = collections.value.flatMap((c) => [c, ...c.children])
      if (flat.some((c) => c.id === req.collectionId)) {
        collectionId.value = req.collectionId
        await loadRequests()
      }
      openRequest(req)
    } catch {
      // unreadable/foreign request: the interceptor already toasts — keep the
      // auto-first state instead of a broken deep link.
    }
  }
  // The pane key must survive the restore above: the set landing resets the
  // visible pane to the editor, so a link that named another pane re-applies
  // it last (the restore window kept the key in the URL untouched).
  activeTab.value = parseApiTestDeepLink(route.query as Record<string, unknown>).tab
})

// (apitest segment): a landed collection-defaults draft converges this
// page silently — the rail row re-reads, and an open defaults dialog swaps
// only the fields the user has not touched (iron rule 3, zero prompts, no
// page jump). A landed contract version marks imported requests stale
// server-side (markImportedRequestsStale), so the stale/mock-stale/promotion
// badges converge on the same signal through a silent request re-read.
useObjectSync({
  watch: ['APITEST_WRITE'],
  onSync: () => void syncLandedCollectionDefaults(),
})
useObjectSync({
  watch: ['APISPEC_WRITE'],
  onSync: () => void loadRequests(),
})

async function syncLandedCollectionDefaults(): Promise<void> {
  await loadCollections()
  if (!defaultsDialogOpen.value || !defaultsBaseline.value) return
  const cur = collections.value.find((c) => c.id === collectionId.value)
  if (!cur) return
  const baseline = defaultsBaseline.value
  if (JSON.stringify(defaultsHeaderRows.value) === JSON.stringify(parseCollectionHeaderRows(baseline.headersJson))) {
    defaultsHeaderRows.value = parseCollectionHeaderRows(cur.headersJson)
    baseline.headersJson = cur.headersJson ?? ''
  }
  if (defaultsAuth.value === baseline.authJson) {
    defaultsAuth.value = cur.authJson || '{}'
    baseline.authJson = defaultsAuth.value
  }
}
</script>

<template>
  <!-- tp-page-root-exempt: root carries its own 16px padding (live-measured
       1440x900), content edge gap present without the theme .page-root. -->
  <div class="api-test-page" data-test="api-test-page">
    <div class="ap-workbench">
      <!-- ================= left rail: two visible lists ================= -->
      <aside class="ap-rail" data-test="apitest-rail" :style="{ flex: `0 0 ${railWidth}px`, width: `${railWidth}px` }">
        <!-- stage 2: right-edge grabber (6px hit area, hover highlight —
 same shape as the global sidebar resizer; dblclick resets). -->
        <div class="ap-rail-resizer" data-test="apitest-rail-resizer"
          @mousedown="railResizeStart" @dblclick="railResizeReset"></div>
        <div class="ap-rail-top">
          <ProjectOwnerEcho />
          <!-- Project-level doors live here, not on a mixed toolbar .
 case 1: an invalid deep-linked project closes the doors the
 same way an empty header pick does (honest absence, no writes
 into a project that does not exist). -->
          <el-dropdown trigger="click" data-test="apitest-datasource-menu">
            <el-button size="small" :disabled="projectMissing">
              {{ t('apitest.dataSource.menu') }}<el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item data-test="apitest-import-from-spec-btn" :disabled="projectMissing" @click="importWizardOpen = true">
                  {{ t('apitest.specImport.entry') }}
                </el-dropdown-item>
                <el-dropdown-item data-test="apitest-subscription-btn" :disabled="projectMissing" @click="subscriptionOpen = true">
                  {{ t('apitest.subscription.entry') }}
                </el-dropdown-item>
                <!-- §12a item 1 send side: contract page -> mock docs with the
                     project pre-filter; door hidden without the perm:mock:read mirror. -->
                <el-dropdown-item
                  v-if="!projectMissing && auth.hasPerm('perm:mock:read')"
                  data-test="apitest-view-in-mock"
                  @click="jumpToMockDocs"
                >
                  {{ t('apitest.viewInMock') }}
                </el-dropdown-item>
                <!-- Contract-to-mock entry: same permission key as both bridge doors. -->
                <el-dropdown-item
                  v-if="!projectMissing && auth.hasPerm('perm:mock:write')"
                  data-test="apitest-stub-direct-btn"
                  @click="stubDirectOpen = true"
                >
                  {{ t('apitest.stubImport.entry') }}
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>

        <div class="ap-rail-section" data-test="apitest-collection-list">
          <div class="ap-rail-head">
            <el-input
              v-model="collectionKeyword"
              data-test="apitest-collection-filter"
              :placeholder="t('apitest.collectionFilterPh')"
              :prefix-icon="Search"
              clearable
              size="small"
              class="ap-rail-search"
            />
            <!-- Create entry gated by the header context (rule 2: no post-hoc
 generic error). case 1: an invalid deep-linked project
 closes the door with the same plain-word guidance instead of
 inviting a collection inside a project that does not exist. -->
            <el-tooltip
              :disabled="!projectMissing"
              :content="t(projectInvalid ? 'apitest.projectInvalidHint' : 'apitest.pickProjectInHeader')"
              placement="top"
            >
              <span>
                <el-button
                  data-test="apitest-new-collection-btn"
                  size="small"
                  type="primary"
                  plain
                  :disabled="projectMissing"
                  @click="addCollection"
                >
                  {{ t('apitest.newCollection') }}
                </el-button>
              </span>
            </el-tooltip>
          </div>

          <p class="ap-concept-hint" data-test="apitest-collection-concept">{{ t('apitest.collectionConcept') }}</p>

          <div v-if="projectInvalid" class="ap-rail-empty" data-test="apitest-project-invalid">
            <EmptyState
              :title="t('apitest.projectInvalid')"
              :hint="t('apitest.projectInvalidHint')"
            />
          </div>
          <div v-else-if="projectId === null" class="ap-rail-empty">
            <EmptyState :title="t('apitest.pickProjectInHeader')" />
          </div>
          <div v-else-if="railRows.length === 0" class="ap-rail-empty">
            <EmptyState
              :title="railEmptyCopy.title"
              :hint="railEmptyCopy.hint"
            />
          </div>
          <ul
            v-else
            ref="collectionListEl"
            class="ap-card-list"
            data-test="apitest-collection-rows"
            @scroll.passive="onCollectionListScroll"
          >
            <li v-if="railPadTop > 0" class="ap-window-pad" :style="{ height: `${railPadTop}px` }" aria-hidden="true" />
            <li
              v-for="row in railVisible"
              :key="row.collection.id"
              class="ap-collection-card"
              :class="{
                'is-active': row.collection.id === collectionId,
                'is-child': row.depth > 0,
                'is-match': row.matched,
              }"
              :data-test="`apitest-collection-card-${row.collection.id}`"
              data-windowed-row
              @click="selectCollection(row.collection)"
            >
              <button
                v-if="row.hasChildren"
                class="ap-collection-fold"
                :aria-label="row.collapsed ? t('apitest.expandCollection') : t('apitest.collapseCollection')"
                :aria-expanded="!row.collapsed"
                :data-test="`apitest-collection-fold-${row.collection.id}`"
                @click.stop="toggleCollectionFold(row)"
              >
                <el-icon><ArrowRight v-if="row.collapsed" /><ArrowDown v-else /></el-icon>
              </button>
              <span v-else class="ap-collection-fold is-placeholder" aria-hidden="true"></span>
              <span class="ap-card-name">{{ row.collection.name }}</span>
              <el-tag
                v-if="collectionCount(row.collection) !== null"
                size="small"
                type="info"
                data-test="apitest-collection-count"
              >
                {{ t('apitest.requestCountBadge', { count: collectionCount(row.collection)! }) }}
              </el-tag>
              <!-- Result-first strip: the selected collection's last ten set
                   outcomes, one chip per run, newest first. Other rows stay
                   quiet on purpose (eager history reads would fan out per row
                   on a long rail). -->
              <span
                v-if="row.collection.id === collectionId && briefOf(row.collection.id).strip.length > 0"
                class="ap-passrate"
                data-test="apitest-collection-passrate"
                :title="t('apitest.run.runBrief.recentSets', { count: briefOf(row.collection.id).strip.length })"
              >
                <el-tag
                  v-for="(setStatus, idx) in briefOf(row.collection.id).strip"
                  :key="idx"
                  size="small"
                  effect="dark"
                  :type="tagTypeOf(setToneOf(setStatus))"
                  class="ap-passrate-chip"
                />
              </span>
              <!-- Row actions folded into one more-dropdown (≤3-button discipline).
                   Commands act on THIS row's collection, not the picked one. -->
              <el-dropdown
                trigger="click"
                data-test="apitest-collection-more"
                @command="(cmd: string) => { if (cmd === 'rename') renameCollectionRow(row.collection); else if (cmd === 'defaults') openDefaultsFor(row.collection); else if (cmd === 'delete') removeCollectionRow(row.collection) }"
              >
                <button class="ap-more-btn" :aria-label="t('apitest.collectionMore')" @click.stop>
                  <el-icon><ArrowDown /></el-icon>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="rename">{{ t('apitest.renameCollection') }}</el-dropdown-item>
                    <el-dropdown-item command="defaults" data-test="apitest-collection-defaults-item">{{ t('apitest.collectionDefaults') }}</el-dropdown-item>
                    <el-dropdown-item command="delete">{{ t('apitest.delete') }}</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </li>
            <li v-if="railPadBottom > 0" class="ap-window-pad" :style="{ height: `${railPadBottom}px` }" aria-hidden="true" />
          </ul>
        </div>

        <!-- Collection-run entry stays on the card area (ruling: dialog only
 changes host position — dialog/drawer components untouched). -->
        <div v-if="collectionId !== null" class="ap-run-bar">
          <el-button
            type="primary"
            size="small"
            data-test="apitest-run-collection-btn"
            @click="runSetDialogOpen = true"
          >
            {{ t('apitest.runSet.entry') }}
          </el-button>
          <el-button size="small" data-test="apitest-runset-history-btn" @click="openRunSetHistory">
            {{ t('apitest.runSet.historyEntry') }}
          </el-button>
        </div>

        <div class="ap-rail-section" data-test="apitest-request-list">
          <!-- b: rail two-state switch (browse rows / flow view).
 The flow pane is a mode of THIS section — collection cards and
 the workspace stay untouched, no second page, no tab bar. -->
          <div class="ap-rail-view-switch" data-test="apitest-flow-toggle" role="group" :aria-label="t('apitest.flow.toggleAria')">
            <el-button
              size="small"
              :plain="railView === 'browse'"
              :type="railView === 'browse' ? 'primary' : 'default'"
              data-test="apitest-flow-browse-btn"
              @click="railView = 'browse'"
            >
              {{ t('apitest.flow.viewBrowse') }}
            </el-button>
            <el-button
              size="small"
              :plain="railView === 'flow'"
              :type="railView === 'flow' ? 'primary' : 'default'"
              data-test="apitest-flow-flow-btn"
              @click="railView = 'flow'"
            >
              {{ t('apitest.flow.viewFlow') }}
            </el-button>
          </div>
          <div class="ap-rail-head">
            <el-input
              v-model="requestKeyword"
              v-show="railView === 'browse'"
              data-test="apitest-request-filter"
              :placeholder="t('apitest.requestFilterPh')"
              :prefix-icon="Search"
              clearable
              size="small"
              class="ap-rail-search"
            />
            <el-button
              size="small"
              plain
              data-test="apitest-new-request-btn"
              :disabled="collectionId === null"
              @click="newRequest"
            >
              {{ t('apitest.newRequest') }}
            </el-button>
            <el-tooltip :content="reorderBlockedReason || t('apitest.reorder.tip')" placement="top">
              <span>
                <el-button
                  size="small"
                  plain
                  data-test="apitest-reorder-btn"
                  :disabled="reorderDisabled"
                  @click="reorderOpen = true"
                >
                  {{ t('apitest.reorder.entry') }}
                </el-button>
              </span>
            </el-tooltip>
          </div>
          <!-- Interface source lens: the stored requests of this collection,
 or the contract endpoints of the project's anchored spec with this
 collection's requests folded in. Same table, same create channel. -->
          <div
            v-if="railView === 'browse'"
            class="ap-interface-source"
            role="group"
            :aria-label="t('apitest.interfaces.toggleAria')"
            data-test="apitest-interface-source-toggle"
          >
            <el-button
              size="small"
              :plain="interfaceSource !== 'collection'"
              :type="interfaceSource === 'collection' ? 'primary' : 'default'"
              data-test="apitest-interface-source-collection"
              @click="interfaceSource = 'collection'"
            >
              {{ t('apitest.interfaces.sourceCollection') }}
            </el-button>
            <el-button
              size="small"
              :plain="interfaceSource !== 'all'"
              :type="interfaceSource === 'all' ? 'primary' : 'default'"
              data-test="apitest-interface-source-all"
              @click="interfaceSource = 'all'"
            >
              {{ t('apitest.interfaces.sourceAll') }}
            </el-button>
          </div>
          <div v-if="collectionId === null" class="ap-rail-empty">
            <EmptyState :title="t('apitest.pickCollectionHint')" />
          </div>
          <RequestReorderPanel
            v-else-if="reorderOpen"
            :requests="requests"
            :saving="reorderSaving"
            @save="saveRequestOrder"
            @close="reorderOpen = false"
          />
          <!-- b flow pane: mutually exclusive with the browse
 rows (one v-if chain, one row source — no second state copy). -->
          <div v-else-if="railView === 'flow'" class="ap-flow-pane" data-test="apitest-flow-pane">
            <div class="ap-flow-head">
              <p class="ap-flow-caption">{{ t('apitest.flow.caption') }}</p>
              <!-- whole-flow promotion entry — one door call
 freezes the exact rail order into ONE regression case.
 Disabled with a plain-language reason while no collection
 is picked / the flow is empty (prevention posture shared
 with the reorder entry). -->
              <el-tooltip :content="flowPromoteBlockedReason || t('apitest.flowPromote.tip')" placement="top">
                <span>
                  <el-button
                    size="small"
                    plain
                    :loading="flowPromoting"
                    data-test="apitest-flow-promote-btn"
                    :disabled="flowPromoteDisabled"
                    @click="promoteWholeFlow"
                  >
                    {{ t('apitest.flowPromote.entry') }}
                  </el-button>
                </span>
              </el-tooltip>
            </div>
            <el-input
              v-model="flowKeyword"
              size="small"
              clearable
              class="ap-rail-search"
              data-test="apitest-flow-search"
              :placeholder="t('apitest.flow.searchPh')"
              :prefix-icon="Search"
            />
            <el-alert
              v-if="flowError"
              class="ap-flow-error"
              type="error"
              :closable="false"
              show-icon
              data-test="apitest-flow-error"
              :title="flowError"
            />
            <!-- empty-state pointer to the factory demo journey
 page-context single source; an invisible seed answers in
 plain words (demoMissing), never a silent failure. The
 wrapper carries the door anchor — EmptyState keeps its own
 data-test="empty-state" (global contracts) and its action
 button (data-test="empty-action") stays the click target. -->
            <div v-else-if="!flowLoading && flowSteps.length === 0" class="ap-rail-empty" data-test="apitest-flow-empty">
              <div data-test="apitest-flow-demo-btn">
                <EmptyState
                  :title="t('apitest.flow.empty')"
                  :hint="t('apitest.flow.emptyHint')"
                  :action-text="t('apitest.flow.demoAction')"
                  @action="openFlowDemoEntry"
                />
              </div>
            </div>
            <ul
              v-else
              ref="flowListEl"
              v-loading="flowLoading"
              class="ap-row-list"
              data-test="apitest-flow-rows"
              @scroll.passive="onFlowListScroll"
            >
              <li v-if="flowPadTop > 0" class="ap-window-pad" :style="{ height: `${flowPadTop}px` }" aria-hidden="true" />
              <li
                v-for="step in flowVisible"
                :key="step.requestId"
                class="ap-request-row ap-flow-row"
                data-windowed-row
                :class="{ 'is-active': step.requestId === requestId }"
                :data-test="`apitest-flow-row-${step.seqNo}`"
                @click="openFlowRequest(step.requestId)"
              >
                <span class="ap-flow-seq mono">#{{ step.seqNo }}</span>
                <el-tag size="small" :type="step.method === 'GET' ? 'success' : step.method === 'DELETE' ? 'danger' : 'warning'" class="ap-method-tag">
                  {{ step.method }}
                </el-tag>
                <span class="ap-row-name">{{ step.name }}</span>
                <span v-if="summaryOf(step.requestId).pre" class="ap-flow-chips">
                  <el-tag size="small" type="info" data-test="apitest-flow-pre-tag">
                    {{ t(summaryOf(step.requestId).pre!.key, summaryOf(step.requestId).pre!.params) }}
                  </el-tag>
                </span>
                <span v-if="summaryOf(step.requestId).loop" class="ap-flow-chips">
                  <el-tag size="small" type="info" data-test="apitest-flow-loop-tag">
                    {{ t(summaryOf(step.requestId).loop!.key, summaryOf(step.requestId).loop!.params) }}
                  </el-tag>
                  <!-- until mode has no room for the gap inside its sentence,
                       so the delay renders as its own chip; count mode folds
                       the gap into the wording (loopCountDelay) — never both. -->
                  <el-tag v-if="summaryOf(step.requestId).loop!.key === 'apitest.flow.loopUntil' && summaryOf(step.requestId).loop!.params.delay" size="small" type="info" effect="plain">
                    {{ t('apitest.flow.delayTip', { delay: summaryOf(step.requestId).loop!.params.delay }) }}
                  </el-tag>
                </span>
                <span v-if="step.deps.length > 0" class="ap-flow-chips">
                  <el-tag
                    v-for="dep in step.deps"
                    :key="`${step.requestId}-${dep.key}-${dep.producerRequestId}`"
                    size="small"
                    :type="dep.producerEarlier ? 'info' : 'warning'"
                    data-test="apitest-flow-dep-tag"
                  >
                    {{ dep.producerEarlier
                      ? t('apitest.runSet.depFrom', { key: dep.key, seq: flowSeqById.get(dep.producerRequestId) ?? '?' })
                      : t('apitest.runSet.depForward', { key: dep.key, seq: flowSeqById.get(dep.producerRequestId) ?? '?' }) }}
                  </el-tag>
                </span>
              </li>
              <li v-if="!flowLoading && flowKeyword.trim() && filteredFlowSteps.length === 0 && flowSteps.length > 0"
                  class="ap-rail-empty" data-test="apitest-flow-no-match">
                <EmptyState :title="t('apitest.flow.noMatch')" />
              </li>
              <li v-if="flowPadBottom > 0" class="ap-window-pad" :style="{ height: `${flowPadBottom}px` }" aria-hidden="true" />
            </ul>
          </div>
          <div v-else-if="railView === 'browse' && visibleInterfaceRows.length === 0" class="ap-rail-empty" data-test="apitest-interface-empty">
            <EmptyState
              :title="interfaceEmptyTitle"
              :hint="interfaceEmptyHint"
              :action-text="interfaceSource === 'all' && endpointError ? t('apitest.interfaces.importAction') : ''"
              @action="importWizardOpen = true"
            />
          </div>
          <ul
            v-else
            ref="requestListEl"
            class="ap-row-list"
            data-test="apitest-request-rows"
            @scroll.passive="onRequestListScroll"
          >
            <li v-if="reqPadTop > 0" class="ap-window-pad" :style="{ height: `${reqPadTop}px` }" aria-hidden="true" />
            <li
              v-for="row in reqVisible"
              :key="row.rowKey"
              class="ap-request-row"
              data-windowed-row
              :class="{ 'is-active': row.requestId !== null && row.requestId === requestId, 'is-not-created': row.needsRequest }"
              :data-test="row.requestId !== null ? `apitest-request-row-${row.requestId}` : `apitest-endpoint-row-${row.endpointKey}`"
              @click="openInterfaceRow(row)"
            >
              <el-tag size="small" :type="row.method === 'GET' ? 'success' : row.method === 'DELETE' ? 'danger' : 'warning'" class="ap-method-tag">
                {{ row.method }}
              </el-tag>
              <span class="ap-row-name">{{ row.requestName ?? row.title ?? row.urlPath }}</span>
              <span class="ap-row-path mono">{{ row.urlPath }}</span>
              <!-- Last landed outcome for this interface: dot tone + duration,
                   read from the newest set window; absent until a run exists. -->
              <el-tag
                v-if="row.requestId !== null && briefOf(collectionId).steps[row.requestId]"
                size="small"
                effect="plain"
                :type="runToneTagType(briefOf(collectionId).steps[row.requestId].status)"
                data-test="apitest-request-last-run"
                :title="t('apitest.run.runBrief.lastRun')"
              >
                {{ lastRunDurationText(row.requestId) }}
              </el-tag>
              <el-tag v-if="row.deprecated" size="small" type="info" data-test="apitest-endpoint-deprecated">
                {{ t('apitest.interfaces.deprecated') }}
              </el-tag>
              <el-tag v-if="row.requestId !== null && row.requestId === runningRequestId" size="small" type="primary" :data-test="`apitest-run-badge-${row.requestId}`">
                {{ t('apitest.run.badgeRunning') }}
              </el-tag>
              <el-tag v-if="requestMetaOf(row)?.contractStale" size="small" type="warning" data-test="apitest-stale-tag">
                {{ t('apitest.contractStaleTag') }}
              </el-tag>
              <el-tag v-if="requestMetaOf(row)?.mockStale" size="small" type="warning" data-test="apitest-mock-stale-tag">
                {{ t('apitest.mockStaleTag') }}
              </el-tag>
              <el-button
                v-if="row.needsRequest"
                link
                size="small"
                type="primary"
                data-test="apitest-create-from-endpoint"
                @click.stop="prefillFromEndpoint(row)"
              >
                {{ t('apitest.interfaces.createFromEndpoint') }}
              </el-button>
            </li>
            <li v-if="reqPadBottom > 0" class="ap-window-pad" :style="{ height: `${reqPadBottom}px` }" aria-hidden="true" />
            <li v-if="endpointHasMore" class="ap-interface-more">
              <el-button size="small" :loading="endpointLoading" data-test="apitest-interface-load-more" @click="loadMoreEndpoints">
                {{ t('apitest.interfaces.loadMore', { remaining: endpointTotal - endpointRows.length }) }}
              </el-button>
            </li>
          </ul>
        </div>
      </aside>

      <!-- ================= right: request workspace ================= -->
      <section class="ap-workspace">
        <div class="ap-workspace-head" data-test="apitest-workspace-head">
          <h3 class="ap-workspace-title">{{ formName || t('apitest.newRequest') }}</h3>
          <!-- Request-level actions live in the workspace header .
 stage 4: the two cross-domain exits (promote-to-case, save-as-perf)
 fold into a "More" dropdown so the header keeps exactly one primary
 affordance row — action-area consolidation per the page-responsibility
 rubric; the data-test hooks move onto the dropdown items unchanged. -->
          <div class="ap-workspace-actions">
            <el-dropdown trigger="click" data-test="apitest-more-actions-menu">
              <el-button size="small" data-test="apitest-more-actions-btn">
                {{ t('apitest.moreActions') }}<el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <!-- promotion (real chain): request -> regression case via core
 single point; the badge below is the reverse door back to the case. -->
                  <el-dropdown-item
                    data-test="apitest-promote-btn"
                    :disabled="requestId === null || promoting"
                    @click="promoteCurrentRequest"
                  >
                    {{ t('apitest.promoteToCase') }}
                  </el-dropdown-item>
                  <!-- Save-as-perf-scenario (T275h chain): jumps to the workbench with an
                       asset-reference query; env picking stays in the wizard. -->
                  <el-dropdown-item
                    data-test="apitest-save-as-perf-btn"
                    :disabled="requestId === null || collectionId === null || projectId === null"
                    @click="saveAsPerfScenario"
                  >
                    {{ t('apitest.saveAsPerf') }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button
              data-test="apitest-delete-request-btn"
              size="small"
              type="danger"
              plain
              :disabled="requestId === null"
              @click="removeRequest"
            >
              {{ t('apitest.delete') }}
            </el-button>
            <el-tag
              v-if="currentPromotedCaseId !== null"
              class="ap-promoted-badge"
              type="success"
              size="small"
              data-test="apitest-promoted-badge"
              style="cursor: pointer"
              @click="openPromotedCase"
            >
              {{ t('apitest.promotedTag') }}
            </el-tag>
          </div>
        </div>

        <el-alert
          v-if="currentContractStale"
          class="ap-stale-alert"
          type="warning"
          :closable="false"
          show-icon
          data-test="apitest-stale-alert"
          :title="t('apitest.contractStaleHint')"
        />
        <el-alert
          v-if="currentMockStale"
          class="ap-stale-alert"
          type="warning"
          :closable="false"
          show-icon
          data-test="apitest-mock-stale-alert"
          :title="t('apitest.mockStaleHint')"
        />
        <!-- Interrupted edit recovery: a stored draft is offered, applied only
             on one click, and a discard removes it for good. -->
        <el-alert
          v-if="pendingDraft"
          class="ap-stale-alert"
          type="info"
          :closable="false"
          show-icon
          data-test="apitest-draft-restore"
        >
          <template #title>
            <span class="ap-draft-restore">
              <span data-test="apitest-draft-restore-text">
                {{ t('apitest.run.draftRestoreFound', { time: draftSavedClock(pendingDraft) }) }}
              </span>
              <el-button
                size="small"
                type="primary"
                data-test="apitest-draft-restore-apply"
                @click="applyPendingDraft"
              >
                {{ t('apitest.run.draftRestoreApply') }}
              </el-button>
              <el-button
                size="small"
                data-test="apitest-draft-restore-discard"
                @click="discardPendingDraft"
              >
                {{ t('apitest.run.draftRestoreDiscard') }}
              </el-button>
            </span>
          </template>
        </el-alert>

        <!-- Workspace panes: editor / run process / run history. Every pane
 stays mounted and tabs only toggle visibility, so an unsaved form and a
 live poll both survive a look at the runs. -->
        <el-tabs
          v-model="activeTab"
          class="ap-workspace-tabs"
          data-test="apitest-workspace-tabs"
          @tab-change="onWorkspaceTabChange"
        >
          <el-tab-pane :label="t('apitest.workspace.tabForm')" name="form">
        <div class="ap-form">
          <div class="ap-field-row">
            <label for="apitest-request-name-input">{{ t('apitest.requestName') }}</label>
            <el-input v-model="formName" id="apitest-request-name-input" data-test="apitest-request-name" :placeholder="t('apitest.requestNamePh')" />
            <label for="apitest-method-input">{{ t('apitest.method') }}</label>
            <el-select v-model="formMethod" id="apitest-method-input" data-test="apitest-method-select" style="width: 120px">
              <el-option v-for="m in HTTP_METHODS" :key="m" :value="m" :label="m" />
            </el-select>
            <label for="apitest-protocol-select">{{ t('apitest.protocol') }}</label>
            <el-select v-model="formProtocol" id="apitest-protocol-select" data-test="apitest-protocol-select" style="width: 120px">
              <el-option
                v-for="p in TRANSPORT_PROTOCOLS"
                :key="p"
                :value="p"
                :label="p === 'ws' ? t('apitest.protocolWs') : p === 'wss' ? t('apitest.protocolWss') : p === 'https' ? t('apitest.protocolHttps') : t('apitest.protocolHttp')"
              />
            </el-select>
          </div>
          <div class="ap-field-row">
            <label for="apitest-url-path-input">{{ t('apitest.urlPath') }}</label>
            <el-input v-model="formUrlPath" id="apitest-url-path-input" data-test="apitest-url-path" :placeholder="formProtocol === 'ws' ? t('apitest.urlPathPhWs') : t('apitest.urlPathPh')" @focus="refTarget = { kind: 'url' }" />
          </div>
          <div class="ap-field-col">
            <div class="ap-body-head">
              <label for="apitest-body-input">{{ t('apitest.requestBody') }}</label>
              <!-- stage 4: one-click JSON reindent (2-space). Invalid payloads
 keep the text untouched and say so in plain words. -->
              <el-button
                size="small"
                text
                data-test="apitest-format-body-btn"
                :disabled="formBody.trim() === ''"
                @click="formatRequestBody"
              >
                {{ t('apitest.formatBody') }}
              </el-button>
              <el-button
                size="small"
                text
                data-test="apitest-insert-ref-btn"
                @click="openReferencePicker"
              >
                {{ t('referencePicker.trigger') }}
              </el-button>
            </div>
            <el-input v-model="formBody" id="apitest-body-input" data-test="apitest-request-body" type="textarea" :rows="4" @focus="refTarget = { kind: 'body' }" />
          </div>
          <div class="ap-field-col">
            <!-- assertions = multi-control composite (rows of selectors), no single labelable
                 target: caption is a styled span, inner controls carry their own labels -->
            <span class="ap-caption">{{ t('apitest.assertions') }}</span>
            <AssertionBuilder
              ref="builderRef"
              v-model="formAssertions"
              :protocol="formProtocol"
              :project-id="projectId"
              :aliases="stepAliases"
              @register-alias="onRegisterAlias"
            />
          </div>
          <div class="ap-field-col">
            <!-- orchestration = two independent row groups (precondition/loop),
                 each inner control carries its own label -->
            <span class="ap-caption">{{ t('apitest.orchestration') }}</span>
            <OrchestrationBuilder
              ref="orchestrationRef"
              v-model:precondition="formPrecondition"
              v-model:loop="formLoop"
            />
          </div>
          <div class="ap-field-col">
            <!-- auth = composite section (type select + per-type slots); inner
                 controls carry their own labels, caption is a styled span -->
            <span class="ap-caption">{{ t('apitest.authSection') }}</span>
            <AuthFormEditor
              ref="authRef"
              v-model:auth="formAuth"
              :project-id="projectId"
            />
          </div>
          <!-- final-effective preview. One collapsible section;
 the merge verdict is core-resolver output consumed read-only —
 the page renders chips, never recomputes. Unsaved requests keep
 the toggle disabled with a plain hint (no local guess, no fake). -->
          <div class="ap-field-col" data-test="apitest-effective-section">
            <div class="ap-effective-head">
              <el-button
                size="small"
                text
                data-test="apitest-effective-toggle"
                :disabled="requestId === null"
                @click="toggleEffective"
              >
                {{ t('apitest.effectiveToggle') }}
              </el-button>
              <span v-if="requestId === null" class="ap-effective-hint" data-test="apitest-effective-needs-save">
                {{ t('apitest.effectiveNeedsSave') }}
              </span>
              <el-button
                v-if="effectiveOpen && requestId !== null"
                size="small"
                text
                data-test="apitest-effective-refresh"
                :loading="effectiveLoading"
                @click="refreshEffective"
              >
                {{ t('common.refresh') }}
              </el-button>
            </div>
            <p v-if="effectiveOpen" class="ap-effective-hint">{{ t('apitest.effectivePreviewHint') }}</p>
            <template v-if="effectiveOpen && effectiveData !== null">
              <div class="ap-effective-block">
                <span class="ap-caption">{{ t('apitest.effectiveHeaders') }}</span>
                <div class="ap-effective-rows">
                  <div
                    v-for="row in effectiveData.headers"
                    :key="row.name"
                    class="ap-effective-row"
                    data-test="apitest-effective-header-row"
                  >
                    <code class="ap-effective-name">{{ row.name }}</code>
                    <span class="ap-effective-value">{{ row.value }}</span>
                    <el-tag
                      size="small"
                      :type="row.source === 'collection' ? 'warning' : 'info'"
                      effect="plain"
                      data-test="apitest-effective-source-chip"
                    >
                      {{ row.source === 'collection' ? t('apitest.effectiveSourceCollection') : t('apitest.effectiveSourceRequest') }}
                    </el-tag>
                  </div>
                </div>
              </div>
              <div class="ap-effective-block" data-test="apitest-effective-auth">
                <span class="ap-caption">{{ t('apitest.effectiveAuth') }}</span>
                <el-tag
                  size="small"
                  :type="effectiveData.authSource === 'collection' ? 'warning' : 'info'"
                  effect="plain"
                  data-test="apitest-effective-auth-chip"
                >
                  {{ effectiveAuthLabel(effectiveData.authSource) }}
                </el-tag>
                <span v-if="effectiveData.authSource === 'collection'" class="ap-effective-hint">
                  {{ t('apitest.effectiveFromCollection', { name: effectiveData.collectionName }) }}
                </span>
              </div>
            </template>
          </div>
          <div class="ap-actions">
            <el-select
              v-model="runEnvId"
              size="small"
              clearable
              filterable
              class="ap-run-env"
              data-test="apitest-run-env-select"
              :placeholder="t('apitest.run.envPlaceholder')"
            >
              <el-option v-for="e in projectEnvs" :key="e.id" :label="e.name" :value="e.id" />
            </el-select>
            <el-button data-test="apitest-save-btn" :loading="saving" @click="saveRequest">
              {{ t('apitest.save') }}
            </el-button>
            <el-button
              data-test="apitest-preview-btn"
              :loading="previewLoading"
              @click="openDraftPreview('drawer')"
            >
              {{ t('apitest.run.previewOpen') }}
            </el-button>
            <el-button
              data-test="apitest-draft-run-btn"
              :loading="draftRunBusy"
              @click="runDraft"
            >
              {{ t('apitest.run.draftRun') }}
            </el-button>
            <el-button
              type="primary"
              data-test="apitest-save-and-run-btn"
              :loading="runBusy"
              @click="saveAndRun"
            >
              {{ t('apitest.run.saveAndRun') }}
            </el-button>
            <el-button
              v-if="requestId !== null"
              data-test="apitest-run-closure-btn"
              :loading="closureBusy"
              :disabled="closureGate.blocked"
              @click="runWithClosure"
            >
              {{ closureGate.extraRuns > 0
                ? t('apitest.run.closureRunWithCount', { count: closureGate.extraRuns })
                : t('apitest.run.closureRun') }}
            </el-button>
          </div>
          <p class="ap-hotkey-hint" data-test="apitest-hotkey-hint">
            {{ t('apitest.run.hotkeyHint') }}
          </p>
          <p
            v-if="requestId !== null && closureGate.blocked"
            class="ap-run-hint"
            data-test="apitest-run-closure-blocked"
          >
            {{ t('apitest.run.closureMissingKeys', { keys: closureGate.missingKeys.join(', ') }) }}
          </p>
        </div>

        <!-- Single-request result panel: the latest run of THIS request plus its
 own history window. Live while queued (bounded poll), terminal states keep
 their own words; an unreadable/unknown server state is shown verbatim. -->
        <div v-if="requestId !== null" class="ap-run-panel" data-test="apitest-run-panel">
          <div class="ap-run-head">
            <span class="ap-caption">{{ t('apitest.run.resultTitle') }}</span>
            <el-tag
              v-if="currentRun"
              size="small"
              :type="runStatusView.tagType"
              data-test="apitest-run-status"
            >
              {{ t(runStatusView.labelKey) }}<template v-if="runStatusView.raw"> #{{ currentRun.status }}</template>
            </el-tag>
            <el-tag
              v-if="currentRun?.source === 'draft'"
              size="small"
              type="info"
              effect="plain"
              data-test="apitest-run-draft-badge"
            >
              {{ t('apitest.run.draftBadge') }}
            </el-tag>
            <el-tag
              v-if="currentRun?.source === 'rejudge'"
              size="small"
              type="info"
              effect="plain"
              data-test="apitest-run-rejudge-badge"
            >
              {{ t('apitest.run.rejudgeBadge') }}
            </el-tag>
            <span v-if="currentRun && currentRun.durationMs !== null" class="ap-run-duration" data-test="apitest-run-duration">
              {{ t('apitest.run.duration', { ms: currentRun.durationMs }) }}
            </span>
            <span v-if="runBusy" class="ap-run-waiting" data-test="apitest-run-waiting">
              {{ t('apitest.run.waiting') }}
            </span>
          </div>
          <p v-if="runPollTimedOut" class="ap-run-hint" data-test="apitest-run-timeout">
            {{ t('apitest.run.pollTimeout') }}
          </p>
          <p v-if="currentRun && currentRun.errorMsg" class="ap-run-error" data-test="apitest-run-error">
            {{ currentRun.errorMsg }}
          </p>
          <div class="ap-run-tools">
            <el-button
              size="small"
              data-test="apitest-run-exchange-open"
              :disabled="!currentRun"
              @click="openExchange(currentRun)"
            >
              {{ t('apitest.run.exchangeOpen') }}
            </el-button>
            <span v-if="!currentRun" class="ap-run-hint" data-test="apitest-run-exchange-hint">
              {{ t('apitest.run.exchangeNeedRun') }}
            </span>
          </div>
          <!-- Run history lives in its own pane below: this panel keeps only
 the latest result and its exchange door. -->
        </div>
          </el-tab-pane>

          <el-tab-pane :label="t('apitest.workspace.tabProcess')" name="process">
            <div class="ap-pane-body" data-test="apitest-workspace-pane-process">
              <EmptyState
                :title="t('apitest.workspace.processPendingTitle')"
                :hint="t('apitest.workspace.processPendingHint')"
                :action-text="t('apitest.workspace.processPendingAction')"
                @action="onWorkspaceTabChange('form')"
              />
            </div>
          </el-tab-pane>

          <el-tab-pane :label="t('apitest.workspace.tabHistory')" name="history">
            <div class="ap-pane-body" data-test="apitest-workspace-pane-history">
              <EmptyState
                v-if="requestId === null"
                :title="t('apitest.workspace.historyNoRequest')"
              />
              <div v-else class="ap-run-history" data-test="apitest-run-history">
                <div class="ap-history-head">
                  <span class="ap-caption">{{ t('apitest.run.historyTitle') }}</span>
                  <el-radio-group v-model="historyView" size="small" data-test="apitest-history-view-toggle">
                    <el-radio-button value="compare" data-test="apitest-history-view-compare">
                      {{ t('apitest.run.historyViewCompare') }}
                    </el-radio-button>
                    <el-radio-button value="list" data-test="apitest-history-view-list">
                      {{ t('apitest.run.historyViewList') }}
                    </el-radio-button>
                  </el-radio-group>
                </div>
                <template v-if="historyView === 'compare'">
                  <p
                    v-if="requestRuns.length < 2"
                    class="ap-run-hint"
                    data-test="apitest-run-compare-hint"
                  >
                    {{ t('apitest.run.compareNeedTwo') }}
                  </p>
                  <p
                    v-else-if="runCompare.loading"
                    class="ap-run-hint"
                    data-test="apitest-run-compare-loading"
                  >
                    {{ t('apitest.run.compareLoading') }}
                  </p>
                  <p
                    v-else-if="runCompare.error"
                    class="ap-run-error"
                    data-test="apitest-run-compare-error"
                  >
                    {{ t('apitest.run.compareFail') }}
                  </p>
                  <template v-else-if="runCompare.view">
                    <p class="ap-run-hint" data-test="apitest-run-compare-summary">
                      {{ t('apitest.run.compareSummary', {
                        left: runCompare.leftId,
                        right: runCompare.rightId,
                        count: runCompare.view.entries.length,
                      }) }}
                    </p>
                    <p
                      v-if="runCompare.view.entries.length === 0"
                      class="ap-run-hint"
                      data-test="apitest-run-compare-same"
                    >
                      {{ t('apitest.run.compareSame') }}
                    </p>
                    <ul v-else class="ap-compare-list" data-test="apitest-run-compare-list">
                      <li
                        v-for="entry in runCompare.view.entries"
                        :key="`${entry.kind}:${entry.path}`"
                        class="ap-compare-row"
                        data-test="apitest-run-compare-row"
                      >
                        <code class="ap-compare-path">{{ entry.path }}</code>
                        <el-tag size="small" :type="diffKindTagType(entry.kind)" effect="plain">
                          {{ diffKindLabel(entry.kind) }}
                        </el-tag>
                        <span class="ap-compare-values">
                          <span v-if="entry.leftSummary !== null" class="ap-compare-left">{{ entry.leftSummary }}</span>
                          <span class="ap-compare-arrow">→</span>
                          <span v-if="entry.rightSummary !== null" class="ap-compare-right">{{ entry.rightSummary }}</span>
                        </span>
                      </li>
                    </ul>
                  </template>
                </template>
                <template v-else>
                <p v-if="!runsLoading && requestRuns.length === 0" class="ap-run-hint" data-test="apitest-run-history-empty">
                  {{ t('apitest.run.historyEmpty') }}
                </p>
                <ul v-else class="ap-run-history-list">
                  <li
                    v-for="run in requestRuns"
                    :key="run.id"
                    class="ap-run-history-row"
                    :data-test="`apitest-run-history-row-${run.id}`"
                    @click="openRunRow(run)"
                  >
                    <span class="mono">#{{ run.id }}</span>
                    <el-tag size="small" :type="apiRunStatusMeta(run.status).tagType">
                      {{ t(apiRunStatusMeta(run.status).labelKey) }}<template v-if="apiRunStatusMeta(run.status).raw"> #{{ run.status }}</template>
                    </el-tag>
                    <span v-if="run.durationMs !== null" class="ap-run-duration">{{ t('apitest.run.duration', { ms: run.durationMs }) }}</span>
                    <span v-if="run.errorMsg" class="ap-run-row-error">{{ run.errorMsg }}</span>
                    <el-button
                      size="small"
                      text
                      :data-test="`apitest-run-exchange-row-${run.id}`"
                      @click.stop="openExchange(run)"
                    >
                      {{ t('apitest.run.exchangeOpen') }}
                    </el-button>
                  </li>
                </ul>
                </template>
              </div>
            </div>
          </el-tab-pane>

          <!-- Narrow viewport only: the results column folds into this tab.
               Same component as the wide column (single rendering source);
               the dot keeps "new result" visible while another pane is front. -->
          <el-tab-pane v-if="narrowResults" name="results">
            <template #label>
              <span class="ap-tab-label" data-test="apitest-result-tab">
                {{ t('apitest.run.resultPanelTab') }}
                <el-badge v-if="resultBadge" is-dot data-test="apitest-result-badge" />
              </span>
            </template>
            <div class="ap-pane-body" data-test="apitest-workspace-pane-results">
              <ApiResultPane
                :exchange="panelExchange"
                :loading="panelExchangeLoading"
                :error-text="panelExchangeError"
                :has-run="currentRun !== null"
                :status-label="t(runStatusView.labelKey)"
                :status-tag-type="runStatusView.tagType"
                :duration-ms="currentRun?.durationMs ?? null"
                :preview-exchange="previewExchange"
                :preview-loading="previewLoading"
                :preview-error="previewError"
                :preview-shown="previewExchange !== null || previewLoading || previewError !== ''"
                editable
                @preview="openDraftPreview('panel')"
                @full-open="openExchange(currentRun)"
                @rejudge="submitRejudge(currentRun?.id ?? null, $event)"
              />
            </div>
          </el-tab-pane>
        </el-tabs>
      </section>

      <!-- Results column: latest run of the open request plus the send
           preview, beside the editor so change -> run -> read -> change stays
           on one screen. Draggable (per-user width); folds into the tab above
           below 1280px. -->
      <aside
        v-if="!narrowResults"
        class="ap-results"
        data-test="apitest-result-column"
        :style="{ flex: `0 0 ${resultWidthPct}%`, width: `${resultWidthPct}%` }"
      >
        <div
          class="ap-results-resizer"
          data-test="apitest-result-resizer"
          @mousedown="resultResizeStart"
          @dblclick="resultResizeReset"
        ></div>
        <ApiResultPane
          :exchange="panelExchange"
          :loading="panelExchangeLoading"
          :error-text="panelExchangeError"
          :has-run="currentRun !== null"
          :status-label="t(runStatusView.labelKey)"
          :status-tag-type="runStatusView.tagType"
          :duration-ms="currentRun?.durationMs ?? null"
          :preview-exchange="previewExchange"
          :preview-loading="previewLoading"
          :preview-error="previewError"
          :preview-shown="previewExchange !== null || previewLoading || previewError !== ''"
          editable
          @preview="openDraftPreview('panel')"
          @full-open="openExchange(currentRun)"
          @rejudge="submitRejudge(currentRun?.id ?? null, $event)"
        />
      </aside>
    </div>

    <!-- Shared insert-reference door: the emitted token appends to the last
     focused request field (url, body or an inherited header cell). -->
    <ReferencePicker
      v-model="refPickerVisible"
      :project-id="projectId ?? 0"
      :sources="AP_CONSOLE_SOURCES"
      :target-ready="refTarget !== null"
      @insert="onReferenceInsert"
    />

    <!-- collection defaults (inherited headers + auth block); merge maths
 stay single-sourced in core, this dialog only edits stored rows. -->
    <el-dialog
      v-model="defaultsDialogOpen"
      :title="t('apitest.collectionDefaults')"
      width="720px"
      data-test="apitest-defaults-dialog"
    >
      <div class="ap-defaults-body">
        <div class="ap-defaults-group" data-test="apitest-defaults-headers">
          <span class="ap-caption">{{ t('apitest.collectionDefaultHeaders') }}</span>
          <el-button
            size="small"
            text
            data-test="apitest-defaults-insert-ref-btn"
            @click="openReferencePicker"
          >
            {{ t('referencePicker.trigger') }}
          </el-button>
          <p class="ap-defaults-hint">{{ t('apitest.collectionDefaultHeadersHint') }}</p>
          <div class="ap-defaults-rows">
            <div
              v-for="(row, idx) in defaultsHeaderRows"
              :key="idx"
              class="ap-defaults-row"
              :data-test="`apitest-defaults-header-row-${idx}`"
            >
              <el-input
                v-model="row.name"
                size="small"
                :placeholder="t('apitest.headerNamePlaceholder')"
                :aria-label="t('apitest.headerNamePlaceholder')"
                @focus="refTarget = { kind: 'header', index: idx, part: 'name' }"
              />
              <el-input
                v-model="row.value"
                size="small"
                :placeholder="t('apitest.headerValuePlaceholder')"
                :aria-label="t('apitest.headerValuePlaceholder')"
                @focus="refTarget = { kind: 'header', index: idx, part: 'value' }"
              />
              <el-button
                size="small"
                text
                :aria-label="t('apitest.delete')"
                :data-test="`apitest-defaults-header-del-${idx}`"
                @click="defaultsHeaderRows.splice(idx, 1)"
              >
                {{ t('apitest.delete') }}
              </el-button>
            </div>
          </div>
          <el-button
            size="small"
            data-test="apitest-defaults-header-add"
            @click="defaultsHeaderRows.push({ name: '', value: '' })"
          >
            {{ t('apitest.addHeaderRow') }}
          </el-button>
        </div>
        <div class="ap-defaults-group" data-test="apitest-defaults-auth">
          <span class="ap-caption">{{ t('apitest.collectionDefaultAuth') }}</span>
          <p class="ap-defaults-hint">{{ t('apitest.collectionDefaultAuthHint') }}</p>
          <AuthFormEditor
            ref="defaultsAuthRef"
            v-model:auth="defaultsAuth"
            :project-id="projectId"
          />
        </div>
      </div>
      <template #footer>
        <el-button data-test="apitest-defaults-cancel" @click="defaultsDialogOpen = false">{{ t('common.cancel') }}</el-button>
        <el-button
          type="primary"
          :loading="defaultsSaving"
          data-test="apitest-defaults-save-btn"
          @click="saveCollectionDefaults"
        >
          {{ t('apitest.save') }}
        </el-button>
      </template>
    </el-dialog>

    <SpecImportWizard
      v-model="importWizardOpen"
      :project-id="projectId"
      @imported="onImported"
    />

    <MockStubDirectWizard v-model="stubDirectOpen" :project-id="projectId" />

    <RunSetLaunchDialog
      v-model="runSetDialogOpen"
      :project-id="projectId"
      :collection-id="collectionId"
      :collection-name="currentCollectionName"
      @launched="openRunSetHistory"
    />

    <RunSetDetailDrawer
      v-model="runSetDrawerOpen"
      :collection-id="collectionId"
      :project-id="projectId"
      :focus-run-set-id="runSetFocusId"
      @settled="onRunSetSettled"
    />

    <el-drawer v-model="subscriptionOpen" :title="t('apitest.subscription.title')" size="720px" data-test="apitest-subscription-drawer">
      <SpecSubscriptionPanel v-if="subscriptionOpen" :project-id="projectId" @closed="subscriptionOpen = false" />
    </el-drawer>

    <!-- Recorded exchange of the inspected run: the same panel the "what will
 be sent" preview mounts, so the two views can never drift. -->
    <el-drawer
      v-model="exchangeOpen"
      :title="t('apitest.run.exchangeTitle', { id: exchangeRunId ?? '-' })"
      size="720px"
      data-test="apitest-run-exchange-drawer"
    >
      <ApiExchangePanel
        v-if="exchangeOpen"
        :exchange="exchange"
        :loading="exchangeLoading"
        :error-text="exchangeError"
        editable
        @rejudge="submitRejudge(exchangeRunId, $event)"
      />
    </el-drawer>

    <!-- "What will be sent": the server-resolved request of the current form.
 The response section is omitted — nothing has been sent yet. -->
    <el-drawer
      v-model="previewOpen"
      :title="t('apitest.run.previewTitle')"
      size="720px"
      data-test="apitest-preview-drawer"
    >
      <p class="ap-run-hint" data-test="apitest-preview-hint">{{ t('apitest.run.previewHint') }}</p>
      <ApiExchangePanel
        v-if="previewOpen"
        :exchange="previewExchange"
        :loading="previewLoading"
        :error-text="previewError"
        response-hidden
      />
    </el-drawer>
  </div>
</template>

<style scoped>
.api-test-page {
  padding: 16px;
}

/* Workbench shell: rail width is a per-user preference (default 360,
   drag 280~480 via the right-edge grabber); workspace stays fluid. */
.ap-workbench {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}

.ap-rail {
  position: relative;
  flex: 0 0 360px;
  width: 360px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-bg-color);
}

/* Rail grabber: 6px hit zone, 2px highlight line on hover (mirrors the
   global sidebar resizer so the affordance reads the same everywhere). */
.ap-rail-resizer {
  position: absolute;
  top: 0;
  right: -4px;
  width: 6px;
  height: 100%;
  cursor: col-resize;
  z-index: 10;
}

.ap-rail-resizer::after {
  content: '';
  position: absolute;
  top: 0;
  left: 2px;
  width: 2px;
  height: 100%;
  border-radius: 2px;
  background: transparent;
  transition: background-color 0.15s ease;
}

.ap-rail-resizer:hover::after {
  background: var(--tp-primary);
}

/* Results column (three-column shell): its width is a per-user share of the
   bench; the grabber sits on the left edge mirroring the rail's. */
.ap-results {
  position: relative;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-bg-color);
  align-self: stretch;
}

.ap-results-resizer {
  position: absolute;
  top: 0;
  left: -4px;
  width: 6px;
  height: 100%;
  cursor: col-resize;
  z-index: 10;
}

.ap-results-resizer::after {
  content: '';
  position: absolute;
  top: 0;
  left: 2px;
  width: 2px;
  height: 100%;
  border-radius: 2px;
  background: transparent;
  transition: background-color 0.15s ease;
}

.ap-results-resizer:hover::after {
  background: var(--tp-primary);
}

.ap-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

body.is-resizing-ap-rail .ap-rail {
  transition: none !important;
}

.ap-rail-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.ap-rail-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ap-rail-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ap-rail-search {
  flex: 1;
  min-width: 0;
}

.ap-concept-hint {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.ap-rail-empty {
  padding: 4px 0;
}

.ap-card-list,
.ap-row-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-height: 320px;
  overflow-y: auto;
}

/* Virtual-window spacer : keeps the
 * scrollbar height honest for the full source; never interactive. */
.ap-window-pad {
  flex: 0 0 auto;
  pointer-events: none;
}

/* b: rail browse/flow segmented switch — one row of small
 * buttons above the request section, active side reads as primary. */
.ap-rail-view-switch {
  display: flex;
  gap: 6px;
  padding: 0 2px 6px;
}

/* Interface source lens row (this collection / all interfaces) and the
 * honest paging row: same rail, same row shape, one create channel. */
.ap-interface-source {
  display: flex;
  gap: 6px;
  padding: 0 2px;
}

.ap-request-row.is-not-created {
  opacity: 0.72;
}

.ap-interface-more {
  display: flex;
  justify-content: center;
  padding: 4px 0;
}

/* caption + flow-promotion entry share one wrapped head row
 inside the narrow rail — the entry never forces a horizontal scroll. */
.ap-flow-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 4px;
}

.ap-flow-head .ap-flow-caption {
  flex: 1 1 100%;
}

.ap-flow-head > :last-child {
  margin-left: auto;
}

.ap-flow-caption {
  margin: 0 0 6px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--tp-text-secondary);
}

.ap-flow-seq {
  flex: 0 0 auto;
  min-width: 26px;
  font-size: 12px;
  color: var(--tp-text-secondary);
}

/* Flow rows carry badges (precondition/loop/deps) — let them wrap instead
 * of truncating; the row stays one click target for the editor. */
.ap-flow-row {
  flex-wrap: wrap;
}

.ap-flow-chips {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.ap-collection-card,
.ap-request-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border-radius: 6px;
  cursor: pointer;
  border: 1px solid transparent;
  min-height: 32px;
}

.ap-collection-card:hover,
.ap-request-row:hover {
  background: var(--el-fill-color-light);
}

.ap-collection-card.is-active,
.ap-request-row.is-active {
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}

/* Two-level rail tree: the fold caret sits before the name and only parents
 * carry one; sub-collection rows indent by the caret column so names line up. */
.ap-collection-card.is-child {
  padding-left: 26px;
}

.ap-collection-card.is-match .ap-card-name {
  color: var(--el-color-primary);
  font-weight: 600;
}

.ap-collection-fold {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  padding: 0;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--el-text-color-secondary);
  cursor: pointer;
}

.ap-collection-fold:hover {
  background: var(--el-fill-color);
}

.ap-collection-fold.is-placeholder {
  cursor: default;
  background: transparent;
}

.ap-card-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
}

.ap-more-btn {
  border: none;
  background: transparent;
  cursor: pointer;
  color: var(--el-text-color-secondary);
  display: inline-flex;
  align-items: center;
  padding: 2px 4px;
  border-radius: 4px;
}

.ap-more-btn:hover {
  background: var(--el-fill-color);
}

.ap-run-bar {
  display: flex;
  gap: 8px;
}

.ap-request-row {
  font-size: 13px;
}

.ap-method-tag {
  flex: 0 0 auto;
}

.ap-row-name {
  flex: 0 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ap-row-path {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.ap-workspace {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-bg-color);
}

.ap-workspace-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.ap-workspace-title {
  margin: 0;
  font-size: 15px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ap-workspace-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ap-stale-alert {
  margin-bottom: 0;
}

.ap-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ap-field-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ap-field-row label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}

.ap-field-col {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

/* Body caption row: label left, format affordance right . */
.ap-body-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ap-body-head .el-button {
  padding: 0 2px;
  height: auto;
}

.ap-field-col label,
.ap-field-col .ap-caption {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.ap-actions {
  display: flex;
}

/* collection-defaults dialog (4px grid; caption reuses the field-col
 typography so the two editor faces stay one visual language). */
.ap-defaults-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.ap-defaults-group {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

/* vision fix : the auth group gets a real separator — adjacent hint
 text alone read as one merged block in the 1920 dark/light audit. */
.ap-defaults-group + .ap-defaults-group {
  border-top: 1px solid var(--el-border-color-lighter);
  padding-top: 16px;
}

.ap-defaults-group .ap-caption {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.ap-defaults-hint {
  margin: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

/* vision fix : scale-safe containment — long header lists scroll
 inside the dialog instead of overflowing it (display-scale iron rule). */
.ap-defaults-rows {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 240px;
  overflow-y: auto;
  padding-right: 4px;
}

.ap-defaults-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 2fr) auto;
  gap: 8px;
  align-items: center;
}

.ap-defaults-row .el-button.is-text {
  min-width: 32px;
  color: var(--el-text-color-secondary);
}

.ap-defaults-row .el-button.is-text:hover {
  color: var(--el-color-danger);
}

/* effective-preview section — spacing on the 4px grid, colors
 from theme vars only (dark/light both inherit; no per-page palette fork). */
.ap-effective-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ap-effective-hint {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ap-effective-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 8px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}

/* Vision follow-up : the block caption must read one level
 above the hint text — weight is the differentiator that survives both
 themes without fragmenting the shared .ap-caption typography. */
.ap-effective-block .ap-caption {
  font-weight: 600;
  color: var(--el-text-color-regular);
}

.ap-effective-rows {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 240px;
  overflow-y: auto;
  padding-right: 4px;
}

.ap-effective-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 2fr) auto;
  gap: 8px;
  align-items: center;
  font-size: 13px;
}

.ap-effective-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-color-primary);
  font-weight: 600;
  font-family: var(--el-font-family-mono, monospace);
}

.ap-effective-value {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-text-color-regular);
}

/* single-request result panel: latest run + its own history window */
.ap-run-env {
  width: 180px;
}

.ap-workspace-tabs {
  margin-top: 4px;
}

.ap-pane-body {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 4px;
}

.ap-run-panel {
  margin-top: 16px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.ap-run-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.ap-run-duration,
.ap-run-waiting {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ap-run-hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ap-hotkey-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}

.ap-run-error {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--el-color-danger);
}

.ap-run-history {
  margin-top: 12px;
}

.ap-history-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.ap-draft-restore {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ap-compare-list {
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
  max-height: 240px;
  overflow: auto;
}

.ap-compare-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 6px;
  border-radius: 4px;
  font-size: 12px;
}

.ap-compare-row:hover {
  background: var(--el-fill-color-light);
}

.ap-compare-path {
  flex: 0 0 auto;
  max-width: 45%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ap-compare-values {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-text-color-secondary);
}

.ap-compare-arrow {
  color: var(--el-text-color-placeholder);
}

.ap-run-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
}

.ap-run-history-list {
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
  max-height: 240px;
  overflow: auto;
}

.ap-run-history-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 6px;
  border-radius: 4px;
  font-size: 12px;
  cursor: pointer;
}

.ap-run-history-row:hover {
  background: var(--el-fill-color-light);
}

.ap-run-row-error {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-color-danger);
}
/* Result-first rail briefs: slim chips so ten runs stay inside one row. */
.ap-passrate {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  flex: 0 0 auto;
}

.ap-passrate-chip {
  height: 8px;
  width: 7px;
  min-width: 0;
  padding: 0;
  border: none;
  border-radius: 2px;
}
</style>
