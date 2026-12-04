<template>
  <div class="page-root defect-list-page" data-test="defect-list-page">
    <div class="page-card">

      <!-- IA fix: screening lives in the shared filter-bar row; the
 project rides the global header context (page selector removed). -->
      <div class="filter-bar" data-test="defect-list-filter-bar">
          <el-select
            v-model="filters.status"
            :placeholder="t('defect.statusAll')"
            clearable
            style="width: 130px"
            data-test="defect-filter-status"
            @change="onFilterChange"
          >
            <el-option v-for="(label, s) in DEFECT_STATUS_LABEL" :key="s" :label="label" :value="Number(s)" />
          </el-select>
          <el-select
            v-model="filters.severity"
            :placeholder="t('defect.severityAll')"
            clearable
            style="width: 140px"
            data-test="defect-filter-severity"
            @change="onFilterChange"
          >
            <el-option v-for="(label, s) in DEFECT_SEVERITY_LABEL" :key="s" :label="label" :value="Number(s)" />
          </el-select>
          <el-input
            v-model="filters.keyword"
            :placeholder="t('defect.keywordPlaceholder')"
            clearable
            style="width: 200px"
            data-test="defect-filter-keyword"
            @keyup.enter="onFilterChange"
            @clear="onFilterChange"
          />
        <div class="filter-bar-actions">
          <el-tooltip
            :content="t('components.ownerEcho.pickInHeader')"
            placement="bottom"
            :disabled="!!projectId"
          >
            <span>
              <el-button type="primary" :icon="Plus" :disabled="!projectId" data-test="defect-create-btn" @click="openCreate">
                {{ t('defect.create') }}
              </el-button>
            </span>
          </el-tooltip>
   
          <el-dropdown v-if="projectId" trigger="click" data-test="defect-export-dropdown" @command="onExport">
            <el-button :icon="Download" :loading="exporting" data-test="defect-export-btn">
              {{ t('defect.export') }}<el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="ids" :disabled="selection.length === 0" data-test="defect-export-ids">
                  {{ t('defect.exportIds', { n: selection.length }) }}
                </el-dropdown-item>
                <el-dropdown-item command="filter" data-test="defect-export-filter">{{ t('defect.exportFilter') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <!-- Column show/hide, order, pinning, density and reset ride the shared
               useColumnConfig piece; the control sits in the filter-bar trailing
               slot (view-state actions never live in a header, R21). -->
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

      <div v-if="!loading && projects.length === 0" class="empty-box" data-test="defect-empty-no-project">
        <el-empty :description="t('defect.noProject')">
          <el-button type="primary" plain data-test="defect-empty-no-project-go" @click="router.push('/projects')">{{ t('case.emptyGoProject') }}</el-button>
        </el-empty>
      </div>

      <TableSkeleton v-else-if="loading && !rows.length" :cols="11" data-test="defectlistview-skeleton" />
      <DataTablePage
        ref="defectTableRef"
        v-else
        :data="rows"
        data-test="defect-table"
        class="data-table"
        row-key="id"
        :size="colCfg.state.density"
        :column-config="colCfg"
        @selection-change="onSelectionChange"
        @sort-change="onSortChange"
      >
        <el-table-column type="selection" reserve-selection width="42" />
        <el-table-column
          v-for="col in colCfg.visibleColumns.value"
          :key="col.key"
          :prop="col.key === 'jiraSync' ? undefined : col.key"
          :fixed="col.fixed || false"
          :label="t(col.labelKey)"
          :width="col.width ?? undefined"
          :min-width="col.width ? undefined : DEFECT_FLEX_MIN[col.key]"
          :sortable="DEFECT_SORTABLE.includes(col.key) ? 'custom' : false"
          :show-overflow-tooltip="col.key === 'title'"
          :data-test="`defect-col-${col.key}`"
        >
          <template #default="{ row }">
            <template v-if="col.key === 'title'">
              <el-link type="primary" data-test="defect-title-link" @click="openDetail(row.id)">
                {{ row.title }}
              </el-link>
              <el-tag v-if="row.source === 2" size="small" type="warning" class="auto-defect-tag"
                data-test="defect-auto-tag">{{ t('defect.autoCreated') }}</el-tag>
            </template>
            <el-tag v-else-if="col.key === 'severity'" :type="severityTag(row.severity)" size="small" data-test="defect-severity-tag">
              {{ DEFECT_SEVERITY_LABEL[row.severity] || row.severity }}
            </el-tag>
            <el-tag v-else-if="col.key === 'status'" :type="DEFECT_STATUS_TAG[row.status]" size="small" data-test="defect-status-tag">
              {{ DEFECT_STATUS_LABEL[row.status] || row.status }}
            </el-tag>
            <el-tag v-else-if="col.key === 'jiraSync'" :type="jiraSyncTag(row.jiraSyncStatus)" size="small" data-test="defect-jira-sync-tag">
              {{ jiraSyncLabel(row.jiraSyncStatus) }}
            </el-tag>
            <TimeCell v-else-if="col.key === 'createdAt'" :iso="row.createdAt" />
            <span v-else>{{ row[col.key] || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('defect.operation')" width="250" fixed="right">
          <template #default="{ row }">
            <FavoriteButton entityType="defect" :entity-id="row.id" size="small" @change="favSet.apply" />
            <el-button size="small" data-test="defect-detail-btn" @click="openDetail(row.id)">
              {{ t('defect.detail') }}
            </el-button>
            <el-button
              v-if="row.status !== 5"
              size="small"
              type="primary" link
              data-test="defect-edit-btn"
              @click="openEdit(row)"
            >
              {{ t('defect.edit') }}
            </el-button>
            <el-button
              v-if="nextActions(row.status).length > 0"
              size="small"
              type="warning"
              data-test="defect-transition-btn"
              @click="openTransition(row)"
            >
              {{ t('defect.transition') }}
            </el-button>
          </template>
        </el-table-column>
    
        <template #empty>
          <EmptyState
            data-test="defect-empty-create"
            :filtered="emptyCopy.filtered"
            :title="emptyCopy.title"
            :hint="emptyCopy.hint || (hasActiveFilter ? t('common.emptyFilteredHint') : t('defect.emptyCreateHint'))"
            :action-text="t('defect.register')"
            @action="openCreate"
            @clear-filter="clearDefectFilters"
          />
        </template>
      </DataTablePage>

      <div class="pagination-bar">
        <el-pagination v-if="total > 0"
          v-model:current-page="page"
          :page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          data-test="defect-pagination"
          @current-change="load"
            />
      </div>

   
      <el-dialog v-model="createVisible" :title="t('defect.createTitle')" class="tp-dialog--lg" :before-close="defectCreateGuard.beforeClose" data-test="defect-create-dialog">
        <!-- ownership echo (iron rule 1): read-only, single-sourced from the
 header project context - the record lands on the visible segment -->
        <ProjectOwnerEcho />
        <el-form ref="formRef" :model="form" :rules="rules" label-width="110px" class="defect-form" scroll-to-error>
          <el-form-item :label="t('defect.title')" prop="title">
            <el-input v-model="form.title" :maxlength="200" data-test="defect-form-title" />
          </el-form-item>
          <el-form-item :label="t('defect.severity')" prop="severity">
            <el-select v-model="form.severity" style="width: 200px" data-test="defect-form-severity">
              <el-option v-for="(label, s) in DEFECT_SEVERITY_LABEL" :key="s" :label="label" :value="Number(s)" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('defect.assignee')">
            <el-select v-model="form.assigneeId" clearable filterable style="width: 240px" data-test="defect-form-assignee">
              <el-option v-for="m in members" :key="m.userId" :label="m.nickName || m.username" :value="m.userId" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('defect.case')">
            <!-- Case binding reuses the shared remote-search selector: a capped
                 preload page cannot reach later cases of a large project. -->
            <CaseSelect
              v-model="form.caseId"
              :project-id="projectId"
              width="320px"
              data-test="defect-form-case"
            />
          </el-form-item>
          <el-form-item :label="t('defect.plan')">
            <el-select
              v-model="form.planId"
              clearable
              filterable
              remote
              reserve-keyword
              :remote-method="onPlanRemoteSearch"
              :loading="planLoading"
              style="width: 320px"
              data-test="defect-form-plan"
            >
              <el-option v-for="p in plans" :key="p.id" :label="p.name" :value="p.id" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('defect.externalKey')">
            <el-input v-model="form.externalKey" :maxlength="50" :placeholder="t('defect.externalKeyPlaceholder')" data-test="defect-form-external" />
          </el-form-item>
          <el-form-item :label="t('defect.description')">
            <el-input v-model="form.description" type="textarea" :rows="3" data-test="defect-form-desc" />
          </el-form-item>
          <el-form-item :label="t('defect.steps')">
            <el-input v-model="form.stepsJson" type="textarea" :rows="2" :placeholder="t('defect.stepsPlaceholder')" data-test="defect-form-steps" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button data-test="defect-form-cancel" @click="createVisible = false">{{ t('defect.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="defect-form-submit" @click="submitCreate">
            {{ t('defect.confirmCreate') }}
          </el-button>
        </template>
      </el-dialog>

   
      <el-dialog v-model="editVisible" :title="t('defect.editTitle')" class="tp-dialog--lg" :before-close="defectEditGuard.beforeClose" data-test="defect-edit-dialog">
        <el-form ref="editFormRef" :model="editForm" :rules="rules" label-width="110px" class="defect-form" scroll-to-error>
          <el-form-item :label="t('defect.title')" prop="title">
            <el-input v-model="editForm.title" :maxlength="200" data-test="defect-edit-title" />
          </el-form-item>
          <el-form-item :label="t('defect.severity')" prop="severity">
            <el-select v-model="editForm.severity" style="width: 200px" data-test="defect-edit-severity">
              <el-option v-for="(label, s) in DEFECT_SEVERITY_LABEL" :key="s" :label="label" :value="Number(s)" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('defect.assignee')">
            <el-select v-model="editForm.assigneeId" clearable filterable style="width: 240px" data-test="defect-edit-assignee">
              <el-option v-for="m in members" :key="m.userId" :label="m.nickName || m.username" :value="m.userId" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('defect.externalKey')">
            <el-input v-model="editForm.externalKey" :maxlength="50" data-test="defect-edit-external" />
          </el-form-item>
          <el-form-item :label="t('defect.description')">
            <el-input v-model="editForm.description" type="textarea" :rows="3" data-test="defect-edit-desc" />
          </el-form-item>
          <el-form-item :label="t('defect.steps')">
            <el-input v-model="editForm.stepsJson" type="textarea" :rows="2" data-test="defect-edit-steps" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button data-test="defect-edit-cancel" @click="editVisible = false">{{ t('defect.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="defect-edit-submit" @click="submitEdit">
            {{ t('defect.confirmEdit') }}
          </el-button>
        </template>
      </el-dialog>

      
      <el-dialog v-model="transitionVisible" :title="t('defect.transitionTitle')" width="480px" destroy-on-close>
        <div class="transition-row">
          <span class="label">{{ t('defect.targetStatus') }}：</span>
          <el-select v-model="transitionTarget" style="width: 220px" data-test="defect-transition-select"
            data-se1-exempt="fixed state-machine transition subset, at most 2 target statuses">
            <el-option
              v-for="s in nextActions(current?.status || 1)"
              :key="s"
              :label="DEFECT_STATUS_LABEL[s]"
              :value="s"
            />
          </el-select>
        </div>
        <div v-if="needReason(transitionTarget)" class="transition-row reason-row">
          <span class="label">{{ t('defect.closedReason') }}：</span>
          <el-input v-model="transitionReason" type="textarea" :rows="3" :placeholder="t('defect.closedReasonPlaceholder')" data-test="defect-transition-reason" />
        </div>
        <template #footer>
          <el-button data-test="defect-transition-cancel" @click="transitionVisible = false">{{ t('defect.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="defect-transition-submit" @click="submitTransition">
            {{ t('defect.confirmTransition') }}
          </el-button>
        </template>
      </el-dialog>

      
      <el-dialog v-model="retestConclusionVisible" :title="t('defect.retestConclusionTitle')" class="tp-dialog--md" destroy-on-close data-test="defect-retest-conclusion-dialog">
        <el-form label-width="96px" class="defect-form">
          <!-- for=""/id="" opts out of the generated label[for] association: the
               el-radio-group root is a DIV, so the auto for= trips the Chromium
               FormLabelForMatchesNonExistingIdError audit (same shape as the
               pinned precedent in JourneyPlanDetailView). -->
          <el-form-item :label="t('defect.retestConclusion')" required for="">
            <el-radio-group id="" v-model="retestForm.conclusion" data-test="defect-retest-conclusion-radio">
              <el-radio :value="1">{{ t('defect.retestReproducible') }}</el-radio>
              <el-radio :value="2">{{ t('defect.retestFixed') }}</el-radio>
              <el-radio :value="3">{{ t('defect.retestInconclusive') }}</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="t('defect.retestReason')" :required="retestForm.conclusion === 2">
            <el-input v-model="retestForm.reason" type="textarea" :rows="3" :maxlength="500" show-word-limit
              :placeholder="t('defect.retestReasonPlaceholder')" data-test="defect-retest-reason" />
          </el-form-item>
          <el-form-item :label="t('defect.retestEvidence')">
            <el-input v-model="retestForm.evidence" :maxlength="500"
              :placeholder="t('defect.retestEvidencePlaceholder')" data-test="defect-retest-evidence" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button data-test="defect-retest-cancel" @click="retestConclusionVisible = false">{{ t('defect.cancel') }}</el-button>
          <el-button type="primary" :loading="retestSaving" data-test="defect-retest-submit" @click="submitRetestConclusion">
            {{ t('defect.retestSubmit') }}
          </el-button>
        </template>
      </el-dialog>

      <el-drawer draggable v-model="detailVisible" :title="t('defect.detailTitle')" size="720px" data-test="defect-detail-drawer">
        <template v-if="current">
          <el-descriptions :column="1" border class="defect-desc">
            <el-descriptions-item :label="t('defect.title')">
              <span data-test="defect-detail-title">{{ current.title }}</span>
            </el-descriptions-item>
            <el-descriptions-item :label="t('defect.severity')">
              <el-tag :type="severityTag(current.severity)" size="small">{{ DEFECT_SEVERITY_LABEL[current.severity] }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item :label="t('defect.status')">
              <el-tag :type="DEFECT_STATUS_TAG[current.status]" size="small" data-test="defect-detail-status">
                {{ DEFECT_STATUS_LABEL[current.status] }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item :label="t('defect.assignee')">{{ current.assigneeName || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('defect.reporter')">{{ current.reporterName || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('defect.case')">{{ current.caseId || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('defect.plan')">{{ current.planId || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('defect.externalKey')">{{ current.externalKey || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('defect.source')">
              <el-tag v-if="current.source === 2" size="small" type="warning" data-test="defect-detail-auto-tag">
                {{ t('defect.autoCreated') }}
              </el-tag>
              <span v-else>{{ t('defect.manualCreated') }}</span>
            </el-descriptions-item>
            <el-descriptions-item :label="t('defect.jiraSync')">
              <el-tooltip v-if="current.jiraSyncStatus === 2 && current.jiraSyncError"
                :content="current.jiraSyncError" placement="top">
                <el-tag size="small" :type="jiraSyncTag(current.jiraSyncStatus)" data-test="defect-detail-jira-tag">
                  {{ jiraSyncLabel(current.jiraSyncStatus) }}
                </el-tag>
              </el-tooltip>
              <el-tag v-else size="small" :type="jiraSyncTag(current.jiraSyncStatus)" data-test="defect-detail-jira-tag">
                {{ jiraSyncLabel(current.jiraSyncStatus) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item :label="t('defect.closedReason')">{{ current.closedReason || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('defect.description')">{{ current.description || '-' }}</el-descriptions-item>
            <el-descriptions-item :label="t('defect.steps')">
              <pre class="steps-pre">{{ current.stepsJson || '-' }}</pre>
            </el-descriptions-item>
            <el-descriptions-item :label="t('defect.createdAt')">{{ current.createdAt }}</el-descriptions-item>
            <el-descriptions-item :label="t('defect.updatedAt')">{{ current.updatedAt }}</el-descriptions-item>
          </el-descriptions>
          <div class="retest-block" data-test="defect-retest-block">
            <div class="retest-head">
              <span class="retest-title">{{ t('defect.retestTitle') }}</span>
              <el-tooltip :content="t('defect.retestClosedHint')" placement="top" :disabled="current.status !== 5">
                <span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :loading="retestLaunching"
                    :disabled="current.status === 5"
                    data-test="defect-retest-launch"
                    @click="launchRetest"
                  >
                    {{ t('defect.retestLaunch') }}
                  </el-button>
                </span>
              </el-tooltip>
              <el-button size="small" link type="primary" data-test="defect-retest-record" @click="openRetestConclusion">
                {{ t('defect.retestRecord') }}
              </el-button>
            </div>
            <div v-if="retestView?.planId" class="retest-plan" data-test="defect-retest-plan">
              <span class="retest-plan-label">{{ t('defect.retestPlan') }}</span>
              <el-link type="primary" data-test="defect-retest-plan-link" @click="openRetestPlan">
                {{ retestView.planName || '#' + retestView.planId }}
              </el-link>
              <el-tag v-if="retestView.planStatus" size="small" :type="planStatusTag(retestView.planStatus)" data-test="defect-retest-plan-status">
                {{ planStatusLabel(retestView.planStatus) }}
              </el-tag>
            </div>
            <div v-else class="retest-plan-empty" data-test="defect-retest-plan-empty">{{ t('defect.retestNoPlan') }}</div>
            <div class="retest-history-head">{{ t('defect.retestHistory') }}</div>
            <div v-if="retestHistoryShown.length === 0" class="retest-history-empty" data-test="defect-retest-history-empty">
              {{ t('defect.retestHistoryEmpty') }}
            </div>
            <el-timeline v-else class="retest-timeline" data-test="defect-retest-timeline">
              <el-timeline-item
                v-for="(h, i) in retestHistoryShown"
                :key="i"
                :timestamp="h.at"
                :type="retestConclusionTag(h.conclusion)"
              >
                <div class="retest-entry" data-test="defect-retest-entry">
                  <el-tag size="small" :type="retestConclusionTag(h.conclusion)">{{ retestConclusionLabel(h.conclusion) }}</el-tag>
                  <span class="retest-entry-plan">{{ h.planName || '#' + (h.planId ?? '-') }}</span>
                  <span class="retest-entry-operator">{{ h.operatorName || '-' }}</span>
                  <div v-if="h.reason" class="retest-entry-note">{{ h.reason }}</div>
                  <div v-if="h.evidence" class="retest-entry-note">{{ h.evidence }}</div>
                </div>
              </el-timeline-item>
            </el-timeline>
            <el-button v-if="retestHistoryRest > 0" size="small" link type="primary" data-test="defect-retest-more"
              @click="retestHistoryLimit += 20">
              {{ t('defect.retestMore', { n: retestHistoryRest }) }}
            </el-button>
            <div v-if="retestView?.reused" class="retest-message" data-test="defect-retest-message">{{ t('defect.retestLaunchReused') }}</div>
          </div>
          <div class="drawer-actions">
            <el-button
              v-for="s in nextActions(current.status)"
              :key="s"
              type="warning"
              data-test="defect-drawer-transition"
              @click="openTransition(current)"
            >
              {{ t('defect.toStatus', { label: DEFECT_STATUS_LABEL[s] }) }}
            </el-button>
          </div>
          <CommentPanel host-type="defect" :host-id="current?.id ?? null" />
        </template>
      </el-drawer>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useDraftGuard } from '@/composables/useDraftGuard'
import { useKeepAliveList } from '@/composables/useKeepAliveList'
import { useProjectPageContext } from '@/composables/useProjectPageContext'
import ColumnSettings from '@/components/ColumnSettings.vue'
import DataTablePage from '@/components/DataTablePage.vue'
import { useColumnConfig, type ColumnDef } from '@/composables/useColumnConfig'
import ProjectOwnerEcho from '@/components/ProjectOwnerEcho.vue'
import CaseSelect from '@/components/CaseSelect.vue'
import { ArrowDown, Download, Plus } from '@element-plus/icons-vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { hasQueryScope, lensEmptyCopy, listProjectScope, programIdParam, watchProgramLens } from '@/composables/useProgramLens'
import CommentPanel from '@/components/CommentPanel.vue'
import { getProjectMembers, type ProjectMember } from '@/api/project'
import { listPlans, planStatusLabel, planStatusTag } from '@/api/plan'
import { mergeRemoteOptions } from '@/utils/selectorRemote'
import { useObjectSync } from '@/composables/useObjectSync'

// : a landed defect write silently re-reads this list as-is —
// load(p = page.value) defaults to the current page (iron rule 2).
useObjectSync({
  watch: ['DEFECT_WRITE'],
  onSync: () => void load(),
})
import { bizErrorMsg } from '@/utils/bizError'
import { downloadBase64Xlsx } from '@/utils/exportDownload'
import {
  DEFECT_SEVERITY_LABEL,
  DEFECT_STATUS_LABEL,
  DEFECT_STATUS_TAG,
  createDefect,
  exportDefects,
  getDefectRetest,
  initiateDefectRetest,
  listDefectLibrary,
  recordDefectRetestConclusion,
  transitionDefect,
  updateDefect,
  type DefectLibraryView,
  type DefectRetestView,
  type DefectTransitionPayload,
} from '@/api/defectLibrary'
import FavoriteButton from '@/components/FavoriteButton.vue'
import { useFavoriteSet } from '@/composables/useFavoriteSet'
import { recordVisit } from '@/composables/useRecentVisits'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
// MP4-b header program lens (R30 set-dimension projection): the page
// reads the single source and NEVER owns a second program picker; the param
// and flip-watch fragments are single sourced in useProgramLens (R40).

/** Column defs of the defect library table (locked selection/row-actions
 *  columns stay out of the user-configurable set). */
const DEFECT_COLUMNS: ColumnDef[] = [
  { key: 'title', labelKey: 'defect.title', width: null },
  { key: 'severity', labelKey: 'defect.severity', width: 110 },
  { key: 'status', labelKey: 'defect.status', width: 100 },
  { key: 'assigneeName', labelKey: 'defect.assignee', width: 110 },
  { key: 'reporterName', labelKey: 'defect.reporter', width: 110 },
  { key: 'externalKey', labelKey: 'defect.externalKey', width: 160 },
  { key: 'jiraSync', labelKey: 'defect.jiraSync', width: 110 },
  { key: 'createdAt', labelKey: 'defect.createdAt', width: 160 },
]
/** Flexible columns fall back to min-width when no explicit width is set. */
const DEFECT_FLEX_MIN: Record<string, number> = { title: 200 }
/** Header-sortable columns: same set as the server-side SORT_KEY_MAP whitelist. */
const DEFECT_SORTABLE = ['title', 'severity', 'status', 'createdAt']
const colCfg = useColumnConfig('defect', DEFECT_COLUMNS)
/** Popover rows (column state merged with labelKey for rendering). */
const settingsRows = computed(() =>
  colCfg.state.columns.map((c) => ({ ...c, labelKey: DEFECT_COLUMNS.find((d) => d.key === c.key)!.labelKey })),
)

defineOptions({ name: 'DefectLibrary' })

const projects = computed(() => auth.projects)
const { projectId, followTick } = useProjectPageContext()
const rows = ref<DefectLibraryView[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const members = ref<ProjectMember[]>([])
const plans = ref<{ id: number; name: string }[]>([])
const planKeyword = ref('')
const planLoading = ref(false)
const PLAN_SEARCH_DEBOUNCE_MS = 250
let planSearchSeq = 0
let planSearchTimer: ReturnType<typeof setTimeout> | null = null
const saving = ref(false)

const filters = reactive<{ status: number | null; severity: number | null; keyword: string }>({
  status: null,
  severity: null,
  keyword: '',
})

// Column prop -> core SORT_COLUMNS whitelist key.
// Single source for the sortable-column decision and the request payload —
// columns outside the whitelist never emit sort params (no client-only fake sort).
const SORT_KEY_MAP: Record<string, string> = {
  title: 'title',
  severity: 'severity',
  status: 'status',
  createdAt: 'created_at',
}
const query = reactive<{ sortBy: string; sortDir: string }>({ sortBy: '', sortDir: '' })

const selection = ref<DefectLibraryView[]>([])
const exporting = ref(false)
const defectTableRef = ref<{ clearSelection: () => void }>()

function onSelectionChange(rowsSel: DefectLibraryView[]): void {
  selection.value = rowsSel
}

function clearPickedSelection(): void {
  selection.value = []
  defectTableRef.value?.clearSelection()
}

/* Filter-scope changes drop the checked rows: the picked set belongs to the
 * previous scope, and a count over hidden rows would mislead the export menu. */
function onFilterChange(): void {
  clearPickedSelection()
  void load(1)
}


async function onExport(mode: 'ids' | 'filter'): Promise<void> {
  if (!projectId.value || exporting.value) return
  if (mode === 'ids' && selection.value.length === 0) {
    ElMessage.warning(t('defect.exportNoSelection'))
    return
  }
  exporting.value = true
  try {
    const result = await exportDefects(mode === 'ids'
      ? { projectId: projectId.value, ids: selection.value.map((r) => r.id) }
      : {
          projectId: projectId.value,
          status: filters.status,
          severity: filters.severity,
          keyword: filters.keyword || undefined,
        })
    if (result.async) {
      ElMessage.success(t('defect.exportAsyncStarted', { n: result.total }))
    } else if (result.content) {
      downloadBase64Xlsx(result.content, result.fileName || t('defect.exportFile'))
      ElMessage.success(result.removed > 0
        ? t('defect.exportDoneRemoved', { total: result.total, removed: result.removed })
        : t('defect.exportDone', { n: result.total }))
    }
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('defect.exportFailed')))
  } finally {
    exporting.value = false
  }
}

const createVisible = ref(false)
const editVisible = ref(false)
const transitionVisible = ref(false)
const detailVisible = ref(false)
const current = ref<DefectLibraryView | null>(null)
const transitionTarget = ref<number>(2)
const transitionReason = ref('')

// Retest closure surface (launch batch, archive conclusions, timeline).
const retestView = ref<DefectRetestView | null>(null)
const retestLaunching = ref(false)
const retestConclusionVisible = ref(false)
const retestSaving = ref(false)
const retestHistoryLimit = ref(5)
const retestForm = reactive<{ conclusion: number; reason: string; evidence: string }>({
  conclusion: 2,
  reason: '',
  evidence: '',
})
const RETEST_CONCLUSION_KEYS: Record<number, string> = {
  1: 'defect.retestReproducible',
  2: 'defect.retestFixed',
  3: 'defect.retestInconclusive',
}
// Worst-scale guard: the server keeps up to 50 conclusions, the drawer opens
// the newest few and pages in 20 at a time (a long defect never floods the page).
const retestHistoryShown = computed(() => (retestView.value?.history ?? []).slice(0, retestHistoryLimit.value))
const retestHistoryRest = computed(() => Math.max(0, (retestView.value?.history?.length ?? 0) - retestHistoryShown.value.length))

function retestConclusionLabel(conclusion: number): string {
  return t(RETEST_CONCLUSION_KEYS[conclusion] || 'defect.retestInconclusive')
}

function retestConclusionTag(conclusion: number): 'danger' | 'success' | 'info' {
  return conclusion === 1 ? 'danger' : conclusion === 2 ? 'success' : 'info'
}

async function loadRetest(id: number): Promise<void> {
  try {
    retestView.value = await getDefectRetest(id)
  } catch {
    retestView.value = null
  }
}

async function launchRetest(): Promise<void> {
  if (!current.value || retestLaunching.value) return
  retestLaunching.value = true
  try {
    const view = await initiateDefectRetest(current.value.id)
    retestView.value = view
    // Launching bumps the defect version server-side; refresh the loaded row so
    // a conclusion recorded right after the launch does not conflict on a stale
    // version (the drawer sends the version it is showing).
    current.value = await getDetail(current.value.id)
    ElMessage.success(view.reused ? t('defect.retestLaunchReused') : t('defect.retestLaunchOk'))
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('defect.retestLaunchFail')))
  } finally {
    retestLaunching.value = false
  }
}

function openRetestConclusion(): void {
  retestForm.conclusion = 2
  retestForm.reason = ''
  retestForm.evidence = ''
  retestConclusionVisible.value = true
}

async function submitRetestConclusion(): Promise<void> {
  if (!current.value || retestSaving.value) return
  if (retestForm.conclusion === 2 && !retestForm.reason.trim()) {
    ElMessage.warning(t('defect.retestReasonRequired'))
    return
  }
  retestSaving.value = true
  try {
    const view = await recordDefectRetestConclusion(current.value.id, {
      conclusion: retestForm.conclusion,
      version: current.value.version,
      reason: retestForm.reason.trim() || null,
      evidence: retestForm.evidence.trim() || null,
    })
    retestView.value = view
    retestConclusionVisible.value = false
    ElMessage.success(t('defect.retestOk'))
    const detail = await getDetail(current.value.id)
    current.value = detail
    load()
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('defect.retestFail')))
  } finally {
    retestSaving.value = false
  }
}

function openRetestPlan(): void {
  const planId = retestView.value?.planId
  if (!planId) return
  void router.push({ path: '/plans', query: { id: String(planId) } })
}


const favSet = useFavoriteSet('defect')

const form = reactive<{
  title: string
  severity: number
  assigneeId: number | null
  caseId: number | null
  planId: number | null
  externalKey: string
  description: string
  stepsJson: string
}>({ title: '', severity: 2, assigneeId: null, caseId: null, planId: null, externalKey: '', description: '', stepsJson: '' })

const editForm = reactive<{
  title: string
  severity: number
  assigneeId: number | null
  externalKey: string
  description: string
  stepsJson: string
}>({ title: '', severity: 2, assigneeId: null, externalKey: '', description: '', stepsJson: '' })

const formRef = ref<FormInstance>()
const editFormRef = ref<FormInstance>()


const defectCreateGuard = useDraftGuard(form as unknown as Record<string, unknown>, () => {
  Object.assign(form, { title: '', severity: 2, assigneeId: null, caseId: null, planId: null, externalKey: '', description: '', stepsJson: '' })
})
const defectEditGuard = useDraftGuard(editForm as unknown as Record<string, unknown>, () => {
  Object.assign(editForm, { title: '', severity: 2, assigneeId: null, externalKey: '', description: '', stepsJson: '' })
})
const rules: FormRules = {
  title: [{ required: true, message: t('defect.titleRequired'), trigger: 'blur' }],
  severity: [{ required: true, message: t('defect.severityRequired'), trigger: 'change' }],
}


function nextActions(status: number): number[] {
  const map: Record<number, number[]> = { 1: [2], 2: [3], 3: [4], 4: [5, 6], 5: [], 6: [2] }
  return map[status] || []
}

function needReason(to: number): boolean {
  return to === 5 || to === 6
}

function severityTag(severity: number): 'danger' | 'warning' | 'primary' | 'info' {
  return severity === 1 ? 'danger' : severity === 2 ? 'warning' : severity === 3 ? 'primary' : 'info'
}


function jiraSyncTag(status: number): 'info' | 'success' | 'danger' {
  return status === 1 ? 'success' : status === 2 ? 'danger' : 'info'
}

function jiraSyncLabel(status: number): string {
  return status === 1 ? t('defect.jiraSyncSuccess') : status === 2 ? t('defect.jiraSyncFailed') : t('defect.jiraSyncNone')
}

async function load(p = page.value): Promise<void> {
  const scope = listProjectScope(projectId.value)
  if (scope == null) return
  page.value = p
  loading.value = true
  try {
    const res = await listDefectLibrary({
      projectId: scope,
      status: filters.status,
      severity: filters.severity,
      keyword: filters.keyword || null,
      page: page.value,
      size: size.value,
      sortBy: query.sortBy || undefined,
      sortDir: query.sortDir || undefined,
      // Lens on → programId conjuncts the explicit projectId server-side;
      // lens off → the key is dropped entirely (MP3b-2 lens contracts).
      programId: programIdParam(),
    })
    rows.value = res.list || []
    total.value = res.total || 0
  } catch {
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

/** Header sort: forward the whitelisted key to the server (ORDER BY happens in SQL);
 * clearing a sort falls back to the backend default order; page resets to 1. */
function onSortChange({ prop, order }: { prop: string; order: string | null }): void {
  if (order === null) {
    query.sortBy = ''
    query.sortDir = ''
    page.value = 1
    void load()
    return
  }
  const key = SORT_KEY_MAP[prop]
  if (!key) {
    void load()
    return
  }
  query.sortBy = key
  query.sortDir = order === 'ascending' ? 'asc' : 'desc'
  page.value = 1
  void load()
}

async function loadOptions(): Promise<void> {
  if (!projectId.value) return
  members.value = (await getProjectMembers(projectId.value)) as ProjectMember[]
  await searchPlans()
}

/**
 * Server-side plan search (debounced while typing). A narrowed page replaces
 * the option list; the picked plan is merged back in front so the edit form
 * never loses its label. Responses apply in order — a slow earlier request
 * never overwrites a newer page.
 */
function onPlanRemoteSearch(keyword: string): void {
  planKeyword.value = keyword
  if (planSearchTimer !== null) clearTimeout(planSearchTimer)
  planSearchTimer = setTimeout(() => {
    planSearchTimer = null
    void searchPlans()
  }, PLAN_SEARCH_DEBOUNCE_MS)
}

async function searchPlans(): Promise<void> {
  const pid = projectId.value
  if (pid == null) return
  const seq = ++planSearchSeq
  planLoading.value = true
  try {
    const planRes = await listPlans({
      projectId: pid,
      keyword: planKeyword.value.trim() || undefined,
      page: 1,
      size: 50,
    })
    if (seq !== planSearchSeq) return
    const page = (planRes.list || []).map((p) => ({ id: p.id, name: p.name }))
    plans.value = mergeRemoteOptions(page, form.planId, plans.value)
  } catch (err: any) {
    if (seq === planSearchSeq) ElMessage.warning(err?.message || t('defect.planLoadFailed'))
  } finally {
    if (seq === planSearchSeq) planLoading.value = false
  }
}

onBeforeUnmount(() => {
  if (planSearchTimer !== null) clearTimeout(planSearchTimer)
})


function openCreate(): void {
  createVisible.value = true
  defectCreateGuard.snapshot()
}

async function submitCreate(): Promise<void> {
  if (!projectId.value || !formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await createDefect({
      projectId: projectId.value,
      title: form.title,
      severity: form.severity,
      assigneeId: form.assigneeId,
      caseId: form.caseId,
      planId: form.planId,
      externalKey: form.externalKey || null,
      description: form.description || null,
      stepsJson: form.stepsJson || null,
    })
    ElMessage.success(t('defect.createOk'))
    createVisible.value = false
    defectCreateGuard.discard()
    load(1)
  } catch (e: unknown) {
    ElMessage.error((e as { msg?: string })?.msg || t('defect.createFail'))
  } finally {
    saving.value = false
  }
}

async function openEdit(row: DefectLibraryView): Promise<void> {
  const detail = row.id ? await getDetail(row.id) : row
  Object.assign(editForm, {
    title: detail.title,
    severity: detail.severity,
    assigneeId: detail.assigneeId,
    externalKey: detail.externalKey || '',
    description: detail.description || '',
    stepsJson: detail.stepsJson || '',
  })
  current.value = detail
  editVisible.value = true
  defectEditGuard.snapshot()
}

async function submitEdit(): Promise<void> {
  if (!editFormRef.value || !current.value) return
  const valid = await editFormRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await updateDefect(current.value.id, {
      title: editForm.title,
      severity: editForm.severity,
      assigneeId: editForm.assigneeId,
      externalKey: editForm.externalKey || null,
      description: editForm.description || null,
      stepsJson: editForm.stepsJson || null,
      version: current.value.version,
    })
    ElMessage.success(t('defect.editOk'))
    editVisible.value = false
    defectEditGuard.discard()
    load()
  } catch (e: unknown) {
    ElMessage.error((e as { msg?: string })?.msg || t('defect.editFail'))
  } finally {
    saving.value = false
  }
}

async function getDetail(id: number): Promise<DefectLibraryView> {
  const { getDefect } = await import('@/api/defectLibrary')
  return getDefect(id)
}

function openDetail(id: number): void {
  retestView.value = null
  retestHistoryLimit.value = 5
  void getDetail(id).then((d) => {
    current.value = d
    detailVisible.value = true
    if (d) recordVisit('defect', id, d.title)
    void loadRetest(id)
  })
}

function openTransition(row: DefectLibraryView): void {
  current.value = row
  transitionTarget.value = nextActions(row.status)[0] || 2
  transitionReason.value = ''
  transitionVisible.value = true
}

async function submitTransition(): Promise<void> {
  if (!current.value) return
  if (needReason(transitionTarget.value) && !transitionReason.value.trim()) {
    ElMessage.warning(t('defect.closedReasonRequired'))
    return
  }
  saving.value = true
  try {
    const payload: DefectTransitionPayload = {
      toStatus: transitionTarget.value,
      version: current.value.version,
    }
    if (needReason(transitionTarget.value)) {
      payload.closedReason = transitionReason.value.trim()
    }
    await transitionDefect(current.value.id, payload)
    ElMessage.success(t('defect.transitionOk'))
    transitionVisible.value = false
    detailVisible.value = false
    load()
  } catch (e: unknown) {
    ElMessage.error((e as { msg?: string })?.msg || t('defect.transitionFail'))
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  if (typeof route.query.keyword === 'string' && route.query.keyword) {
    filters.keyword = route.query.keyword
  }
  if (projectId.value) await loadOptions()
  // A lens-only landing (deep link with the project segment cleared) still
  // resolves the program-wide anchor, so the list fetch uses the shared
  // scope predicate instead of a bare project test (R40 single source).
  if (hasQueryScope(projectId.value)) await load(1)
  void favSet.reload()
})

watch(followTick, () => {
  if (!hasQueryScope(projectId.value)) return
  if (projectId.value) void Promise.all([loadOptions(), favSet.reload()])
  void load(1)
})

// Header lens flip (pick / switch / detach) → refetch the visible segment from
// page 1, same posture as the project-header followTick reload above.
watchProgramLens(() => void load(1), () => hasQueryScope(projectId.value))

useKeepAliveList(async () => {
  if (typeof route.query.keyword === 'string' && route.query.keyword) {
    filters.keyword = route.query.keyword
  }
  if (!hasQueryScope(projectId.value)) return
  if (projectId.value) await Promise.all([loadOptions(), load(), favSet.reload()])
  else await load()
})

const hasActiveFilter = computed(() => filters.status !== null || filters.severity !== null || filters.keyword.trim() !== '')

// Empty-state copy : the three branches live once in useProgramLens.
const emptyCopy = computed(() =>
  lensEmptyCopy({ translate: t, titleKey: 'defect.lensEmptyTitle', emptyKey: 'common.emptyNoData', filtered: hasActiveFilter.value }),
)
function clearDefectFilters(): void { filters.status = null; filters.severity = null; filters.keyword = ''; load(1) }
</script>

<style scoped>
.defect-form .el-form-item {
  margin-bottom: 16px;
}
.transition-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 12px;
}
.transition-row .label {
  width: 90px;
  flex-shrink: 0;
  line-height: 32px;
  color: var(--el-text-color-secondary);
}
.reason-row .label {
  line-height: 22px;
}
.steps-pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.drawer-actions {
  margin-top: 16px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.retest-block {
  margin-top: 16px;
  padding-top: 12px;
  border-top: 1px solid var(--el-border-color-lighter);
}
.retest-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.retest-title {
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.retest-plan {
  margin-top: 8px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.retest-plan-label,
.retest-plan-empty,
.retest-history-empty {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.retest-history-head {
  margin-top: 12px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.retest-timeline {
  margin-top: 8px;
}
.retest-entry {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.retest-entry-plan,
.retest-entry-operator {
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.retest-entry-note {
  width: 100%;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  white-space: pre-wrap;
  word-break: break-all;
}
.retest-message {
  margin-top: 8px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
</style>
