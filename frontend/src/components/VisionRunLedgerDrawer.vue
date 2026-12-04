<!--
  Vision analysis ledger drawer. One business object's booked vision runs
  (picture summaries, transcripts, failure screenshots, popup learning and so
  on) with the answer text, token cost and failure reason per row. A re-run
  click asks the server and shows exactly what came back: either the existing
  door to walk, or the reason key that says why this face has no door yet.
  Nothing is re-derived here — rows, statuses and receipts are server values.
  Geometry stays constant: the list area is capped and scrolls inside, so a
  long ledger never stretches the drawer (no phantom scrollbar on short lists).
-->
<template>
  <el-drawer
    :model-value="modelValue"
    :title="t('document.visionLedger.title')"
    size="720px"
    data-test="vision-ledger-drawer"
    @update:model-value="(v: unknown) => emit('update:modelValue', Boolean(v))"
    @open="onOpen"
  >
    <div class="vision-ledger" data-test="vision-ledger-body">
      <div class="vision-ledger-toolbar">
        <el-select
          v-model="feature"
          clearable
          filterable
          size="small"
          class="vision-ledger-feature"
          :placeholder="t('document.visionLedger.allFaces')"
          data-test="vision-ledger-feature-filter"
          @change="reload"
        >
          <el-option
            v-for="f in features"
            :key="f.feature"
            :value="f.feature"
            :label="faceLabel(f.feature)"
          />
        </el-select>
        <el-button
          :icon="Refresh"
          size="small"
          data-test="vision-ledger-refresh-btn"
          @click="reload"
        >{{ t('document.refresh') }}</el-button>
      </div>

      <el-empty
        v-if="!loading && rows.length === 0"
        :description="t('document.visionLedger.empty')"
        data-test="vision-ledger-empty"
      />

      <el-table
        v-else
        v-loading="loading"
        border
        :data="rows"
        row-key="id"
        max-height="440"
        class="data-table vision-ledger-table"
        data-test="vision-ledger-table"
      >
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="vision-ledger-detail" data-test="vision-ledger-detail">
              <div class="vision-ledger-detail-meta">
                <span>{{ t('document.visionLedger.promptVersion') }}: {{ row.promptVersion || '-' }}</span>
                <span>{{ t('document.visionLedger.inputDigest') }}: {{ row.inputDigest || '-' }}</span>
              </div>
              <div v-if="row.errorKey || row.errorText" class="vision-ledger-error" data-test="vision-ledger-error">
                <div v-if="row.errorKey" class="vision-ledger-error-reason">
                  {{ reasonText(row.errorKey) }}
                </div>
                <div v-if="row.errorText" class="vision-ledger-error-text">{{ row.errorText }}</div>
              </div>
              <pre v-if="row.outputJson" class="vision-ledger-output" data-test="vision-ledger-output">{{ prettyOutput(row.outputJson) }}</pre>
              <div v-else-if="row.status === 'running'" class="vision-ledger-pending">
                {{ t('document.visionLedger.runningHint') }}
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="id" :label="t('document.visionLedger.colId')" width="80" align="right" />
        <el-table-column :label="t('document.visionLedger.colFace')" min-width="150">
          <template #default="{ row }">
            <span data-test="vision-ledger-face">{{ faceLabel(row.feature) }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('document.visionLedger.colStatus')" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTone(row.status)" data-test="vision-ledger-status">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('document.visionLedger.colTokens')" width="120" align="right">
          <template #default="{ row }">
            <span data-test="vision-ledger-tokens">{{ tokenText(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('document.visionLedger.colTime')" width="170" align="center">
          <template #default="{ row }">{{ row.createdAt ? formatLocalDateTime(row.createdAt) : '-' }}</template>
        </el-table-column>
        <el-table-column :label="t('document.visionLedger.colRerun')" width="130" align="center">
          <template #default="{ row }">
            <el-tooltip v-if="!canRerun" :content="t('document.visionLedger.gateHint')" placement="top">
              <span><el-button size="small" disabled data-test="vision-ledger-rerun-btn">{{ t('document.visionLedger.rerunBtn') }}</el-button></span>
            </el-tooltip>
            <el-tooltip
              v-else-if="!faceRerunnable(row.feature)"
              :content="reasonText(featureReasonKey(row.feature))"
              placement="top"
            >
              <span><el-button size="small" disabled data-test="vision-ledger-rerun-btn">{{ t('document.visionLedger.rerunBtn') }}</el-button></span>
            </el-tooltip>
            <el-button
              v-else
              size="small"
              type="primary"
              :loading="rerunning[row.id] === true"
              data-test="vision-ledger-rerun-btn"
              @click="rerun(row)"
            >{{ t('document.visionLedger.rerunBtn') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { bizErrorMsg } from '@/utils/bizError'
import { formatLocalDateTime } from '@/utils/localDateTime'
import {
  listVisionFeatures,
  listVisionRuns,
  rerunVisionRun,
  type VisionFeatureView,
  type VisionRunView,
} from '@/api/vision'

const props = defineProps<{
  modelValue: boolean
  /** business object kind the ledger is narrowed to, e.g. document-image */
  targetType?: string
  /** business object id; null lists every target of that kind */
  targetId?: number | string | null
  /** re-run needs the rerun permission; without it the button explains itself */
  canRerun: boolean
  /**
   * Face a contextual entry narrows the ledger to (failure-attribution /
   * popup-learn / user-image ...). Applied on every open; the face select
   * stays clearable so the user can still widen to all faces.
   */
  feature?: string | null
}>()
const emit = defineEmits<{ 'update:modelValue': [boolean] }>()

const { t, te } = useI18n()
const features = ref<VisionFeatureView[]>([])
const rows = ref<VisionRunView[]>([])
const feature = ref<string | null>(null)
const loading = ref(false)
const rerunning = reactive<Record<number, boolean | undefined>>({})
const RUN_LIMIT = 50

const featureMap = computed(() => {
  const map: Record<string, VisionFeatureView> = {}
  for (const f of features.value) map[f.feature] = f
  return map
})

/** Face tokens are server tokens; the locale carries the readable name when present. */
function faceLabel(token: string): string {
  const key = `document.visionLedger.faces.${token}`
  return te(key) ? t(key) : token
}

function faceRerunnable(token: string): boolean {
  return featureMap.value[token]?.rerunnable === true
}

function featureReasonKey(token: string): string | null {
  return featureMap.value[token]?.doorOrReasonKey ?? null
}

/** Reason keys arrive as server tokens (vision.rerun.* / vision.<face>.*); translate when known. */
const FAILURE_REASON_KEYS: Record<string, string> = {
  'vision.locate.failed': 'locate.failed',
  'vision.popup-learn.failed': 'popupLearn.failed',
  'vision.user-image.failed': 'userImage.failed',
  'vision.failure-screenshot.failed': 'failureScreenshot.failed',
  'vision.failure-attribution.failed': 'failureAttribution.failed',
}

/** Re-run refusals of the ledger-side face door have their own flat texts. */
const RERUN_REFUSAL_KEYS: Record<string, string> = {
  'vision.rerun.material_missing': 'reasonMaterialMissing',
  'vision.rerun.material_too_large': 'reasonMaterialTooLarge',
  'vision.rerun.failed': 'reasonRerunFailed',
}

function reasonText(key: string | null): string {
  if (!key) return ''
  const flat = RERUN_REFUSAL_KEYS[key]
  if (flat) {
    const flatKey = `document.visionLedger.${flat}`
    return te(flatKey) ? t(flatKey) : key
  }
  const short = FAILURE_REASON_KEYS[key]
    ?? (key.startsWith('vision.rerun.') ? key.slice('vision.rerun.'.length) : key)
  const k = `document.visionLedger.reason.${short}`
  return te(k) ? t(k) : key
}

function statusTone(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'succeeded') return 'success'
  if (status === 'running') return 'warning'
  if (status === 'failed' || status === 'refused') return 'danger'
  return 'info'
}

function statusLabel(status: string): string {
  const key = `document.visionLedger.status.${status}`
  return te(key) ? t(key) : status
}

function tokenText(row: VisionRunView): string {
  const total = (row.promptTokens ?? 0) + (row.completionTokens ?? 0)
  return total > 0 ? String(total) : '-'
}

/** Pretty-print the stored answer for reading; unparsable text is shown as is. */
function prettyOutput(raw: string): string {
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    return raw
  }
}

/**
 * Contextual entries bring their own face; applying it on open keeps the list
 * about the object the user came from, while the select stays changeable.
 */
function onOpen(): void {
  feature.value = props.feature ?? null
  void reload()
}

async function reload(): Promise<void> {
  loading.value = true
  try {
    if (features.value.length === 0) {
      features.value = await listVisionFeatures()
    }
    rows.value = await listVisionRuns({
      feature: feature.value,
      targetType: props.targetType ?? null,
      targetId: props.targetId == null ? null : String(props.targetId),
      limit: RUN_LIMIT,
    })
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.visionLedger.loadFail')))
  } finally {
    loading.value = false
  }
}

/** Ask for a re-run; show the door to walk or the reason the face has none. */
async function rerun(row: VisionRunView): Promise<void> {
  if (rerunning[row.id]) return
  rerunning[row.id] = true
  try {
    const receipt = await rerunVisionRun(row.id)
    if (receipt.outcome === 'replayed') {
      ElMessage.success(t('document.visionLedger.rerunReplayed', { runId: receipt.params?.newRunId ?? '' }))
      await reload()
    } else if (receipt.door) {
      ElMessage.success(t('document.visionLedger.rerunDoor', { door: t('document.visionLedger.doorImageRetranscribe') }))
    } else {
      ElMessage.warning(t('document.visionLedger.rerunNoDoor', { reason: reasonText(receipt.reasonKey) }))
    }
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.visionLedger.rerunFail')))
  } finally {
    rerunning[row.id] = false
  }
}
</script>

<style scoped>
.vision-ledger {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.vision-ledger-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
}
.vision-ledger-feature {
  width: 260px;
}
.vision-ledger-detail {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 8px 12px;
}
.vision-ledger-detail-meta {
  display: flex;
  gap: 24px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.vision-ledger-error {
  border-left: 3px solid var(--el-color-danger);
  padding-left: 8px;
}
.vision-ledger-error-reason {
  font-size: 13px;
}
.vision-ledger-error-text {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  word-break: break-all;
}
.vision-ledger-output {
  margin: 0;
  max-height: 260px;
  overflow: auto;
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
  background: var(--el-fill-color-lighter);
  padding: 8px;
  border-radius: 4px;
}
.vision-ledger-pending {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
</style>
