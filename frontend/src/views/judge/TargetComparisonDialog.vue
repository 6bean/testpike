<!--
  Target comparison door: one evaluation-set version in, one row per target
  under test out (newest completed run only). The page never computes the
  ranking itself — core marks rows `comparable=false` when they sit on
  different rulers (rubric version or sample snapshot) and names both sides
  in `comparabilityNote`; the dialog echoes that notice verbatim so the
  reader is never handed a false ranking.
  Layout: one condition flow (set-version picker + inline load button, R21),
  then the comparability notice, then the bounded table. The table caps its
  own height so a long target list scrolls inside the table while the dialog
  body stays free of scrollbars (R81). The result area fills the body and
  centres the short states (hint, two rows, empty) so the dialog keeps its
  comfortable width-to-height proportion instead of collapsing into a strip.
-->
<template>
  <el-dialog
    :model-value="modelValue"
    :title="t('judge.targetComparison.title')"
    class="tp-target-compare tp-dialog--lg"
    append-to-body
    data-test="judge-target-comparison-dialog"
    @update:model-value="onVisibleChange"
    @open="onOpen"
  >
    <div class="compare-body" style="min-height: 500px; display: flex; flex-direction: column">
      <div class="compare-bar">
        <el-select
          v-model="pickedKey"
          filterable
          :loading="pickerLoading"
          :placeholder="t('judge.targetComparison.pickPlaceholder')"
          class="compare-pick"
          data-test="judge-target-comparison-pick"
        >
          <el-option
            v-for="o in options"
            :key="`${o.setName}|${o.version}`"
            :label="t('judge.runs.evalsetOptionLabel', { name: o.setName, version: o.version, count: o.sampleCount ?? '-' })"
            :value="`${o.setName}|${o.version}`"
          />
        </el-select>
        <el-button
          type="primary"
          :disabled="!pickedKey"
          :loading="loading"
          data-test="judge-target-comparison-load"
          @click="load"
        >
          {{ t('judge.targetComparison.loadBtn') }}
        </el-button>
      </div>

      <el-alert
        v-if="data && !data.comparable"
        :title="data.comparabilityNote || t('judge.targetComparison.incomparable')"
        type="warning"
        :closable="false"
        show-icon
        class="compare-note"
        data-test="judge-target-comparison-note"
      />

      <div class="compare-fill" style="flex: 1; display: flex; flex-direction: column; justify-content: center">
        <TableSkeleton v-if="loading" :rows="4" :cols="7" />
        <EmptyState
          v-else-if="loaded && !rows.length"
          :title="t('judge.targetComparison.emptyTitle')"
          :hint="t('judge.targetComparison.emptyHint')"
          data-test="judge-target-comparison-empty"
        />
        <div v-else-if="!loaded" class="compare-hint" data-test="judge-target-comparison-hint">
          {{ t('judge.targetComparison.introHint') }}
        </div>
        <el-table
          v-else
          :data="rows"
          border
          max-height="400"
          data-test="judge-target-comparison-table"
        >
          <el-table-column :label="t('judge.targetComparison.colTarget')" min-width="160" show-overflow-tooltip>
            <template #default="{ row }">
              <span class="target-type">{{ targetTypeLabel(row.targetType) }}</span>
              <span class="target-ref">{{ row.targetRef }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="runId" :label="t('judge.targetComparison.colRunId')" width="72" />
          <el-table-column :label="t('judge.targetComparison.colFinishedAt')" width="136">
            <template #default="{ row }">{{ row.finishedAt || '—' }}</template>
          </el-table-column>
          <el-table-column :label="t('judge.targetComparison.colAvgScore')" width="82" align="right">
            <template #default="{ row }">{{ row.avgFinalScore ?? '—' }}</template>
          </el-table-column>
          <el-table-column :label="t('judge.targetComparison.colPassRate')" width="82" align="right">
            <template #default="{ row }">{{ pct(row.passRate) }}</template>
          </el-table-column>
          <el-table-column :label="t('judge.targetComparison.colTokens')" width="94" align="right">
            <template #default="{ row }">{{ row.tokensTotal ?? '—' }}</template>
          </el-table-column>
          <el-table-column :label="t('judge.targetComparison.colCostPerSample')" width="126" align="right">
            <template #default="{ row }">
              <span v-if="row.priceConfigured && row.costPerSample != null">{{ row.costPerSample }}</span>
              <span v-else class="cost-unset" data-test="judge-target-comparison-cost-unset">
                {{ t('judge.targetComparison.priceUnset') }}
              </span>
            </template>
          </el-table-column>
          <el-table-column :label="t('judge.targetComparison.colRubric')" min-width="148" show-overflow-tooltip>
            <template #default="{ row }">
              {{ row.rubricName ?? '—' }}<span v-if="row.rubricVersion != null"> · v{{ row.rubricVersion }}</span>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </div>

    <template #footer>
      <el-button data-test="judge-target-comparison-close" @click="onVisibleChange(false)">
        {{ t('common.close') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import EmptyState from '@/components/EmptyState.vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import { listEvalsetVersions } from '@/api/evalSet'
import type { EvalsetVersionOption } from '@/api/evalSet'
import { getTargetComparison } from '@/api/judge'
import type { TargetComparison, TargetComparisonRow } from '@/api/judge'

defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const { t } = useI18n()

const options = ref<EvalsetVersionOption[]>([])
const pickerLoading = ref(false)
const pickedKey = ref('')
const loading = ref(false)
const loaded = ref(false)
const data = ref<TargetComparison | null>(null)
const pickerLoaded = ref(false)

const rows = computed<TargetComparisonRow[]>(() => data.value?.targets ?? [])

function pct(v: number | null | undefined): string {
  return v == null ? '—' : `${(v * 100).toFixed(1)}%`
}

function targetTypeLabel(type: string | null | undefined): string {
  if (type === 'pipeline') return t('judge.runs.targetPipeline')
  if (type === 'external') return t('judge.runs.targetExternal')
  return type ?? '—'
}

function onVisibleChange(v: boolean): void {
  emit('update:modelValue', v)
}

async function loadPickers(): Promise<void> {
  pickerLoading.value = true
  try {
    options.value = (await listEvalsetVersions()) ?? []
    pickerLoaded.value = true
  } catch {
    ElMessage.error(t('judge.targetComparison.pickerLoadFailed'))
  } finally {
    pickerLoading.value = false
  }
}

async function onOpen(): Promise<void> {
  if (!pickerLoaded.value) await loadPickers()
}

async function load(): Promise<void> {
  if (!pickedKey.value) return
  const [name, version] = pickedKey.value.split('|')
  loading.value = true
  try {
    data.value = await getTargetComparison(name, Number(version))
    loaded.value = true
  } catch {
    data.value = null
    loaded.value = false
    ElMessage.error(t('judge.targetComparison.loadFailed'))
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.compare-body {
  min-height: 400px;
  display: flex;
  flex-direction: column;
}

.compare-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.compare-pick {
  width: 340px;
}

.compare-note {
  margin-bottom: 16px;
}

.compare-fill {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.compare-fill > .el-table {
  align-self: stretch;
}

.compare-hint {
  padding: 24px 0;
  text-align: center;
  color: var(--tp-text-secondary);
}

.target-type {
  display: inline-block;
  margin-right: 6px;
  color: var(--tp-text-secondary);
}

.target-ref {
  font-weight: 500;
}

.cost-unset {
  color: var(--tp-text-secondary);
}
</style>
