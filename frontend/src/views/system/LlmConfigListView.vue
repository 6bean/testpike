<!-- tp-sort-exempt: LLM provider configs are hand-provisioned (a handful), served in full. -->
<template>
  <div class="page-root" data-test="llm-config-page">
    <div class="page-card">
      <div class="toolbar">
        <div class="toolbar-right">
          <el-select
            v-model="typeFilter"
            style="width: 140px; margin-right: 8px"
            data-test="llm-type-filter"
            @change="load"
          >
            <el-option :label="t('llmConfig.typeAll')" :value="0" />
            <el-option :label="t('llmConfig.typeGen')" :value="1" />
            <el-option label="Embedding" :value="2" />
          </el-select>
          <el-button type="primary" data-test="llm-create" @click="openCreate">
            <el-icon><Plus /></el-icon>{{ t('llmConfig.create') }}
          </el-button>
          
          <el-button data-test="golden-ledger-open" @click="openLedger">
            <el-icon><Tickets /></el-icon>{{ t('llmConfig.goldenLedger') }}
          </el-button>
          <!-- R25 mode declaration (scope-aware single control, TB group): this page carries no
               tabs and exactly one table, so the page-level column-settings popover equals the
               table scope; show/hide, order, pinning and density persist per user via the piece. -->
          <ColumnSettings
            :columns="settingsRows"
            :density="colCfg.state.density"
            @toggle="colCfg.toggle"
            @move="colCfg.move"
            @density="colCfg.setDensity"
            @reset="colCfg.reset"
            @pin="colCfg.toggleFixed"
          />
        </div>
      </div>

      <TableSkeleton v-if="loading" :cols="colCfg.visibleColumns.value.length + 1" data-test="llmconfiglistview-skeleton" />
      <!-- Config table: rows are hand-provisioned and served in full (tp-sort-exempt), so the
           loop never claims a sort header. Data columns render through the shared column-config
           loop so show/hide, order and pinning take effect; the action column stays locked
           outside. -->
      <el-table border :data="list" :size="colCfg.state.density" data-test="llm-table" row-key="id" v-else>
        <el-table-column
          v-for="col in colCfg.visibleColumns.value"
          :key="col.key"
          :prop="col.key"
          :fixed="col.fixed || false"
          :label="t(col.labelKey)"
          :width="col.width ?? undefined"
          :min-width="col.width ? undefined : LLM_FLEX_MIN[col.key]"
          :align="col.key === 'promptLimitTokens' ? 'right' : undefined"
          :show-overflow-tooltip="col.key === 'baseUrl' || col.key === 'description' || undefined"
          :data-test="`llm-col-${col.key}`"
        >
          <template #default="{ row }">
            <template v-if="col.key === 'name'">
              <span class="model-name">{{ row.name }}</span>
              <el-tag v-if="row.isDefault === 1" size="small" type="success" style="margin-left: 6px">{{ row.modelType === 2 ? t('llmConfig.tagEmbedDefault') : t('llmConfig.tagSysDefault') }}</el-tag>
            </template>
            <template v-else-if="col.key === 'modelType'">
              <el-tag :type="row.modelType === 2 ? 'warning' : 'primary'" size="small" effect="plain">
                {{ row.modelType === 2 ? 'Embedding' : t('llmConfig.typeGenShort') }}
              </el-tag>
            </template>
            <template v-else-if="col.key === 'apiKeyMasked'">
              <span v-if="row.apiKeyMasked" class="masked" data-test="llm-key-masked">******</span>
              <span v-else class="muted">—</span>
            </template>
            <template v-else-if="col.key === 'status'">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
                {{ row.status === 1 ? t('llmConfig.statusOn') : t('llmConfig.statusOff') }}
              </el-tag>
            </template>
            <template v-else-if="col.key === 'promptLimitTokens'">{{ row.promptLimitTokens?.toLocaleString() ?? '—' }}</template>
            <template v-else>{{ row[col.key] }}</template>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.action')" width="230" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" data-test="llm-edit" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
            <el-button link type="danger" data-test="llm-delete" @click="onDelete(row)">{{ t('common.delete') }}</el-button>
            
            <el-button link type="primary" data-test="llm-adopt-ledger" @click="adoptRouteFilter(row.name)">{{ t('llmConfig.adoptLedger') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <EmptyState v-if="!loading && list.length === 0" :title="t('llmConfig.empty')" :action-text="t('llmConfig.create')" @action="openCreate" />
    </div>

    
    <el-dialog
      v-model="dialogVisible"
      :title="editing ? t('llmConfig.editTitle') : t('llmConfig.create')"
      class="tp-dialog--lg"
      destroy-on-close
      data-test="llm-dialog"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px" scroll-to-error>
        <el-form-item :label="t('llmConfig.formModelType')" prop="modelType">
          <!-- id="" prevents the form label for= from targeting the non-labelable radiogroup div -->
          <el-radio-group id="" v-model="form.modelType" data-test="llm-type-radio">
            <el-radio :value="1">{{ t('llmConfig.typeGen') }}</el-radio>
            <el-radio :value="2">Embedding</el-radio>
          </el-radio-group>
          <span class="hint-text">{{ t('llmConfig.hintModelType') }}</span>
        </el-form-item>
        <el-form-item v-if="form.modelType === 2" :label="t('llmConfig.formEmbedDim')" prop="embeddingDimension">
          <el-input-number
            v-model="form.embeddingDimension"
            :min="1"
            :max="16000"
            controls-position="right"
            style="width: 220px"
            data-test="llm-dim-input"
          />
          <span class="hint-text">{{ t('llmConfig.hintEmbedDim') }}</span>
        </el-form-item>
        <el-form-item :label="t('llmConfig.formName')" prop="name">
          <el-input v-model="form.name" :placeholder="t('llmConfig.namePh')" data-test="llm-name-input" />
        </el-form-item>
        <el-form-item :label="t('llmConfig.colProvider')" prop="provider">
          <el-select v-model="form.provider" style="width: 100%" data-test="llm-provider-input">
            <el-option v-for="p in PROVIDERS" :key="p" :label="p" :value="p" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('llmConfig.colModelName')" prop="modelName">
          <el-input v-model="form.modelName" :placeholder="t('llmConfig.modelNamePh')" data-test="llm-model-input" />
        </el-form-item>
        <el-form-item :label="t('llmConfig.colApiKey')">
          <el-input
            v-model="form.apiKey"
            type="password"
            show-password
            :placeholder="editing ? t('llmConfig.keyPhEditing') : t('llmConfig.keyPhCreate')"
            data-test="llm-key-input"
          />
        </el-form-item>
        <el-form-item :label="t('llmConfig.colBaseUrl')">
          <el-input v-model="form.baseUrl" :placeholder="t('llmConfig.baseUrlPh')" data-test="llm-baseurl-input" />
        </el-form-item>
        <el-form-item :label="t('llmConfig.colPromptLimit')" prop="promptLimitTokens">
          <el-input-number
            v-model="form.promptLimitTokens"
            :min="1024"
            :max="10000000"
            :step="1024"
            controls-position="right"
            style="width: 220px"
            data-test="llm-prompt-limit-input"
          />
          <span class="hint-text">{{ t('llmConfig.hintPromptLimit') }}</span>
        </el-form-item>
        <el-form-item :label="t('llmConfig.colStatus')">
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            :active-text="t('llmConfig.statusOn')"
            :inactive-text="t('llmConfig.statusOff')"
            data-test="llm-status-switch"
          />
        </el-form-item>
        <el-form-item :label="t('llmConfig.tagSysDefault')">
          <el-switch
            v-model="form.isDefault"
            :active-value="1"
            :inactive-value="0"
            :active-text="t('llmConfig.onTextDefault')"
            :inactive-text="t('llmConfig.offTextDefault')"
            data-test="llm-default-switch"
          />
        </el-form-item>
        <el-form-item :label="t('llmConfig.colDesc')">
          <el-input v-model="form.description" type="textarea" :rows="2" data-test="llm-desc-input" />
        </el-form-item>
      </el-form>
      <div
        v-if="probing || probeReceipt"
        class="probe-live"
        role="status"
        aria-live="polite"
        data-test="llm-probe-live"
      >
        <div v-if="probing" class="probe-running" data-test="llm-probe-running">
          <el-icon class="is-loading"><Loading /></el-icon>
          <span>{{ t('llmConfig.probeRunning') }}</span>
        </div>
        <template v-else-if="probeReceipt">
          <div class="probe-live-head">
            <el-tag :type="probeReceipt.ok ? 'success' : 'danger'" data-test="llm-probe-badge">
              {{ probeReceipt.ok ? t('llmConfig.probeOk') : t('llmConfig.probeFailed') }}
            </el-tag>
            <span class="probe-timings" data-test="llm-probe-timings">
              <span>{{ t('llmConfig.probeHeaders', { ms: probeReceipt.headersMs ?? '—' }) }}</span>
              <span>{{ t('llmConfig.probeFirstByte', { ms: probeReceipt.firstByteMs ?? '—' }) }}</span>
              <span>{{ t('llmConfig.probeComplete', { ms: probeReceipt.completeMs ?? '—' }) }}</span>
              <span v-if="probeReceipt.promptTokens || probeReceipt.completionTokens">
                {{ t('llmConfig.probeTokens', { p: probeReceipt.promptTokens, c: probeReceipt.completionTokens }) }}
              </span>
            </span>
          </div>
          <p v-if="probeReceipt.sample" class="probe-sample" data-test="llm-probe-sample">{{ probeReceipt.sample }}</p>
          <p v-if="!probeReceipt.ok" class="probe-repair" data-test="llm-probe-repair">
            {{ probeRepairText(probeReceipt.errorType) }}
            <span v-if="probeReceipt.errorDetail" class="probe-detail">{{ probeReceipt.errorDetail }}</span>
          </p>
        </template>
      </div>
      <template #footer>
        <div class="llm-dialog-footer">
          <el-button :loading="probing" :disabled="saving" data-test="llm-probe" @click="onProbe">
            {{ t('llmConfig.probeBtn') }}
          </el-button>
          <span class="llm-dialog-footer-spacer" />
          <el-button @click="dialogVisible = false">{{ t('common.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="llm-save" @click="onSave">{{ t('common.confirm') }}</el-button>
        </div>
      </template>
    </el-dialog>

    
    <el-dialog
      v-model="ledgerVisible"
      :title="t('llmConfig.goldenLedger')"
      class="tp-dialog--xl"
      destroy-on-close
      data-test="golden-ledger-dialog"
    >
      <div class="ledger-filter" data-test="golden-ledger-filter">
        <el-input
          v-model="ledgerDomain"
          :placeholder="t('llmConfig.ledgerDomainPh')"
          clearable
          style="width: 220px"
          data-test="golden-ledger-domain-input"
          @keyup.enter="searchLedger"
        />
        <el-input
          v-model="ledgerRouteName"
          :placeholder="t('llmConfig.ledgerRoutePh')"
          clearable
          style="width: 260px"
          data-test="golden-ledger-route-input"
          @keyup.enter="searchLedger"
        />
        <el-button type="primary" data-test="golden-ledger-search" @click="searchLedger">{{ t('llmConfig.ledgerQuery') }}</el-button>
      </div>
      <el-table border :data="ledgerRows" v-loading="ledgerLoading" :size="colCfg.state.density" data-test="golden-ledger-table" row-key="id">
        <el-table-column prop="comparisonKind" :label="t('llmConfig.ledgerColAxis')" width="90" />
        <el-table-column :label="t('llmConfig.ledgerColSwitch')" min-width="200">
          <template #default="{ row }">{{ row.controlRef || '—' }} → {{ row.candidateRef || '—' }}</template>
        </el-table-column>
        <el-table-column prop="packName" :label="t('llmConfig.ledgerColPack')" min-width="150" show-overflow-tooltip />
        <el-table-column :label="t('llmConfig.ledgerColSamples')" width="90" align="right">
          <template #default="{ row }">{{ row.sampleTotal }}</template>
        </el-table-column>
        <el-table-column :label="t('llmConfig.ledgerColDrift')" width="110" align="right">
          <template #default="{ row }">{{ Number(row.driftPercentPp).toFixed(2) }} / {{ row.thresholdPp }}</template>
        </el-table-column>
        <el-table-column :label="t('llmConfig.ledgerColExact')" width="150" align="right">
          <template #default="{ row }">
            <span data-test="golden-ledger-exact-cell">{{
              tripleText(row.recallPercent, row.precisionPercent, row.hallucinationPercent)
            }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('llmConfig.ledgerColSemantic')" width="150" align="right">
          <template #default="{ row }">
            <span data-test="golden-ledger-semantic-cell">{{
              tripleText(row.semanticRecallPercent, row.semanticPrecisionPercent, row.semanticHallucinationPercent)
            }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('llmConfig.ledgerColVerdict')" width="110">
          <template #default="{ row }">
            <el-tag :type="row.passed ? 'success' : 'danger'" size="small">
              {{ row.passed ? t('llmConfig.ledgerPass') : t('llmConfig.ledgerBlock') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="note" :label="t('llmConfig.ledgerColNote')" min-width="140" show-overflow-tooltip />
        <el-table-column :label="t('llmConfig.ledgerColTime')" width="160">
          <template #default="{ row }">{{ formatLedgerTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
      <EmptyState
        v-if="!ledgerLoading && ledgerRows.length === 0"
        :title="t('llmConfig.ledgerEmptyTitle')"
        :hint="t('llmConfig.ledgerEmptyHint')"
      />
      <div v-if="ledgerTotal > 0" class="pagination-bar">
        <el-pagination
          layout="total, prev, pager, next"
          :total="ledgerTotal"
          :current-page="ledgerPage"
          :page-size="LEDGER_PAGE_SIZE"
          @current-change="onLedgerPage"
        />
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus'
import { useI18n } from 'vue-i18n'
import { Loading, Plus, Tickets } from '@element-plus/icons-vue'
import {
  createLlmConfig,
  deleteLlmConfig,
  listLlmConfigs,
  listRouteReplays,
  probeLlmDraft,
  updateLlmConfig,
  type GoldenDriftVerdict,
  type LlmConfigSavePayload,
  type LlmConfigView,
  type LlmProbeReceipt,
} from '@/api/llmConfig'
import EmptyState from '@/components/EmptyState.vue'
import ColumnSettings from '@/components/ColumnSettings.vue'
import { useColumnConfig, type ColumnDef } from '@/composables/useColumnConfig'

const { t } = useI18n()

const PROVIDERS = ['openai', 'deepseek', 'qwen', 'dashscope-compatible', 'custom']

/** Configurable data columns of the config table (the locked action column stays outside). */
const LLM_COLUMNS: ColumnDef[] = [
  { key: 'name', labelKey: 'llmConfig.colModel', width: null },
  { key: 'modelType', labelKey: 'llmConfig.colType', width: 110 },
  { key: 'provider', labelKey: 'llmConfig.colProvider', width: 110 },
  { key: 'modelName', labelKey: 'llmConfig.colModelName', width: null },
  { key: 'apiKeyMasked', labelKey: 'llmConfig.colApiKey', width: 110 },
  { key: 'baseUrl', labelKey: 'llmConfig.colBaseUrl', width: null },
  { key: 'status', labelKey: 'llmConfig.colStatus', width: 90 },
  { key: 'description', labelKey: 'llmConfig.colDesc', width: null },
  { key: 'promptLimitTokens', labelKey: 'llmConfig.colPromptLimit', width: 110 },
]
/** Flexible columns fall back to min-width when no explicit width is set. */
const LLM_FLEX_MIN: Record<string, number> = { name: 180, modelName: 140, baseUrl: 200, description: 160 }
const colCfg = useColumnConfig('llm', LLM_COLUMNS)
/** Popover rows (column state merged with labelKey for rendering). */
const settingsRows = computed(() =>
  colCfg.state.columns.map((c) => ({ ...c, labelKey: LLM_COLUMNS.find((d) => d.key === c.key)!.labelKey })),
)
const loading = ref(false)
const saving = ref(false)
// Draft trial-run (draft-config probe): single-flight in-flight flag plus the
// last receipt; both reset every time the dialog re-opens.
const probing = ref(false)
const probeReceipt = ref<LlmProbeReceipt | null>(null)
const list = ref<LlmConfigView[]>([])
const dialogVisible = ref(false)
const editing = ref<LlmConfigView | null>(null)
const formRef = ref<FormInstance>()

const typeFilter = ref(0)


const KEY_EMPTY = ''

const form = reactive<LlmConfigSavePayload>({
  name: '',
  provider: 'deepseek',
  modelName: '',
  apiKey: KEY_EMPTY,
  baseUrl: '',
  status: 1,
  isDefault: 0,
  description: '',
  promptLimitTokens: 1_048_576,
  modelType: 1,
  embeddingDimension: null,
})

function dimRule(_rule: unknown, value: number | null | undefined, callback: (e?: Error) => void) {
  if (form.modelType === 2 && (value == null || value < 1 || value > 16000)) {
    callback(new Error(t('llmConfig.dimRuleMsg')))
  } else {
    callback()
  }
}
function baseUrlRule(_rule: unknown, value: string | null | undefined, callback: (e?: Error) => void) {
  if (form.modelType === 2 && !value) {
    callback(new Error(t('llmConfig.baseUrlRuleMsg')))
  } else {
    callback()
  }
}

const rules = computed(() => ({
  name: [{ required: true, message: t('llmConfig.rulesName'), trigger: 'blur' }],
  provider: [{ required: true, message: t('llmConfig.rulesProvider'), trigger: 'change' }],
  modelName: [{ required: true, message: t('llmConfig.rulesModelName'), trigger: 'blur' }],
  embeddingDimension: [{ validator: dimRule, trigger: 'blur' }],
  baseUrl: [{ validator: baseUrlRule, trigger: 'blur' }],
}))

async function load() {
  loading.value = true
  try {
    list.value = await listLlmConfigs(typeFilter.value === 0 ? null : typeFilter.value)
  } finally {
    loading.value = false
  }
}

function resetForm() {
  Object.assign(form, {
    name: '',
    provider: 'deepseek',
    modelName: '',
    apiKey: KEY_EMPTY,
    baseUrl: '',
    status: 1,
    isDefault: 0,
    description: '',
    promptLimitTokens: 1_048_576,
    modelType: 1,
    embeddingDimension: null,
  })
  probeReceipt.value = null
}

function openCreate() {
  editing.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: LlmConfigView) {
  editing.value = row
  resetForm()
  Object.assign(form, {
    name: row.name,
    provider: row.provider,
    modelName: row.modelName,
    apiKey: KEY_EMPTY,
    baseUrl: row.baseUrl || '',
    status: row.status,
    isDefault: row.isDefault,
    description: row.description || '',
    promptLimitTokens: row.promptLimitTokens ?? 1_048_576,
    modelType: row.modelType ?? 1,
    embeddingDimension: row.embeddingDimension ?? null,
  })
  dialogVisible.value = true
}

async function onSave() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const keyPayload = form.apiKey || null
    const payload: LlmConfigSavePayload = {
      ...form,
      apiKey: keyPayload,
      baseUrl: form.baseUrl || null,
      description: form.description || null,
      embeddingDimension: form.modelType === 2 ? form.embeddingDimension ?? null : null,
    }
    if (editing.value) {
      await updateLlmConfig(editing.value.id, payload)
      ElMessage.success(t('llmConfig.updated'))
    } else {
      await createLlmConfig(payload)
      ElMessage.success(t('llmConfig.created'))
    }
    dialogVisible.value = false
    await load()
  } catch (err: any) {
    ElMessage.error(err?.msg || err?.message || t('llmConfig.saveFailed'))
  } finally {
    saving.value = false
  }
}

/** Maps the core errorType token to the localized repair sentence key. */
const PROBE_REPAIR_KEYS: Record<string, string> = {
  connect_refused: 'repairConnectRefused',
  timeout: 'repairTimeout',
  auth_failed: 'repairAuthFailed',
  model_not_found: 'repairModelNotFound',
  rate_limited: 'repairRateLimited',
  provider_error: 'repairProviderError',
  invalid_config: 'repairInvalidConfig',
}

async function onProbe() {
  if (probing.value || saving.value) return
  probing.value = true
  probeReceipt.value = null
  try {
    probeReceipt.value = await probeLlmDraft({
      configId: editing.value?.id ?? null,
      provider: form.provider,
      modelName: form.modelName,
      apiKey: form.apiKey || null,
      baseUrl: form.baseUrl || null,
      modelType: form.modelType,
    })
  } catch (error) {
    // Transport-level failures never reach the core receipt shape; present
    // the same live area with the error message as the detail line.
    const message = error instanceof Error ? error.message : String(error)
    probeReceipt.value = {
      ok: false,
      errorType: 'provider_error',
      errorDetail: message,
      headersMs: null,
      firstByteMs: null,
      completeMs: null,
      sample: null,
      promptTokens: 0,
      completionTokens: 0,
    }
  } finally {
    probing.value = false
  }
}

function probeRepairText(errorType: string | null): string {
  const key = errorType ? PROBE_REPAIR_KEYS[errorType] : undefined
  return t(key ? `llmConfig.${key}` : 'llmConfig.repairProviderError')
}


const ledgerVisible = ref(false)
const ledgerLoading = ref(false)
const ledgerRows = ref<GoldenDriftVerdict[]>([])
const ledgerTotal = ref(0)
const ledgerPage = ref(1)
const ledgerRouteName = ref('')
const ledgerDomain = ref('')
const LEDGER_PAGE_SIZE = 20

function formatLedgerTime(raw: string): string {
  return (raw || '').replace('T', ' ').slice(0, 19)
}

/**
 * Percentage triple cell for the pipeline axis: recall / precision / anchorless.
 * Absent numbers (other axes, or a row recorded before the semantic axis) show
 * the placeholder — a measured zero and an unmeasured cell must not look alike.
 */
function tripleText(
  recall: number | null,
  precision: number | null,
  hallucination: number | null,
): string {
  if (recall == null || precision == null || hallucination == null) return '—'
  return `${Number(recall).toFixed(2)} / ${Number(precision).toFixed(2)} / ${Number(hallucination).toFixed(2)}`
}

async function loadLedger() {
  ledgerLoading.value = true
  try {
    const view = await listRouteReplays({
      domain: ledgerDomain.value.trim() || null,
      candidateRef: ledgerRouteName.value.trim() || null,
      page: ledgerPage.value,
      pageSize: LEDGER_PAGE_SIZE,
    })
    ledgerRows.value = view.rows
    ledgerTotal.value = view.total
  } catch (err: any) {
    ElMessage.error(err?.msg || err?.message || t('llmConfig.ledgerLoadFailed'))
  } finally {
    ledgerLoading.value = false
  }
}

function openLedger() {
  ledgerVisible.value = true
  ledgerDomain.value = ''
  ledgerRouteName.value = ''
  ledgerPage.value = 1
  void loadLedger()
}


function adoptRouteFilter(routeName: string) {
  ledgerVisible.value = true
  ledgerRouteName.value = routeName
  ledgerPage.value = 1
  void loadLedger()
}

function searchLedger() {
  ledgerPage.value = 1
  void loadLedger()
}

function onLedgerPage(page: number) {
  ledgerPage.value = page
  void loadLedger()
}

async function onDelete(row: LlmConfigView) {
  try {
    await ElMessageBox.confirm(t('llmConfig.deleteConfirm', { name: row.name }), t('llmConfig.deleteTitle'), {
      type: 'warning',
      confirmButtonText: t('common.delete'),
      cancelButtonText: t('common.cancel'),
    })
  } catch {
    return
  }
  try {
    await deleteLlmConfig(row.id)
    ElMessage.success(t('llmConfig.deleted'))
    await load()
  } catch (err: any) {
    ElMessage.error(err?.msg || err?.message || t('llmConfig.deleteFailed'))
  }
}

onMounted(load)
</script>

<style scoped>
.model-name {
  font-weight: 600;
}
.masked {
  color: var(--el-color-warning);
  letter-spacing: 2px;
}
.muted {
  color: var(--el-text-color-placeholder);
}

.hint-text {
  margin-left: 8px;
  color: var(--tp-text-secondary);   
  font-size: 12px;
}
.ledger-filter {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
/* Draft trial-run live area (draft-config probe). */
.probe-live {
  margin-top: 4px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
}
.probe-running {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--tp-text-secondary);
}
.probe-live-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}
.probe-timings {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 12px;
  color: var(--tp-text-secondary);
}
.probe-sample {
  margin: 8px 0 0;
  max-height: 120px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 12px;
}
.probe-repair {
  margin: 8px 0 0;
  font-size: 13px;
}
.probe-detail {
  display: block;
  margin-top: 4px;
  font-size: 12px;
  color: var(--tp-text-secondary);
  word-break: break-all;
}
.llm-dialog-footer {
  display: flex;
  align-items: center;
  gap: 8px;
}
.llm-dialog-footer-spacer {
  flex: 1;
}
</style>
