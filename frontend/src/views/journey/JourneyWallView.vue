<!-- tp-sort-exempt: this wall is a navigation surface, not a data ledger — each
 row's only action is opening its journey plan. Journeys live under one
 program at a time (hand-authored plans, bounded set) and the page bridge
 ships no sort contract; a client-side sort over one page segment would present
 a false global order, which is worse than no sort at all.
 tp-column-config-exempt: all four columns are load-bearing for the jump —
 name is the link, owner states who signs the exit gate, status separates
 active from archived walls; hiding any of them removes either the entity or
 the safety context of the action, so column settings carry zero operational
 value here (R25 honest absence, same basis as the inventory navigation
 surfaces on record). -->
<template>
  <div class="page-root" data-test="journey-wall-page">
    <div class="page-card">
      <!-- Filter band (R21): conditions left with the inline query button last.
 The program segment has exactly one switch — the header program lens
 (R30/R40). This page never renders a second picker: it only READS
 useProgramContextStore.activeProgramId, lands a ?programId= deep link
 through the header, and reloads when the header flips the lens. -->
      <div class="filter-bar" data-test="journey-filter-bar">
        <el-input
          v-model="keyword"
          :placeholder="t('journeys.keywordPlaceholder')"
          :prefix-icon="Search"
          clearable
          style="width: 240px"
          data-test="journey-keyword-input"
          @keyup.enter="search"
          @clear="search"
        />
        <el-button data-test="journey-query" @click="search">{{ t('journeys.query') }}</el-button>
        <!-- Tail slot: view-state actions (refresh) ride the right edge, and the
             page-level variant action (create) merges into the same band per the
             merged tier (no batch bar, filter controls <= 4). -->
        <div class="filter-bar-actions">
          <el-button
            :icon="Refresh"
            :loading="loading"
            data-test="journey-refresh"
            @click="loadList"
          >{{ t('journeys.refresh') }}</el-button>
          <el-tooltip v-if="programId == null" :content="t('journeys.createNeedProgram')" placement="top">
            <span>
              <el-button type="primary" disabled data-test="journey-create-disabled">
                <el-icon><Plus /></el-icon>{{ t('journeys.create') }}
              </el-button>
            </span>
          </el-tooltip>
          <el-button v-else type="primary" data-test="journey-create" @click="openCreate">
            <el-icon><Plus /></el-icon>{{ t('journeys.create') }}
          </el-button>
        </div>
      </div>

      <TableSkeleton v-if="loading" :cols="4" data-test="journey-wall-skeleton" />
      <DataTablePage
        v-else
        :data="rows"
        row-key="id"
        :empty-title="emptyCopy.title"
        :empty-hint="emptyCopy.hint"
        data-test="journey-table"
      >
        <el-table-column :label="t('journeys.colName')" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <el-button link type="primary" :data-test="`journey-open-${row.id}`" @click="openJourney(row)">
              {{ row.name }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column :label="t('journeys.colOwner')" width="180" align="center">
          <template #default="{ row }">
            <span :data-test="`journey-owner-${row.id}`">{{ ownerLabel(row.ownerUserId) }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('journeys.colStatus')" width="120" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'" :data-test="`journey-status-${row.id}`">
              {{ row.status === 1 ? t('journeys.statusActive') : t('journeys.statusArchived') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('journeys.colAction')" width="140" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :data-test="`journey-plan-${row.id}`" @click="openJourney(row)">
              {{ t('journeys.openPlan') }}
            </el-button>
          </template>
        </el-table-column>
      </DataTablePage>
      <!-- Worst-scale contract: the wall always shows ONE page of 20 rows and
           offers the 20/50/100 ladder; the filtered count stays visible on the
           pager label (server total, never a window-only count). -->
      <div class="pagination-bar" data-test="journey-pagination">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="pageSize"
          :page-sizes="DEFAULT_PAGE_SIZES"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="loadList"
          @size-change="onSizeChange"
        />
      </div>
    </div>

    <!-- Create dialog: the owning program is echoed read-only from the header
         lens (G4 single source — no picker inside the form either). -->
    <el-dialog v-model="createVisible" :title="t('journeys.createTitle')" width="480px" data-test="journey-create-dialog">
      <el-form label-position="top" @submit.prevent>
        <el-form-item :label="t('journeys.fieldName')">
          <el-input v-model="createForm.name" maxlength="120" show-word-limit data-test="journey-create-name" />
        </el-form-item>
        <el-form-item :label="t('journeys.colProgram')">
          <el-input :model-value="programName" readonly data-test="journey-create-program-echo" />
        </el-form-item>
        <el-form-item :label="t('journeys.colOwner')">
          <el-input :model-value="ownerLabel(currentUserId)" readonly data-test="journey-create-owner-echo" />
          <div class="form-hint">{{ t('journeys.ownerSignHint') }}</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">{{ t('journeys.cancel') }}</el-button>
        <el-button
          type="primary"
          :loading="creating"
          :disabled="!createForm.name.trim()"
          data-test="journey-create-submit"
          @click="submitCreate"
        >{{ t('journeys.createSubmit') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/**
 * Journey wall: paged list of journey plans under the header-selected program,
 * with the worst-scale contract served by the core page bridge
 * (page/pageSize/keyword, total = whole filtered count). Creating a journey
 * lands straight on its segment-table plan page — a plan without segments is
 * the expected empty shape, and expansion needs at least one segment.
 */
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import DataTablePage from '@/components/DataTablePage.vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import { useAuthStore } from '@/stores/auth'
import { useProgramContextStore } from '@/stores/programContext'
import { DEFAULT_PAGE_SIZES } from '@/composables/useClientPagination'
import { watchProgramLens } from '@/composables/useProgramLens'
import {
  createJourney,
  pageJourneys,
  type JourneyView,
} from '@/api/journey'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

/** Header program lens = the single owner of the segment. The page keeps no copy
 * (no local program ref, no in-page selector): it reads the store and reloads
 * on every flip, the same R30/R40 consumption posture as the other lens pages. */
const progCtx = useProgramContextStore()
const programId = computed<number | null>(() => progCtx.activeProgramId)

const keyword = ref<string>(String(route.query.keyword ?? ''))
const page = ref<number>(Number(route.query.page) || 1)
const pageSize = ref<number>(DEFAULT_PAGE_SIZES[0])
const rows = ref<JourneyView[]>([])
const total = ref(0)
const loading = ref(false)

const currentUserId = computed(() => auth.user?.userId ?? 0)
/** Owning-program echo source = the lens store's option list (login snapshot,
 *  the same single source the header switcher renders): no second /programs call. */
const programName = computed(
  () => progCtx.programOptions.find((p) => p.programId === programId.value)?.name ?? '',
)

const createVisible = ref(false)
const creating = ref(false)
const createForm = reactive({ name: '' })

/**
 * Empty copy branch table. lensEmptyCopy does not fit here: that resolver reads
 * a MISSING lens as "legacy page, keep your own copy", while this page can list
 * nothing without a program — so the absent-lens branch must name the way out
 * (header switcher) instead of staying silent.
 */
const emptyCopy = computed(() => {
  if (programId.value == null) {
    return { title: t('journeys.noProgramTitle'), hint: t('common.lensEmptyHint') }
  }
  if (keyword.value) {
    return { title: t('journeys.emptyFilteredTitle'), hint: t('common.emptyFilteredHint') }
  }
  return { title: t('journeys.emptyTitle'), hint: t('journeys.emptyHint') }
})

/** Owner column shows the account number (user roster mapping is a later ledger note); the create dialog echoes it as the signer. */
function ownerLabel(userId: number): string {
  return t('journeys.ownerFormat', { id: userId })
}

function syncQuery() {
  router.replace({
    query: {
      ...(programId.value != null ? { programId: String(programId.value) } : {}),
      ...(keyword.value ? { keyword: keyword.value } : {}),
      ...(page.value > 1 ? { page: String(page.value) } : {}),
    },
  })
}

async function loadList() {
  if (programId.value == null) {
    rows.value = []
    total.value = 0
    syncQuery()
    return
  }
  loading.value = true
  try {
    const view = await pageJourneys({
      programId: programId.value,
      page: page.value,
      pageSize: pageSize.value,
      keyword: keyword.value || undefined,
    })
    rows.value = view.list
    total.value = view.total
  } catch (e) {
    // request wrapper already surfaces the server sentence; keep the table honestly empty.
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
    syncQuery()
  }
}

function search() {
  page.value = 1
  void loadList()
}

function onSizeChange() {
  page.value = 1
  void loadList()
}

function openJourney(row: JourneyView) {
  router.push(`/journeys/${row.id}`)
}

function openCreate() {
  createForm.name = ''
  createVisible.value = true
}

async function submitCreate() {
  const name = createForm.name.trim()
  if (!name || programId.value == null) return
  creating.value = true
  try {
    const id = await createJourney({ programId: programId.value, name, ownerUserId: currentUserId.value })
    ElMessage.success(t('journeys.createdMsg', { name }))
    createVisible.value = false
    router.push(`/journeys/${id}`)
  } finally {
    creating.value = false
  }
}

// Deep links (/journeys?programId=…&page=2) survive reload: the URL stays the
// single source of page state (R22). The programId half is landed by the header
// (MainLayout parses the query into the lens store); this page owns the
// keyword/page half of the same URL.
watch(
  () => [route.query.keyword, route.query.page],
  () => {
    const qKeyword = String(route.query.keyword ?? '')
    const qPage = Number(route.query.page) || 1
    const reload = qKeyword !== keyword.value || qPage !== page.value
    if (qKeyword !== keyword.value) keyword.value = qKeyword
    if (qPage !== page.value) page.value = qPage
    // A query-only navigation (deep link, browser back) must re-fetch: updating
    // the refs without reloading left the table showing the previous segment —
    // the "changed but nothing reacted" silence this page's contract forbids (R25).
    // Only when the URL differs from local state, so loadList's own syncQuery
    // (identical query) never re-triggers a fetch.
    if (reload) void loadList()
  },
)

// Header lens flip (pick / switch / detach) → refetch from page 1.
watchProgramLens(() => {
  page.value = 1
  void loadList()
})

onMounted(() => {
  // No programs fetch on mount: the lens store already carries the option list
  // from the login snapshot, and a slow /programs call used to stall loadList.
  void loadList()
})
</script>

<style scoped>
.form-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
</style>
