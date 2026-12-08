<template>
  <!-- Management facade for document sets (user report: sets were create-only).
       The server owns the full lifecycle; this drawer pages the whole set
       directory (never the 200-row filter dropdown) and exposes rename,
       delete and "view documents" per row. Deleting a set keeps its documents:
       the confirmation names the member count and the ungrouped-pool route. -->
  <el-drawer
    :model-value="modelValue"
    :title="t('document.setManage')"
    size="720px"
    @update:model-value="(v: unknown) => emit('update:modelValue', Boolean(v))"
  >
    <div data-test="doc-set-manage-drawer" class="doc-set-manager">
      <!-- The facade owns its create door — a standing primary button
           (write-gated, needs a project context) instead of leaving creation
           reachable only from the assign dialog. -->
      <div v-if="canCreate" class="doc-set-toolbar">
        <el-button type="primary" data-test="doc-set-create-btn" @click="openCreate">{{ t('document.setCreateBtn') }}</el-button>
      </div>
      <el-empty v-if="!busy && rows.length === 0" :description="t('document.setManageEmpty')" data-test="doc-set-empty" />
      <div v-if="!busy && rows.length === 0 && canCreate" class="doc-set-empty-actions">
        <el-button type="primary" data-test="doc-set-empty-create" @click="openCreate">{{ t('document.setCreateBtn') }}</el-button>
      </div>
      <div
        v-for="row in rows"
        :key="row.id"
        class="doc-set-row"
        data-test="doc-set-row"
      >
        <div class="doc-set-row-main">
          <span class="doc-set-row-name" data-test="doc-set-row-name">{{ row.name }}</span>
          <span class="doc-set-row-note" data-test="doc-set-row-note">{{ row.note || '—' }}</span>
        </div>
        <div class="doc-set-row-meta">
          <span>{{ t('document.setCountCol') }} {{ row.documentCount }}</span>
          <span data-test="doc-set-row-coverage" :class="coverageTone(row)">{{ coverageText(row) }}</span>
          <span data-test="doc-set-row-updated">{{ fmtUpdated(row.updatedAt) }}</span>
        </div>
        <div class="doc-set-row-actions">
          <el-tooltip v-if="canWrite" :content="extractTip(row)" placement="top">
            <span>
              <el-button
                size="small"
                type="primary"
                data-test="doc-set-extract-btn"
                :disabled="!canExtract(row)"
                @click="extractWholeSet(row)"
              >{{ t('document.setExtractBtn') }}</el-button>
            </span>
          </el-tooltip>
          <el-button size="small" data-test="doc-set-view-btn" @click="viewDocs(row)">{{ t('document.setViewDocsBtn') }}</el-button>
          <template v-if="canWrite">
            <el-button size="small" data-test="doc-set-rename-btn" @click="openRename(row)">{{ t('document.setRenameBtn') }}</el-button>
            <el-button size="small" type="danger" plain data-test="doc-set-delete-btn" @click="removeSet(row)">{{ t('document.setDeleteBtn') }}</el-button>
          </template>
        </div>
      </div>
      <el-pagination
        class="doc-set-pager"
        layout="prev, pager, next, total"
        :total="total"
        :page-size="PAGE_SIZE"
        v-model:current-page="page"
        data-test="doc-set-pager"
      />

      <!-- Rename door: reads the fresh row first (the directory page may lag
           another writer), prefills, and keeps Save shut while nothing
           changed so an empty save never issues a write. -->
      <el-dialog v-model="editVisible" :title="t('document.setEditTitle')" width="480px" data-test="doc-set-edit-dialog">
        <div class="doc-set-edit-field">
          <div class="doc-set-edit-label">{{ t('document.setEditNameLabel') }}</div>
          <div data-test="doc-set-edit-name">
            <el-input v-model="editName" maxlength="60" clearable />
          </div>
        </div>
        <div class="doc-set-edit-field">
          <div class="doc-set-edit-label">{{ t('document.setEditNoteLabel') }}</div>
          <div data-test="doc-set-edit-note">
            <el-input v-model="editNote" type="textarea" :rows="3" maxlength="200" />
          </div>
        </div>
        <template #footer>
          <el-button data-test="doc-set-edit-cancel" @click="editVisible = false">{{ t('document.setEditCancel') }}</el-button>
          <el-button
            type="primary"
            data-test="doc-set-edit-save"
            :disabled="!renameDirty || editBusy"
            :loading="editBusy"
            @click="submitRename"
          >{{ t('document.setEditSave') }}</el-button>
        </template>
      </el-dialog>

      <!-- Create door: same field limits as the assign-dialog name (unique
           inside the project is a server rule, the refusal message names the
           value and the fix). Blank names never reach the submit call. -->
      <el-dialog v-model="createVisible" :title="t('document.setCreateTitle')" width="480px" data-test="doc-set-create-dialog">
        <div class="doc-set-edit-field">
          <div class="doc-set-edit-label">{{ t('document.setEditNameLabel') }}</div>
          <div data-test="doc-set-create-name">
            <el-input v-model="createName" maxlength="60" clearable />
          </div>
        </div>
        <div class="doc-set-edit-field">
          <div class="doc-set-edit-label">{{ t('document.setEditNoteLabel') }}</div>
          <div data-test="doc-set-create-note">
            <el-input v-model="createNote" type="textarea" :rows="3" maxlength="200" />
          </div>
        </div>
        <template #footer>
          <el-button data-test="doc-set-create-cancel" @click="createVisible = false">{{ t('document.setEditCancel') }}</el-button>
          <el-button
            type="primary"
            data-test="doc-set-create-save"
            :disabled="!createReady || createBusy"
            :loading="createBusy"
            @click="submitCreate"
          >{{ t('document.setCreateBtn') }}</el-button>
        </template>
      </el-dialog>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { bizErrorMsg } from '@/utils/bizError'
import { createDocSet, getDocSet, listDocSets, renameDocSet, deleteDocSet, type DocSetView } from '@/api/docSets'

const props = defineProps<{
  modelValue: boolean
  /** the project the host page is scoped to; null = no context, nothing to list */
  projectId: number | null
  canWrite: boolean
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'view-docs', id: number): void
  (e: 'extract-set', id: number): void
}>()
const { t } = useI18n()

const PAGE_SIZE = 20
const rows = ref<DocSetView[]>([])
const total = ref(0)
const page = ref(1)
const busy = ref(false)

const editVisible = ref(false)
const editBusy = ref(false)
const editing = ref<DocSetView | null>(null)
const editName = ref('')
const editNote = ref('')

async function load(): Promise<void> {
  if (props.projectId === null) return
  busy.value = true
  try {
    const res = await listDocSets(props.projectId, page.value, PAGE_SIZE)
    rows.value = res.list || []
    total.value = res.total || 0
  } catch (err) {
    rows.value = []
    ElMessage.error(bizErrorMsg(err, t('document.setManageFail')))
  } finally {
    busy.value = false
  }
}

// Opening the drawer always restarts at page 1 (the directory may have moved
// since the last visit); paging only re-reads while the drawer is on screen.
watch(
  () => props.modelValue,
  (v) => {
    if (v) {
      page.value = 1
      void load()
    }
  },
  { immediate: true },
)
watch(page, () => {
  if (props.modelValue) void load()
})

// Scope sync: the host page can resolve the project after this drawer has
// already read (a deep-linked projectId follows the header fallback, and a
// header switch while the drawer is open re-points the page scope). The
// visible list must follow the scope, never keep the former project's
// directory on screen.
watch(
  () => props.projectId,
  () => {
    if (!props.modelValue) return
    page.value = 1
    void load()
  },
)

function fmtUpdated(iso: string): string {
  return String(iso || '').replace('T', ' ').substring(0, 16)
}

// ── Extraction coverage (whole-set launch) ──
// User report: once the upload-time dialog is closed the batch has no
// one-click door left. The set row is the natural container, so it carries
// the coverage badge and the launch button. Coverage is the server count
// (status 4 settled / status 3 running) — never re-derived from the page.
function coverageText(row: DocSetView): string {
  if (row.extractingCount > 0) return t('document.setBadgeExtracting', { n: row.extractingCount })
  if (row.documentCount > 0 && row.extractedCount >= row.documentCount) {
    return t('document.setBadgeAllExtracted', { total: row.documentCount })
  }
  if (row.extractedCount > 0) {
    return t('document.setBadgeExtracted', { done: row.extractedCount, total: row.documentCount })
  }
  return t('document.setBadgeUnextracted')
}

function coverageTone(row: DocSetView): string {
  if (row.extractingCount > 0) return 'is-running'
  if (row.documentCount > 0 && row.extractedCount >= row.documentCount) return 'is-done'
  return 'is-idle'
}

function canExtract(row: DocSetView): boolean {
  return row.documentCount > 0 && row.extractingCount === 0
}

/** Disabled-state guidance names the blocking input and where to watch it
 *  (same honest-scope posture as the site survey progress rule). */
function extractTip(row: DocSetView): string {
  if (row.documentCount === 0) return t('document.setExtractTipEmpty', { name: row.name })
  if (row.extractingCount > 0) return t('document.setExtractTipRunning', { n: row.extractingCount })
  return t('document.setExtractTip', { total: row.documentCount })
}

/** The drawer does not run the extraction itself: the host page owns the
 *  preview dialog and the list refresh, so it emits the set id and lets the
 *  page consume the same extractDocSet single source as the batch bar. */
function extractWholeSet(row: DocSetView): void {
  if (!canExtract(row)) return
  emit('extract-set', row.id)
  emit('update:modelValue', false)
}

/** View-docs reuses the page's existing set filter channel (no second fetch
 *  source): emit the id, let the page apply it, and tuck the drawer away. */
function viewDocs(row: DocSetView): void {
  emit('view-docs', row.id)
  emit('update:modelValue', false)
}

async function openRename(row: DocSetView): Promise<void> {
  let fresh = row
  try {
    fresh = await getDocSet(row.id)
  } catch {
    // the directory row is still a workable base; the server re-checks on save
  }
  editing.value = fresh
  editName.value = fresh.name
  editNote.value = fresh.note ?? ''
  editVisible.value = true
}

const renameDirty = computed(() => {
  const base = editing.value
  if (!base) return false
  const name = editName.value.trim()
  if (!name) return false
  return name !== base.name || editNote.value !== (base.note ?? '')
})

async function submitRename(): Promise<void> {
  const base = editing.value
  if (!base || !renameDirty.value || editBusy.value) return
  editBusy.value = true
  try {
    const updated = await renameDocSet(base.id, editName.value.trim(), editNote.value)
    editVisible.value = false
    ElMessage.success(t('document.setRenamedToast', { name: updated.name }))
    void load()
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('document.setManageFail')))
  } finally {
    editBusy.value = false
  }
}

async function removeSet(row: DocSetView): Promise<void> {
  const text = t('document.setDeleteConfirm', { name: row.name, count: row.documentCount })
  try {
    await ElMessageBox.confirm(text, t('document.setDeleteTitle'), { type: 'warning' })
  } catch {
    // refused: nothing leaves this component, the set stays untouched
    return
  }
  try {
    await deleteDocSet(row.id)
    ElMessage.success(t('document.setDeletedToast', { name: row.name, count: row.documentCount }))
    void load()
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('document.setManageFail')))
  }
}

// Create door (user report: the manage face had no standing create entry —
// the capability existed only inline in the assign dialog). The drawer calls
// the same createDocSet single source; a blank name never arms the submit.
const canCreate = computed(() => props.canWrite && props.projectId !== null)
const createVisible = ref(false)
const createBusy = ref(false)
const createName = ref('')
const createNote = ref('')
const createReady = computed(() => createName.value.trim().length > 0)

function openCreate(): void {
  createName.value = ''
  createNote.value = ''
  createVisible.value = true
}

async function submitCreate(): Promise<void> {
  const projectId = props.projectId
  const name = createName.value.trim()
  if (projectId === null || !name || createBusy.value) return
  createBusy.value = true
  try {
    const created = await createDocSet(projectId, name, createNote.value.trim() || null)
    createVisible.value = false
    ElMessage.success(t('document.setCreatedToast', { name: created.name }))
    void load()
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('document.setCreateFail', { name })))
  } finally {
    createBusy.value = false
  }
}
</script>

<style scoped>
.doc-set-manager {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.doc-set-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 10px 4px;
  border-bottom: 1px solid var(--el-border-color-lighter, #ebeef5);
}
.doc-set-row-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.doc-set-row-name {
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.doc-set-row-note {
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.doc-set-row-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary, #909399);
  white-space: nowrap;
}
.doc-set-row-actions {
  display: flex;
  gap: 8px;
}
.doc-set-row-coverage.is-running {
  color: var(--el-color-primary, #409eff);
}
.doc-set-row-coverage.is-done {
  color: var(--el-color-success, #67c23a);
}
.doc-set-row-coverage.is-idle {
  color: var(--el-text-color-placeholder, #a8abb2);
}
.doc-set-pager {
  justify-content: flex-end;
}
.doc-set-empty-actions {
  display: flex;
  justify-content: center;
}
.doc-set-edit-field {
  margin-bottom: 12px;
}
.doc-set-edit-label {
  font-size: 13px;
  margin-bottom: 4px;
  color: var(--el-text-color-secondary, #909399);
}
</style>
