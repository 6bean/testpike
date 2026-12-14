<template>
  <div class="page-root doc-list-page" data-test="doc-list-page">
    <div class="page-card">
      <!-- IA fix (R21 merge form, vision round): the upload action
 rides the filter-bar trailing slot (page-level variant action, ahead
 of the view-state refresh button, never adjacent to the query submit);
 the emptied page-header row is removed entirely (R23 shell strip). the
 project rides the global header context (page selector removed). -->
      <div class="filter-bar" data-test="documentlistview-filter-bar">
        <el-select
          v-model="filters.status"
          :placeholder="t('document.statusAll')"
          clearable
          filterable
          style="width: 130px"
          data-test="doc-filter-status"
          @change="load(1)"
        >
          <el-option v-for="(label, s) in statusOptions" :key="s" :label="label" :value="Number(s)" />
        </el-select>
        <el-select
          v-model="filters.category"
          :placeholder="t('document.categoryAll')"
          clearable
          filterable
          style="width: 130px"
          data-test="doc-filter-category"
          @change="load(1)"
        >
          <DocumentCategoryOptions />
        </el-select>
        <el-select
          v-model="filters.setId"
          :placeholder="t('document.setAll')"
          clearable
          filterable
          style="width: 150px"
          data-test="doc-filter-set"
          @change="load(1)"
        >
          <el-option v-for="s in docSets" :key="s.id" :label="setFilterLabel(s)" :value="s.id" />
        </el-select>
        <el-input
          v-model="filters.keyword"
          :placeholder="t('document.searchPlaceholder')"
          clearable
          style="width: 180px"
          data-test="doc-filter-keyword"
          @keyup.enter="load(1)"
          @clear="load(1)"
        />
        <!-- migration batch (R21 revision 2): the query submit belongs inline at the
 end of the filter group, not in the header band; refresh is a
 view-state action and rides the trailing slot. Anchors unchanged. -->
        <el-button :icon="Search" data-test="doc-search-btn" @click="load(1)">{{ t('document.search') }}</el-button>
        <div class="filter-bar-actions">
          <el-tooltip :content="t('components.ownerEcho.pickInHeader')" placement="bottom" :disabled="!!projectId">
            <span>
              <el-button
                v-if="canWrite"
                type="primary"
                plain
                :icon="Upload"
                :disabled="!projectId"
                data-test="doc-upload-btn"
                @click="openUpload"
              >
                {{ t('document.upload') }}
              </el-button>
            </span>
          </el-tooltip>
          <el-button data-test="doc-set-manage-btn" :disabled="!projectId" @click="setManageVisible = true">{{ t('document.setManage') }}</el-button>
          <el-button :icon="Refresh" data-test="doc-refresh-btn" @click="load()">{{ t('document.refresh') }}</el-button>
        </div>
      </div>

      <!-- Bundling bar (R21 fourth revision): conditional on the checked
           rows, so it never blocks the merged filter band; writers only. -->
      <div v-if="selectedRows.length && canWrite" class="set-batch-bar" data-test="doc-set-batch-bar">
        <span class="set-batch-count">{{ t('document.selectedCount', { n: selectedRows.length }) }}</span>
        <el-button size="small" type="primary" plain data-test="doc-set-assign-btn" @click="openAssignDialog">
          {{ t('document.assignToSet') }}
        </el-button>
        <el-tooltip :content="t('document.unassignTip')" :disabled="selectedInSetCount > 0" placement="top">
          <span>
            <el-button
              size="small"
              :disabled="selectedInSetCount === 0"
              data-test="doc-set-unassign-btn"
              @click="unassignSelected"
            >{{ t('document.unassignFromSet') }}</el-button>
          </span>
        </el-tooltip>
        <el-tooltip :content="selectedRows.length >= 2 ? t('document.extractJointNeedOneSet') : t('document.extractJointTip')" :disabled="jointExtractSetId !== null" placement="top">
          <span>
            <el-button
              size="small"
              type="primary"
              plain
              data-test="doc-set-joint-extract-btn"
              :disabled="jointExtractSetId === null"
              :loading="jointExtractBusy"
              @click="jointExtract"
            >{{ t('document.extractJoint') }}</el-button>
          </span>
        </el-tooltip>
        <el-button size="small" data-test="doc-clear-selection-btn" @click="clearPickedSelection">
          {{ t('common.clearSelection') }}
        </el-button>
      </div>

      <el-alert
        v-if="!canWrite && projectId"
        type="info"
        :closable="false"
        class="readonly-hint"
        data-test="doc-readonly-hint"
        :title="t('document.readonlyHint')"
      />

      <TableSkeleton v-if="loading && !rows.length" :cols="10" data-test="documentlistview-skeleton" />
      <!-- Main doc list: header sort is server-side — every
 sortable column below carries a SORT_KEY_MAP key and the ORDER BY happens
 in core SQL over the whole project window. The secondary table
 (doc-change-table) talks to a different endpoint and stays
 outside this sort contract ( exemption). -->
<!-- tp-column-config-exempt: the document ledger table pairs each row with a
      change-diff expandable sub-table; a hideable-columns panel would let users
      strip the lineage/diff affordance that keys this surface (AL batch note). -->
      <el-table ref="docTableRef" border :data="rows" data-test="doc-table" class="data-table" row-key="id"
        @sort-change="onSortChange" @selection-change="onSelectionChange" v-else>
        <el-table-column type="selection" reserve-selection width="46" :selectable="() => canWrite" data-test="doc-select-col" />
        <el-table-column prop="name" :label="t('document.name')" min-width="220" show-overflow-tooltip
          sortable="custom" />
        <!-- Lineage column: versions of one logical document share a group id;
             the ordinal and the group size are computed server-side and only
             rendered here (no client re-derivation, no cross-page guessing). -->
        <el-table-column prop="lineageSeq" :label="t('document.lineage')" width="132" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.lineageSize > 1" size="small" type="warning">
              {{ t('document.lineageVersion', { n: row.lineageSeq, total: row.lineageSize }) }}
            </el-tag>
            <el-tag v-else-if="row.lineageSize === 1" size="small">
              {{ t('document.lineageSingle') }}
            </el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="fileType" :label="t('document.fileType')" width="100" align="center"
          sortable="custom">
          <template #default="{ row }">
            <el-tag size="small">{{ row.fileType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="sizeBytes" :label="t('document.size')" width="110" align="right"
          sortable="custom">
          <template #default="{ row }">{{ fmtDocSize(row.sizeBytes) }}</template>
        </el-table-column>
        <el-table-column prop="chunkCount" :label="t('document.chunkCount')" width="110" align="center"
          sortable="custom" />
        <el-table-column prop="category" :label="t('document.category')" width="150" align="center"
          sortable="custom">
          <template #default="{ row }">
            <!-- Inline category edit for writers: optimistic lock decision lives
                 server-side only (stale = 40901 with a readable message naming
                 the current version); readers keep the plain tag. -->
            <el-select
              v-if="canWrite"
              :model-value="row.category || 'TEST_SPEC'"
              size="small"
              filterable
              data-test="doc-category-edit"
              @change="(val: string) => changeCategory(row, val)"
            >
              <DocumentCategoryOptions />
            </el-select>
            <el-tag v-else :type="docCategoryTagType(row.category)" size="small" data-test="doc-category-tag">
              {{ docCategoryLabel(row.category) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('document.setCol')" width="150" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.setId" size="small" type="info" data-test="doc-set-tag">{{ setNameOf(row.setId) }}</el-tag>
            <span v-else data-test="doc-set-none">{{ t('document.setNone') }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('document.usage')" width="260" align="center">
          <template #default="{ row }">
            <!-- Per-document usage switches (row-scoped): all three values go in
                 one call; disabled for non-writers, effect explained on hover. -->
            <div class="doc-usage-cell" data-test="doc-usage-cell">
              <el-checkbox
                :model-value="row.useForExtraction"
                :disabled="!canWrite"
                data-test="doc-usage-extract"
                @change="(v: boolean) => changeUsage(row, 'useForExtraction', v)"
              >
                <el-tooltip :content="t('document.usageExtractTip')" placement="top">
                  <span class="doc-usage-label">{{ t('document.usageExtract') }}</span>
                </el-tooltip>
              </el-checkbox>
              <el-checkbox
                :model-value="row.useInCasePrompt"
                :disabled="!canWrite"
                data-test="doc-usage-prompt"
                @change="(v: boolean) => changeUsage(row, 'useInCasePrompt', v)"
              >
                <el-tooltip :content="t('document.usagePromptTip')" placement="top">
                  <span class="doc-usage-label">{{ t('document.usagePrompt') }}</span>
                </el-tooltip>
              </el-checkbox>
              <el-checkbox
                :model-value="row.useInGrounding"
                :disabled="!canWrite"
                data-test="doc-usage-grounding"
                @change="(v: boolean) => changeUsage(row, 'useInGrounding', v)"
              >
                <el-tooltip :content="t('document.usageGroundingTip')" placement="top">
                  <span class="doc-usage-label">{{ t('document.usageGrounding') }}</span>
                </el-tooltip>
              </el-checkbox>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="status" :label="t('document.status')" width="120" align="center"
          sortable="custom">
          <template #default="{ row }">
            <el-tooltip v-if="row.status === 2 && row.errorMsg" :content="row.errorMsg" placement="top">
              <el-tag :type="docStatusTag(row.status)" size="small" data-test="doc-status-tag">
                {{ statusLabel(row.status) }}
              </el-tag>
            </el-tooltip>
            <el-tag v-else :type="docStatusTag(row.status)" size="small" data-test="doc-status-tag">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('document.failReason')" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.status === 2" class="error-text" data-test="doc-error-msg">{{ row.errorMsg || '-' }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="fileHash" :label="t('document.fileHash')" width="130" sortable="custom">
          <template #default="{ row }">
            <el-tooltip :content="row.fileHash" placement="top">
              <span class="hash-text">{{ row.fileHash ? row.fileHash.slice(0, 10) : '-' }}</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column :label="t('document.operation')" width="250" fixed="right">
          <template #default="{ row }">
            <RowActions
              v-if="docRowActions(row).length"
              :actions="docRowActions(row)"
              @command="(k: string) => onDocRowCmd(k, row)"
            />
            <span v-else>-</span>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty :description="t('document.emptyNoData')">
            <el-button v-if="canWrite" type="primary" plain data-test="doc-empty-upload" :disabled="!projectId" @click="openUpload">
              {{ t('document.upload') }}
            </el-button>
          </el-empty>
        </template>
      </el-table>

      <div class="pagination-bar">
        <el-pagination v-if="total > 0"
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          data-test="doc-pagination"
          @current-change="load()"
          @size-change="load(1)"
        />
      </div>

   
      <div v-if="projectId" class="change-panel" data-test="doc-change-panel">
        <div class="change-panel-header">
          <h3 class="change-panel-title">{{ t('document.changePanelTitle') }}</h3>
          <el-select
            v-model="changeFilters.status"
            :placeholder="t('document.changeStatusAll')"
            clearable
            style="width: 130px"
            data-test="doc-change-filter-status"
            @change="loadChanges(1)"
          >
            <el-option :label="t('document.changeStatusPending')" :value="0" />
            <el-option :label="t('document.changeStatusHandled')" :value="1" />
          </el-select>
          <el-button :icon="Refresh" size="small" data-test="doc-change-refresh-btn" @click="loadChanges()">
            {{ t('document.refresh') }}
          </el-button>
        </div>
        <el-alert
          v-if="changePendingCount > 0"
          type="warning"
          :closable="false"
          class="change-pending-alert"
          data-test="doc-change-pending-alert"
          :title="t('document.changePendingTip', { n: changePendingCount })"
        />
        <el-table border :data="changeRows" data-test="doc-change-table" class="data-table" row-key="id" @expand-change="onChangeRowExpand">
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="change-detail" data-test="doc-change-detail">
                <div v-if="!row.chapterLocatable" class="change-fulltext" data-test="doc-change-fulltext-tip">
                  {{ t('document.changeFulltextTip') }}
                </div>
                <el-table border :data="row.changes" size="small" data-test="doc-change-items">
                  <el-table-column :label="t('document.changeChapter')" min-width="160">
                    <template #default="{ row: item }">
                      <span data-test="doc-change-chapter">{{ item.chapter || t('document.changeChapterNone') }}</span>
                    </template>
                  </el-table-column>
                  <el-table-column :label="t('document.changeType')" width="100" align="center">
                    <template #default="{ row: item }">
                      <el-tag :type="item.changeType === 'delete' ? 'danger' : item.changeType === 'add' ? 'success' : 'warning'" size="small" data-test="doc-change-type">
                        {{ changeTypeLabel(item.changeType) }}
                      </el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column :label="t('document.changeReqCount')" width="110" align="center">
                    <template #default="{ row: item }">
                      <span data-test="doc-change-reqcount">{{ item.requirementIds?.length || 0 }}</span>
                    </template>
                  </el-table-column>
                  <el-table-column :label="t('document.changeCaseCount')" width="110" align="center">
                    <template #default="{ row: item }">
                      <span data-test="doc-change-casecount">{{ item.caseIds?.length || 0 }}</span>
                    </template>
                  </el-table-column>
                </el-table>
                <!-- Affected-case extension (resolved lazily on expand, bounded;
                     bare ids only would not answer "which case do I re-check") -->
                <div v-if="affectedCasesOf(row).length" class="change-affected" data-test="doc-change-affected">
                  <span class="change-affected-title">{{ t('document.affectedCasesTitle') }}</span>
                  <el-tag
                    v-for="c in affectedCasesOf(row)"
                    :key="c.id"
                    size="small"
                    type="info"
                    class="change-case-chip"
                    data-test="doc-change-case-chip"
                  >{{ c.title || `#${c.id} ${t('document.affectedCaseMissing')}` }}</el-tag>
                </div>
                <!-- Pre-generated revision-draft receipt (counts + one-click
                     door into the conversation holding the pending drafts;
                     nothing applies itself — confirmation stays human) -->
                <el-alert
                  v-if="draftReceipts[row.id]"
                  type="success"
                  :closable="false"
                  class="change-draft-receipt"
                  data-test="doc-change-draft-receipt"
                  :title="draftReceiptText(draftReceipts[row.id])"
                >
                  <el-button
                    v-if="draftReceipts[row.id].sessionId"
                    size="small"
                    type="primary"
                    plain
                    data-test="doc-change-draft-go"
                    @click="goDraftSession(draftReceipts[row.id].sessionId)"
                  >{{ t('document.changePregenGo') }}</el-button>
                </el-alert>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="t('document.changeDocs')" min-width="200">
            <template #default="{ row }">
              <span data-test="doc-change-docs">#{{ row.oldDocumentId }} → #{{ row.newDocumentId }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('document.changeCountCol')" width="100" align="center">
            <template #default="{ row }">
              <span data-test="doc-change-count">{{ row.changes?.length || 0 }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('document.status')" width="110" align="center">
            <template #default="{ row }">
              <el-tag :type="row.status === 0 ? 'warning' : 'success'" size="small" data-test="doc-change-status">
                {{ row.statusLabel }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="createdAt" :label="t('document.changeCreatedAt')" width="170" />
          <el-table-column :label="t('document.changeHandledAt')" width="170">
            <template #default="{ row }">
              <span data-test="doc-change-handledat">{{ row.handledAt || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('document.changeNoteCol')" min-width="160" show-overflow-tooltip>
            <template #default="{ row }">
              <span data-test="doc-change-note">{{ row.handleNote || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('document.operation')" width="230" fixed="right">
            <template #default="{ row }">
              <el-button
                v-if="canWrite && row.status === 0"
                size="small"
                plain
                data-test="doc-change-pregen-btn"
                :loading="pregenBusyId === row.id"
                @click="handlePregenRow(row)"
              >{{ t('document.changePregen') }}</el-button>
              <el-button
                v-if="canWrite && row.status === 0"
                size="small"
                type="primary"
                plain
                data-test="doc-change-handle-btn"
                @click="handleChangeRow(row)"
              >
                {{ t('document.changeHandle') }}
              </el-button>
              <span v-else-if="row.status === 1">-</span>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty :description="t('document.changeEmpty')" data-test="doc-change-empty" />
          </template>
        </el-table>
        <div class="pagination-bar">
          <el-pagination
            v-if="changeTotal > 0"
            v-model:current-page="changePage"
            v-model:page-size="changeSize"
            :total="changeTotal"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next"
            data-test="doc-change-pagination"
            @current-change="loadChanges()"
            @size-change="loadChanges(1)"
          />
        </div>
      </div>

   <!-- The in-page contract panel retired here (its full entry set — upload,
           URL pull, endpoint ledger, version compare, generate suggestion — now
           lives on the interface inventory page, one surface, no twins). Keep an
           honest guidance line so the moved entrance stays findable. -->
      <div v-if="projectId" class="contract-moved-hint" data-test="doc-contract-moved-hint">
        <span class="contract-moved-text">{{ t('document.specPanelGone') }}</span>
        <el-button size="small" text type="primary" data-test="doc-contract-goto-btn" @click="goInventory">
          {{ t('document.specPanelGoneBtn') }}
        </el-button>
      </div>

      <FileUploadDialog
        v-model="uploadDialogVisible"
        :title="t('document.upload')"
        :accept="DOC_ACCEPT"
        :max-size-mb="DOC_MAX_SIZE_MB"
        :tip="t('uploadDialog.docTip')"
        :submit-text="t('document.upload')"
        :submit-error="uploadSubmitError"
        :multiple="true"
        :upload-fn="doUpload"
        :batch-upload-fn="doBatchUpload"
        @uploaded="onUploaded"
      >
        <!-- IA fix: the upload category belongs to the upload action, so it
 lives inside the dialog instead of competing in the page header. -->
        <template #extra>
          <!-- ownership echo (iron rule 1): read-only, single-sourced from the
 header context; uploads land on the visible project segment -->
          <ProjectOwnerEcho />
          <div class="upload-category-row" data-test="doc-upload-category-row">
            <span class="upload-category-label">{{ t('document.category') }}</span>
            <el-select
              v-model="uploadCategory"
              :placeholder="t('document.category')"
              style="width: 160px"
              filterable
              data-test="doc-category-select"
            >
              <DocumentCategoryOptions />
            </el-select>
            <!-- Upload-set door (user report 11-28): the set is required and
                 sits beside the category in the same row; the inline create
                 reuses the docSets API single source, so a user with no set
                 is never dead-ended. -->
            <span class="upload-category-label is-required" data-test="doc-upload-set-required-mark">{{ t('document.uploadSet') }}</span>
            <el-select
              v-model="uploadSetId"
              :placeholder="t('document.uploadSet')"
              style="width: 180px"
              filterable
              data-test="doc-upload-set-select"
            >
              <el-option
                v-for="s in uploadSets"
                :key="s.id"
                :label="s.name"
                :value="s.id"
              />
            </el-select>
            <el-button
              text
              type="primary"
              size="small"
              data-test="doc-upload-set-create"
              @click="createSetInline"
            >+ {{ t('document.uploadSetCreate') }}</el-button>
          </div>
        </template>
      </FileUploadDialog>

      <ExtractPreviewDialog
        v-model="extractVisible"
        :doc="extractDoc"
        :can-write="canWrite"
        @updated="load()"
      />

      <!-- Image-parse revisit door (R67): run list + per-run cursor replay
           through the SHARED RunHistoryDialog chain, same base as the
           survey / probe / extraction doors (R40, no second tail). The
           retention pointer names the standing stream-retention key. -->
      <RunHistoryDialog
        v-model="parseHistVisible"
        :load-runs="loadImageParseRuns"
        :fetch-frames="fetchImageParseFrames"
        retention-param="ai.stream.event-retention-days"
      />

      <!-- Picture-text confirmation queue: one-click answers for
           low-confidence image-text matches; deep-linkable via ?imgQueue=
           so the queue stays reachable after leaving the page (R67). -->
      <ImageLinkQueueDialog
        v-model="imgQueueVisible"
        :doc-id="imgQueueDoc?.id ?? null"
        :doc-name="imgQueueDoc?.name ?? ''"
        :can-write="canWrite"
      />

      <!-- Bundling door: one dialog, one click — pick an existing set or
           type a new name (create + bundle in the same submit). The two
           paths clear each other so a submit is never ambiguous. -->
      <el-dialog v-model="assignVisible" :title="t('document.assignDialogTitle')" class="tp-dialog--sm" data-test="doc-assign-dialog">
        <div class="assign-field">
          <div class="assign-field-label">{{ t('document.assignPickExisting') }}</div>
          <el-select
            v-model="assignTargetId"
            filterable
            clearable
            :placeholder="t('document.assignPickPlaceholder')"
            style="width: 100%"
            data-test="doc-assign-pick"
            @change="assignNewName = ''"
          >
            <el-option v-for="s in docSets" :key="s.id" :label="setOptionLabel(s)" :value="s.id" />
          </el-select>
        </div>
        <div class="assign-field">
          <div class="assign-field-label">{{ t('document.assignCreateNew') }}</div>
          <el-input
            v-model="assignNewName"
            maxlength="60"
            clearable
            :placeholder="t('document.assignNewPlaceholder')"
            data-test="doc-assign-newname"
            @input="assignTargetId = null"
          />
        </div>
        <template #footer>
          <el-button data-test="doc-assign-cancel" @click="assignVisible = false">{{ t('document.cancel') }}</el-button>
          <el-button
            type="primary"
            :loading="assignBusy"
            :disabled="!assignReady"
            data-test="doc-assign-confirm"
            @click="confirmAssign"
          >{{ t('document.assignConfirm') }}</el-button>
        </template>
      </el-dialog>

      <!-- Delete confirmation with explicit derived-asset choices: the
           knowledge copies derived from the document always leave with it
           (fixed checked, not uncheckable); requirement points and their
           linked cases are the caller's call, each with its live count. -->
      <el-dialog
        v-model="deleteDialogVisible"
        :title="t('document.delete')"
        class="tp-dialog--sm"
        data-test="doc-delete-dialog"
      >
        <div class="doc-delete-summary" data-test="doc-delete-summary">
          {{ deleteTarget ? t('document.deleteConfirm', { name: deleteTarget.name, chunks: deleteTarget.chunkCount }) : '' }}
        </div>
        <div class="doc-delete-options">
          <el-checkbox :model-value="true" disabled data-test="doc-delete-knowledge">
            {{ t('document.deleteKnowledgeOption', { n: deleteImpact?.knowledgeCount ?? 0 }) }}
          </el-checkbox>
          <el-checkbox
            v-model="deleteOptions.deleteRequirements"
            :disabled="deleteImpactLoading || !deleteImpact?.requirementCount"
            data-test="doc-delete-requirements"
          >
            {{ t('document.deleteRequirementOption', { n: deleteImpact?.requirementCount ?? 0 }) }}
          </el-checkbox>
          <el-checkbox
            v-model="deleteOptions.deleteCases"
            :disabled="deleteImpactLoading || !deleteImpact?.caseCount"
            data-test="doc-delete-cases"
          >
            {{ t('document.deleteCaseOption', { n: deleteImpact?.caseCount ?? 0 }) }}
          </el-checkbox>
        </div>
        <div class="doc-delete-note" data-test="doc-delete-auto-note">{{ t('document.deleteAutoNote') }}</div>
        <div
          v-if="deleteOptions.deleteRequirements && !deleteOptions.deleteCases"
          class="doc-delete-note"
          data-test="doc-delete-unlink-note"
        >{{ t('document.deleteUnlinkNote') }}</div>
        <template #footer>
          <el-button data-test="doc-delete-cancel" @click="deleteDialogVisible = false">{{ t('document.cancel') }}</el-button>
          <el-button
            type="danger"
            :loading="deleteBusy"
            data-test="doc-delete-confirm"
            @click="confirmRemoveDoc"
          >{{ t('document.confirmDelete') }}</el-button>
        </template>
      </el-dialog>

      <DocSetManagerDrawer
        v-model="setManageVisible"
        :project-id="projectId"
        :can-write="canWrite"
        @view-docs="onDocSetViewDocs"
        @extract-set="onDocSetExtract"
      />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useAuthStore } from '@/stores/auth'
import { useKeepAliveList } from '@/composables/useKeepAliveList'
import { useProjectPageContext } from '@/composables/useProjectPageContext'
import { Refresh, Search, Upload } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { TableInstance } from 'element-plus'
import { bizErrorMsg } from '@/utils/bizError'
import { listRequirementIdsBySource } from '@/api/requirement'
import { classifyUploadOutcome } from '@/utils/uploadOutcome'
import FileUploadDialog from '@/components/FileUploadDialog.vue'
import ProjectOwnerEcho from '@/components/ProjectOwnerEcho.vue'
import DocumentCategoryOptions from '@/components/DocumentCategoryOptions.vue'
import DocSetManagerDrawer from '@/components/DocSetManagerDrawer.vue'
import ExtractPreviewDialog from '@/views/ai/ExtractPreviewDialog.vue'
import RowActions, { type RowAction } from '@/components/RowActions.vue'
import {
  changeTypeLabel,
  handleDocChangeAnalysis,
  listDocChangeAnalyses,
  reanalyzeDocument,
  type DocChangeAnalysisView,
  pregenDrafts,
  type RevisionDraftPregenView,
} from '@/api/docChangeAnalysis'
import { getCase } from '@/api/case'
import {
  DOC_ACCEPT,
  DOC_MAX_SIZE_MB,
  deleteDocument,
  docCategoryLabel,
  docCategoryTagType,
  docStatusTag,
  fmtDocSize,
  getDocument,
  getDocumentDeletionImpact,
  isImageDocType,
  type DocumentDeletionImpact,
  listDocuments,
  reparseDocument,
  updateDocumentCategory,
  updateDocumentUsageSwitches,
  uploadDocument,
  uploadDocumentsBatch,
  type DocumentBatchResult,
  type DocumentView,
} from '@/api/document'
import RunHistoryDialog from '@/components/RunHistoryDialog.vue'
import ImageLinkQueueDialog from '@/components/ImageLinkQueueDialog.vue'
import { assignDocsToSet, createDocSet, extractDocSet, listDocSets, unassignDocsFromSet, type DocSetView } from '@/api/docSets'
import {
  fetchDocumentImageParseRuns,
  fetchImageParseEvents,
  type AiTaskRunRow,
  type ExtractionEvent,
} from '@/api/taskEvents'

defineOptions({ name: 'DocumentList' })

const { t } = useI18n()
const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

// AK: single-source wiring to the global project context (URL priority chain ->
// primaryId; header switches are followed through followTick).
const { projectId, followTick } = useProjectPageContext()
const rows = ref<DocumentView[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
// Requirement docs first on this page (the upload surface of requirement
// extraction): the dialog opens on REQUIREMENT_DOC instead of TEST_SPEC.
const uploadCategory = ref<string>('REQUIREMENT_DOC')
const filters = reactive<{ status: number | null; category: string | null; keyword: string; setId: number | null }>({
  status: null, category: null, keyword: '', setId: null,
})

// ── Document-set grouping ──
// The set directory is a project-scoped read served by the doc-set doors
// (api/docSets mirror). Membership itself is the server single source:
// every row carries setId from the list endpoint, never re-derived here.
const docSets = ref<DocSetView[]>([])
const SET_DIRECTORY_CAP = 200

async function loadDocSets(): Promise<void> {
  if (!projectId.value) {
    docSets.value = []
    return
  }
  try {
    const res = await listDocSets(projectId.value, 1, SET_DIRECTORY_CAP)
    docSets.value = res.list || []
  } catch {
    // a failed directory read leaves the filter empty; the owning-set
    // column still renders with the honest id fallback below
    docSets.value = []
  }
}

/** Label for the owning-set column: name from the directory, raw id as an
 *  honest fallback when the set sits beyond the loaded directory cap. */
function setNameOf(id: number): string {
  return docSets.value.find((s) => s.id === id)?.name ?? `#${id}`
}

/** Set names are not forced unique per project (V707 model note), so the
 *  pickers append the set id only when the loaded directory really holds
 *  two sets under one name — same labels must never be unclickable twins. */
const duplicatedSetNames = computed(() => {
  const counts = new Map<string, number>()
  for (const s of docSets.value) counts.set(s.name, (counts.get(s.name) ?? 0) + 1)
  return new Set([...counts.entries()].filter(([, n]) => n > 1).map(([k]) => k))
})
function setFilterLabel(s: DocSetView): string {
  return duplicatedSetNames.value.has(s.name) ? `${s.name} #${s.id}` : s.name
}
function setOptionLabel(s: DocSetView): string {
  const base = `${s.name} (${s.documentCount})`
  return duplicatedSetNames.value.has(s.name) ? `${base} · #${s.id}` : base
}

// ── Sets management facade (user report: create-only sets) ──
// The drawer pages the WHOLE set directory server-side; "view documents"
// reuses the existing set-filter channel below (one fetch source), so the
// management door never grows a second listing of its own.
const setManageVisible = ref(false)

function onDocSetViewDocs(id: number): void {
  filters.setId = id
  setManageVisible.value = false
  load(1)
  ElMessage.success(t('document.setViewFilterToast', { name: setNameOf(id) }))
}

// Whole-set launch from the management drawer. Same extractDocSet single
// source as the batch bar: the drawer only emits the id, this page owns the
// preview dialog and the list refresh, so a closed upload dialog never
// leaves the batch without a launch door.
const setExtractBusy = ref(false)

async function onDocSetExtract(setId: number): Promise<void> {
  if (setExtractBusy.value) return
  setExtractBusy.value = true
  try {
    const primary = await extractDocSet(setId)
    ElMessage.success(t('document.extractJointOk', { name: setNameOf(setId) }))
    await quietReload()
    openExtract(primary)
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.extractJointFail')))
  } finally {
    setExtractBusy.value = false
  }
}

const selectedRows = ref<DocumentView[]>([])
const docTableRef = ref<TableInstance>()

/**
 * Drop every checked row for the current batch: the table instance and the
 * page-level picked collection move together, so a cancelled batch leaves no
 * checked rows behind on the visible page.
 */
function clearPickedSelection(): void {
  selectedRows.value = []
  docTableRef.value?.clearSelection()
}
const selectedInSetCount = computed(() => selectedRows.value.filter((r) => r.setId != null).length)

// ── Joint extraction entry (whole-set run, batch bar) ──
// The set-level door bundles EVERY document of one set, so the button is
// only live when the checked rows carry at least two memberships and they
// all point to the same set; anything else stays disabled with a tooltip
// naming the missing condition on screen.
const jointExtractSetId = computed(() => {
  const ids = selectedRows.value.map((r) => r.setId).filter((s): s is number => s != null)
  if (ids.length >= 2 && ids.every((s) => s === ids[0])) return ids[0]
  return null
})
const jointExtractBusy = ref(false)

async function jointExtract(): Promise<void> {
  const setId = jointExtractSetId.value
  if (setId === null || jointExtractBusy.value) return
  jointExtractBusy.value = true
  try {
    const primary = await extractDocSet(setId)
    ElMessage.success(t('document.extractJointOk', { name: setNameOf(setId) }))
    clearPickedSelection()
    await quietReload()
    openExtract(primary)
  } catch (e: unknown) {
    // Server refusals name the blocked state (empty set, running task) and
    // are shown verbatim so the reader sees the reason without a hunt.
    ElMessage.error(bizErrorMsg(e, t('document.extractJointFail')))
  } finally {
    jointExtractBusy.value = false
  }
}

function onSelectionChange(selection: DocumentView[]): void {
  selectedRows.value = selection
}

const assignVisible = ref(false)
const assignBusy = ref(false)
const assignTargetId = ref<number | null>(null)
const assignNewName = ref('')
const assignReady = computed(() => assignTargetId.value != null || assignNewName.value.trim().length > 0)

function openAssignDialog(): void {
  assignTargetId.value = null
  assignNewName.value = ''
  assignVisible.value = true
}

async function confirmAssign(): Promise<void> {
  if (!projectId.value || !selectedRows.value.length || assignBusy.value) return
  assignBusy.value = true
  try {
    let targetId = assignTargetId.value
    let targetName = targetId != null ? setNameOf(targetId) : ''
    const newName = assignNewName.value.trim()
    if (newName) {
      const created = await createDocSet(projectId.value, newName)
      targetId = created.id
      targetName = created.name
    }
    if (targetId == null) return
    const { assigned } = await assignDocsToSet(targetId, selectedRows.value.map((r) => r.id))
    ElMessage.success(t('document.assignOk', { n: assigned, name: targetName }))
    assignVisible.value = false
    clearPickedSelection()
    await Promise.all([quietReload(), loadDocSets()])
  } catch (e: unknown) {
    // duplicate set names and visibility refusals surface the server
    // message verbatim (it names the offending value and the rule)
    ElMessage.error(bizErrorMsg(e, t('document.assignFail')))
  } finally {
    assignBusy.value = false
  }
}

function unassignSelected(): void {
  const ids = selectedRows.value.filter((r) => r.setId != null).map((r) => r.id)
  const pid = projectId.value
  if (!pid || !ids.length) return
  ElMessageBox.confirm(
    t('document.unassignConfirm', { n: ids.length }),
    t('document.unassignFromSet'),
    { type: 'warning', confirmButtonText: t('document.unassignFromSet'), cancelButtonText: t('document.cancel') },
  )
    .then(async () => {
      try {
        const { unassigned } = await unassignDocsFromSet(pid, ids)
        ElMessage.success(t('document.unassignOk', { n: unassigned }))
        clearPickedSelection()
        await Promise.all([quietReload(), loadDocSets()])
      } catch (e: unknown) {
        ElMessage.error(bizErrorMsg(e, t('document.unassignFail')))
      }
    })
    .catch(() => {  })
}

// ── Page state in the URL (F group: refresh / back / share restores) ──
// Only non-default values are written; an empty query is the factory view.
// Foreign query keys (e.g. the queue deep link) are carried through.
function restoreFromQuery(): void {
  const q = route.query
  const posInt = (v: unknown): number | null => {
    const n = Number(Array.isArray(v) ? v[0] : v)
    return Number.isInteger(n) && n > 0 ? n : null
  }
  const st = Number(Array.isArray(q.status) ? q.status[0] : q.status)
  if (Number.isInteger(st) && st >= 0 && st <= 4) filters.status = st
  const sid = posInt(q.setId)
  if (sid !== null) filters.setId = sid
  if (typeof q.category === 'string' && q.category) filters.category = q.category
  if (typeof q.keyword === 'string' && q.keyword) filters.keyword = q.keyword
  const p = posInt(q.page)
  if (p !== null) page.value = p
  const s = posInt(q.size)
  if (s !== null && [10, 20, 50].includes(s)) size.value = s
}

function syncQuery(): void {
  const mine = ['status', 'category', 'setId', 'keyword', 'page', 'size']
  const q: Record<string, string> = {}
  Object.entries(route.query).forEach(([k, v]) => {
    if (mine.includes(k) || v == null) return
    q[k] = String(Array.isArray(v) ? v[0] : v)
  })
  if (filters.status !== null) q.status = String(filters.status)
  if (filters.category) q.category = filters.category
  if (filters.setId !== null) q.setId = String(filters.setId)
  if (filters.keyword) q.keyword = filters.keyword
  if (page.value !== 1) q.page = String(page.value)
  if (size.value !== 20) q.size = String(size.value)
  void router.replace({ query: q })
}

// Column prop -> core document SORT_COLUMNS whitelist key (single source for
// the sortable decision and the request payload; . Sorting
// happens server-side over the whole project window, not the loaded pageful.
const SORT_KEY_MAP: Record<string, string> = {
  name: 'name',
  fileType: 'file_type',
  sizeBytes: 'size_bytes',
  chunkCount: 'chunk_count',
  category: 'doc_category',
  status: 'status',
  fileHash: 'file_hash',
}
const query = reactive<{ sortBy: string; sortDir: string }>({ sortBy: '', sortDir: '' })

/** Header sort: forward the whitelisted key to core; clearing a sort falls
 * back to the historical id DESC default order; page resets to 1. */
function onSortChange({ prop, order }: { prop: string; order: string | null }): void {
  page.value = 1
  if (order === null) {
    query.sortBy = ''
    query.sortDir = ''
  } else {
    const key = SORT_KEY_MAP[prop]
    if (key) {
      query.sortBy = key
      query.sortDir = order === 'ascending' ? 'asc' : 'desc'
    }
  }
  void load(1)
}

const statusOptions = computed<Record<number, string>>(() => ({
  0: t('document.statusParsing'),
  1: t('document.statusDone'),
  2: t('document.statusFailed'),
  3: t('document.statusExtracting'),
  4: t('document.statusExtracted'),
}))

function statusLabel(s: number): string {
  return statusOptions.value[s] || String(s)
}


const canWrite = computed(() => {
  if (auth.isAdmin) return true
  const p = auth.projects.find((x) => x.projectId === projectId.value)
  return p?.role === 2
})

/**
 * Inline category edit. The optimistic-lock decision lives server-side only:
 * a stale revision is refused with 40901 whose readable message names the
 * current version (no duplicated check here). Success overwrites the row
 * with the fresh view returned by the server; failure shows that server
 * message verbatim and reloads the list to resync.
 */
async function changeCategory(row: DocumentView, category: string): Promise<void> {
  try {
    const fresh = await updateDocumentCategory(row.id, category, row.revision)
    Object.assign(row, fresh)
    ElMessage.success(t('document.categoryChanged', { name: row.name, label: docCategoryLabel(fresh.category) }))
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('document.editFail')))
    void load()
  }
}

type UsageSwitchKey = 'useForExtraction' | 'useInCasePrompt' | 'useInGrounding'

/**
 * Toggle one usage switch. The endpoint expects all three values in one
 * call (a missing field is refused with a readable 40001 naming it), so the
 * payload merges the toggled value with the row's current ones; the fresh
 * row view advances the revision.
 */
async function changeUsage(row: DocumentView, key: UsageSwitchKey, value: boolean): Promise<void> {
  const switches = {
    useForExtraction: key === 'useForExtraction' ? value : row.useForExtraction,
    useInCasePrompt: key === 'useInCasePrompt' ? value : row.useInCasePrompt,
    useInGrounding: key === 'useInGrounding' ? value : row.useInGrounding,
  }
  try {
    const fresh = await updateDocumentUsageSwitches(row.id, switches, row.revision)
    Object.assign(row, fresh)
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('document.editFail')))
    void load()
  }
}

/** Request builder shared by the loading read and the quiet re-read below
 *  (one source for the filter payload — the two paths can never drift). */
function listRequest(): Parameters<typeof listDocuments>[0] {
  return {
    projectId: projectId.value as number,
    status: filters.status,
    category: filters.category || undefined,
    setId: filters.setId ?? undefined,
    keyword: filters.keyword || undefined,
    page: page.value,
    size: size.value,
    sortBy: query.sortBy || undefined,
    sortDir: query.sortDir || undefined,
  }
}

async function load(p = page.value): Promise<void> {
  if (!projectId.value) return
  page.value = p
  loading.value = true
  syncQuery()
  try {
    const res = await listDocuments(listRequest())
    rows.value = res.list || []
    total.value = res.total || 0
  } catch {
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

/**
 * R62 quiet terminal re-read: while any row on this page is still parsing,
 * the list re-reads itself on a fixed cadence without touching the loading
 * flag, the page, the filters or the scroll position, and stops by itself
 * when the last parsing row reaches a terminal state (auto-archive, zero
 * user touchpoints). The screen never asks the user to refresh anything.
 */
const PARSE_POLL_MS = 5000
let parseTimer: ReturnType<typeof setInterval> | null = null

function stopParsePolling(): void {
  if (parseTimer !== null) {
    clearInterval(parseTimer)
    parseTimer = null
  }
}

async function quietReload(): Promise<void> {
  if (!projectId.value) return
  try {
    const res = await listDocuments(listRequest())
    rows.value = res.list || []
    total.value = res.total || 0
  } catch {
    // a transient read failure keeps the last good view on screen; the next
    // quiet tick retries on its own without bothering the user
  }
}

const hasParsingRows = computed(() => rows.value.some((r) => r.status === 0))

watch(hasParsingRows, (busy) => {
  if (busy && parseTimer === null) {
    parseTimer = setInterval(() => void quietReload(), PARSE_POLL_MS)
  } else if (!busy) {
    stopParsePolling()
  }
}, { immediate: true })

onUnmounted(stopParsePolling)

const uploadDialogVisible = ref(false)

// Upload-set door: the dialog requires a bundle before submitting. The set
// directory is read from the docSets API single source (no second fetch),
// and the inline create reuses createDocSet so an empty project can upload
// in one detour instead of dead-ending (R63 guidance is actionable).
const uploadSets = ref<DocSetView[]>([])
const uploadSetId = ref<number | null>(null)
const uploadSubmitError = computed(() =>
  uploadSetId.value == null ? t('document.uploadSetRequired') : '',
)

async function loadUploadSets(): Promise<void> {
  if (!projectId.value) return
  try {
    const res = await listDocSets(projectId.value, 1, 100)
    uploadSets.value = res.list
    // Exactly one bundle means there is no real choice to make — pre-arm it
    // so the door stays one-click (automation-first).
    uploadSetId.value = res.list.length === 1 ? res.list[0].id : uploadSetId.value
  } catch {
    uploadSets.value = []
  }
}

async function createSetInline(): Promise<void> {
  if (!projectId.value) return
  try {
    const { value } = await ElMessageBox.prompt(
      t('document.uploadSetPrompt'),
      t('document.uploadSetCreateTitle'),
      {
        inputValidator: (v: string) =>
          (!!v && v.trim().length > 0 && v.trim().length <= 255) || t('document.uploadSetNameRule'),
        confirmButtonText: t('common.confirm'),
        cancelButtonText: t('common.cancel'),
      },
    )
    const created = await createDocSet(projectId.value, value.trim())
    uploadSets.value = [...uploadSets.value, created]
    uploadSetId.value = created.id
    ElMessage.success(t('document.uploadSetCreated', { name: created.name }))
  } catch {
    // Cancelled prompt: the dialog stays open with the guidance visible.
  }
}

function openUpload(): void {
  uploadSetId.value = null
  uploadDialogVisible.value = true
  void loadUploadSets()
}

async function doUpload(file: File, onProgress: (p: number) => void): Promise<DocumentView> {
  if (!projectId.value) throw new Error(t('common.selectProjectPlaceholder'))
  return uploadDocument(projectId.value, file, uploadCategory.value, uploadSetId.value, onProgress)
}

// One dialog, one request, the whole selection. The server runs the
// verified single-file pipeline per file and itemises rejections, so there is
// no client-side loop and no second validation source here.
async function doBatchUpload(files: File[], onProgress: (p: number) => void): Promise<DocumentBatchResult> {
  if (!projectId.value) throw new Error(t('common.selectProjectPlaceholder'))
  return uploadDocumentsBatch(projectId.value, files, uploadCategory.value, uploadSetId.value, onProgress)
}

function onUploaded(res: unknown): void {
  const batch = res as DocumentBatchResult
  if (typeof batch?.total === 'number' && Array.isArray(batch?.documents)) {
    // Batch shape (multiple mode): accepted files parse asynchronously, so a
    // freshly accepted row is parked at status 0 and only a later read shows
    // 1 (parsed) or 2 (failed). Parsing rows therefore never count as
    // failures; the list reload below puts them on screen and the quiet
    // poller carries them to their terminal state. Itemized rejections stay
    // in the dialog rows with a retry per file.
    const outcome = classifyUploadOutcome(batch.documents)
    for (const failure of outcome.failed) {
      ElMessage.error(
        t('document.uploadFailed', { name: failure.name, msg: failure.reason || t('document.unknownFail') }),
      )
    }
    if (outcome.parsing.length > 0) {
      ElMessage.info(t('document.uploadParsingMany', { n: outcome.parsing.length }))
    } else if (batch.failureCount > 0) {
      ElMessage.warning(t('uploadDialog.batchSummary', { ok: batch.successCount, failed: batch.failureCount }))
    } else {
      ElMessage.success(t('uploadDialog.batchSummary', { ok: batch.successCount, failed: 0 }))
    }
    void load(1)
    const firstReq = batch.documents.find((d) => d.status === 1 && d.category === 'REQUIREMENT_DOC')
    if (firstReq) openExtract(firstReq)
    return
  }
  const doc = res as DocumentView
  const single = classifyUploadOutcome([doc])
  if (single.failed.length > 0) {
    ElMessage.error(
      t('document.uploadFailed', { name: doc.name, msg: single.failed[0].reason || t('document.unknownFail') }),
    )
  } else if (single.parsing.length > 0) {
    ElMessage.info(t('document.uploadParsingOne', { name: doc.name }))
  } else {
    ElMessage.success(t('document.uploadOk', { name: doc.name, chunks: doc.chunkCount }))
  }
  void load(1)
  // A document tagged REQUIREMENT_DOC is the input for downstream requirement points
  // and cases, so the upload lands the user straight on that row's extraction entry.
  // Starting the extraction is still one explicit click inside the dialog — nothing
  // is fired automatically here.
  if (doc.status === 1 && doc.category === 'REQUIREMENT_DOC') openExtract(doc)
}

const extractVisible = ref(false)
const extractDoc = ref<DocumentView | null>(null)

function openExtract(row: DocumentView): void {
  extractDoc.value = row
  extractVisible.value = true
}

// ── Image-parse revisit door (R67) ──
// The transcription trail of an image document outlives its live drawer:
// the row-level entry opens the SHARED RunHistoryDialog chain (run list +
// cursor replay over useTestRunTail), never a second replay foundation.
const parseHistVisible = ref(false)
const parseHistDoc = ref<DocumentView | null>(null)

function openParseDetail(row: DocumentView): void {
  parseHistDoc.value = row
  parseHistVisible.value = true
}

// ---- Picture-text confirmation queue ----
const imgQueueVisible = ref(false)
const imgQueueDoc = ref<{ id: number; name: string } | null>(null)

function openImgQueue(doc: { id: number; name: string }): void {
  imgQueueDoc.value = { id: doc.id, name: doc.name }
  imgQueueVisible.value = true
  void router.replace({ query: { ...route.query, imgQueue: String(doc.id) } })
}

watch(imgQueueVisible, (open) => {
  if (open) return
  const query = { ...route.query }
  delete query.imgQueue
  void router.replace({ query })
})

/** Deep-link restore (?imgQueue=<docId>): the queue stays revisit-able after
 * leaving the page. A non-numeric id is dropped silently; a document that
 * cannot be read lands on a named refusal instead of an empty dialog. */
async function restoreImgQueueFromQuery(): Promise<void> {
  const raw = route.query.imgQueue
  if (!raw) return
  const id = Number(Array.isArray(raw) ? raw[0] : raw)
  if (!Number.isInteger(id) || id <= 0) {
    const query = { ...route.query }
    delete query.imgQueue
    void router.replace({ query })
    return
  }
  const known = rows.value.find((r) => r.id === id)
  if (known) {
    openImgQueue(known)
    return
  }
  try {
    const doc = await getDocument(id)
    openImgQueue({ id: doc.id, name: doc.name })
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.loadFail')))
    const query = { ...route.query }
    delete query.imgQueue
    void router.replace({ query })
  }
}
async function loadImageParseRuns(): Promise<AiTaskRunRow[]> {
  if (!parseHistDoc.value) return []
  return fetchDocumentImageParseRuns(parseHistDoc.value.id)
}
function fetchImageParseFrames(runToken: string, cursor: number): Promise<ExtractionEvent[]> {
  if (!parseHistDoc.value) return Promise.resolve([])
  return fetchImageParseEvents(parseHistDoc.value.id, cursor, undefined, runToken)
}

const changeRows = ref<DocChangeAnalysisView[]>([])
const changeTotal = ref(0)
const changePage = ref(1)
const changeSize = ref(10)
const changeFilters = reactive<{ status: number | null }>({ status: null })

const changePendingCount = computed(() => changeRows.value.filter((r) => r.status === 0).length)

async function loadChanges(p = changePage.value): Promise<void> {
  if (!projectId.value) return
  changePage.value = p
  try {
    const res = await listDocChangeAnalyses({
      projectId: projectId.value, status: changeFilters.status,
      page: changePage.value, size: changeSize.value,
    })
    changeRows.value = res.list || []
    changeTotal.value = res.total || 0
  } catch {
    changeRows.value = []
    changeTotal.value = 0
  }
}


async function triggerReanalyze(row: DocumentView): Promise<void> {
  try {
    const view = await reanalyzeDocument(row.id)
    ElMessage.success(t('document.reanalyzeOk', { n: view.changes?.length || 0 }))
    await loadChanges(1)
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.reanalyzeFail')))
  }
}


/**
 * Re-submit a failed parse. The door flips the row back to parsing under a
 * fresh generation token; the quiet poller above then carries it to its
 * terminal state on its own (R62: no manual refresh step anywhere).
 */
async function triggerReparse(row: DocumentView): Promise<void> {
  try {
    const fresh = await reparseDocument(row.id)
    Object.assign(row, fresh)
    ElMessage.success(t('document.reparseOk', { name: row.name }))
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.reparseFail')))
    void load()
  }
}

function handleChangeRow(row: DocChangeAnalysisView): void {
  ElMessageBox.prompt(
    t('document.changeHandleConfirm', { id: row.id }),
    t('document.changeHandle'),
    {
      confirmButtonText: t('document.changeHandleConfirmBtn'),
      cancelButtonText: t('document.cancel'),
      inputPlaceholder: t('document.changeNotePlaceholder'),
      inputValidator: (v: string) => v.length <= 500 || t('document.changeNoteTooLong'),
    },
  )
    .then(async ({ value }) => {
      try {
        await handleDocChangeAnalysis(row.id, value || undefined)
        ElMessage.success(t('document.changeHandleOk'))
        await loadChanges()
      } catch (e: unknown) {
        ElMessage.error(bizErrorMsg(e, t('document.changeHandleFail')))
      }
    })
    .catch(() => {  })
}

// ── Revision-draft receipts + affected-case extension (disposition upgrade) ──
/** Receipts keyed by analysis id (field names ride the bridge DTO, no second mapping). */
const draftReceipts = ref<Record<number, RevisionDraftPregenView>>({})
const pregenBusyId = ref<number | null>(null)
/** Case titles resolved lazily when a review row expands; bounded — the queue
 *  card stays light at worst-case scale (S group). */
const caseTitles = ref<Record<number, string | null>>({})
const CASE_TITLE_CAP = 30

function affectedCasesOf(row: DocChangeAnalysisView): { id: number; title: string | null }[] {
  const ids = Array.from(new Set((row.changes || []).flatMap((c) => c.caseIds || [])))
  return ids.slice(0, CASE_TITLE_CAP).map((id) => ({ id, title: caseTitles.value[id] }))
}

async function resolveAffectedCases(row: DocChangeAnalysisView): Promise<void> {
  const ids = Array.from(new Set((row.changes || []).flatMap((c) => c.caseIds || [])))
    .filter((id) => !(id in caseTitles.value))
    .slice(0, CASE_TITLE_CAP)
  if (!ids.length) return
  const settled = await Promise.allSettled(ids.map((id) => getCase(id)))
  ids.forEach((id, i) => {
    const r = settled[i]
    caseTitles.value[id] = r.status === 'fulfilled' && r.value ? r.value.title : null
  })
}

/** el-table expand hook: resolve names only for the row being opened. */
function onChangeRowExpand(row: DocChangeAnalysisView, expanded: unknown): void {
  const open = Array.isArray(expanded)
    ? expanded.some((r: DocChangeAnalysisView) => r.id === row.id)
    : Boolean(expanded)
  if (open) void resolveAffectedCases(row)
}

function draftReceiptText(v: RevisionDraftPregenView): string {
  if (!v.dispatched) return t('document.changePregenNone')
  const skipped = v.skippedExisting + v.skippedForeign + v.skippedMissing + v.skippedNoContent
  return t('document.changePregenOk', { n: v.dispatched, s: skipped })
}

async function handlePregenRow(row: DocChangeAnalysisView): Promise<void> {
  pregenBusyId.value = row.id
  try {
    const receipt = await pregenDrafts(row.id)
    draftReceipts.value = { ...draftReceipts.value, [row.id]: receipt }
    ElMessage.success(draftReceiptText(receipt))
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.changePregenFail')))
  } finally {
    pregenBusyId.value = null
  }
}

function goDraftSession(sessionId: number | null): void {
  if (!sessionId || !projectId.value) return
  void router.push({ path: '/ai/chat', query: { session: String(sessionId), projectId: String(projectId.value) } })
}

// ── Guidance jump target for the retired contract panel (the action surface
//    now lives on the interface inventory page, one source, no twins) ──
function goInventory(): void {
  if (!projectId.value) return
  void router.push({ path: '/api-inventory', query: { projectId: String(projectId.value) } })
}

/**
 * Row-action set for the operation column, rendered through the shared
 * RowActions component (site standard: link posture + overflow collapses
 * into a "more" dropdown instead of hand-rolled plain buttons).
 * Status 3 opens the live stage ledger : a running extraction
 * must always have an entry to watch its progress, with or without write
 * permission — the dialog itself is read-only until the run lands.
 */
function docRowActions(row: DocumentView): RowAction[] {
  const acts: RowAction[] = []
  if (row.status === 3) {
    acts.push({ key: 'extract', label: t('document.extractProgress') })
  } else if (canWrite.value && (row.status === 1 || row.status === 4)) {
    acts.push({ key: 'extract', label: row.status === 4 ? t('document.extractView') : t('document.extract') })
    acts.push({ key: 'reanalyze', label: t('document.reanalyze'), type: 'warning' })
  }
  if (canWrite.value && row.status === 2) {
    acts.push({ key: 'reparse', label: t('document.reparse'), type: 'warning' })
  }
  // Requirement hand-off: an extracted document carries the points adopted from
  // its preview, and the row can hand the operator straight to them (the list
  // rehydrates the id allow-list). Read door — stands with or without write.
  if (row.status === 4) {
    acts.push({ key: 'viewRequirements', label: t('document.viewRequirements') })
  }
  // Parse-detail door (R67 revisit entry): every image-family row carries a
  // transcription trail; it is a read door, so it stands with or without
  // write permission — same posture as the extraction-progress row above.
  if (isImageDocType(row.fileType)) {
    acts.push({ key: 'parseDetail', label: t('document.parseDetail') })
  }
  // Picture-text confirmation queue door: documents that can carry pictures
  // (image uploads, docx with embedded pictures) expose their match
  // candidates here. Read door — it stands with or without write permission;
  // the confirm/reject buttons inside answer to the write gate.
  if (isImageDocType(row.fileType) || row.fileType === 'docx') {
    acts.push({ key: 'imgQueue', label: t('document.imgQueue.entry') })
  }
  if (canWrite.value) {
    acts.push({ key: 'delete', label: t('document.delete'), type: 'danger' })
  }
  return acts
}
function onDocRowCmd(key: string, row: DocumentView): void {
  if (key === 'extract') openExtract(row)
  else if (key === 'reanalyze') void triggerReanalyze(row)
  else if (key === 'reparse') void triggerReparse(row)
  else if (key === 'viewRequirements') void viewRequirements(row)
  else if (key === 'parseDetail') openParseDetail(row)
  else if (key === 'imgQueue') openImgQueue(row)
  else if (key === 'delete') removeDoc(row)
}

/**
 * Hand the operator to this document's own requirement points. Extraction only
 * produces preview rows; a point exists on the list after it is adopted, so an
 * empty answer is a real state, not a failure — the notice names what to do
 * next instead of opening an empty list with no explanation.
 */
async function viewRequirements(row: DocumentView): Promise<void> {
  if (!projectId.value) return
  try {
    const ids = await listRequirementIdsBySource(projectId.value, `doc:${row.id}`)
    if (!ids.length) {
      ElMessage.warning(t('document.viewRequirementsEmpty'))
      return
    }
    void router.push({ path: '/requirements', query: { ids: ids.join(',') } })
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('document.viewRequirementsFail')))
  }
}
const deleteDialogVisible = ref(false)
const deleteBusy = ref(false)
const deleteTarget = ref<DocumentView | null>(null)
const deleteImpact = ref<DocumentDeletionImpact | null>(null)
const deleteImpactLoading = ref(false)
const deleteOptions = reactive({ deleteRequirements: false, deleteCases: false })

async function removeDoc(row: DocumentView): Promise<void> {
  deleteTarget.value = row
  deleteOptions.deleteRequirements = false
  deleteOptions.deleteCases = false
  deleteImpact.value = null
  deleteDialogVisible.value = true
  deleteImpactLoading.value = true
  try {
    deleteImpact.value = await getDocumentDeletionImpact(row.id)
  } catch (e: unknown) {
    deleteImpact.value = { requirementCount: 0, caseCount: 0, knowledgeCount: 0 }
    ElMessage.warning(bizErrorMsg(e, t('document.deleteImpactFail')))
  } finally {
    deleteImpactLoading.value = false
  }
}

async function confirmRemoveDoc(): Promise<void> {
  if (!deleteTarget.value || deleteBusy.value) return
  deleteBusy.value = true
  try {
    await deleteDocument(deleteTarget.value.id, {
      deleteRequirements: deleteOptions.deleteRequirements,
      deleteCases: deleteOptions.deleteCases,
    })
    ElMessage.success(t('document.deleteOk'))
    deleteDialogVisible.value = false
    await load()
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.deleteFail')))
  } finally {
    deleteBusy.value = false
  }
}

onMounted(() => {
  restoreFromQuery()
  void loadDocSets()
  if (projectId.value) {
    load()
    void loadChanges(1)
    void restoreImgQueueFromQuery()
  }
})

watch(followTick, () => {
  if (!projectId.value) return
  // sets are project-scoped: a header switch drops the previous project's
  // set selection and re-reads the directory for the new segment
  filters.setId = null
  clearPickedSelection()
  void loadDocSets()
  void load(1)
  void loadChanges(1)
})

useKeepAliveList(async () => {
  if (projectId.value) {
    await load()
    void loadChanges()
  }
})
</script>

<style scoped>
.page-root {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.hidden-file {
  display: none;
}
.readonly-hint {
  margin-bottom: 0;
}
.upload-category-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 12px;
}
.upload-category-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
/* Required affordance: the door control must read as mandatory before the
   guidance row is reached (vision audit 11-29 D5). */
.upload-category-label.is-required::after {
  content: ' *';
  color: var(--el-color-danger);
}
.error-text {
  color: var(--el-color-danger);
  font-size: 13px;
}
.hash-text {
  font-family: monospace;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.doc-usage-cell {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
}
.doc-usage-label {
  font-size: 13px;
}
.change-panel {
  margin-top: 8px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}
.change-panel-header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}
.change-panel-title {
  margin: 0;
  font-size: 15px;
}
.change-pending-alert {
  margin-bottom: 8px;
}
.change-detail {
  padding: 8px 16px;
}
.change-affected {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
}
.change-affected-title {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.change-draft-receipt {
  margin-top: 8px;
}
.change-fulltext {
  margin-bottom: 6px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.contract-moved-hint {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  padding: 10px 12px;
  border: 1px dashed var(--el-border-color);
  border-radius: 8px;
}
.contract-moved-text {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.set-batch-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 8px;
  padding: 8px 12px;
  border: 1px solid var(--el-color-primary-light-7);
  border-radius: 8px;
  background: var(--el-color-primary-light-9);
}
.set-batch-count {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.assign-field {
  margin-bottom: 12px;
}
.assign-field-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
  margin-bottom: 6px;
}
.doc-delete-summary {
  font-size: 14px;
  line-height: 1.6;
  margin-bottom: 12px;
}
.doc-delete-options {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 10px;
}
.doc-delete-note {
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
  margin-top: 4px;
}
</style>
