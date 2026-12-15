<!-- tp-sort-exempt: API tokens are per-user issued keys (tens), served as a full resident set. -->
<template>
  <div class="page-root" data-test="api-token-page">
    <div class="page-card">
      <div class="toolbar">
        <div class="toolbar-right">
          <el-button type="primary" data-test="token-create-open" @click="openCreate">
            <el-icon><Plus /></el-icon>{{ t('apiToken.create') }}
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

      <TableSkeleton v-if="loading" :cols="colCfg.visibleColumns.value.length + 1" data-test="apitokenview-skeleton" />
      <el-table border v-else :data="list" row-key="id" :size="colCfg.state.density" data-test="token-table">
        <el-table-column
          v-for="col in colCfg.visibleColumns.value"
          :key="col.key"
          :prop="col.key"
          :fixed="col.fixed || false"
          :label="t(col.labelKey)"
          :width="col.width ?? undefined"
          :min-width="col.width ? undefined : TOKEN_FLEX_MIN[col.key]"
          :data-test="`token-col-${col.key}`"
        >
          <template #default="{ row }">
            <template v-if="col.key === 'fingerprint'">
              <code class="token-fp">{{ row.fingerprint }}</code>
            </template>
            <template v-else-if="col.key === 'scopes'">
              <span class="chip-wrap" data-test="token-cell-scopes">
                <el-tag v-for="s in splitScopes(row.scopes)" :key="s" size="small" class="scope-chip">{{ s }}</el-tag>
              </span>
            </template>
            <template v-else-if="col.key === 'projectScope'">
              <span class="chip-wrap" data-test="token-cell-project-scope">
                <el-tag v-if="scopeIdsOf(row.projectScope).length === 0" size="small" type="info" data-test="token-scope-unlimited">
                  {{ t('apiToken.projectScopeUnlimited') }}
                </el-tag>
                <el-tag v-for="pid in scopeIdsOf(row.projectScope)" v-else :key="pid" size="small" class="scope-chip">
                  {{ projectNameOf(pid) }}
                </el-tag>
              </span>
            </template>
            <template v-else-if="col.key === 'status'">
              <el-tag v-if="row.revoked === 1" size="small" type="danger">{{ t('apiToken.statusRevoked') }}</el-tag>
              <el-tag v-else-if="isExpired(row)" size="small" type="warning">{{ t('apiToken.statusExpired') }}</el-tag>
              <el-tag v-else size="small" type="success">{{ t('apiToken.statusActive') }}</el-tag>
            </template>
            <template v-else-if="col.key === 'lastUsedAt'">{{ row.lastUsedAt || t('apiToken.neverUsed') }}</template>
            <template v-else-if="col.key === 'expiresAt'">{{ row.expiresAt || t('apiToken.permanent') }}</template>
            <template v-else>{{ row.name }}</template>
          </template>
        </el-table-column>
        <el-table-column :label="t('common.action')" width="100" fixed="right">
          <template #default="{ row }">
            <RowActions :actions="rowActions(row)" :max="1" @command="(k: string) => onRowCmd(k, row)" />
          </template>
        </el-table-column>
      </el-table>
      <EmptyState v-if="!loading && list.length === 0" :title="t('apiToken.emptyTitle')" />
    </div>

    <!-- create/edit dialog (single form source, R40: one markup serves both
         modes; the mode ref decides title/submit verb and pre-fill) -->
    <el-dialog v-model="formVisible" :title="formMode === 'edit' ? t('apiToken.editTitle') : t('apiToken.createDialogTitle')" class="tp-dialog--md" destroy-on-close :data-test="formMode === 'edit' ? 'token-edit-dialog' : 'token-create-dialog'">
      <el-form class="token-form" :model="form" label-width="100px">
        <el-form-item :label="t('apiToken.colName')" required>
          <el-input
            v-model="form.name"
            maxlength="64"
            show-word-limit
            :placeholder="t('apiToken.namePh')"
            data-test="token-create-name"
          />
        </el-form-item>
        <el-form-item :label="t('apiToken.colScopes')" required>
          <el-select
            v-model="form.scopes"
            ref="scopeSelectRef"
            multiple
            filterable
            allow-create
            default-first-option
            :placeholder="t('apiToken.scopesPh')"
            style="width: 100%"
            popper-class="tp-token-scope-popper"
            data-test="token-create-scopes"
            @change="collapseScopeDropdown"
          >
            <el-option v-for="s in API_TOKEN_SCOPE_PRESETS" :key="s" :label="s" :value="s" />
          </el-select>
          <!-- scope legend: the default-unchecked guidance stays inline; the
               per-scope grant table is collapsed until opened so the form
               keeps strictly one item per row -->
          <div class="scope-help" data-test="token-scope-help">
            <p class="scope-help__hint">{{ t('apiToken.scopeHint') }}</p>
            <details class="scope-help__legend" data-test="token-scope-legend">
              <summary>{{ t('apiToken.scopeLegendShow') }}</summary>
              <dl class="scope-help__grid">
                <template v-for="s in API_TOKEN_SCOPE_PRESETS" :key="s">
                  <dt class="scope-help__name">{{ s }}</dt>
                  <dd class="scope-help__desc">{{ t(API_TOKEN_SCOPE_DESC_KEYS[s]) }}</dd>
                </template>
              </dl>
            </details>
          </div>
        </el-form-item>
        <el-form-item :label="t('apiToken.colTools')" for="">
          <!-- for="" opts out of the auto label[for] association: el-radio-group's
               root is a DIV and Blink requires a labelable target, so the generated
               for= trips the Chromium FormLabelForMatchesNonExistingIdError audit
               (iron rule 5c). Same shape as the pinned precedent in
               JourneyPlanDetailView. -->
          <el-radio-group v-model="form.toolsMode" data-test="token-tools-mode">
            <el-radio value="all">{{ t('apiToken.toolsModeAll') }}</el-radio>
            <el-radio value="pinned">{{ t('apiToken.toolsModePinned') }}</el-radio>
          </el-radio-group>
          <div v-if="form.toolsMode === 'pinned'" class="tool-pin" data-test="token-tool-pin">
            <div class="tool-pin__bar">
              <el-input
                v-model="toolFilter"
                size="small"
                clearable
                :placeholder="t('apiToken.toolsSearchPh')"
                class="tool-pin__search"
                data-test="token-tools-search"
              />
              <el-button size="small" data-test="token-tools-all-visible" @click="selectAllVisibleTools">{{ t('apiToken.toolsSelectAllVisible') }}</el-button>
              <el-dropdown trigger="click" data-test="token-tools-by-domain" @command="selectDomainTools">
                <el-button size="small">
                  {{ t('apiToken.toolsSelectByDomain') }}<el-icon class="el-icon--right"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-for="g in toolGroupsAll" :key="g.domain" :command="g.domain">
                      {{ g.domain }} · {{ g.items.length }}
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
              <el-button size="small" data-test="token-tools-clear" @click="clearPinnedTools">{{ t('apiToken.toolsClearAll') }}</el-button>
              <span class="tool-pin__count" data-test="token-tools-count">{{ t('apiToken.toolsSelectedCount', { n: form.pinnedTools.length }) }}</span>
            </div>
            <div v-if="toolGroups.length > 0" class="tool-pin__list" data-test="token-tools-groups">
              <div v-for="g in toolGroups" :key="g.domain" class="tool-pin__group">
                <p class="tool-pin__domain">{{ g.domain }}</p>
                <el-checkbox
                  v-for="tool in g.items"
                  :key="tool.capabilityKey"
                  class="tool-pin__row"
                  :model-value="form.pinnedTools.includes(tool.capabilityKey)"
                  :data-test="`token-tool-${tool.capabilityKey}`"
                  @update:model-value="(on: string | number | boolean) => toggleTool(tool.capabilityKey, on === true)"
                >
                  <code class="tool-pin__key">{{ tool.capabilityKey }}</code>
                  <el-tag v-if="tool.writeTool" size="small" type="warning">{{ t('apiToken.toolsWriteTag') }}</el-tag>
                </el-checkbox>
              </div>
            </div>
            <p v-else class="tool-pin__hint" data-test="token-tools-empty">{{ toolsCatalogFailed ? t('apiToken.toolsCatalogFailed') : t('apiToken.toolsEmpty') }}</p>
          </div>
          <div class="scope-help" data-test="token-tools-hint">
            <p class="scope-help__hint">{{ form.toolsMode === 'all' ? t('apiToken.toolsHintAll') : t('apiToken.toolsHintPinned') }}</p>
          </div>
        </el-form-item>
        <el-form-item :label="t('apiToken.colProjectScope')">
          <el-select
            v-model="form.projectIds"
            ref="projectSelectRef"
            multiple
            filterable
            remote
            :remote-method="searchProjects"
            :loading="projectSearching"
            :placeholder="t('apiToken.projectScopePh')"
            style="width: 100%"
            data-test="token-create-project-scope"
            popper-class="tp-token-project-scope-popper"
            @visible-change="(v: boolean) => v && ensureProjectsLoaded()"
            @change="collapseProjectDropdown"
          >
            <el-option v-for="pid in pinnedProjectIds" :key="`pin-${pid}`" :label="projectNameOf(pid)" :value="pid" />
            <el-option v-for="p in projectOptions" :key="p.projectId" :label="p.projectName" :value="p.projectId" />
          </el-select>
          <!-- GA1 unset guidance carries both R32 elements (menu path literal +
               parameter name); the set-state hint names the consequence instead. -->
          <div class="scope-help" data-test="token-project-scope-hint">
            <p class="scope-help__hint">
              {{ form.projectIds.length === 0 ? t('apiToken.projectScopeHintUnset') : t('apiToken.projectScopeHintSet', { n: form.projectIds.length }) }}
            </p>
          </div>
        </el-form-item>
        <el-form-item :label="t('apiToken.colExpiresAt')">
          <el-date-picker
            v-model="form.expiresAt"
            type="datetime"
            :placeholder="t('apiToken.expiresPh')"
            value-format="YYYY-MM-DDTHH:mm:ss"
            style="width: 100%"
            data-test="token-create-expires"
          />
          <div class="scope-help" data-test="token-expires-hint">
            <p class="scope-help__hint">{{ t('apiToken.expiresHint') }}</p>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="creating" :data-test="formMode === 'edit' ? 'token-edit-submit' : 'token-create-submit'" @click="onSubmit">{{ formMode === 'edit' ? t('apiToken.saveBtn') : t('apiToken.createBtn') }}</el-button>
      </template>
    </el-dialog>

    
    <!-- one-time plaintext face (shared by create and rotate; the title key
         follows the verb that produced the secret) -->
    <el-dialog
      v-model="plainVisible"
      :title="t(plainTitleKey)"
      class="tp-dialog--md"
      :close-on-click-modal="false"
      :show-close="false"
      data-test="token-plaintext-dialog">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        :title="t('apiToken.plainWarnTitle')"
        :description="t('apiToken.plainWarnDesc')"
      />
      <div class="plain-box">
        <code class="plain-text" data-test="token-plaintext">{{ plaintext }}</code>
        <el-button type="primary" plain data-test="token-copy" @click="copyPlain">
          <el-icon><DocumentCopy /></el-icon>{{ copied ? t('apiToken.copied') : t('apiToken.copy') }}
        </el-button>
      </div>
      <template #footer>
        <el-button type="primary" data-test="token-plain-done" @click="closePlain">{{ t('apiToken.plainDone') }}</el-button>
      </template>
    </el-dialog>

    <!-- detail drawer: authoritative fresh read (detail verb) plus the
         pre-existing GA3 usage endpoint (no aggregation copy, R40) -->
    <el-drawer v-model="detailVisible" :title="t('apiToken.detailTitle')" size="420px" data-test="token-detail-drawer">
      <div v-if="detailRow" class="token-detail">
        <h4 class="token-detail__sub token-detail__sub--first">{{ t('apiToken.groupBasic') }}</h4>
        <dl class="token-detail__grid">
          <dt>{{ t('apiToken.colName') }}</dt><dd data-test="token-detail-name">{{ detailRow.name }}</dd>
          <dt>{{ t('apiToken.colFingerprint') }}</dt><dd><code class="token-fp">{{ detailRow.fingerprint }}</code></dd>
          <dt>{{ t('apiToken.colScopes') }}</dt>
          <dd data-test="token-detail-scopes">
            <span class="chip-wrap">
              <el-tag v-for="s in splitScopes(detailRow.scopes)" :key="s" size="small" class="scope-chip">{{ s }}</el-tag>
            </span>
          </dd>
          <dt>{{ t('apiToken.colProjectScope') }}</dt>
          <dd data-test="token-detail-project-scope">
            <span v-if="scopeIdsOf(detailRow.projectScope).length === 0">{{ t('apiToken.projectScopeUnlimited') }}</span>
            <span v-else class="chip-wrap">
              <el-tag v-for="pid in scopeIdsOf(detailRow.projectScope)" :key="pid" size="small" class="scope-chip">{{ projectNameOf(pid) }}</el-tag>
            </span>
          </dd>
          <dt>{{ t('apiToken.colTools') }}</dt>
          <dd data-test="token-detail-tools">
            <span v-if="!detailRow.tools">{{ t('apiToken.toolsDetailAll') }}</span>
            <span v-else data-test="token-detail-tools-count">{{ t('apiToken.toolsDetailPinned', { n: splitTools(detailRow.tools).length }) }}</span>
          </dd>
        </dl>
        <h4 class="token-detail__sub">{{ t('apiToken.groupStatus') }}</h4>
        <dl class="token-detail__grid">
          <dt>{{ t('apiToken.colStatus') }}</dt>
          <dd>
            <el-tag v-if="detailRow.revoked === 1" size="small" type="danger">{{ t('apiToken.statusRevoked') }}</el-tag>
            <el-tag v-else-if="isExpired(detailRow)" size="small" type="warning">{{ t('apiToken.statusExpired') }}</el-tag>
            <el-tag v-else size="small" type="success">{{ t('apiToken.statusActive') }}</el-tag>
          </dd>
          <dt>{{ t('apiToken.colLastUsed') }}</dt><dd>{{ detailRow.lastUsedAt || t('apiToken.neverUsed') }}</dd>
          <dt>{{ t('apiToken.colExpiresAt') }}</dt><dd>{{ detailRow.expiresAt || t('apiToken.permanent') }}</dd>
        </dl>
        <h4 class="token-detail__sub">{{ t('apiToken.usageTitle') }}</h4>
        <dl v-if="usage" class="token-detail__grid" data-test="token-detail-usage">
          <dt>{{ t('apiToken.usageCalls') }}</dt><dd>{{ usage.calls }}</dd>
          <dt>{{ t('apiToken.usageFailures') }}</dt><dd>{{ usage.failures }}</dd>
          <dt>{{ t('apiToken.usageP95') }}</dt>
          <dd>{{ usage.p95DurationMs === null ? t('apiToken.usageNoSample') : `${Math.round(usage.p95DurationMs)} ms` }}</dd>
        </dl>
        <p v-else-if="usageFailed" class="token-detail__hint" data-test="token-detail-usage-failed">{{ t('apiToken.usageUnavailable') }}</p>
      </div>
      <!-- footer anchors the panel bottom (rectification: the usage block must
           not trail into an unfilled panel) and offers the two actions the
           detail face owes without leaving the drawer -->
      <template #footer>
        <div class="token-detail__ops" data-test="token-detail-footer">
          <el-button data-test="token-detail-copy-fp" @click="copyDetailFp">
            <el-icon><DocumentCopy /></el-icon>{{ t('apiToken.copyFingerprint') }}
          </el-button>
          <el-button type="primary" data-test="token-detail-close" @click="detailVisible = false">{{ t('apiToken.detailDone') }}</el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
/**
 * <p>GA1 project pin: the create dialog can pin a token to a subset of the
 * owner's visible projects; options stream one capped keyword page at a time
 * through the shared composable (whole-snapshot rendering blocked the dialog
 * at live scale); leaving it empty pins nothing (pre-GA1 behavior,
 * zero drift). Normalization (dedupe + ascending) and out-of-scope 403 all
 * live in core/gateway single source; the page only joins ids ascending before
 * submit and echoes project names in the list.
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown, DocumentCopy, Plus } from '@element-plus/icons-vue'
import ColumnSettings from '@/components/ColumnSettings.vue'
import { escapeHtml } from '@/utils/errorGuidance'
import RowActions, { type RowAction } from '@/components/RowActions.vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import EmptyState from '@/components/EmptyState.vue'
import { useColumnConfig, type ColumnDef } from '@/composables/useColumnConfig'
import { useProjectSearchOptions } from '@/composables/useProjectSearchOptions'
import {
  API_TOKEN_SCOPE_DESC_KEYS,
  API_TOKEN_SCOPE_PRESETS,
  createApiToken,
  getApiTokenDetail,
  getApiTokenUsage,
  getMcpToolCatalog,
  listApiTokens,
  revokeApiToken,
  rotateApiToken,
  updateApiToken,
  type ApiTokenItem,
  type ApiTokenUsage,
  type McpToolCatalogItem,
} from '@/api/apiToken'

const { t } = useI18n()
// Project options: one capped server page per keyword via the shared
// composable; the full login snapshot rendered an unbounded option tree.
const {
  options: projectOptions,
  searching: projectSearching,
  search: searchProjects,
  ensureLoaded: ensureProjectsLoaded,
  nameOf: projectLabel,
} = useProjectSearchOptions()

/** Pinned ids outside the current page keep their own option so the selected
 *  tags render names instead of raw numbers (multi-select remote shape). */
const pinnedProjectIds = computed(() =>
  form.projectIds.filter((id) => !projectOptions.value.some((o) => o.projectId === id)),
)

/** Configurable data columns of the token table (the locked action column stays outside). */
const API_TOKEN_COLUMNS: ColumnDef[] = [
  { key: 'name', labelKey: 'apiToken.colName', width: null },
  { key: 'fingerprint', labelKey: 'apiToken.colFingerprint', width: 120 },
  { key: 'scopes', labelKey: 'apiToken.colScopes', width: null },
  { key: 'projectScope', labelKey: 'apiToken.colProjectScope', width: null },
  { key: 'status', labelKey: 'apiToken.colStatus', width: 110 },
  { key: 'lastUsedAt', labelKey: 'apiToken.colLastUsed', width: 160 },
  { key: 'expiresAt', labelKey: 'apiToken.colExpiresAt', width: 160 },
]
/** Flexible columns fall back to min-width when no explicit width is set. */
const TOKEN_FLEX_MIN: Record<string, number> = { name: 160, scopes: 180, projectScope: 160 }
const colCfg = useColumnConfig('api-token', API_TOKEN_COLUMNS)
/** Popover rows (column state merged with labelKey for rendering). */
const settingsRows = computed(() =>
  colCfg.state.columns.map((c) => ({ ...c, labelKey: API_TOKEN_COLUMNS.find((d) => d.key === c.key)!.labelKey })),
)

const loading = ref(false)
const list = ref<ApiTokenItem[]>([])

const formVisible = ref(false)
/** One markup, two verbs: 'create' issues a row, 'edit' PUTs the existing one. */
const formMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const form = reactive<{
  name: string
  scopes: string[]
  projectIds: number[]
  expiresAt: string | null
  toolsMode: 'all' | 'pinned'
  pinnedTools: string[]
}>({
  name: '',
  scopes: [],
  projectIds: [],
  expiresAt: null,
  toolsMode: 'all',
  pinnedTools: [],
})

const plainVisible = ref(false)
const plaintext = ref('')
const copied = ref(false)
const plainTitleKey = ref('apiToken.plainTitle')

const detailVisible = ref(false)
const detailRow = ref<ApiTokenItem | null>(null)
const usage = ref<ApiTokenUsage | null>(null)
const usageFailed = ref(false)

async function load(): Promise<void> {
  loading.value = true
  try {
    list.value = (await listApiTokens()) || []
  } catch (e) {
    ElMessage.error((e as Error).message || t('apiToken.loadFailed'))
  } finally {
    loading.value = false
  }
}

function splitScopes(scopes: string): string[] {
  return (scopes || '').split(',').map((s) => s.trim()).filter(Boolean)
}

/** GA1 pin cell: parse the stored "3,12" form; null/blank = unrestricted. */
function scopeIdsOf(projectScope: string | null): number[] {
  return splitScopes(projectScope ?? '')
    .map((s) => Number(s))
    .filter((n) => Number.isFinite(n) && n > 0)
}

/** Resolve a pinned id to its display name: composable cache first, visible
 *  snapshot second, honest #id fallback instead of dropped or guessed. */
function projectNameOf(pid: number): string {
  return projectLabel(pid)
}

function isExpired(row: ApiTokenItem): boolean {
  if (!row.expiresAt) return false
  const d = new Date(row.expiresAt)
  return !Number.isNaN(d.getTime()) && d.getTime() < Date.now()
}

const creating = ref(false)

function openCreate(): void {
  formMode.value = 'create'
  editingId.value = null
  form.name = ''
  form.scopes = []
  form.projectIds = []
  form.expiresAt = null
  form.toolsMode = 'all'
  form.pinnedTools = []
  toolFilter.value = ''
  void loadToolCatalogOnce()
  formVisible.value = true
}

/** Stored timestamps arrive as "yyyy-MM-dd HH:mm:ss" (ViewFormats); the picker
 *  consumes the ISO-ish value-format, so only the separator is normalized. */
function toPickerTs(stored: string | null): string | null {
  if (!stored) return null
  const m = stored.match(/^(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2})/)
  return m ? `${m[1]}T${m[2]}:00` : null
}

/** Pre-fill from the freshly listed row (same fields the detail verb returns;
 *  the list was just read, no second remote round-trip needed to edit). */
function openEdit(row: ApiTokenItem): void {
  formMode.value = 'edit'
  editingId.value = row.id
  form.name = row.name
  form.scopes = splitScopes(row.scopes)
  form.projectIds = scopeIdsOf(row.projectScope)
  form.expiresAt = toPickerTs(row.expiresAt)
  // Stored tools decide the mode: a pinned row reopens in selected-only mode
  // with its names checked, an unpinned row keeps the full scope-set mode.
  form.pinnedTools = splitTools(row.tools)
  form.toolsMode = form.pinnedTools.length > 0 ? 'pinned' : 'all'
  toolFilter.value = ''
  void loadToolCatalogOnce()
  formVisible.value = true
}

// Popper-avoidance (E2E t169: after picking the second scope the dropdown
// stays open and intercepts pointer events on the footer submit button —
// the popper overlays the dialog footer). Element Plus keeps a multiple+
// filterable select expanded after choosing an option so users can chain
// picks; here the option list is a 3-item preset set, so collapsing on
// change is both safe and the expected UX. blur() is the component's own
// collapse-then-unfocus entry (single source, no manual popper state).
const scopeSelectRef = ref<{ blur: () => void } | null>(null)
function collapseScopeDropdown(): void {
  scopeSelectRef.value?.blur()
}

// Same popper-avoidance entry for the GA1 project picker (multiple +
// filterable, footer-intercepting popper risk is identical).
const projectSelectRef = ref<{ blur: () => void } | null>(null)
function collapseProjectDropdown(): void {
  projectSelectRef.value?.blur()
}

// --- tool allowlist pin: options read the core tool registry through the admin
// bridge (the same list the agent channel serves tools/list from, so this page
// keeps no second registry). An empty selected-only submit is blocked locally:
// the write face stores blank as "no pin", which would silently widen access.
const toolCatalog = ref<McpToolCatalogItem[]>([])
const toolsCatalogFailed = ref(false)
const toolFilter = ref('')
let toolCatalogLoading: Promise<void> | null = null

/** Registry DSL key shape is "domain.verb" — the prefix is the grouping domain. */
function toolDomainOf(key: string): string {
  const at = key.indexOf('.')
  return at > 0 ? key.slice(0, at) : key
}

async function loadToolCatalogOnce(): Promise<void> {
  if (toolCatalog.value.length > 0) return
  if (toolCatalogLoading) return toolCatalogLoading
  toolCatalogLoading = (async () => {
    try {
      toolCatalog.value = (await getMcpToolCatalog()) || []
      toolsCatalogFailed.value = false
    } catch {
      toolsCatalogFailed.value = true
    } finally {
      toolCatalogLoading = null
    }
  })()
  return toolCatalogLoading
}

function splitTools(stored: string | null | undefined): string[] {
  return (stored || '').split(',').map((s) => s.trim()).filter(Boolean)
}

const toolGroupsAll = computed(() => {
  const byDomain = new Map<string, McpToolCatalogItem[]>()
  for (const item of toolCatalog.value) {
    const domain = toolDomainOf(item.capabilityKey)
    const bucket = byDomain.get(domain)
    if (bucket) bucket.push(item)
    else byDomain.set(domain, [item])
  }
  return Array.from(byDomain.entries())
    .map(([domain, items]) => ({
      domain,
      items: items.slice().sort((a, b) => a.capabilityKey.localeCompare(b.capabilityKey)),
    }))
    .sort((a, b) => a.domain.localeCompare(b.domain))
})

/** Group view honors the instant search box (SE rule: long lists stay reachable). */
const toolGroups = computed(() => {
  const kw = toolFilter.value.trim().toLowerCase()
  if (!kw) return toolGroupsAll.value
  return toolGroupsAll.value
    .map((g) => ({
      domain: g.domain,
      items: g.items.filter((it) =>
        it.capabilityKey.toLowerCase().includes(kw) || (it.description || '').toLowerCase().includes(kw)),
    }))
    .filter((g) => g.items.length > 0)
})

function toggleTool(key: string, on: boolean): void {
  const at = form.pinnedTools.indexOf(key)
  if (on && at < 0) form.pinnedTools.push(key)
  if (!on && at >= 0) form.pinnedTools.splice(at, 1)
}

function selectAllVisibleTools(): void {
  for (const g of toolGroups.value) {
    for (const it of g.items) toggleTool(it.capabilityKey, true)
  }
}

function selectDomainTools(domain: string): void {
  const g = toolGroupsAll.value.find((x) => x.domain === domain)
  if (!g) return
  for (const it of g.items) toggleTool(it.capabilityKey, true)
}

function clearPinnedTools(): void {
  form.pinnedTools.splice(0, form.pinnedTools.length)
}

async function onSubmit(): Promise<void> {
  if (!form.name.trim()) {
    ElMessage.warning(t('apiToken.needName'))
    return
  }
  if (form.scopes.length === 0) {
    ElMessage.warning(t('apiToken.needScopes'))
    return
  }
  if (form.toolsMode === 'pinned' && form.pinnedTools.length === 0) {
    ElMessage.warning(t('apiToken.toolsNeedOne'))
    return
  }
  creating.value = true
  // Ascending de-duplicated join mirrors the stored normalization so the
  // list echo reads identically; core still owns validation authority.
  const ids = Array.from(new Set(form.projectIds)).sort((a, b) => a - b)
  const payload = {
    name: form.name.trim(),
    scopes: form.scopes.join(','),
    expiresAt: form.expiresAt || null,
    projectScope: ids.length > 0 ? ids.join(',') : null,
    tools: form.toolsMode === 'pinned' ? form.pinnedTools.join(',') : null,
  }
  try {
    if (formMode.value === 'edit' && editingId.value !== null) {
      await updateApiToken(editingId.value, payload)
      formVisible.value = false
      ElMessage.success(t('apiToken.editDone'))
    } else {
      const created = await createApiToken(payload)
      formVisible.value = false
      plainTitleKey.value = 'apiToken.plainTitle'
      plaintext.value = created.plaintext
      copied.value = false
      plainVisible.value = true
    }
    await load()
  } catch (e) {
    ElMessage.error((e as Error).message || t(formMode.value === 'edit' ? 'apiToken.editFailed' : 'apiToken.createFailed'))
  } finally {
    creating.value = false
  }
}

/** Detail drawer: fresh authoritative read + GA3 usage roll-up (two existing
 *  single-source endpoints, neither inlined into the other, R40). */
async function openDetail(row: ApiTokenItem): Promise<void> {
  detailRow.value = row
  usage.value = null
  usageFailed.value = false
  detailVisible.value = true
  try {
    detailRow.value = (await getApiTokenDetail(row.id)) || row
  } catch (e) {
    ElMessage.error((e as Error).message || t('apiToken.detailFailed'))
    detailVisible.value = false
    return
  }
  try {
    usage.value = await getApiTokenUsage(row.id)
  } catch {
    // Usage is supplementary: the row fields above still render, the gap is
    // named honestly instead of silently swallowed.
    usageFailed.value = true
  }
}

/** Clipboard single source for this page (R40): the plaintext dialog and the
 *  detail footer both copy through it, so the denial guidance stays one sentence. */
async function copyText(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text)
    return true
  } catch {
    ElMessage.warning(t('apiToken.clipboardDenied'))
    return false
  }
}

async function copyPlain(): Promise<void> {
  if (await copyText(plaintext.value)) copied.value = true
}

async function copyDetailFp(): Promise<void> {
  const fp = detailRow.value?.fingerprint || ''
  if (!fp) return
  if (await copyText(fp)) ElMessage.success(t('apiToken.copied'))
}


function closePlain(): void {
  plainVisible.value = false
  plaintext.value = ''
}

function rowActions(row: ApiTokenItem): RowAction[] {
  if (row.revoked === 1) return [{ key: 'revoked', label: t('apiToken.statusRevoked'), disabled: true }]
  return [
    { key: 'detail', label: t('apiToken.detail') },
    { key: 'edit', label: t('apiToken.edit') },
    { key: 'rotate', label: t('apiToken.rotate') },
    { key: 'revoke', label: t('apiToken.revoke'), type: 'danger' },
  ]
}

/** Destructive confirmations share one wider card so the long consequence
 *  copy keeps a readable line rhythm (default 420px wraps too tightly). */
const CONFIRM_BOX_STYLE = { width: '480px' } as const

/** Rotate reissues the secret in place: the old plaintext dies immediately and
 *  every external integration must swap to the new one — said up-front in the
 *  confirm so the destructive edge is never a surprise. */
async function onRotate(row: ApiTokenItem): Promise<void> {
  try {
    // Emphasis segments name the irreversible clauses; every fragment (and the
    // interpolated row data inside it) passes escapeHtml before hitting the
    // HTML-string message, so a crafted token display name cannot inject markup.
    const seg = (key: string) => escapeHtml(t(`apiToken.${key}`, { name: row.name, fp: row.fingerprint }))
    await ElMessageBox.confirm(
      `${seg('rotateConfirmLead')}<strong>${seg('rotateConfirmKey1')}</strong>${seg('rotateConfirmMid')}<strong>${seg('rotateConfirmKey2')}</strong>${seg('rotateConfirmTail')}`,
      t('apiToken.rotateTitle'),
      { type: 'warning', customStyle: CONFIRM_BOX_STYLE, dangerouslyUseHTMLString: true, confirmButtonText: t('apiToken.rotateConfirmBtn'), cancelButtonText: t('apiToken.keepTokenBtn') },
    )
  } catch {
    return
  }
  try {
    const rotated = await rotateApiToken(row.id)
    plainTitleKey.value = 'apiToken.plainTitleRotate'
    plaintext.value = rotated.plaintext
    copied.value = false
    plainVisible.value = true
    await load()
  } catch (e) {
    ElMessage.error((e as Error).message || t('apiToken.rotateFailed'))
  }
}

async function onRowCmd(cmd: string, row: ApiTokenItem): Promise<void> {
  if (cmd === 'detail') {
    await openDetail(row)
    return
  }
  if (cmd === 'edit') {
    openEdit(row)
    return
  }
  if (cmd === 'rotate') {
    await onRotate(row)
    return
  }
  if (cmd !== 'revoke') return
  try {
    await ElMessageBox.confirm(
      t('apiToken.revokeConfirm', { name: row.name, fp: row.fingerprint }),
      t('apiToken.revokeTitle'),
      { type: 'warning', customStyle: CONFIRM_BOX_STYLE, confirmButtonText: t('apiToken.revoke'), cancelButtonText: t('apiToken.keepTokenBtn') },
    )
  } catch {
    return
  }
  try {
    await revokeApiToken(row.id)
    ElMessage.success(t('apiToken.revokedDone'))
    await load()
  } catch (e) {
    ElMessage.error((e as Error).message || t('apiToken.revokeFailed'))
  }
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 12px;
}
.toolbar-left {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.token-fp {
  font-family: var(--el-font-family-mono, monospace);
  font-size: 12px;
}
.scope-chip {
  margin-right: 8px;
}
.plain-box {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 16px;
  padding: 10px 12px;
  border: 1px dashed var(--el-border-color);
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
}
.plain-text {
  flex: 1;
  word-break: break-all;
  font-family: var(--el-font-family-mono, monospace);
  font-size: 13px;
  user-select: all;
}
.scope-help {
  /* full-width flex item in the form content row: the hint must never sit
     beside the radio group (worst case: long copy sharing one line), it
     always breaks below its control */
  width: 100%;
  margin-top: 8px;
  /* rhythm split round 2: the hint stays 8px under its own control and adds
     no trailing margin; one shared 24px field pitch now comes from the form
     item itself, so helper text never stretches the field rhythm */
  margin-bottom: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.scope-help__hint {
  margin: 0 0 6px;
}
.scope-help__grid {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 2px 10px;
  margin: 0;
}
.scope-help__name {
  font-family: var(--el-font-family-mono, monospace);
  color: var(--el-text-color-regular);
}
.scope-help__desc {
  margin: 0;
}
.token-detail {
  /* rectification round 2: all three sections are bare lists separated by
     divider lines only; no nested card frame, so the label axis of every
     section sits on the same column token */
  display: flex;
  flex-direction: column;
}
.chip-wrap {
  /* multi-value faces stay readable at worst scale: chips wrap with a row
     gap instead of squeezing into one overflow-prone line */
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  width: 100%;
}
.token-detail__grid {
  display: grid;
  /* one shared label column token keeps the value axis stable across the
     three sections (single source: theme.scss :root) */
  grid-template-columns: var(--tp-token-label-col, 76px) 1fr;
  align-items: baseline;
  gap: 6px 14px;
  margin: 0;
}
.token-detail__grid dt {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  white-space: nowrap;
}
.token-detail__ops {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 8px;
}
.token-detail__grid dd {
  margin: 0;
  word-break: break-all;
}
.scope-help__legend {
  margin-top: 2px;
}
.scope-help__legend summary {
  cursor: pointer;
  user-select: none;
}
/* compound selector: same-specificity order made the plain __sub rule win the
   border/margin cascade on the first header, drawing a stray leading divider */
.token-detail__sub.token-detail__sub--first {
  margin-top: 0;
  padding-top: 0;
  border-top: none;
}
.token-detail__sub {
  margin: 18px 0 8px;
  padding-top: 14px;
  border-top: 1px solid var(--el-border-color-lighter);
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.token-detail__hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.tool-pin {
  width: 100%;
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.tool-pin__bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.tool-pin__search {
  width: 200px;
}
.tool-pin__count {
  margin-left: auto;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.tool-pin__list {
  max-height: 220px;
  overflow-y: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 8px 12px;
}
.tool-pin__group + .tool-pin__group {
  margin-top: 6px;
}
.tool-pin__domain {
  margin: 0 0 2px;
  font-size: 12px;
  font-family: var(--el-font-family-mono, monospace);
  color: var(--el-text-color-secondary);
}
.tool-pin__row {
  display: flex;
  margin-right: 0;
}
.tool-pin__key {
  font-family: var(--el-font-family-mono, monospace);
  font-size: 12px;
  margin-right: 6px;
}
.tool-pin__hint {
  margin: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.token-form :deep(.el-form-item) {
  /* one field pitch for the whole dialog (vision rectification: the scopes
     group must not sit ~130px away while the name group sits ~47px) */
  margin-bottom: 24px;
}
.token-form :deep(.el-form-item:last-child) {
  margin-bottom: 0;
}
</style>
