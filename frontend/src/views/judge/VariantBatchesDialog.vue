<!--
  Variant-lineage ledger door (batch replay and rollback face): one row per
  (batch, version) the core ledger query returns — published versions are
  immutable cumulative snapshots, so a batch appears once for every version
  still carrying its rows; each row replays its process tail through the
  SHARED cursor base (running rows keep following, sealed rows drain in
  full — no second replay chain, R40/R67). Rollback stays batch-scoped: one
  click removes this batch's rows across all versions (never a whole-set
  rebuild), so per-row buttons key on batch+version to stay unique and the
  confirm names the batch-wide row total it will actually remove.

  Entity lifecycle here (R78 six verbs): create = the wizard door, list =
  this table, view = per-row process detail, delete = rollback; modify is
  not applicable to an immutable produced version (samples are corrected
  by publishing a new version through the existing doors), and the page
  entry button lives in the eval-set filter band.
-->
<template>
  <el-dialog
    :model-value="modelValue"
    class="tp-dialog--md"
    :title="t('judge.evalset.variantBatches.title')"
    data-test="variant-batches-dialog"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @open="loadBatches"
  >
    <TableSkeleton v-if="loading" :rows="4" :cols="5" />
    <EmptyState
      v-else-if="!batches.length"
      :title="t('judge.evalset.variantBatches.emptyTitle')"
      :hint="t('judge.evalset.variantBatches.emptyHint')"
      data-test="variant-batches-empty"
    />
    <el-table v-else :data="batches" size="small" border data-test="variant-batches-table">
      <el-table-column prop="genBatch" :label="t('judge.evalset.variantBatches.colBatch')" min-width="200" show-overflow-tooltip />
      <el-table-column prop="setName" :label="t('judge.evalset.variantBatches.colSet')" min-width="140" show-overflow-tooltip />
      <el-table-column :label="t('judge.evalset.variantBatches.colVersion')" width="92" align="center">
        <template #default="{ row }">{{ row.version != null ? `v${row.version}` : '-' }}</template>
      </el-table-column>
      <el-table-column prop="sampleCount" :label="t('judge.evalset.variantBatches.colRows')" width="92" align="right" />
      <el-table-column :label="t('judge.evalset.variantBatches.colAction')" width="196" align="right">
        <template #default="{ row }">
          <el-button
            size="small"
            :disabled="tailRunning"
            :data-test="`variant-batch-tail-${row.genBatch}-r${row.version ?? 'draft'}`"
            @click="openTail(row)"
          >{{ t('judge.evalset.variantBatches.replayBtn') }}</el-button>
          <el-button
            v-permission="'perm:judge:evalset:manage'"
            size="small"
            type="danger"
            plain
            :disabled="removing !== null"
            :data-test="`variant-batch-remove-${row.genBatch}-r${row.version ?? 'draft'}`"
            @click="askRemove(row)"
          >{{ t('judge.evalset.variantBatches.rollbackBtn') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- Replay window: shared tail drawer over the same cursor channel.
         Height stays constant while frames grow (R62 windowing contract). -->
    <el-dialog
      v-model="tailOpen"
      class="tp-dialog--md"
      append-to-body
      :title="t('judge.evalset.variantBatches.tailTitle', { name: tailBatchLabel })"
      data-test="variant-batches-tail-dialog"
    >
      <TaskTailDrawer
        v-bind="tailDrawerProps"
        class="variant-batches-tail-window"
        data-test="variant-batches-tail-window"
      />
    </el-dialog>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import EmptyState from '@/components/EmptyState.vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import TaskTailDrawer from '@/components/TaskTailDrawer.vue'
import { bizErrorMsg } from '@/utils/bizError'
import { getVariantExpandEvents, listVariantBatches, removeVariantBatch } from '@/api/evalSet'
import type { VariantBatchRow } from '@/api/evalSet'
import { useTailReplayDoor } from '@/composables/useTestRunTail'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'changed'): void
}>()
const { t } = useI18n()

const batches = ref<VariantBatchRow[]>([])
const loading = ref(false)
const removing = ref<string | null>(null)

async function loadBatches() {
  loading.value = true
  try {
    batches.value = await listVariantBatches()
  } catch (err: any) {
    ElMessage.error(bizErrorMsg(err, t('judge.evalset.variantBatches.loadFailed')))
  } finally {
    loading.value = false
  }
}

// ---------- replay over the shared cursor base (R40) ----------
const activeBatch = ref<VariantBatchRow | null>(null)
const tailBatchLabel = computed(() => activeBatch.value?.genBatch ?? '')
// Same window policy and drawer bindings as every other replay door,
// owned once by useTailReplayDoor.
const tailDoor = useTailReplayDoor(
  (batchId, cursor) => getVariantExpandEvents(batchId, cursor, 50),
  'ai.stream.event-retention-days',
)
const { drawerProps: tailDrawerProps, openTailRun, noteReplayExpiry,
  running: tailRunning, drawerOpen: tailOpen } = tailDoor

async function openTail(row: VariantBatchRow) {
  activeBatch.value = row
  // A ledger row whose published version is already frozen has sealed;
  // everything else (version still null) stays patient on the cursor.
  await openTailRun(row.genBatch, row.version == null)
  // Retention exit: the ledger proves frames existed, the cursor window
  // came back empty — the sweeper retired them (R63 pointer sentence).
  if (row.version != null) noteReplayExpiry(row.sampleCount)
}

async function askRemove(row: VariantBatchRow) {
  // Rollback is batch-scoped in core, so the confirm names the batch-wide
  // total the click will remove (a batch spans every version carrying it).
  const batchTotal = batches.value
    .filter(b => b.genBatch === row.genBatch)
    .reduce((sum, b) => sum + (b.sampleCount || 0), 0)
  try {
    await ElMessageBox.confirm(
      t('judge.evalset.variantBatches.rollbackConfirm',
        { batch: row.genBatch, set: row.setName, n: batchTotal }),
      t('judge.evalset.variantBatches.rollbackTitle'),
      { type: 'warning', confirmButtonText: t('judge.evalset.variantBatches.rollbackBtn') },
    )
  } catch {
    return
  }
  removing.value = row.genBatch
  try {
    const removed = await removeVariantBatch(row.genBatch)
    ElMessage.success(t('judge.evalset.variantBatches.rollbackDone', { batch: row.genBatch, n: removed }))
    emit('changed')
    await loadBatches()
  } catch (err: any) {
    // Core rejections arrive with their own reason — echoed, never rewritten.
    ElMessage.error(bizErrorMsg(err, t('judge.evalset.variantBatches.rollbackFailed')))
  } finally {
    removing.value = null
  }
}
</script>

<style scoped>
.variant-batches-tail-window { min-height: 220px; }
</style>
