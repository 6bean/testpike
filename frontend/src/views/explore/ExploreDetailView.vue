<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { TableInstance } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import { useGoBack } from '@/composables/useGoBack'
import {
  deleteExploreSession,
  fetchExploreProcessEvents,
  fetchExploreProcessRuns,
  fetchRoamClosePanel,
  getExploreDetail,
  getExploreScreenshotUrl,
  isExploreTerminalRow,
  postExploreAnswer,
  postExploreToCases,
  postRoamAnomalyToCase,
  postRoamDefectDrafts,
  type ExploreSession,
  type ExploreStep,
  type RoamAnomalyRow,
  type RoamClosePanel,
} from '@/api/explore'
import { envTypeLabel, getProjectEnvs } from '@/api/project'
import { bizErrorMsg } from '@/utils/bizError'
import { useAuthStore } from '@/stores/auth'
import TaskTailDrawer from '@/components/TaskTailDrawer.vue'
import ChatClarifyCard from '@/components/ChatClarifyCard.vue'
import { latestExploreAsk } from './exploreAsk'
import { useTestRunTail } from '@/composables/useTestRunTail'
import {
  loadTailWindowConfig,
  surveyTailCap,
  tailFirstFrameMs,
  tailHeartbeatSeconds,
  tailTerminalDwellMs,
} from '@/composables/tailWindowConfig'
import { exploreCanCancel, exploreCancelLabel, exploreStatusOf, fmtExploreCost } from './exploreMeta'



const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const goBack = useGoBack('/explore')
const auth = useAuthStore()

const sessionId = computed(() => Number(route.params.id))
const session = ref<ExploreSession | null>(null)
const steps = ref<ExploreStep[]>([])
const loading = ref(false)
const selectedSeqs = ref<number[]>([])
const stepsTableRef = ref<TableInstance>()


const canToCases = computed(() => auth.hasPerm('perm:script:explore'))

const canCancel = computed(() => (session.value ? exploreCanCancel(session.value, auth) : false))

const statusOf = (s: ExploreSession) => exploreStatusOf(s.status)
const fmtCost = fmtExploreCost

// ---------- (R62): process tail for the exploration run ----------
// Consume the SHARED tail base + drawer ( precedent, zero touch to the
// foundation files, R40 single source): while the session is running the
// cursor window opens on its own, frames tail-trim to the hot cap, the
// terminal frame collapses the drawer and the detail re-reads silently —
// the manual-refresh button that used to sit here is gone by design.
void loadTailWindowConfig()
const exploreTail = useTestRunTail(
  (runToken, cursor) => fetchExploreProcessEvents(Number(runToken), cursor),
  {
    terminal: isExploreTerminalRow,
    emptyGracePolls: 600,
    maxPolls: 2400,
    closeOnTerminal: true,
    terminalDwellMs: () => tailTerminalDwellMs.value,
    cap: () => surveyTailCap.value,
    heartbeatMs: () => tailHeartbeatSeconds.value * 1000,
  },
)
const {
  events: tailEvents, running: tailRunning, drawerOpen: tailOpen,
  stalled: tailStalled, interrupted: tailInterrupted, pending: tailPending,
  expired: tailExpired,
} = exploreTail
/** Bumped whenever a run is superseded (session switch / operator cancel), so
 *  a stale cursor loop never re-reads or re-arms the wrong session. */
let tailRunEpoch = 0

/** Parked-for-answer status: the run waits on a question instead of streaming. */
const EXPLORE_AWAITING_ANSWER = 6

function ensureTailRun(id: number, status: number): void {
  if (status === EXPLORE_AWAITING_ANSWER) {
    // Parked on a question: read the frames that already landed once, so the
    // card is on screen after a revisit; nothing is being written, so no
    // follow loop is armed here. Answering flips the run back to running and
    // the ordinary window takes over.
    if (!exploreTail.running.value && !exploreTail.pending.value) {
      void exploreTail.readSnapshot(String(id))
    }
    return
  }
  if (status !== 1 || exploreTail.running.value || exploreTail.pending.value) return
  const myEpoch = ++tailRunEpoch
  void exploreTail.openRun({ runToken: String(id) }).then(() => {
    if (myEpoch !== tailRunEpoch) return
    // R67 expiry verdict: an empty window with runs behind it means the
    // frames aged out of retention, not "nothing happened" — the shared
    // noteReplayExpiry formula (single source, no per-page re-derivation)
    // swaps the drawer to the three-element pointer instead of a blank box.
    if (exploreTail.events.value.length === 0) {
      void fetchExploreProcessRuns(id).then((runs) => {
        if (myEpoch !== tailRunEpoch) return
        exploreTail.noteReplayExpiry(runs.reduce((sum, run) => sum + run.eventCount, 0))
      })
    }
    // Terminal collapse (or the honest interrupted degrade): re-read the
    // detail in place, then re-arm the window if this session is still
    // streaming — the reconnect path stays automatic, no user action.
    void load().then(() => ensureTailRun(sessionId.value, session.value?.status ?? 0))
  })
}


// ---------- parked question card (the answer door of a suspended run) ----------
// The loop parks on the built-in clarifier instead of guessing; this card is
// the one door that un-parks it. The answer lands on the session's answer door,
// then the detail re-reads silently and the tail keeps following the resumed
// round — no manual refresh anywhere.
const askCard = computed(() => latestExploreAsk(tailEvents.value))
const askKey = ref(0)
const answerBusy = ref(false)

async function answerParkedQuestion(option: string) {
  const card = askCard.value
  if (!card || answerBusy.value) return
  answerBusy.value = true
  try {
    const index = card.options.indexOf(option)
    const ack = await postExploreAnswer(sessionId.value, {
      answer: option,
      slot: card.missingSlot || null,
      optionIndex: index >= 0 ? index : null,
    })
    if (ack.session) session.value = ack.session
    await load()
  } catch (e) {
    // the card seals on the first press; a failed submission must be
    // answerable again, so remount it and say why in the user's words
    askKey.value += 1
    ElMessage.error(bizErrorMsg(e, t('explore.answerFailed')))
  } finally {
    answerBusy.value = false
  }
}

function stepOk(step: ExploreStep): boolean {
  if (!step.stepResult) return false
  try {
    const parsed = JSON.parse(step.stepResult) as { ok?: boolean }
    return parsed.ok === true
  } catch {
    return false
  }
}

function actionSummary(step: ExploreStep): string {
  if (!step.stepAction) return '-'
  try {
    const parsed = JSON.parse(step.stepAction) as { name?: string; args?: Record<string, unknown> }
    const target = (parsed.args?.url || parsed.args?.selector || '') as string
    return `${parsed.name ?? '?'}${target ? ` → ${target}` : ''}`
  } catch {
    return step.stepAction.length > 80 ? `${step.stepAction.slice(0, 80)}…` : step.stepAction
  }
}

async function load() {
  if (!Number.isFinite(sessionId.value) || sessionId.value <= 0) return
  loading.value = true
  try {
    const data = await getExploreDetail(sessionId.value)
    session.value = data.session
    steps.value = data.steps
    clearPickedSelection()
    loadEnvName(data.session)
    void loadRoamPanel()
    ensureTailRun(data.session.id, data.session.status)
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('explore.detailLoadFailed')))
  } finally {
    loading.value = false
  }
}

const envNameCache = ref<Record<number, string>>({})

function envNameOf(envId: number): string {
  return envNameCache.value[envId] ?? `#${envId}`
}

async function loadEnvName(s: ExploreSession) {
  if (s.envId == null || envNameCache.value[s.envId]) return
  try {
    const envs = await getProjectEnvs(s.projectId)
    const hit = envs.find((e) => e.id === s.envId)
    if (hit) envNameCache.value = { ...envNameCache.value, [hit.id]: `${hit.name}（${envTypeLabel(hit.envType)}）` }
  } catch {
    
  }
}

onMounted(load)
watch(sessionId, load)

const shotUrls = ref<Record<number, string>>({})
const shotLoading = ref<Record<number, boolean>>({})

async function showScreenshot(step: ExploreStep) {
  if (shotUrls.value[step.seq]) {
    shotUrls.value = { ...shotUrls.value, [step.seq]: '' }
    return
  }
  shotLoading.value = { ...shotLoading.value, [step.seq]: true }
  try {
    shotUrls.value = { ...shotUrls.value, [step.seq]: await getExploreScreenshotUrl(sessionId.value, step.seq) }
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('explore.screenshotFailed')))
  } finally {
    shotLoading.value = { ...shotLoading.value, [step.seq]: false }
  }
}

function onSelectionChange(rows: ExploreStep[]) {
  selectedSeqs.value = rows.map((r) => r.seq)
}

function clearPickedSelection(): void {
  selectedSeqs.value = []
  stepsTableRef.value?.clearSelection()
}

// ---------- Roam close-loop panel ----------
// The admin bridge merges the roam ledger row with its anomaly close list in
// one read keyed by the session id; attribution is resolved server-side, so
// the screen never trusts a caller-stated run. A session that never became a
// roam run answers an empty panel (no error toast, per the read door).
const roamPanel = ref<RoamClosePanel | null>(null)
const roamLoading = ref(false)
const roamBusy = ref(false)

async function loadRoamPanel() {
  if (!Number.isFinite(sessionId.value) || sessionId.value <= 0) return
  roamLoading.value = true
  try {
    roamPanel.value = await fetchRoamClosePanel(sessionId.value)
  } catch (e) {
    roamPanel.value = null
    ElMessage.error(bizErrorMsg(e, t('explore.roamLoadFailed')))
  } finally {
    roamLoading.value = false
  }
}

const openAnomalies = computed(() =>
  (roamPanel.value?.anomalies ?? []).filter((a) => a.status === 'open'))

// Status filter + client-side paging over the server-windowed tail: the read
// door caps the list (explore.roam.anomaly-list-cap), the screen pages through
// what arrived so a 200-row window never renders as one long scroll.
const anomalyFilter = ref<'all' | 'open' | 'handled'>('all')
const anomalyPage = ref(1)
const ANOMALY_PAGE_SIZE = 20

const filteredAnomalies = computed(() =>
  (roamPanel.value?.anomalies ?? []).filter((a) =>
    (anomalyFilter.value === 'all'
      ? true
      : anomalyFilter.value === 'open'
        ? a.status === 'open'
        : a.status !== 'open')))

const pagedAnomalies = computed(() => {
  const start = (anomalyPage.value - 1) * ANOMALY_PAGE_SIZE
  return filteredAnomalies.value.slice(start, start + ANOMALY_PAGE_SIZE)
})

// Ledger-side honest total; falls back to the returned window when absent.
const anomalyTotalShown = computed(() =>
  roamPanel.value?.anomalyTotal ?? roamPanel.value?.anomalies.length ?? 0)

function onAnomalyFilterChange() {
  anomalyPage.value = 1
}

watch(roamPanel, () => {
  anomalyPage.value = 1
})

function anomalyKindLabel(kind: string): string {
  // Wire enum → locale label with an honest raw fallback: an unmapped kind
  // must still render (visible value), never a blank cell.
  const key = `explore.anomalyKind.${kind}`
  const label = t(key)
  return label === key ? kind : label
}

function runStatusLabel(status: string): string {
  const key = `explore.runStatus.${status}`
  const label = t(key)
  return label === key ? status : label
}

function anomalyStatusLabel(status: string): string {
  const key = `explore.anomalyStatus.${status}`
  const label = t(key)
  return label === key ? status : label
}

async function raiseDefectDrafts() {
  const n = openAnomalies.value.length
  if (!n) {
    ElMessage.warning(t('explore.roamDraftsEmpty'))
    return
  }
  try {
    await ElMessageBox.confirm(
      t('explore.roamDraftsConfirm', { n }),
      t('explore.roamDraftsTitle'),
      { type: 'warning', confirmButtonText: t('explore.roamDraftsGo'), cancelButtonText: t('explore.cancel') },
    )
  } catch {
    return
  }
  roamBusy.value = true
  try {
    const raised = await postRoamDefectDrafts(sessionId.value)
    ElMessage.success(t('explore.roamDraftsDone', { n: raised }))
    await loadRoamPanel()
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('explore.roamDraftsFailed')))
  } finally {
    roamBusy.value = false
  }
}

async function anomalyToCase(row: RoamAnomalyRow) {
  try {
    await ElMessageBox.confirm(
      t('explore.roamToCaseConfirm', { id: row.id, kind: anomalyKindLabel(row.anomalyKind) }),
      t('explore.roamToCaseTitle'),
      { type: 'warning', confirmButtonText: t('explore.roamToCaseGo'), cancelButtonText: t('explore.cancel') },
    )
  } catch {
    return
  }
  roamBusy.value = true
  try {
    const caseId = await postRoamAnomalyToCase(sessionId.value, row.id)
    ElMessage.success(t('explore.roamToCaseDone', { id: caseId }))
    await loadRoamPanel()
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('explore.roamToCaseFailed')))
  } finally {
    roamBusy.value = false
  }
}

async function toCases() {
  if (!selectedSeqs.value.length) {
    ElMessage.warning(t('explore.pickStepsFirst'))
    return
  }
  try {
    await ElMessageBox.confirm(
      t('explore.toCasesConfirm', { n: selectedSeqs.value.length }),
      t('explore.toCasesTitle'),
      { type: 'warning', confirmButtonText: t('explore.toCasesGo'), cancelButtonText: t('explore.cancel') },
    )
  } catch {
    return
  }
  try {
    const ids = await postExploreToCases(sessionId.value, selectedSeqs.value)
    ElMessage.success(t('explore.toCasesDone', { n: ids.length }))
    clearPickedSelection()
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('explore.toCasesFailed')))
  }
}

async function onCancel() {
  if (!session.value) return
  const running = session.value.status === 1
  const label = exploreCancelLabel(session.value.status, t)
  try {
    await ElMessageBox.confirm(t('explore.cancelConfirm', { id: session.value.id, label }), t('explore.cancelTitle'), {
      type: 'warning',
      confirmButtonText: running ? t('explore.cancelGoRunning') : t('explore.cancelGoTerminal'),
      cancelButtonText: t('explore.cancel'),
    })
  } catch {
    return
  }
  try {
    const r = await deleteExploreSession(sessionId.value)
    ElMessage.success(r.action === 'terminated' ? t('explore.terminated') : t('explore.deleted'))
    if (!running) {
      router.push('/explore')
    } else {
      // Operator stop closes the window honestly (R62③): the tail stream
      // ends here, the detail re-reads once the terminal status lands.
      exploreTail.close()
      tailRunEpoch += 1
      load()
    }
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('explore.cancelFailed')))
  }
}
</script>

<template>
  <div class="page-root" data-test="explore-detail-page" v-loading="loading">
    <div class="page-card">
      <div class="page-toolbar">
        <div class="toolbar-left">
          <el-button link type="primary" :icon="ArrowLeft" data-test="explore-back" @click="goBack">{{ t('common.back') }}</el-button>
          <span v-if="session" class="page-title">#{{ session.id }} {{ session.goalText }}</span>
          <el-tag v-if="session" :type="statusOf(session).type" size="small" data-test="explore-detail-status">{{ t(statusOf(session).key) }}</el-tag>
          <!-- R62①: live badge while the process window follows the run -->
          <el-tag v-if="session && session.status === 1 && (tailRunning || tailPending)" type="primary" effect="dark" size="small" data-test="explore-detail-tail-badge">
            {{ t('explore.tailBadge') }} · {{ tailEvents.length }}
          </el-tag>
        </div>
        <div class="toolbar-right">
          <el-button v-if="session && canCancel" type="danger" plain data-test="explore-detail-cancel" @click="onCancel">
            {{ session.status === 1 ? t('explore.terminate') : t('explore.remove') }}
          </el-button>
        </div>
      </div>

      <el-descriptions v-if="session" :column="4" border class="meta" data-test="explore-meta">
        <el-descriptions-item :label="t('explore.colStartUrl')" :span="2">{{ session.startUrl }}</el-descriptions-item>
        <el-descriptions-item :label="t('explore.colSteps')">{{ session.stepsUsed }} / {{ session.pagesVisited }}</el-descriptions-item>
        <el-descriptions-item :label="t('explore.colCost')">{{ fmtCost(session.costCents) }}</el-descriptions-item>
   
        <el-descriptions-item v-if="session.envId != null" :label="t('explore.colEnv')" :span="2">
          {{ envNameOf(session.envId) }}
        </el-descriptions-item>
        <el-descriptions-item v-if="session.credRef" :label="t('explore.colCred')" :span="2">
          {{ session.credRef }}
        </el-descriptions-item>
        <!-- data-test must sit on the inner real element: el-descriptions-item
             renders no DOM root, so attributes bound to it never reach the page. -->
        <el-descriptions-item v-if="session.loginStateName" :label="t('explore.colLoginState')" :span="2">
          <span data-test="explore-detail-login-state">{{ session.loginStateName }}</span>
        </el-descriptions-item>
        <el-descriptions-item :label="t('explore.budgetSnapshot')" :span="4">
          <code class="mono">{{ session.budgetSnapshot || '-' }}</code>
        </el-descriptions-item>
      </el-descriptions>

      <!-- Parked question card: the run suspended on a clarifier waits here for
           one press; the tail below keeps following the resumed round. -->
      <ChatClarifyCard
        v-if="askCard"
        :key="askKey"
        :card="askCard"
        :running="false"
        :show-hint="false"
        data-test="explore-clarify-card"
        @answer="answerParkedQuestion"
      />

      <!-- (R62): the process tail window — constant height from
 the shared drawer, scroll-up pauses the follow, terminal frame
 collapses it and the detail re-reads silently -->
      <TaskTailDrawer
        v-if="tailOpen"
        :events="tailEvents"
        :live="tailRunning"
        :stalled="tailStalled"
        :interrupted="tailInterrupted"
        :expired="tailExpired"
        retention-param="ai.stream.event-retention-days"
        :heartbeat-seconds="tailHeartbeatSeconds"
        :first-frame-ms="tailFirstFrameMs"
        data-test="explore-detail-tail"
      />

      <!-- Roam close list: anomaly ledger of this session's roam run.
           run absent = honest empty text (the read door never errors), rows
           stay visible after drafting so the operator sees what was consumed. -->
      <div class="section-head" data-test="roam-close-head">
        <span class="section-title">{{ t('explore.roamTitle') }}</span>
        <el-radio-group
          v-if="roamPanel && roamPanel.anomalies.length"
          v-model="anomalyFilter"
          size="small"
          class="roam-anomaly-filter"
          data-test="roam-anomaly-filter"
          @change="onAnomalyFilterChange"
        >
          <el-radio-button value="all">{{ t('explore.roamFilterAll') }}</el-radio-button>
          <el-radio-button value="open">{{ t('explore.roamFilterOpen') }}</el-radio-button>
          <el-radio-button value="handled">{{ t('explore.roamFilterHandled') }}</el-radio-button>
        </el-radio-group>
        <el-button
          v-if="canToCases"
          type="primary"
          plain
          :loading="roamBusy"
          :disabled="!openAnomalies.length"
          data-test="roam-defect-drafts"
          @click="raiseDefectDrafts"
        >
          {{ t('explore.roamDrafts') }}
        </el-button>
      </div>
      <div v-if="roamPanel?.run" class="roam-run-line mono" data-test="roam-run-line">
        {{ t('explore.roamRunLine', { runId: roamPanel.run.runId, status: runStatusLabel(roamPanel.run.status) }) }}
        · {{ roamPanel.run.targetText || roamPanel.run.startUrl }}
      </div>
      <div
        v-if="roamPanel && roamPanel.anomalies.length"
        class="roam-count-line muted"
        data-test="roam-anomaly-count"
      >
        {{ anomalyTotalShown > roamPanel.anomalies.length
          ? t('explore.roamCountWindowed', { total: anomalyTotalShown, shown: roamPanel.anomalies.length })
          : t('explore.roamCountTotal', { total: anomalyTotalShown }) }}
      </div>
      <el-table
        v-if="roamPanel && roamPanel.anomalies.length"
        border
        :data="pagedAnomalies"
        row-key="id"
        size="small"
        v-loading="roamLoading"
        data-test="roam-anomaly-table"
      >
        <el-table-column prop="id" :label="t('explore.roamColId')" width="72" />
        <el-table-column :label="t('explore.roamColKind')" width="130">
          <template #default="{ row }">
            <el-tag size="small" :type="row.anomalyKind === 'network' || row.anomalyKind === 'dead-link' ? 'danger' : 'warning'">
              {{ anomalyKindLabel(row.anomalyKind) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="pageUrl" :label="t('explore.roamColPage')" min-width="220" show-overflow-tooltip />
        <el-table-column :label="t('explore.roamColStatus')" width="96">
          <template #default="{ row }">
            <!-- Settling-state tone stays amber: red is reserved for real error
                 kinds (network / dead-link) so severity never competes with workflow state. -->
            <el-tag size="small" :type="row.status === 'open' ? 'warning' : 'info'" :data-test="`roam-anomaly-status-${row.id}`">
              {{ anomalyStatusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="evidenceDigest" :label="t('explore.roamColEvidence')" min-width="180" show-overflow-tooltip />
        <el-table-column prop="createdAt" :label="t('explore.roamColTime')" width="170" />
        <el-table-column v-if="canToCases" :label="t('explore.roamColAction')" width="120" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'open'"
              link
              type="primary"
              :data-test="`roam-to-case-${row.id}`"
              @click="anomalyToCase(row)"
            >
              {{ t('explore.roamToCase') }}
            </el-button>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
      </el-table>
      <el-empty
        v-else-if="!roamLoading"
        :image-size="60"
        :description="roamPanel?.run ? t('explore.roamAnomaliesEmpty') : t('explore.roamNoRun')"
        data-test="roam-anomaly-empty"
      />
      <div v-if="filteredAnomalies.length > ANOMALY_PAGE_SIZE" class="pagination-bar roam-anomaly-pager">
        <el-pagination
          v-model:current-page="anomalyPage"
          size="small"
          layout="prev, pager, next"
          :page-size="ANOMALY_PAGE_SIZE"
          :total="filteredAnomalies.length"
          data-test="roam-anomaly-pager"
        />
      </div>

      <div class="section-head">
        <span class="section-title">{{ t('explore.stepsTitle') }}</span>
        <el-button v-if="canToCases" type="primary" :disabled="!selectedSeqs.length" data-test="explore-to-cases" @click="toCases">
          {{ t('explore.toCases') }}
        </el-button>
      </div>

      <el-table ref="stepsTableRef" border v-if="steps.length" :data="steps" row-key="seq" size="small" @selection-change="onSelectionChange" data-test="explore-steps-table">
        <el-table-column type="selection" reserve-selection width="46" :selectable="(row: ExploreStep) => stepOk(row)" />
        <el-table-column prop="seq" :label="t('explore.colSeq')" width="60" />
        <el-table-column :label="t('explore.colAction')" min-width="240">
          <template #default="{ row }"><span class="mono">{{ actionSummary(row) }}</span></template>
        </el-table-column>
        <el-table-column :label="t('explore.colStepStatus')" width="90">
          <template #default="{ row }">
            <el-tag :type="stepOk(row) ? 'success' : 'info'" size="small" :data-test="`explore-step-ok-${row.seq}`">
              {{ stepOk(row) ? t('explore.stepOk') : t('explore.stepNg') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('explore.colEvidence')" width="150">
          <template #default="{ row }">
            <el-button
              v-if="row.screenshotKey"
              link
              type="primary"
              :loading="shotLoading[row.seq]"
              :data-test="`explore-shot-${row.seq}`"
              @click="showScreenshot(row)"
            >
              {{ shotUrls[row.seq] ? t('explore.hideShot') : t('explore.showShot') }}
            </el-button>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>
        <el-table-column type="expand" label="" width="40">
          <template #default="{ row }">
            <div class="expand-body">
              <div v-if="row.llmThinkMd" class="expand-block">
                <div class="expand-title">{{ t('explore.thinkTitle') }}</div>
                <pre class="mono">{{ row.llmThinkMd }}</pre>
              </div>
              <div class="expand-block">
                <div class="expand-title">{{ t('explore.actionTitle') }}</div>
                <pre class="mono">{{ row.stepAction || '-' }}</pre>
              </div>
              <div class="expand-block">
                <div class="expand-title">{{ t('explore.resultTitle') }}</div>
                <pre class="mono">{{ row.stepResult || '-' }}</pre>
              </div>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-else-if="!loading" :description="session && session.status === 1 ? t('explore.stepsEmptyRunning') : t('explore.stepsEmptyEnded')" data-test="explore-steps-empty" />

      
      <el-timeline v-if="Object.keys(shotUrls).filter((k) => shotUrls[Number(k)]).length" class="shots">
        <el-timeline-item
          v-for="seq in Object.keys(shotUrls).filter((k) => shotUrls[Number(k)]).map(Number).sort((a, b) => a - b)"
          :key="seq"
          :timestamp="t('explore.stepSeq', { seq })"
          placement="top"
        >
          <img :src="shotUrls[seq]" class="shot-img" :alt="t('explore.shotAlt')" :data-test="`explore-shot-img-${seq}`" />
        </el-timeline-item>
      </el-timeline>

      <div v-if="session?.reportMd" class="report" data-test="explore-report">
        <div class="section-title">{{ t('explore.reportTitle') }}</div>
        <pre class="mono report-pre">{{ session.reportMd }}</pre>
      </div>
    </div>
  </div>
</template>

<style scoped>
.page-root {
  padding: 16px;
}
.page-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
  gap: 12px;
  flex-wrap: wrap;
}
.toolbar-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.page-title {
  font-size: 16px;
  font-weight: 600;
}
.meta {
  margin-bottom: 16px;
}
.section-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 12px 0 8px;
}
.section-title {
  font-size: 14px;
  font-weight: 600;
}
.roam-run-line {
  margin: 0 0 8px;
  color: var(--el-text-color-secondary);
}
.roam-anomaly-filter {
  margin-left: auto;
  margin-right: 12px;
}
.roam-count-line {
  margin: 0 0 8px;
  font-size: 12px;
}
.roam-anomaly-pager {
  margin-top: 8px;
}
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}
.muted {
  color: var(--el-text-color-secondary);
}
.expand-body {
  padding: 8px 16px;
}
.expand-block {
  margin-bottom: 8px;
}
.expand-title {
  font-weight: 600;
  margin-bottom: 4px;
}
.expand-body pre {
  max-height: 220px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  margin: 0;
}
.shots {
  margin-top: 16px;
}
.shot-img {
  max-width: 680px;
  width: 100%;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
}
.report {
  margin-top: 20px;
}
.report-pre {
  white-space: pre-wrap;
  word-break: break-word;
  background: var(--el-fill-color-light);
  padding: 12px;
  border-radius: 6px;
  max-height: 480px;
  overflow: auto;
}
</style>
