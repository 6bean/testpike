<template>
  <div class="page-root dashboard-root">
    <div class="page-card welcome-card">
      <div class="welcome-text">
        <div class="welcome-title">{{ t('dashboard.welcome', { name: authStore.displayName }) }}</div>
        <div class="welcome-sub text-secondary">{{ t('common.appFullName') }}</div>
      </div>
      <div class="welcome-actions">
        <el-button type="primary" data-test="quick-create-project" @click="goCreate">
          <el-icon><Plus /></el-icon>{{ t('dashboard.createProject') }}
        </el-button>
      </div>
    </div>

 
    <JourneyCardsRow />

 
    <OnboardingOverlay />

 
    <el-row :gutter="16" class="stat-row" data-test="dashboard-todo-cards">
      <el-col :xs="24" :sm="8">
        <div class="page-card stat-card clickable" data-test="todo-review-card" @click="goTodo('/review')">
          <el-icon :size="30" :color="(overview?.pendingReviewCount ?? 1) > 0 ? 'var(--tp-warning)' : 'var(--tp-success)'"><EditPen /></el-icon>
          <div>
            <div class="stat-num" :class="{ 'stat-zero': (overview?.pendingReviewCount ?? 1) === 0 }">{{ overview?.pendingReviewCount ?? '-' }}</div>
            <div class="stat-label">{{ t('dashboard.pendingReview') }}</div>
 
            <!-- Same door pattern as the unassigned line below: the badge is
                 clickable and lands on the review queue with the overdue
                 segment armed (the count and the list share one predicate). -->
            <div
              v-if="overview && overview.overdueReviewCount > 0"
              class="overdue-badge overdue-jump"
              data-test="review-overdue-badge"
              @click.stop="goTodo('/review?overdue=1')"
            >
              {{ t('dashboard.overdueBadge', { n: overview.overdueReviewCount }) }}
            </div>
            <!-- The counter line doubles as the door: clicking lands on the
                 review queue with the unassigned segment armed. stop keeps the
                 surrounding stat card from navigating without the parameter. -->
            <div
              v-if="overview && overview.unassignedReviewCount > 0"
              class="unassigned-hint unassigned-jump"
              data-test="review-unassigned-hint"
              @click.stop="goTodo('/review?unassigned=1')"
            >
              {{ t('dashboard.unassignedHint', { n: overview.unassignedReviewCount }) }}
            </div>
            <div v-if="overview" class="stat-hint">{{ overview.pendingReviewCount > 0 ? t('dashboard.hintReviewGo') : t('dashboard.hintReviewIdle') }}</div>
          </div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="8">
        <div class="page-card stat-card clickable" data-test="todo-task-card" @click="goTodo('/execution')">
          <el-icon :size="30" color="#38bdf8"><Loading v-if="running" /><Promotion v-else /></el-icon>
          <div>
            <div class="stat-num" :class="{ 'stat-zero': (overview?.runningTaskCount ?? 1) === 0 }">{{ overview?.runningTaskCount ?? '-' }}</div>
            <div class="stat-label">{{ t('dashboard.runningTask') }}</div>
            <div v-if="overview" class="stat-hint">{{ overview.runningTaskCount > 0 ? t('dashboard.hintTaskGo') : t('dashboard.hintTaskIdle') }}</div>
          </div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="8">
        <div class="page-card stat-card clickable" data-test="todo-defect-card" @click="goTodo('/defects')">
          <el-icon :size="30" :color="(overview?.unclosedDefectCount ?? 1) > 0 ? 'var(--tp-danger)' : 'var(--tp-success)'"><Warning /></el-icon>
          <div>
            <div class="stat-num" :class="{ 'stat-zero': (overview?.unclosedDefectCount ?? 1) === 0, 'stat-danger': (overview?.unclosedDefectCount ?? 0) > 0 }">{{ overview?.unclosedDefectCount ?? '-' }}</div>
            <div class="stat-label">{{ t('dashboard.unclosedDefect') }}</div>
            <!-- The priority pill marks this card as the urgent door while
                 unclosed defects remain, mirroring the review overdue badge. -->
            <span
              v-if="overview && overview.unclosedDefectCount > 0"
              class="defect-priority-badge"
              data-test="defect-priority-badge"
            >
              {{ t('dashboard.priorityBadge') }}
            </span>
            <div v-if="overview" class="stat-hint">{{ overview.unclosedDefectCount > 0 ? t('dashboard.hintDefectGo') : t('dashboard.hintDefectIdle') }}</div>
          </div>
        </div>
      </el-col>
    </el-row>

 
    <FavoriteSection />

    <el-row :gutter="16" class="bottom-row">
      
      <el-col :xs="24" :sm="12">
        <div class="page-card section-card">
          <div class="section-title">{{ t('dashboard.myProjects') }}</div>
          <!-- Single empty state (vision remediation B1): before, the table's own
               hint and a second el-empty rendered together and contradicted each
               other. Now an empty project set shows one honest panel that offers
               the create action directly; the table only mounts once data exists. -->
          <el-empty
            v-if="overview && overview.projects.length === 0"
            :description="t('dashboard.noProject')"
            :image-size="90"
            data-test="dashboard-no-project"
          >
            <el-button type="primary" data-test="dashboard-empty-create" @click="goCreate">
              {{ t('dashboard.createProject') }}
            </el-button>
          </el-empty>
          <DataTablePage v-else :data="pagedProjects" data-test="my-project-table" :loading="!overview">
            <el-table-column prop="name" :label="t('common.name')" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="project-name" @click="router.push(`/projects/${row.id}`)">{{ row.name }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('dashboard.caseCount')" width="88" align="right">
              <template #default="{ row }">
                <span class="case-count" data-test="project-case-count">{{ row.caseCount }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="code" :label="t('project.code')" width="118" show-overflow-tooltip />
            <el-table-column :label="t('common.action')" width="96" align="right">
              <template #default="{ row }">
                <el-button link type="primary" class="enter-link" @click="router.push(`/projects/${row.id}`)">{{ t('common.enterProject') }}</el-button>
              </template>
            </el-table-column>
          </DataTablePage>
          <div v-if="overview && overview.projects.length > 0 && showProjectsPager" class="pagination-bar" data-test="dashboard-projects-pagination">
            <el-pagination
              v-model:current-page="projectsPageNo"
              v-model:page-size="projectsPageSize"
              :page-sizes="projectsPageSizes"
              :total="projectsTotal"
              layout="total, sizes, prev, pager, next"
              size="small"
              background
            />
          </div>
        </div>
      </el-col>
      
      <el-col :xs="24" :sm="12">
        <div class="page-card section-card activity-card">
          <div class="section-title">{{ t('dashboard.activities') }}</div>
          <div v-if="!overview || overview.activities.length === 0" class="activity-empty text-secondary">
            {{ t('dashboard.noActivity') }}
          </div>
          <div
            v-for="act in overview?.activities ?? []"
            :key="act.id"
            class="activity-item"
            data-test="activity-item"
            @click="goActivity(act)"
          >
            <el-tag :type="activityTag(act.eventType)" size="small">{{ activityLabel(act.eventType) }}</el-tag>
            <span class="activity-title">{{ act.title }}</span>
            <span class="activity-time text-secondary" :title="act.createdAt">{{ timeAgo(act.createdAt) }}</span>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { Plus, EditPen, Promotion, Loading, Warning } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { getDashboardOverview, type ActivityItem, type DashboardOverview } from '@/api/dashboard'
import { eventLabel, eventTagType, notificationTarget } from '@/api/notification'
import { timeAgo } from '@/utils/timeAgo'
import { useClientPagination } from '@/composables/useClientPagination'
import FavoriteSection from '@/components/FavoriteSection.vue'
import JourneyCardsRow from '@/components/JourneyCardsRow.vue'
import OnboardingOverlay from '@/components/OnboardingOverlay.vue'

const router = useRouter()
const { t } = useI18n()
const authStore = useAuthStore()

const overview = ref<DashboardOverview | null>(null)
// Worst-scale guard: the overview segment is returned in full (measured 3534
// projects on the dev slot) — bind only the paged window to the table so the
// card never grows a 145k-px body (R40: shared window arithmetic). Newest
// first, so a freshly created project is actionable on the visible page
// (consumers: dashboard entry spectra test_o7_dashboard / test_f3_cases).
const {
  pageNo: projectsPageNo,
  pageSize: projectsPageSize,
  pageSizes: projectsPageSizes,
  paged: pagedProjects,
  total: projectsTotal,
  showPager: showProjectsPager,
} = useClientPagination(() =>
  [...(overview.value?.projects ?? [])].sort((a, b) => b.id - a.id),
)
const running = computed(() => (overview.value?.runningTaskCount ?? 0) > 0)
let timer: ReturnType<typeof setInterval> | null = null

async function load(): Promise<void> {
  try {
    overview.value = await getDashboardOverview()
  } catch {
    if (!overview.value) overview.value = null
  }
}

function goCreate(): void {
  router.push('/projects?create=1')
}


function goTodo(path: string): void {
  router.push(path)
}


function goActivity(act: ActivityItem): void {
  const target = notificationTarget(act)
  if (target) router.push(target)
  else router.push('/notifications')
}

function activityLabel(eventType: string): string {
  return eventLabel(eventType)
}

function activityTag(eventType: string): 'success' | 'danger' | 'info' {
  return eventTagType(eventType)
}

onMounted(() => {
  void load()
  timer = setInterval(() => void load(), 60_000)
})
onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})
</script>

<style scoped lang="scss">
.dashboard-root {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.welcome-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: linear-gradient(120deg, var(--tp-primary-weak), transparent 60%);
}

.welcome-title {
  font-size: 20px;
  font-weight: 600;
}

.welcome-sub {
  margin-top: 6px;
  /* light-theme readability: the subtitle keeps the primary text color and
     relies on size for the hierarchy step (vision E7 low finding) */
  color: var(--tp-text-primary);
}

.stat-row {
  .stat-card {
    display: flex;
    align-items: center;
    gap: 12px;
  }
}

.bottom-row {
  margin-top: 16px;
  clear: both;
}
/* Segment F4: the two bottom cards share the row height (equal-width 12/12
   columns), closing the uneven split the r20 re-score named. */
.bottom-row .section-card {
  height: 100%;
}

.clickable {
  cursor: pointer;
  transition: transform 0.15s ease;

  &:hover {
    transform: translateY(-2px);
    box-shadow: 0 6px 18px rgb(0 0 0 / 18%);
  }
}

.stat-num {
  font-size: 28px;
  font-weight: 600;
  line-height: 1.3;
  /* Vision remediation B8: the review card renders five-digit counts (measured
     5153 on the dev slot). Tabular digits plus a soft wrap bound keep a huge
     number from overflowing the card on narrow columns. */
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.stat-label {
  font-size: 12px;
  color: var(--tp-text-secondary);
  margin-top: 4px;
}

.stat-hint {
  font-size: 11px;
  color: var(--tp-text-secondary);
  margin-top: 2px;
}


.overdue-badge {
  display: inline-block;
  margin-top: 4px;
  padding: 2px 8px;
  border-radius: 10px;
  font-size: 11px;
  font-weight: 600;
  color: #fff;
  background: var(--tp-danger, #ef4444);
}

.defect-priority-badge {
  display: inline-block;
  margin-top: 4px;
  padding: 2px 8px;
  border-radius: 10px;
  font-size: 11px;
  font-weight: 600;
  color: #fff;
  background: var(--tp-danger, #ef4444);
}

.unassigned-hint {
  margin-top: 4px;
  font-size: 12px;
  color: var(--tp-warning, #f59e0b);
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* The counter line doubles as the unassigned-queue door: pointer affordance
   keeps it readable as an action, matching the pill style next to it. */
.unassigned-jump {
  cursor: pointer;
  width: fit-content;
  padding: 2px 8px;
  border-radius: 10px;
  background: color-mix(in srgb, var(--tp-warning, #f59e0b) 14%, transparent);
}

/* The overdue badge follows the same door affordance: pointer plus the
   existing pill shape (the badge already carries its own padding). */
.overdue-jump {
  cursor: pointer;
}

.stat-zero {
  color: var(--tp-success);
}

.stat-danger {
  color: var(--tp-danger);
}

.section-card {
  .section-title {
    font-size: 16px;
    font-weight: 600;
    margin-bottom: 12px;
  }
}

.activity-card {
  min-height: 180px;
}

.activity-empty {
  padding: 24px 0;
  text-align: center;
  font-size: 13px;
}

.activity-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 4px;
  border-bottom: 1px solid var(--tp-border, rgb(128 128 128 / 15%));
  cursor: pointer;

  &:last-child {
    border-bottom: none;
  }

  &:hover .activity-title {
    color: var(--tp-primary, #38bdf8);
  }
}

.activity-title {
  flex: 1;
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.activity-time {
  font-size: 12px;
  flex-shrink: 0;
}

.project-name {
  font-weight: 500;
  cursor: pointer;

  &:hover {
    color: var(--tp-primary);
    text-decoration: underline;
  }
}

.case-count {
  font-weight: 600;
  color: var(--tp-primary);
  font-variant-numeric: tabular-nums;
}
</style>
