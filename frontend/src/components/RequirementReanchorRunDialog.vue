<!--
 Batch reattachment progress window (R62/R67).

 The batch relink runs in the background server-side and writes one progress
 frame per batch to the shared task-event ledger. This dialog follows those
 frames through the ONE tail runner (useTestRunTail) and renders them with the
 SHARED tail drawer — no second polling loop, no second window widget (R40).

 Behaviour contracts:
 - a live run opens on the dispatch ack, shows the in-progress state at once
   (first-frame degrade if the ledger is slow), heartbeats while the stream is
   silent, and seals itself after the terminal frame dwell;
 - the follow window keeps a constant height and a windowed DOM (R62) because
   the drawer owns both;
 - a finished run reopened from the history entry replays every stored frame
   in order and stays open (read the result, no vanishing flash);
 - a run whose frames passed the retention window answers with the
   three-element pointer (reason + parameter key + settings path), never a
   blank and never a bare error (R63/R67).
-->
<template>
  <el-dialog
    :model-value="modelValue"
    class="tp-dialog--md"
    :title="t('requirement.reanchorRunTitle')"
    append-to-body
    data-test="req-reanchor-run-dialog"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <p class="req-reanchor-run-note" data-test="req-reanchor-run-note">
      {{ live ? t('requirement.reanchorRunLiveNote', { total }) : t('requirement.reanchorRunReplayNote') }}
    </p>
    <TaskTailDrawer
      :events="active.events.value"
      :live="active.running.value"
      :stalled="active.running.value && active.stalled.value"
      :interrupted="active.running.value && active.interrupted.value"
      :expired="active.expired.value"
      :heartbeat-seconds="tailHeartbeatSeconds"
      :first-frame-ms="tailFirstFrameMs"
      retention-param="ai.stream.event-retention-days"
      data-test="req-reanchor-run-tail"
    />
    <template #footer>
      <el-button data-test="req-reanchor-run-close" @click="emit('update:modelValue', false)">
        {{ t('common.close') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/**
 * Progress window of one launched batch reattachment run. The page hands in
 * the run id it just received; this component only reads the ledger window and
 * reports the terminal state back so the list can re-read itself silently.
 */
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import TaskTailDrawer from '@/components/TaskTailDrawer.vue'
import { fetchRequirementReanchorEvents } from '@/api/requirement'
import {
  TAIL_GRACE_PATIENT_POLLS,
  TAIL_GRACE_SEALED_POLLS,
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
  /** run id answered by the launch call; null while nothing was started */
  runId: string | null
  /** rows the run intends to process (shown in the live note) */
  total: number
  /** true = follow a run started now; false = replay a finished run */
  live: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  /** the run reached its terminal frame — the host re-reads its list */
  settled: []
}>()

const { t } = useI18n()

void loadTailWindowConfig()

const POLL_INTERVAL_MS = 2000

/** One cursor window of the run, as plain ledger rows for the shared runner. */
async function fetchWindow(runToken: string, cursor: number): Promise<TestRunEvent[]> {
  const window = await fetchRequirementReanchorEvents(runToken, cursor)
  if (window.finished && window.events.length === 0 && cursor === 0) {
    // Sealed run with an empty ledger: every launch writes at least a kickoff
    // and a terminal frame, so an empty window means the retention sweeper
    // retired them. The drawer renders the three-element pointer from this flag
    // (R63/R67) instead of an honest-looking empty box.
    expired.value = true
  }
  return window.events
}

const expired = ref(false)

/** Terminal predicate: the server seals a run with a terminal frame, and an
 *  aborted run writes an error frame — both end the follow window. */
function isTerminalRow(row: TestRunEvent): boolean {
  return row.level === 'terminal' || row.level === 'error'
}

const baseOptions = {
  terminal: isTerminalRow,
  maxPolls: 2400,
  pollIntervalMs: POLL_INTERVAL_MS,
  cap: () => surveyTailCap.value,
  heartbeatMs: () => tailHeartbeatSeconds.value * 1000,
}

/** A run started from this page: collapse itself once the end state showed. */
const liveTail = useTestRunTail(fetchWindow, {
  ...baseOptions,
  emptyGracePolls: TAIL_GRACE_PATIENT_POLLS,
  closeOnTerminal: true,
  terminalDwellMs: () => tailTerminalDwellMs.value,
})

/** A finished run reopened from the history entry: stay open when replaying. */
const replayTail = useTestRunTail(fetchWindow, {
  ...baseOptions,
  emptyGracePolls: TAIL_GRACE_SEALED_POLLS,
  closeOnTerminal: false,
})

const active = computed(() => (props.live ? liveTail : replayTail))

watch(
  () => [props.modelValue, props.runId] as const,
  async ([visible, runId]) => {
    if (!visible || !runId) return
    expired.value = false
    const tail = props.live ? liveTail : replayTail
    await tail.openRun({ runToken: runId })
    if (tail.events.value.some(isTerminalRow)) {
      // The dwell inside the runner already kept the end-state frame on
      // screen, so a live window folds itself now; a replay stays open.
      emit('settled')
      if (props.live) emit('update:modelValue', false)
    } else if (!tail.events.value.length && expired.value) {
      // replay of a retired run: the drawer already renders the pointer
      emit('settled')
    }
  },
)
</script>

<style scoped>
.req-reanchor-run-note {
  margin: 0 0 10px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-secondary);
}
</style>
