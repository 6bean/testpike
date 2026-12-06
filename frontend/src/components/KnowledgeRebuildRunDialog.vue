<!--
 Progress window of one background vector rebuild (R62/R67).

 The rebuild runs server-side behind a run token and appends one progress frame
 per batch to the shared task-event ledger. This dialog follows those frames
 through the ONE tail runner (useTestRunTail) and renders them with the shared
 tail drawer, so there is no second polling loop and no second window widget.

 Contracts:
 - the window opens on the dispatch ack and shows the in-progress state at
   once; silence beyond the heartbeat interval shows the still-alive row;
 - the follow window keeps a constant height and a windowed DOM, both owned by
   the drawer;
 - the closing frame carries level `terminal` (failure frames carry `error`),
   so the runner stops on it, dwells, then seals the window and reports back
   so the page can re-read its list without a manual refresh.
-->
<template>
  <el-dialog
    :model-value="modelValue"
    class="tp-dialog--md"
    :title="t('knowledge.rebuildRunTitle')"
    append-to-body
    data-test="kb-rebuild-run-dialog"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <p class="kb-rebuild-run-note" data-test="kb-rebuild-run-note">
      {{ t('knowledge.rebuildRunNote') }}
    </p>
    <TaskTailDrawer
      :events="tail.events.value"
      :live="tail.running.value"
      :stalled="tail.running.value && tail.stalled.value"
      :interrupted="tail.running.value && tail.interrupted.value"
      :expired="tail.expired.value"
      :heartbeat-seconds="tailHeartbeatSeconds"
      :first-frame-ms="tailFirstFrameMs"
      retention-param="ai.stream.event-retention-days"
      data-test="kb-rebuild-run-tail"
    />
    <template #footer>
      <el-button data-test="kb-rebuild-run-hide" @click="emit('update:modelValue', false)">
        {{ t('common.close') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/**
 * Progress window of one launched rebuild run. The page hands in the run
 * token it just received; this component only reads the ledger window and
 * reports the terminal state back so the page can show the summary and re-read
 * the ledger without a manual refresh.
 */
import { watch } from 'vue'
import { useI18n } from 'vue-i18n'
import TaskTailDrawer from '@/components/TaskTailDrawer.vue'
import { fetchKnowledgeRebuildEvents } from '@/api/knowledge'
import {
  TAIL_GRACE_PATIENT_POLLS,
  useTestRunTail,
  type TestRunEvent,
} from '@/composables/useTestRunTail'
import {
  loadTailWindowConfig,
  surveyTailCap,
  tailFirstFrameMs,
  tailHeartbeatSeconds,
  tailTerminalDwellMs,
} from '@/composables/tailWindowConfig'

const props = defineProps<{
  modelValue: boolean
  /** run token answered by the launch call; null while nothing was started */
  runToken: string | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  /** the run reached its closing frame — the host re-reads its ledger */
  settled: []
}>()

const { t } = useI18n()

void loadTailWindowConfig()

const POLL_INTERVAL_MS = 2000

/** One cursor window of the run, as plain ledger rows for the shared runner. */
function fetchWindow(runToken: string, cursor: number): Promise<TestRunEvent[]> {
  return fetchKnowledgeRebuildEvents(runToken, cursor)
}

/** Terminal predicate: the runner seals a run with a terminal frame and a
 *  failed run writes an error frame — both end the follow window. */
function isTerminalRow(row: TestRunEvent): boolean {
  return row.level === 'terminal' || row.level === 'error'
}

const tail = useTestRunTail(fetchWindow, {
  terminal: isTerminalRow,
  emptyGracePolls: TAIL_GRACE_PATIENT_POLLS,
  maxPolls: 2400,
  pollIntervalMs: POLL_INTERVAL_MS,
  cap: () => surveyTailCap.value,
  heartbeatMs: () => tailHeartbeatSeconds.value * 1000,
  closeOnTerminal: true,
  terminalDwellMs: () => tailTerminalDwellMs.value,
})

watch(
  () => [props.modelValue, props.runToken] as const,
  async ([visible, runToken]) => {
    if (!visible || !runToken) return
    await tail.openRun({ runToken })
    if (tail.events.value.some(isTerminalRow)) {
      // The dwell inside the runner already kept the closing frame on screen,
      // so the window folds itself now and the host re-reads its ledger.
      emit('settled')
      emit('update:modelValue', false)
    }
  },
)
</script>

<style scoped>
.kb-rebuild-run-note {
  margin: 0 0 10px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-secondary);
}
</style>
