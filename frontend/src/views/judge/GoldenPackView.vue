<!--
  tp-column-config-exempt: golden pack rows are six light presentation
  columns of one pinned snapshot ledger (name / version / counts / digest /
  note / time); column settings deferred to the batch verification package
  (same posture as the evaluation-set leaf, registered in the chain carrier).
-->
<!--
  tp-sort-exempt: pack rows are the append-only version history of one golden
  baseline family — newest build first is the ledger's semantic order (older
  versions stay byte-stable to keep historical verdicts reproducible), so a
  user-reordered view would break the "version N replayed verdict N" reading.
-->
<!--
  Golden annotation pack page of the evaluation baseline family.
  - Pins the current project's live in-scope requirement and case entries as
    an append-only versioned baseline the extraction-chain golden regression
    scores against; rebuilding a name appends a version, older versions stay
    byte-stable so historical verdicts stay reproducible.
  - The project selection arrives only through the global header context
    (useProjectPageContext: URL deep link first, header primaryId fallback);
    there is no in-page project selector (R30).
  - Worst-case size form (S family): server-side page/pageSize window over the
    project's pack families; the pack-name filter narrows server-side too.
  - Page state (pack name filter / page) lives in the URL query so reload,
    back and share restore the same view (F group).
-->
<template>
  <div class="page-root" data-test="golden-pack-page">
    <div class="page-card">
      <div class="filter-bar">
        <el-input
          v-model="packName"
          :placeholder="t('judge.pack.namePh')"
          clearable
          style="width: 240px"
          data-test="golden-pack-name-input"
          @keyup.enter="onSearch"
        />
        <el-button type="primary" :icon="Search" data-test="golden-pack-query" @click="onSearch">
          {{ t('judge.pack.query') }}
        </el-button>
        <div class="filter-bar-actions">
          <el-tooltip
            :content="t('components.ownerEcho.pickInHeader')"
            placement="bottom"
            :disabled="!!projectId"
          >
            <span>
              <el-button type="primary" :icon="Plus" :disabled="!projectId" data-test="golden-pack-build" @click="openBuild">
                {{ t('judge.pack.build') }}
              </el-button>
            </span>
          </el-tooltip>
        </div>
      </div>

      <TableSkeleton v-if="loading" :cols="8" data-test="golden-pack-skeleton" />
      <el-table v-else border :data="rows" :size="'default'" data-test="golden-pack-table" row-key="id">
        <el-table-column prop="packName" :label="t('judge.pack.colName')" min-width="160" show-overflow-tooltip />
        <el-table-column :label="t('judge.pack.colVersion')" width="80" align="right">
          <template #default="{ row }">v{{ row.packVersion }}</template>
        </el-table-column>
        <el-table-column prop="requirementTotal" :label="t('judge.pack.colReqs')" width="100" align="right" />
        <el-table-column prop="caseTotal" :label="t('judge.pack.colCases')" width="90" align="right" />
        <el-table-column prop="materialDocumentTotal" :label="t('judge.pack.colDocs')" width="110" align="right" />
        <el-table-column :label="t('judge.pack.colDigest')" min-width="150">
          <template #default="{ row }">
            <span class="digest-cell" data-test="golden-pack-digest" :title="row.snapshotDigest">{{ row.snapshotDigest.substring(0, 12) }}…</span>
            <el-button link :icon="DocumentCopy" data-test="golden-pack-digest-copy" @click="copyDigest(row.snapshotDigest)">
              {{ t('judge.pack.digestCopy') }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column prop="note" :label="t('judge.pack.colNote')" min-width="140" show-overflow-tooltip />
        <el-table-column :label="t('judge.pack.colTime')" width="160">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
      </el-table>
      <EmptyState
        v-if="!loading && rows.length === 0"
        :title="t(projectId ? 'judge.pack.emptyTitle' : 'judge.pack.emptyTitleNoProject')"
        :hint="t(projectId ? 'judge.pack.emptyHint' : 'judge.pack.emptyHintNoProject')"
      />
      <div v-if="total > 0" class="pagination-bar">
        <el-pagination
          layout="total, prev, pager, next"
          :total="total"
          :current-page="page"
          :page-size="PAGE_SIZE"
          @current-change="onPage"
        />
      </div>
    </div>

    <el-dialog
      v-model="buildVisible"
      :title="t('judge.pack.buildTitle')"
      class="tp-dialog--sm"
      destroy-on-close
      data-test="golden-pack-build-dialog"
    >
      <p class="owner-echo-line" data-test="golden-pack-owner-echo">
        {{ t('components.ownerEcho.label') }}{{ ctx.primaryName }}
      </p>
      <el-form label-position="top">
        <el-form-item :label="t('judge.pack.formName')">
          <el-input
            v-model="formName"
            :placeholder="t('judge.pack.formNamePh')"
            maxlength="100"
            data-test="golden-pack-form-name"
          />
        </el-form-item>
        <el-form-item :label="t('judge.pack.formNote')">
          <el-input
            v-model="formNote"
            type="textarea"
            :rows="3"
            maxlength="500"
            :placeholder="t('judge.pack.formNotePh')"
            data-test="golden-pack-form-note"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="buildVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="building" data-test="golden-pack-form-submit" @click="onBuild">
          {{ t('judge.pack.buildConfirm') }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { DocumentCopy, Plus, Search } from '@element-plus/icons-vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import EmptyState from '@/components/EmptyState.vue'
import { useProjectPageContext } from '@/composables/useProjectPageContext'
import { useProjectContextStore } from '@/stores/projectContext'
import {
  buildGoldenPack,
  listGoldenPacks,
  type GoldenPackSummary,
} from '@/api/llmConfig'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { projectId } = useProjectPageContext()
const ctx = useProjectContextStore()

const PAGE_SIZE = 50

const loading = ref(false)
const rows = ref<GoldenPackSummary[]>([])
const total = ref(0)
const page = ref(1)
const packName = ref('')

const buildVisible = ref(false)
const building = ref(false)
const formName = ref('')
const formNote = ref('')

// Page state (F group): pack-name filter and page index restore from the URL.
function readQuery(): void {
  const q = route.query
  packName.value = typeof q.pack === 'string' ? q.pack : ''
  const p = Number(q.page)
  page.value = Number.isFinite(p) && p > 0 ? Math.floor(p) : 1
}

function syncQuery(): void {
  const query: Record<string, string> = {}
  if (projectId.value != null) query.projectId = String(projectId.value)
  if (packName.value) query.pack = packName.value
  if (page.value > 1) query.page = String(page.value)
  void router.replace({ query })
}

async function load(): Promise<void> {
  if (projectId.value == null) {
    rows.value = []
    total.value = 0
    return
  }
  loading.value = true
  try {
    const view = await listGoldenPacks({
      projectId: projectId.value,
      packName: packName.value || null,
      page: page.value,
      pageSize: PAGE_SIZE,
    })
    rows.value = view.rows
    total.value = view.total
  } catch (err) {
    // The refusal reason is rendered by the shared response handler; the
    // ledger stays on its last honest state instead of showing a blank lie.
    rows.value = []
    total.value = 0
    void err
  } finally {
    loading.value = false
  }
}

function onSearch(): void {
  page.value = 1
  syncQuery()
  void load()
}

function onPage(next: number): void {
  page.value = next
  syncQuery()
  void load()
}

function openBuild(): void {
  formName.value = ''
  formNote.value = ''
  buildVisible.value = true
}

async function onBuild(): Promise<void> {
  if (projectId.value == null) return
  if (!formName.value.trim()) {
    ElMessage.warning(t('judge.pack.formNameRequired'))
    return
  }
  building.value = true
  try {
    const created = await buildGoldenPack({
      projectId: projectId.value,
      packName: formName.value.trim(),
      note: formNote.value.trim() || null,
    })
    ElMessage.success(t('judge.pack.buildSuccess', { name: created.packName, version: created.packVersion }))
    buildVisible.value = false
    page.value = 1
    syncQuery()
    await load()
  } catch (err) {
    // Core names the entry path in the refusal sentence (empty-gold projects
    // are rejected before any version is written); it travels here unmodified.
    void err
  } finally {
    building.value = false
  }
}

async function copyDigest(digest: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(digest)
    ElMessage.success(t('judge.pack.digestCopied'))
  } catch {
    ElMessage.warning(t('judge.pack.digestCopyFailed'))
  }
}

function fmtTime(value: string): string {
  return value ? value.replace('T', ' ').substring(0, 19) : '—'
}

onMounted(() => {
  readQuery()
  void load()
})

// Header project switch (or deep-link landing) swaps the shown ledger immediately.
watch(projectId, () => {
  page.value = 1
  syncQuery()
  void load()
})
</script>

<style scoped>
.filter-bar-actions {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 8px;
}
.digest-cell {
  font-family: var(--tp-font-mono, monospace);
  margin-right: 6px;
}
.owner-echo-line {
  margin: 0 0 12px;
  color: var(--tp-text-secondary, #8a94a6);
  font-size: 13px;
}
.pagination-bar {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
