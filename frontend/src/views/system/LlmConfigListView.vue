<!-- tp-sort-exempt: LLM provider configs are hand-provisioned (a handful), served in full. -->
<template>
  <div class="page-root" data-test="llm-config-page">
    <div class="page-card">
      <div class="toolbar">
        <!-- Vision r1481 remediation: filter controls lead on the left (type + local name
             search), page-level and view-state actions share the trailing group. -->
        <div class="toolbar-left">
          <el-select
            v-model="typeFilter"
            style="width: 140px"
            data-test="llm-type-filter"
            @change="load"
          >
            <el-option :label="t('llmConfig.typeAll')" :value="0" />
            <el-option :label="t('llmConfig.typeGen')" :value="1" />
            <el-option :label="t('llmConfig.typeEmbed')" :value="2" />
            <el-option :label="t('llmConfig.typeVision')" :value="3" />
          </el-select>
          <el-input
            v-model="keyword"
            :placeholder="t('llmConfig.searchPh')"
            clearable
            style="width: 400px"
            :prefix-icon="Search"
            data-test="llm-search-input"
          />
        </div>
        <div class="toolbar-right">
          <el-button type="primary" data-test="llm-create" @click="openCreate">
            <el-icon><Plus /></el-icon>{{ t('llmConfig.create') }}
          </el-button>
          
          <!-- Business entries first (create, then the replay ledger); the view-state
               control follows on the same line. The former vertical divider carried no
               meaning and was removed in the model-access rescore. -->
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

      <!-- Batch hand-off bar (appears while rows are checked): enable, disable and
           delete ride the same per-row endpoints the in-cell controls use; the
           count derives from the picked collection (no second counter), delete is
           the trailing danger action behind one forced confirmation, and cancel
           clears the table instance together with the picked array. -->
      <div v-if="selection.length > 0" class="batch-bar" data-test="llm-batch-bar">
        <span class="text-secondary">{{ t('case.selectedCount', { n: selection.length }) }}</span>
        <el-button type="primary" size="small" :loading="batchBusy" data-test="llm-batch-start" @click="batchSetStatus(1)">
          {{ t('llmConfig.batchStart') }}
        </el-button>
        <el-button size="small" :loading="batchBusy" data-test="llm-batch-stop" @click="batchSetStatus(0)">
          {{ t('llmConfig.batchStop') }}
        </el-button>
        <el-button size="small" data-test="llm-clear-selection-btn" @click="clearLlmSelection">
          {{ t('common.clearSelection') }}
        </el-button>
        <el-button type="danger" size="small" :loading="batchBusy" data-test="llm-batch-delete" @click="onBatchDelete">
          {{ t('llmConfig.batchDelete') }}
        </el-button>
      </div>
      <!-- The skeleton must not swap the table out on a refetch: unmounting the
           instance drops the reserve-selection store and silently clears checked
           rows (selection-state rule), so it only covers the very first read. -->
      <TableSkeleton v-if="loading && !pagedRows.length" :cols="colCfg.visibleColumns.value.length + 2" data-test="llmconfiglistview-skeleton" />
      <!-- Config table: rows are hand-provisioned and served in full (tp-sort-exempt), so the
           loop never claims a sort header. Data columns render through the shared column-config
           loop so show/hide, order and pinning take effect; the action column stays locked
           outside. -->
      <el-table border :data="pagedRows" :size="colCfg.state.density" data-test="llm-table" row-key="id" ref="llmTableRef" @selection-change="onLlmSelectionChange" class="tp-table-header-nowrap" v-else>
        <!-- reserve-selection + row-key: checks survive page changes (selection-state rule). -->
        <el-table-column type="selection" reserve-selection width="42" />
        <el-table-column
          v-for="col in colCfg.visibleColumns.value"
          :key="col.key"
          :prop="col.key"
          :fixed="col.fixed || false"
          :label="t(col.labelKey)"
          :width="col.width ?? undefined"
          :min-width="col.width ? undefined : LLM_FLEX_MIN[col.key]"
          :align="col.key === 'promptLimitTokens' ? 'right' : undefined"
          :show-overflow-tooltip="LLM_TRUNCATE_KEYS.has(col.key)"
          :data-test="`llm-col-${col.key}`"
        >
          <template #default="{ row }">
            <template v-if="col.key === 'name'">
              <span class="model-name">{{ row.name }}</span>
              <!-- One word for one concept: every type shares one neutral default badge; the
                   row's type info lives in the type column, so no per-type default spellings. -->
              <el-tag v-if="row.isDefault === 1" size="small" type="success" class="default-badge" data-test="llm-default-badge">{{ t('llmConfig.tagDefault') }}</el-tag>
            </template>
            <template v-else-if="col.key === 'modelType'">
              <el-tag :type="row.modelType === 2 ? 'warning' : row.modelType === 3 ? 'info' : 'primary'" size="small" effect="plain">
                {{ row.modelType === 2 ? t('llmConfig.typeEmbedShort') : row.modelType === 3 ? t('llmConfig.typeVisionShort') : t('llmConfig.typeGenShort') }}
              </el-tag>
            </template>
            <template v-else-if="col.key === 'apiKeyMasked'">
              <span v-if="row.apiKeyMasked" class="masked" data-test="llm-key-masked">******</span>
              <span v-else class="muted">—</span>
            </template>
            <template v-else-if="col.key === 'status'">
              <!-- Show and act in the same place: the switch drives the enable/disable call
                   itself, so a stopped row can be started without opening the editor. -->
              <el-switch
                :model-value="row.status === 1 ? 1 : 0"
                :active-value="1"
                :inactive-value="0"
                inline-prompt
                :active-text="t('llmConfig.statusOnShort')"
                :inactive-text="t('llmConfig.statusOffShort')"
                :disabled="mutating.has(row.id)"
                :title="row.status === 1 ? t('llmConfig.switchToOffHint') : t('llmConfig.switchToOnHint')"
                :aria-label="row.status === 1 ? t('llmConfig.switchToOffHint') : t('llmConfig.switchToOnHint')"
                :data-test="`llm-status-toggle-${row.id}`"
                @change="(v: string | number | boolean) => toggleStatus(row, Number(v))"
              />
            </template>
            <template v-else-if="col.key === 'promptLimitTokens'">{{ row.promptLimitTokens ?? '—' }}</template>
            <template v-else>{{ row[col.key] }}</template>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.action')" width="104" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" data-test="llm-edit" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
            <!-- Secondary verbs fold behind one ⋯; delete keeps its forced confirm dialog. -->
            <el-dropdown trigger="click" data-test="llm-row-more">
              <el-button link type="primary" :aria-label="t('llmConfig.moreActions')" data-test="llm-row-more-btn">
                <el-icon><MoreFilled /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item data-test="llm-adopt-ledger" @click="adoptRouteFilter(row.name)">
                    {{ t('llmConfig.adoptLedger') }}
                  </el-dropdown-item>
                  <el-dropdown-item divided class="danger-item" data-test="llm-delete" @click="onDelete(row)">
                    {{ t('common.delete') }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="!loading && filteredRows.length > 0" class="pagination-bar" data-test="llm-pagination">
        <el-pagination
          layout="total, sizes, prev, pager, next, jumper"
          :total="filteredRows.length"
          :current-page="page"
          :page-size="pageSize"
          :page-sizes="[10, 20, 50, 100]"
          data-test="llm-pagination-bar"
          @current-change="onPage"
          @size-change="onPageSize"
        />
      </div>
      <EmptyState v-if="!loading && list.length === 0" :title="t('llmConfig.empty')" :action-text="t('llmConfig.create')" @action="openCreate" />
    </div>

    
    <el-dialog
      v-model="dialogVisible"
      :title="editing ? t('llmConfig.editTitle') : t('llmConfig.create')"
      class="tp-dialog--md"
      destroy-on-close
      :before-close="guardClose"
      data-test="llm-dialog"
    >
      <el-form ref="formRef" class="llm-form" :model="form" :rules="rules" label-width="110px" scroll-to-error>
        <el-divider content-position="left" class="llm-form-divider" data-test="llm-required-divider">
          {{ t('llmConfig.groupRequired') }}
        </el-divider>
        <el-form-item :label="t('llmConfig.formModelType')" prop="modelType">
          <!-- id="" prevents the form label for= from targeting the non-labelable radiogroup div -->
          <div class="llm-type-block">
            <el-radio-group id="" v-model="form.modelType" data-test="llm-type-radio">
              <el-radio :value="1">{{ t('llmConfig.typeGen') }}</el-radio>
              <el-radio :value="2">{{ t('llmConfig.typeEmbed') }}</el-radio>
              <el-radio :value="3">{{ t('llmConfig.typeVision') }}</el-radio>
            </el-radio-group>
            <span class="hint-text hint-block" data-test="llm-type-hint">{{ t(activeTypeHintKey) }}</span>
          </div>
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
          <span class="hint-text hint-block" data-test="llm-dim-hint">{{ t('llmConfig.hintEmbedDim') }}</span>
        </el-form-item>
        <el-form-item :label="t('llmConfig.formName')" prop="name">
          <el-input v-model="form.name" :placeholder="t('llmConfig.namePh')" data-test="llm-name-input" />
          <span class="hint-text hint-block">{{ t('llmConfig.hintFormName') }}</span>
        </el-form-item>
        <el-form-item :label="t('llmConfig.colProvider')" prop="provider">
          <el-select
            v-model="form.provider"
            style="width: 100%"
            filterable
            allow-create
            default-first-option
            data-test="llm-provider-input"
          >
            <el-option v-for="p in PROVIDERS" :key="p" :label="p" :value="p" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('llmConfig.colModelName')" prop="modelName">
          <el-input v-model="form.modelName" :placeholder="t(modelPhByProvider)" data-test="llm-model-input" />
          <span class="hint-text hint-block">{{ t('llmConfig.hintModelName') }}</span>
        </el-form-item>
        <el-divider content-position="left" class="llm-form-divider" data-test="llm-optional-divider">
          {{ t('llmConfig.groupOptional') }}
        </el-divider>
        <el-form-item :label="t('llmConfig.colApiKey')">
          <el-input
            v-model="form.apiKey"
            type="password"
            show-password
            :placeholder="editing ? t('llmConfig.keyPhEditing') : t('llmConfig.keyPhCreate')"
            data-test="llm-key-input"
          />
          <span class="hint-text hint-block" data-test="llm-key-hint">{{ t('llmConfig.hintApiKeyEnc') }}</span>
        </el-form-item>
        <el-form-item :label="t('llmConfig.colBaseUrl')">
          <el-input v-model="form.baseUrl" :placeholder="t('llmConfig.baseUrlPh')" data-test="llm-baseurl-input" />
          <span class="hint-text hint-block" data-test="llm-baseurl-hint">{{ t('llmConfig.hintBaseUrl') }}</span>
        </el-form-item>
        <el-form-item :label="t('llmConfig.colPromptLimit')" prop="promptLimitTokens">
          <el-input-number
            v-model="form.promptLimitTokens"
            :min="1024"
            :max="10000000"
            :step="1024"
            controls-position="right"
            style="width: 220px"
            class="llm-num-stable"
            data-test="llm-prompt-limit-input"
          />
          <span class="hint-text hint-block hint-row-gap" data-test="llm-prompt-limit-hint">{{ t('llmConfig.hintPromptLimit') }}</span>
        </el-form-item>
        <!-- Rescore segment E: the status, default and description rows are
             state/notes fields, not connection fields, so they move behind a
             second divider and the connection group stops claiming them. -->
        <el-divider content-position="left" class="llm-form-divider" data-test="llm-state-divider">
          {{ t('llmConfig.groupState') }}
        </el-divider>
        <!-- Both toggle rows use the bare switch plus a caption span: the built-in
             active/inactive texts pushed the two knobs to different x positions and
             rendered the off state in the accent color, which read as a clickable
             link. Caption text derives from the same bound state, never a second
             counter. -->
        <el-form-item :label="t('llmConfig.colStatus')" class="llm-toggle-row">
          <el-switch
            v-model="form.status"
            :active-value="1"
            :inactive-value="0"
            data-test="llm-status-switch"
          />
          <span
            class="toggle-caption"
            :class="form.status === 1 ? 'is-on' : 'is-off'"
            data-test="llm-status-caption"
          >{{ form.status === 1 ? t('llmConfig.statusOn') : t('llmConfig.statusOff') }}</span>
        </el-form-item>
        <el-form-item :label="t('llmConfig.formDefaultLabel')" class="llm-toggle-row">
          <!-- One concept, one word: the row label names the concept, the caption shows
               the two states; no third "set-as-default" spelling. -->
          <el-switch
            v-model="form.isDefault"
            :active-value="1"
            :inactive-value="0"
            data-test="llm-default-switch"
          />
          <span
            class="toggle-caption"
            :class="form.isDefault === 1 ? 'is-on' : 'is-off'"
            data-test="llm-default-caption"
          >{{ form.isDefault === 1 ? t('llmConfig.tagDefault') : t('llmConfig.offTextDefault') }}</span>
          <span class="hint-text hint-block hint-row-gap" data-test="llm-default-hint">{{ t('llmConfig.hintDefaultPerType') }}</span>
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
          <span class="llm-dialog-footer-spacer" />
          <el-button :loading="probing" :disabled="saving" data-test="llm-probe" @click="onProbe">
            {{ t('llmConfig.probeBtn') }}
          </el-button>
          <el-button @click="guardClose">{{ t('common.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="llm-save" @click="onSave">{{ t('llmConfig.saveBtn') }}</el-button>
        </div>
      </template>
    </el-dialog>

    
    <el-dialog
      v-model="ledgerVisible"
      :title="t('llmConfig.goldenLedgerTitle')"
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
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance } from 'element-plus'
import { useI18n } from 'vue-i18n'
import { Loading, MoreFilled, Plus, Search, Tickets } from '@element-plus/icons-vue'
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

const PROVIDERS = ['openai', 'deepseek', 'qwen', 'dashscope-compatible', 'volcengine-ark', 'custom']

/**
 * Type-domain helper keys (rescore segment F): one sentence per model type so
 * the radio block explains the selected domain instead of reciting all three.
 */
const TYPE_HINT_KEYS: Record<number, string> = {
  1: 'llmConfig.hintTypeGen',
  2: 'llmConfig.hintTypeEmbed',
  3: 'llmConfig.hintTypeVision',
}
/**
 * Model-id placeholder keys per provider (rescore segment F): the example must
 * stay inside the picked vendor's catalogue; the former static string mixed
 * examples from two providers on every row.
 */
const MODEL_PH_KEYS: Record<string, string> = {
  openai: 'llmConfig.modelNamePhOpenai',
  deepseek: 'llmConfig.modelNamePhDeepseek',
  qwen: 'llmConfig.modelNamePhQwen',
  'dashscope-compatible': 'llmConfig.modelNamePhDashscope',
  'volcengine-ark': 'llmConfig.modelNamePhVolcengine',
  custom: 'llmConfig.modelNamePhCustom',
}

/** Configurable data columns of the config table (the locked action column stays outside). */
const LLM_COLUMNS: ColumnDef[] = [
  { key: 'name', labelKey: 'llmConfig.formName', width: null },
  { key: 'modelType', labelKey: 'llmConfig.colType', width: 100 },
  { key: 'provider', labelKey: 'llmConfig.colProvider', width: 94 },
  { key: 'modelName', labelKey: 'llmConfig.colModelName', width: null },
  // Low-signal columns start hidden (fit budget <=1120px); the column-settings
  // popover restores them and a saved personal config keeps priority over this.
  { key: 'apiKeyMasked', labelKey: 'llmConfig.colApiKey', width: 110, defaultVisible: false },
  { key: 'baseUrl', labelKey: 'llmConfig.colBaseUrl', width: null },
  { key: 'status', labelKey: 'llmConfig.colStatus', width: 78 },
  { key: 'description', labelKey: 'llmConfig.colDesc', width: null, defaultVisible: false },
  { key: 'promptLimitTokens', labelKey: 'llmConfig.colPromptLimit', width: 196 },
]
/** Flexible columns fall back to min-width when no explicit width is set. */
const LLM_FLEX_MIN: Record<string, number> = { name: 150, modelName: 130, baseUrl: 180, description: 160 }
/** Text columns that clip to one line and hand the full value to a tooltip.
 *  Widget columns (status switch, type tag) stay out so their controls remain clickable. */
const LLM_TRUNCATE_KEYS = new Set(['name', 'modelName', 'provider', 'baseUrl', 'description'])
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
const keyword = ref('')
const page = ref(1)
const pageSize = ref(20)

/** Local keyword filter over the display name, model id and provider (page-level search). */
const filteredRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return list.value
  return list.value.filter(
    (r) =>
      r.name.toLowerCase().includes(kw) ||
      r.modelName.toLowerCase().includes(kw) ||
      (r.provider || '').toLowerCase().includes(kw),
  )
})
const pagedRows = computed(() => {
  const start = (page.value - 1) * pageSize.value
  return filteredRows.value.slice(start, start + pageSize.value)
})
watch(keyword, () => { page.value = 1 })
function onPage(v: number) { page.value = v }
function onPageSize(v: number) {
  pageSize.value = v
  page.value = 1
}

/** Rows with an in-flight status mutation (guards double toggles). */
const mutating = ref(new Set<number>())

/** Checked rows; the batch bar count derives from this collection only. */
const selection = ref<LlmConfigView[]>([])
const llmTableRef = ref<{ clearSelection: () => void }>()
const batchBusy = ref(false)

function onLlmSelectionChange(rows: LlmConfigView[]): void {
  selection.value = rows
}

/** Cancel clears the table instance and the picked array in one step — one
 *  side alone would resurrect stale checks on the next selection change. */
function clearLlmSelection(): void {
  selection.value = []
  llmTableRef.value?.clearSelection()
}

/**
 * The save payload replaying a row untouched apart from a new status. One
 * builder serves the in-cell switch and the batch enable/disable, so the two
 * write paths can never drift apart on field shape.
 */
function buildSavePayload(row: LlmConfigView, status: number): LlmConfigSavePayload {
  return {
    name: row.name,
    provider: row.provider,
    modelName: row.modelName,
    apiKey: null,
    baseUrl: row.baseUrl || null,
    status,
    isDefault: row.isDefault,
    description: row.description || null,
    promptLimitTokens: row.promptLimitTokens ?? 1_048_576,
    modelType: row.modelType ?? 1,
    embeddingDimension: row.embeddingDimension ?? null,
  }
}

/**
 * Batch enable/disable from the selection bar: every checked row rides the same
 * per-row update the in-cell switch uses (configs are hand-provisioned, a
 * handful of rows), and rows that did not land are named — a partial result
 * never reads as a plain success.
 */
async function batchSetStatus(next: number): Promise<void> {
  if (batchBusy.value || selection.value.length === 0) return
  batchBusy.value = true
  const rows = [...selection.value]
  try {
    const results = await Promise.allSettled(rows.map((r) => updateLlmConfig(r.id, buildSavePayload(r, next))))
    const failed = rows.filter((_, i) => results[i].status === 'rejected')
    const done = rows.length - failed.length
    if (done > 0) ElMessage.success(t(next === 1 ? 'llmConfig.batchStarted' : 'llmConfig.batchStopped', { n: done }))
    if (failed.length > 0) ElMessage.warning(t('llmConfig.batchPartial', { n: failed.length, names: failed.map((f) => f.name).join(', ') }))
    clearLlmSelection()
    await load()
  } finally {
    batchBusy.value = false
  }
}

/** Batch delete behind one forced confirmation naming the count; refused rows
 *  are listed by name with the count that did land reported separately. */
async function onBatchDelete(): Promise<void> {
  if (batchBusy.value || selection.value.length === 0) return
  try {
    await ElMessageBox.confirm(t('llmConfig.batchDeleteConfirm', { n: selection.value.length }), t('llmConfig.deleteTitle'), {
      type: 'warning',
      confirmButtonText: t('common.delete'),
      cancelButtonText: t('common.cancel'),
    })
  } catch {
    return
  }
  batchBusy.value = true
  const rows = [...selection.value]
  try {
    const results = await Promise.allSettled(rows.map((r) => deleteLlmConfig(r.id)))
    const failed = rows.filter((_, i) => results[i].status === 'rejected')
    const done = rows.length - failed.length
    if (done > 0) ElMessage.success(t('llmConfig.batchDeleted', { n: done }))
    if (failed.length > 0) ElMessage.warning(t('llmConfig.batchPartial', { n: failed.length, names: failed.map((f) => f.name).join(', ') }))
    clearLlmSelection()
    await load()
  } finally {
    batchBusy.value = false
  }
}

/**
 * Enable/disable straight from the status cell; the payload replays the row
 * untouched apart from status, and the result toast names the consequence.
 */
async function toggleStatus(row: LlmConfigView, next: number) {
  // Guards against a synthetic change before the row identity is bound (never
  // send an update whose id is unknown).
  if (row.id == null || mutating.value.has(row.id)) return
  mutating.value = new Set(mutating.value).add(row.id)
  try {
    await updateLlmConfig(row.id, buildSavePayload(row, next))
    row.status = next
    ElMessage.success(next === 0 ? t('llmConfig.stoppedToast') : t('llmConfig.startedToast'))
  } catch (err: any) {
    ElMessage.error(err?.msg || err?.message || t('llmConfig.toggleFailed'))
  } finally {
    const rest = new Set(mutating.value)
    rest.delete(row.id)
    mutating.value = rest
  }
}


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

/** Helper text under the type radio follows the current selection. */
const activeTypeHintKey = computed(() => TYPE_HINT_KEYS[form.modelType ?? 1] ?? 'llmConfig.hintTypeGen')
/** Model-id example follows the picked provider; unknown providers fall back to the docs note. */
const modelPhByProvider = computed(() => MODEL_PH_KEYS[form.provider ?? ''] ?? 'llmConfig.modelNamePhCustom')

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
  page.value = 1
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

/** Baseline taken when the dialog opens so unsaved edits can be detected on leave. */
const formSnapshot = ref('')

function takeFormSnapshot(): void {
  formSnapshot.value = JSON.stringify(form)
}

function formDirty(): boolean {
  return JSON.stringify(form) !== formSnapshot.value
}

/**
 * Leave guard: a user-initiated close (cancel, X, overlay, Escape) of a form
 * holding unsaved edits must be confirmed before discarding. The programmatic
 * close after a successful save bypasses this path by design.
 */
function guardClose(handler?: unknown): void {
  const done = typeof handler === 'function' ? (handler as () => void) : null
  const close = () => (done ? done() : (dialogVisible.value = false))
  if (!formDirty()) {
    close()
    return
  }
  ElMessageBox.confirm(t('llmConfig.dirtyCloseText'), t('llmConfig.dirtyCloseTitle'), {
    type: 'warning',
    confirmButtonText: t('llmConfig.dirtyCloseOk'),
    cancelButtonText: t('llmConfig.dirtyCloseCancel'),
  })
    .then(close)
    .catch(() => undefined)
}

function openCreate() {
  editing.value = null
  resetForm()
  takeFormSnapshot()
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
  takeFormSnapshot()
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
  account_blocked: 'repairAccountBlocked',
  model_not_found: 'repairModelNotFound',
  rate_limited: 'repairRateLimited',
  provider_error: 'repairProviderError',
  invalid_config: 'repairInvalidConfig',
  dim_mismatch: 'repairDimMismatch',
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
      embeddingDimension: form.modelType === 2 ? form.embeddingDimension ?? null : null,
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
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.toolbar-left {
  display: flex;
  align-items: center;
  gap: 8px;
}
.toolbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
.default-badge {
  margin-left: 6px;
}
.danger-item {
  color: var(--el-color-danger);
}
.pagination-bar {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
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
.hint-block {
  display: block;
  margin-left: 0;
  line-height: 1.5;
}
/* Same-row helper (prompt-limit, default switch): positive gap from the
   stepper/caption instead of hugging it (R81 family: spacing lives on the
   element itself, never a negative-margin bleed). */
.hint-block.hint-row-gap {
  margin-left: 8px;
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
/* Dialog remediation: one switch column for both toggle rows, caption color states
   the value instead of looking like a link; radio row shares the input baseline. */
.llm-toggle-row :deep(.el-form-item__content) {
  display: flex;
  align-items: center;
  gap: 10px;
}
.llm-toggle-row :deep(.el-switch) {
  flex: none;
}
.toggle-caption {
  font-size: 13px;
}
.toggle-caption.is-on {
  color: var(--el-color-success);
}
.toggle-caption.is-off {
  color: var(--tp-text-secondary);
}
.llm-type-block {
  display: flex;
  flex-direction: column;
  justify-content: center;
  width: 100%;
}
.llm-type-block :deep(.el-radio-group) {
  min-height: 32px;
  display: inline-flex;
  align-items: center;
}
.llm-form-divider {
  margin: 0 0 10px;
  font-size: 13px;
  color: var(--tp-text-secondary);
}
/* Segment F1: the create/edit form is long, so one reduced item rhythm keeps
   the whole dialog inside a short viewport (vision re-score named the loose
   vertical spacing and the form sprawling past the fold). */
.llm-form :deep(.el-form-item) {
  margin-bottom: 14px;
}
.llm-num-stable :deep(.el-input__inner) {
  font-variant-numeric: tabular-nums;
}
</style>
