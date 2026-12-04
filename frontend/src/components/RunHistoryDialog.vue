<!--
  Run-history door (R67 revisit entry): a standing entry that outlives the
  current run. Given a loader of aggregated run rows (the core run-history
  door, newest first) this dialog lists them (start / last activity / badge /
  frame count) and replays any run's process tail through the SHARED tail
  foundation — useTestRunTail driving TaskTailDrawer, the same base the survey
  and question-generation doors use (R40, no second replay chain).

  Behaviour contracts:
  - a fresh (possibly still running) row keeps following from its cursor with
    the patient grace budget; heartbeat/stall doors stay on;
  - a sealed row drains to stream end without dropping frames;
  - a row whose frames passed the retention window answers with the
    three-element pointer (reason + parameter key + settings path), never a
    blank and never a bare error (R63).
-->
<template>
  <el-dialog
    :model-value="modelValue"
    class="tp-dialog--md"
    :title="t('runHistory.title')"
    data-test="run-history-dialog"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <!-- Refresh rides the dialog title row: a lone toolbar row above the table
         was reported as visually lopsided (11-2026 user report). The header
         slot replaces only the title text; the dialog's own close button stays
         at the far right, so the refresh control keeps a gap to it. -->
    <template #header>
      <div class="run-history-head">
        <span class="el-dialog__title">{{ t('runHistory.title') }}</span>
        <el-button
          class="run-history-refresh"
          :icon="Refresh"
          circle
          :disabled="loading"
          :title="t('runHistory.refreshBtn')"
          data-test="run-history-refresh"
          @click="loadRuns"
        />
      </div>
    </template>
    <TableSkeleton v-if="loading" :rows="4" :cols="5" />
    <EmptyState
      v-else-if="!runs.length"
      :title="t('runHistory.emptyTitle')"
      :hint="t('runHistory.emptyHint')"
      data-test="run-history-empty"
    />
    <el-table v-else :data="runs" size="small" border data-test="run-history-table">
      <!-- Start = the run's first frame, last = its newest frame: two different
           instants, so both cells render to the second instead of collapsing into
           the same relative wording. -->
      <el-table-column :label="t('runHistory.colStart')" min-width="170">
        <template #default="{ row }">
          <TimeCell :iso="row.firstAt" mode="absolute" :data-test="`run-history-start-${row.runToken}`" />
        </template>
      </el-table-column>
      <el-table-column :label="t('runHistory.colLast')" min-width="170">
        <template #default="{ row }">
          <TimeCell :iso="row.lastAt" mode="absolute" :data-test="`run-history-last-${row.runToken}`" />
        </template>
      </el-table-column>
      <el-table-column :label="t('runHistory.colStatus')" width="96">
        <template #default="{ row }">
          <!-- R63: the failure tag names its repair route — same-row replay
               button first, retention parameter literal when the tail expired. -->
          <el-tooltip
            :disabled="!row.hasError"
            :content="t('runHistory.statusFailedTip', { param: retentionParam })"
            placement="top"
          >
            <el-tag
              size="small"
              :type="row.hasError ? 'danger' : 'success'"
              :data-test="`run-history-status-${row.runToken}`"
            >{{ row.hasError ? t('runHistory.statusFailed') : t('runHistory.statusDone') }}</el-tag>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column :label="t('runHistory.colFrames')" width="92" align="right">
        <template #default="{ row }">{{ row.eventCount }}</template>
      </el-table-column>
      <!-- Source = which face of this object ran: a manual trial or an automatic
           keep-alive round. Shown only by doors that merge several faces, so the
           other consumers of this shared component keep their exact layout. -->
      <el-table-column v-if="showSource" :label="t('runHistory.colSource')" width="110">
        <template #default="{ row }">
          <el-tag size="small" type="info"
                  :data-test="`run-history-source-${row.runToken}`">{{ row.sourceLabel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('runHistory.colAction')" width="112" align="right">
        <template #default="{ row }">
          <el-button
            size="small"
            :disabled="tailRunning"
            :data-test="`run-history-replay-${row.runToken}`"
            @click="openTail(row)"
          >{{ t('runHistory.replayBtn') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- Replay window: the shared tail drawer over the same cursor channel.
         Height stays constant while frames grow (R62 windowing contract). -->
    <el-dialog
      v-model="tailOpen"
      class="tp-dialog--md"
      append-to-body
      :title="t('runHistory.tailTitle', { name: tailRunLabel })"
      data-test="run-history-tail-dialog"
    >
      <TaskTailDrawer
        v-bind="tailDrawerProps"
        :doors="doors"
        class="run-history-tail-window"
        data-test="run-history-tail-window"
      />
    </el-dialog>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import EmptyState from '@/components/EmptyState.vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import TaskTailDrawer from '@/components/TaskTailDrawer.vue'
import TimeCell from '@/components/TimeCell.vue'
import { bizErrorMsg } from '@/utils/bizError'
import type { TrailDoorApi } from '@/api/taskEvents'
import { useTailReplayDoor, type TestRunEvent } from '@/composables/useTestRunTail'

/** One aggregated run row as returned by the core run-history door. */
export interface RunHistoryRow {
  runToken: string
  eventCount: number
  hasError: boolean
  firstAt: string
  lastAt: string
  /** Which face produced this run (a door merging several faces fills it). */
  sourceLabel?: string
}

const props = defineProps<{
  modelValue: boolean
  /** Loads the run rows of one object through the shared read door. */
  loadRuns: () => Promise<RunHistoryRow[]>
  /** Cursor-forward frame window of one run (the existing event door). */
  fetchFrames: (runToken: string, cursor: number) => Promise<TestRunEvent[]>
  /** Gated read doors over this object's trail (reveal / full text). */
  doors?: TrailDoorApi
  /** Literal parameter key named in the expiry pointer (R32/R63). */
  retentionParam: string
  /** Show the source tag column (only doors that merge several event faces). */
  showSource?: boolean
}>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
const { t } = useI18n()

const runs = ref<RunHistoryRow[]>([])
const loading = ref(false)

async function loadRuns() {
  loading.value = true
  try {
    runs.value = await props.loadRuns()
  } catch (err: any) {
    ElMessage.error(bizErrorMsg(err, t('runHistory.loadFailed')))
  } finally {
    loading.value = false
  }
}

watch(() => props.modelValue, (open) => {
  if (open) void loadRuns()
})

// ---------- replay over the shared cursor base (R40) ----------
const tailRunLabel = ref('')
// A row whose last frame landed within the freshness window may still be
// running: open it with the patient grace so the tail follows instead of
// sealing early. Sealed rows use the short drain (both budgets live once
// in useTailReplayDoor).
const FRESH_MS = 90_000
const tailDoor = useTailReplayDoor(
  (runToken, cursor) => props.fetchFrames(runToken, cursor),
  () => props.retentionParam,
)
const { drawerProps: tailDrawerProps, openTailRun, noteReplayExpiry,
  running: tailRunning, drawerOpen: tailOpen } = tailDoor

async function openTail(row: RunHistoryRow) {
  tailRunLabel.value = row.runToken
  const fresh = row.lastAt ? Date.now() - new Date(row.lastAt.replace(' ', 'T')).getTime() < FRESH_MS : false
  await openTailRun(row.runToken, fresh)
  // Retention exit: the run history proves frames existed, the cursor
  // window came back empty — the sweeper retired them, so the drawer swaps
  // to the three-element pointer instead of an empty box (R63). The
  // decision formula itself lives once in useTestRunTail (R40).
  noteReplayExpiry(row.eventCount)
}
</script>

<style scoped>
/* Title row: title left, refresh control right, one line — the close button
   sits absolutely at the corner, so the row keeps room for it. */
.run-history-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-inline-end: 28px;
}
.run-history-head .el-dialog__title {
  flex: 1;
  min-width: 0;
}
</style>
