<template>
  <div class="page-root ai-gen-root">
    <el-row :gutter="16" class="ai-gen-row">
      
      <el-col :xs="24" :lg="14">
        <div class="page-card" data-test="ai-gen-form">
          <el-radio-group v-model="mode" class="ai-gen-mode" data-test="ai-gen-mode" @change="onModeChange">
            <el-radio-button value="single">{{ t('aiGenerate.modeSingle') }}</el-radio-button>
            <el-radio-button value="batch">{{ t('aiGenerate.modeBatch') }}</el-radio-button>
            <el-radio-button value="adaptive">{{ t('aiGenerate.modeAdaptive') }}</el-radio-button>
          </el-radio-group>

          <!-- Case-gap hint (server-computed): the chips stay absent while the
               advice switch is off — a refusal is swallowed, no error toast. -->
          <div v-if="gapCount > 0" class="field-hint case-gap-chip" data-test="ai-gen-gap-chip">
            <el-icon><InfoFilled /></el-icon>
            <span>{{ t('aiGenerate.gapChip', { n: gapCount }) }}</span>
            <el-button
              type="primary"
              plain
              size="small"
              :loading="gapFilling"
              :disabled="gapFilling"
              data-test="ai-gen-gap-fill"
              @click="applyGapPrefill"
            >{{ t('aiGenerate.gapFillBtn') }}</el-button>
            <el-button
              v-if="gapCanContinue"
              size="small"
              :loading="gapFilling"
              data-test="ai-gen-gap-continue"
              @click="applyGapContinue"
            >{{ t('aiGenerate.gapContinueBtn', { n: gapRemaining }) }}</el-button>
            <span
              v-if="gapFilling"
              class="gap-fill-progress"
              data-test="ai-gen-gap-fill-progress"
            >{{ t('aiGenerate.gapFilling', { done: gapFillDone, total: gapFillTarget }) }}</span>
            <span
              v-else-if="gapAtRowCap"
              class="field-hint gap-fill-cap"
              data-test="ai-gen-gap-cap-hint"
            >{{ t('aiGenerate.gapCapHint', { max: maxBatchRows }) }}</span>
          </div>

          <el-form v-if="mode === 'single'" label-width="88px" class="ai-gen-form ai-gen-form--single">
            <!-- Ownership: the header is the system-wide single source and stays
                 visible above this form, so the wizard shows no echo row (the
                 project name duplicates the header verbatim). The submit entry
                 still gates on the context with the pick-in-header pointer. -->
            <el-form-item :label="t('aiGenerate.reqDescLabel')" required>
              <el-input
                v-model="form.requirement"
                type="textarea"
                :rows="7"
                maxlength="5000"
                show-word-limit
                :placeholder="t('aiGenerate.reqDescPlaceholder')"
                data-test="ai-gen-requirement"
              />
            </el-form-item>
            <el-form-item :label="t('aiGenerate.reqPointLabel')">
              <el-select
                v-model="form.requirementId"
                clearable
                filterable
                remote
                reserve-keyword
                :remote-method="onRequirementRemote"
                :loading="requirementLoading"
                :placeholder="t('aiGenerate.reqPointPlaceholder')"
                style="width: 100%"
                data-test="ai-gen-requirement-select"
              >
                <el-option
                  v-for="r in requirements"
                  :key="r.id"
                  :label="`${r.title}${r.acceptanceCriteria ? t('aiGenerate.withAc') : ''}`"
                  :value="r.id"
                />
              </el-select>
              <div v-if="requirementTotal === 0" class="field-hint">{{ t('aiGenerate.noReqHint') }}</div>
            </el-form-item>
          </el-form>

 
          <el-form v-else-if="mode === 'adaptive'" label-width="88px" class="ai-gen-form ai-gen-form--adaptive" data-test="ai-gen-adaptive-form">
            <!-- Ownership rides the header (single source); the seed scenario is the only required input. -->
            <el-form-item :label="t('aiGenerate.adaptiveSeedLabel')" required>
              <el-input
                v-model="adaptiveForm.seedScenario"
                type="textarea"
                :rows="5"
                maxlength="2000"
                show-word-limit
                :placeholder="t('aiGenerate.adaptiveSeedPlaceholder')"
                data-test="ai-gen-adaptive-seed"
              />
            </el-form-item>
            <el-form-item :label="t('aiGenerate.adaptiveCriteriaLabel')">
              <el-input
                v-model="adaptiveForm.acceptanceCriteria"
                type="textarea"
                :rows="3"
                maxlength="2000"
                show-word-limit
                :placeholder="t('aiGenerate.adaptiveCriteriaPlaceholder')"
                data-test="ai-gen-adaptive-criteria"
              />
            </el-form-item>
            <el-form-item :label="t('aiGenerate.adaptiveMaxRoundsLabel')">
              <span class="field-hint" data-test="ai-gen-adaptive-max-rounds">
                {{ adaptiveMaxRounds === null
                  ? t('aiGenerate.adaptiveMaxRoundsUnknown')
                  : t('aiGenerate.adaptiveMaxRoundsValue', { n: adaptiveMaxRounds }) }}
              </span>
            </el-form-item>
          </el-form>

          <el-form v-else label-width="88px" class="ai-gen-form ai-gen-form--batch" data-test="ai-gen-batch-form">
            <el-form-item :label="t('aiGenerate.reqListLabel')" required>
              <div class="batch-rows" data-test="ai-gen-batch-rows">
                <div class="batch-rows-head">
                  <span class="batch-count" data-test="ai-gen-batch-count">
                    {{ t('aiGenerate.rowCount', { filled: filledBatchCount, max: maxBatchRows }) }}
                  </span>
                  <el-button
                    plain
                    size="small"
                    :disabled="batchRows.length >= maxBatchRows"
                    data-test="ai-gen-batch-add"
                    @click="addBatchRow"
                  >
                    <el-icon><Plus /></el-icon>{{ t('aiGenerate.addRowBtn') }}
                  </el-button>
                </div>
                <div
                  ref="batchScrollEl"
                  class="batch-rows-scroll"
                  data-test="ai-gen-batch-scroll"
                  @scroll.passive="onBatchScroll"
                >
                  <div
                    v-if="batchPadTop > 0"
                    class="batch-rows-pad"
                    :style="{ height: `${batchPadTop}px` }"
                    aria-hidden="true"
                  ></div>
                  <div
                    v-for="item in windowedBatchRows"
                    :key="item.index"
                    v-memo="[item.row.text, item.row.requirementId, item.index, batchRows.length]"
                    class="batch-row"
                    data-windowed-row
                  >
                    <span class="batch-row-no">{{ item.index + 1 }}</span>
                    <el-input
                      v-model="item.row.text"
                      type="textarea"
                      :rows="2"
                      maxlength="5000"
                      :placeholder="t('aiGenerate.batchRowPlaceholder')"
                      class="batch-row-input"
                      :data-test="`ai-gen-batch-input-${item.index}`"
                    />
                    <el-tag
                      v-if="item.row.requirementId !== undefined"
                      type="info"
                      size="small"
                      class="batch-row-link-tag"
                      :data-test="`ai-gen-batch-link-${item.index}`"
                    >
                      {{ t('aiGenerate.rowLinkedReq', { id: item.row.requirementId }) }}
                    </el-tag>
                    <el-tooltip
                      v-if="batchRows.length > 1"
                      :content="t('aiGenerate.removeRowAria', { n: item.index + 1 })"
                      placement="top"
                    >
                      <el-button
                        link
                        type="danger"
                        :aria-label="t('aiGenerate.removeRowAria', { n: item.index + 1 })"
                        data-test="ai-gen-batch-remove"
                        @click="removeBatchRow(item.index)"
                      >
                        <el-icon><Delete /></el-icon>
                      </el-button>
                    </el-tooltip>
                  </div>
                  <div
                    v-if="batchPadBottom > 0"
                    class="batch-rows-pad"
                    :style="{ height: `${batchPadBottom}px` }"
                    aria-hidden="true"
                  ></div>
                </div>
              </div>
            </el-form-item>
          </el-form>

          <div v-if="mode === 'single'" class="budget-tip" data-test="ai-gen-budget-tip">
            <el-icon><InfoFilled /></el-icon>
            <div class="budget-tip-body">
              <div v-if="autoEnumerate === 1" class="budget-tip-title" data-test="ai-gen-single-auto-hint">
                {{ t('aiGenerate.autoEnumHintOnSingle') }}
              </div>
              <div class="budget-tip-title">{{ t('aiGenerate.budgetTipTitle') }}</div>
              <ul>
                <li>{{ t('aiGenerate.budgetLi1a') }}<strong>{{ t('aiGenerate.budgetLi1b') }}</strong>{{ t('aiGenerate.budgetLi1c') }}</li>
                <li>{{ t('aiGenerate.budgetLi2') }}</li>
                <li>{{ t('aiGenerate.budgetLi3') }}</li>
              </ul>
            </div>
          </div>

          <div v-if="mode === 'single'" class="form-actions">
            <el-tooltip
              :content="t('components.ownerEcho.pickInHeader')"
              placement="bottom"
              :disabled="!!projectId"
            >
              <span>
                <el-button
                  type="primary"
                  size="large"
                  :loading="submitting"
                  :disabled="!projectId || !form.requirement.trim()"
                  data-test="ai-gen-submit"
                  @click="submit"
                >
                  <el-icon v-if="!submitting"><Cpu /></el-icon>{{ t('aiGenerate.startBtn') }}
                </el-button>
              </span>
            </el-tooltip>
          </div>
          <div v-else-if="mode === 'batch'" class="form-actions">
            <div class="batch-submit-tip">
              <el-icon><InfoFilled /></el-icon>
              {{ t('aiGenerate.batchSubmitTip', { max: maxBatchRows }) }}
            </div>
            <!-- Default full-enumeration discoverability line: states what a plain submit
                 does with the scenario kinds, and where the toggle lives when off. -->
            <div v-if="filledBatchCount > 0 && !previewActive" class="batch-auto-enum-hint" data-test="ai-gen-auto-enum-hint">
              <el-icon><InfoFilled /></el-icon>
              <span>{{ autoEnumerate === 1 ? t('aiGenerate.autoEnumHintOn') : t('aiGenerate.autoEnumHintOff') }}</span>
            </div>
            <el-button
              :loading="previewRunning"
              :disabled="!projectId || filledBatchCount === 0 || previewRunning"
              data-test="ai-gen-preview-start"
              @click="startScenarioPreview()"
            >
              {{ t('aiGenerate.previewStartBtn') }}
            </el-button>
            <el-button
              v-if="previewRunning"
              type="danger"
              plain
              :loading="previewStopping"
              data-test="ai-gen-preview-stop"
              @click="stopScenarioPreview"
            >
              {{ previewStopping ? t('aiGenerate.previewStoppingBtn') : t('aiGenerate.previewStopBtn') }}
            </el-button>
            <el-button
              v-else-if="previewStoppedRemaining > 0"
              data-test="ai-gen-preview-continue"
              :disabled="!projectId"
              @click="startScenarioPreview(true)"
            >
              {{ t('aiGenerate.previewContinueBtn', { n: previewStoppedRemaining }) }}
            </el-button>
            <el-button
              type="primary"
              size="large"
              :loading="batchSubmitting"
              :disabled="!projectId || filledBatchCount === 0 || previewRunning || (previewActive && expandedPreviewItems.length === 0)"
              data-test="ai-gen-batch-submit"
              @click="submitBatch"
            >
              <el-icon v-if="!batchSubmitting"><Cpu /></el-icon>{{ t('aiGenerate.batchSubmitBtn') }}
            </el-button>
          </div>

          <div v-else class="form-actions">
            <el-tooltip
              :content="t('components.ownerEcho.pickInHeader')"
              placement="bottom"
              :disabled="!!projectId"
            >
              <span>
                <el-button
                  type="primary"
                  size="large"
                  :loading="adaptiveRunning"
                  :disabled="!projectId || !adaptiveForm.seedScenario.trim()"
                  data-test="ai-gen-adaptive-submit"
                  @click="submitAdaptiveRound"
                >
                  <el-icon v-if="!adaptiveRunning"><Cpu /></el-icon>{{ t('aiGenerate.adaptiveStartBtn') }}
                </el-button>
              </span>
            </el-tooltip>
            <div class="batch-submit-tip" data-test="ai-gen-adaptive-tip">
              <el-icon><InfoFilled /></el-icon>{{ t('aiGenerate.adaptiveRoundsHint') }}
            </div>
          </div>

          <!-- Circle-selection matrix: scenarios ticked per preview row (all selected by default, rows collapsed for large batches) -->
          <div v-if="previewActive" class="scenario-panel" data-test="ai-gen-scenario-panel">
            <div class="scenario-panel-head">
              <span class="scenario-panel-title" data-test="ai-gen-scenario-count">
                {{ t('aiGenerate.previewPanelTitle', { selected: scenarioSelectedCount, total: scenarioTotalCount }) }}
              </span>
              <span class="scenario-panel-actions">
                <el-button link type="primary" data-test="ai-gen-scenario-all" @click="setAllSelection(true)">
                  {{ t('aiGenerate.previewSelectAll') }}
                </el-button>
                <el-button link data-test="ai-gen-scenario-none" @click="setAllSelection(false)">
                  {{ t('aiGenerate.previewClearAll') }}
                </el-button>
              </span>
            </div>
            <div class="scenario-scroll">
            <el-collapse>
              <el-collapse-item
                v-for="pr in previewRows"
                :key="pr.id"
                :name="pr.id"
                :data-test="`ai-gen-preview-row-${pr.seq}`"
              >
                <template #title>
                  <div class="scenario-row-title">
                    <span class="scenario-row-text" :title="pr.requirementText">{{ pr.requirementText }}</span>
                    <el-tag
                      v-if="!pr.expansionEnabled || pr.scenarios.length === 0"
                      type="info"
                      size="small"
                    >
                      {{ t('aiGenerate.previewLegacyRowTag') }}
                    </el-tag>
                    <el-tag v-else-if="!pr.converged" type="warning" size="small" :data-test="`ai-gen-preview-unconverged-${pr.seq}`">
                      {{ t('aiGenerate.previewNotConverged') }}
                    </el-tag>
                    <span class="scenario-row-count">
                      {{ t('aiGenerate.previewRowCount', { selected: rowSelectedCount(pr), total: pr.scenarios.length }) }}
                    </span>
                  </div>
                </template>
                <div v-if="!pr.converged && (pr.residualClaims ?? []).length > 0" class="scenario-residual" data-test="ai-gen-preview-residual">
                  {{ t('aiGenerate.previewResidualLead') }}
                  <ul>
                    <li v-for="(claim, ci) in (pr.residualClaims ?? [])" :key="ci">{{ claim }}</li>
                  </ul>
                </div>
                <div class="scenario-row-toolbar">
                  <el-button link size="small" @click="setRowSelection(pr, true)">{{ t('aiGenerate.previewSelectAll') }}</el-button>
                  <el-button link size="small" @click="setRowSelection(pr, false)">{{ t('aiGenerate.previewClearAll') }}</el-button>
                </div>
                <el-checkbox
                  v-for="(sc, si) in pr.scenarios"
                  :key="si"
                  class="scenario-check"
                  :model-value="selectedKeys.has(scenarioSelectionKey(pr.id, si))"
                  :data-test="`ai-gen-scenario-${pr.seq}-${si}`"
                  @change="(v: unknown) => toggleScenario(pr.id, si, Boolean(v))"
                >
                  <span class="scenario-kind">{{ kindWord(sc.kind) }}</span>
                  <span class="scenario-title">{{ sc.title }}</span>
                  <span v-if="sc.anchor" class="scenario-anchor">{{ t('aiGenerate.previewBasisPrefix') }}{{ sc.anchor }}</span>
                </el-checkbox>
              </el-collapse-item>
            </el-collapse>
            </div>
          </div>
        </div>
      </el-col>

      
      <el-col :xs="24" :lg="10">
        <div class="page-card ai-gen-right-card" :class="mode === 'single' ? 'is-single' : 'is-batch'" :data-test="mode === 'single' ? 'ai-gen-task-panel' : 'ai-gen-batch-panel'">
          <div class="batch-head-row" data-test="ai-gen-batch-head-row">
            <div class="section-title">{{ mode === 'single' ? t('aiGenerate.sectionTaskProgress') : t('aiGenerate.sectionBatchProgress') }}</div>
            <!-- 11-20 detail layout pass: the settled-state overview rides the SAME line as
                 the section title (it was its own band above the progress card) — one
                 band less of chrome height, the queue gets the freed rows. Anchors
                 (ai-gen-batch-progress-count / cancelled-count) move with it. -->
            <div v-if="mode === 'batch' && batch" class="batch-progress-head">
              <span class="batch-progress-count" data-test="ai-gen-batch-progress-count">
                {{ t('aiGenerate.doneProgress', { done: batch.done + batch.failed + batch.cancelled, total: batch.total }) }}
              </span>
              <span class="batch-progress-sub" data-test="ai-gen-batch-sub-progress">
                {{ t('aiGenerate.subProgress', { ok: batch.done, fail: batch.failed, pending: batch.pending + batch.running }) }}
                <span v-if="batch.cancelled > 0" class="batch-cancelled-count" data-test="ai-gen-batch-cancelled-count">{{ t('aiGenerate.cancelledCount', { n: batch.cancelled }) }}</span>
                <!-- Parked rows waiting for an answer: the server bucket, not a
                     subtraction on this side. Without it a batch stopped on
                     clarify cards read as "done 3/5" forever. -->
                <span v-if="batch.awaiting > 0" class="batch-awaiting-count" data-test="ai-gen-batch-awaiting-count">{{ t('aiGenerate.awaitingCount', { n: batch.awaiting }) }}</span>
              </span>
            </div>
            <!-- Stalled marker: progress re-reads keep failing (an expired
                 sign-in being the proven cause) and the numbers above are
                 frozen; say so with the repair entry instead of waiting
                 silently. -->
            <span v-if="mode === 'batch' && batchReadStalled" class="batch-poll-stalled" data-test="ai-gen-poll-stalled">
              {{ t('aiGenerate.pollStalledTip', { n: batchPollFailures }) }}
            </span>
          </div>
          <!-- Pre-submit enumeration progress (R62): the submit path runs the
               scenario enumeration BEFORE the cost-confirm dialog, and this
               fixed-height tail window paints every settled row live — i/N
               badge, per-row status/elapsed/plain failure reason, heartbeat
               line when one row runs past 2s. Terminal detail stays for
               review (R67); the tail is capped so DOM cannot grow away. -->
          <div v-if="mode === 'batch' && enumRun" class="enum-progress-card" data-test="ai-gen-enum-progress" role="status">
            <div class="enum-progress-head">
              <span class="enum-progress-title">{{ t('aiGenerate.enumPanelTitle') }}</span>
              <span
                class="enum-progress-badge"
                :class="previewRunning ? 'is-running' : enumFailedCount > 0 ? 'is-partial' : 'is-done'"
                data-test="ai-gen-enum-badge"
              >
                {{ previewRunning
                  ? t('aiGenerate.enumRunningBadge', { done: enumRun.events.length, total: enumRun.total })
                  : t('aiGenerate.enumDoneBadge', { done: enumDoneCount, failed: enumFailedCount, total: enumRun.total }) }}
              </span>
              <span class="enum-progress-stage" data-test="ai-gen-enum-stage">
                {{ t(`aiGenerate.${enumStage}`) }}
              </span>
              <span v-if="previewRunning && enumIdleSeconds >= 2" class="enum-progress-beat" data-test="ai-gen-enum-heartbeat">
                {{ t('aiGenerate.enumHeartbeat', { seconds: enumIdleSeconds }) }}
              </span>
            </div>
            <ul class="enum-progress-list">
              <li
                v-for="event in enumRun.events"
                :key="event.seq"
                class="enum-progress-row"
                :class="`is-${event.status}`"
                :data-test="`ai-gen-enum-row-${event.seq}`"
              >
                <span class="enum-row-no">#{{ event.seq + 1 }}</span>
                <span class="enum-row-text" :title="enumRowText(event.seq)">{{ enumRowText(event.seq) }}</span>
                <span class="enum-row-status">{{ event.status === 'success' ? t('aiGenerate.enumRowDone') : t('aiGenerate.enumRowFailed') }}</span>
                <span class="enum-row-duration">{{ (event.durationMs / 1000).toFixed(1) }}s</span>
                <span v-if="event.message" class="enum-row-reason">{{ event.message }}</span>
              </li>
            </ul>
          </div>
          <template v-if="mode === 'single'">
          <template v-if="task">
            <div class="task-card" :class="`task-${task.status}`">
              <div class="task-header">
                <el-tag :type="AI_TASK_STATUS[task.status]?.type ?? 'info'" data-test="ai-gen-task-status">
                  {{ AI_TASK_STATUS[task.status]?.label ?? task.status }}
                </el-tag>
                <el-tag v-if="task.taskType === 2" type="info">{{ t('aiGenerate.tagScript') }}</el-tag>
                <el-tag v-else type="info">{{ t('aiGenerate.tagCase') }}</el-tag>
                <span class="task-id">{{ t('aiGenerate.taskNo', { id: task.id }) }}</span>
              </div>

              <div class="task-body">
                
                <template v-if="task.status === 1">
                  <div class="task-pending">
                    <el-icon class="spin-icon" :size="30"><Loading /></el-icon>
                    <div class="task-text">{{ t('aiGenerate.pendingText') }}</div>
                    <div class="task-sub">{{ t('aiGenerate.pendingSub') }}</div>
                  </div>
                </template>

                
                <template v-else-if="task.status === 2">
                  <div class="task-running">
                    <el-icon class="spin-icon" :size="30"><Loading /></el-icon>
                    <div class="task-text">{{ t('aiGenerate.runningText') }}</div>
                    <el-progress :percentage="66" :indeterminate="true" :duration="2" :show-text="false" class="task-progress" />
                    <div class="task-sub">{{ t('aiGenerate.runningSub') }}</div>
                    <el-button
                      type="danger"
                      plain
                      size="small"
                      class="task-stop"
                      :loading="stoppingTask"
                      data-test="ai-gen-stop-task"
                      @click="stopCurrentTask"
                    >{{ t('aiGenerate.stopTaskBtn') }}</el-button>
                  </div>
                </template>

                <!-- Stopped by a human: settled state, own branch (cancel door) -->
                <template v-else-if="task.status === 5">
                  <div class="task-cancelled">
                    <el-icon :size="30" color="#94a3b8"><CircleCloseFilled /></el-icon>
                    <div class="task-text">{{ t('aiGenerate.stoppedText') }}</div>
                    <!-- 11-20 report: a stopped single task got stuck with no door back —
                         same restart door as failed retry (backend now accepts cancelled). -->
                    <el-button
                      type="primary"
                      plain
                      :loading="retrying"
                      data-test="ai-gen-restart"
                      @click="retryTask"
                    >
                      <el-icon><RefreshRight /></el-icon>{{ t('aiGenerate.restartShort') }}
                    </el-button>
                  </div>
                </template>

                
                <!-- Parked on a clarification question: the run waits for the
                     operator instead of streaming; the card below is the one
                     door that resumes it. -->
                <template v-else-if="task.status === 6">
                  <div class="task-awaiting">
                    <div class="task-text">{{ t('aiGenerate.awaitingText') }}</div>
                    <div class="task-sub">{{ t('aiGenerate.awaitingSub') }}</div>
                  </div>
                </template>

                <template v-else-if="task.status === 3">
                  <div class="task-done">
                    <el-icon :size="34" color="#34d399"><CircleCheckFilled /></el-icon>
                    <div class="task-text">{{ t('aiGenerate.doneText') }}</div>
                    <div v-if="task.caseId && caseProbe !== 'blocked'" class="task-link">
                      <el-button
                        type="primary"
                        link
                        :loading="caseProbe === 'checking'"
                        data-test="ai-gen-open-case"
                        @click="router.push({ path: `/cases/${task.caseId}`, query: { projectId: String(task.projectId ?? '') } })"
                      >
                        {{ t('aiGenerate.openCaseBtn') }}
                      </el-button>
 
                      <el-button
                        v-if="fromMatrixLink"
                        type="primary"
                        link
                        data-test="ai-gen-back-matrix"
                        @click="router.push({ path: '/coverage', query: { projectId: String(task.projectId) } })"
                      >
                        {{ t('aiGenerate.backMatrixBtn') }}
                      </el-button>
                    </div>
                    <div v-else-if="task.caseId" class="task-missing" data-test="ai-gen-case-unreachable">
                      <div class="task-missing-msg">{{ caseProbeMessage || t('aiGenerate.caseUnavailable') }}</div>
                      <el-button
                        type="primary"
                        plain
                        data-test="ai-gen-goto-library"
                        @click="router.push(caseLibraryRoute(task.projectId ?? ''))"
                      >
                        {{ t('caseDetail.gotoCaseLibrary') }}
                      </el-button>
                    </div>
                    <div class="task-sub">
                      {{ t('aiGenerate.taskNo', { id: task.id }) }} · {{ task.retryCnt > 0 ? t('aiGenerate.afterRetries', { n: task.retryCnt }) : t('aiGenerate.firstPass') }}
                    </div>
                  </div>
                </template>

                
                <template v-else>
                  <div class="task-failed">
                    <el-icon :size="34" color="#f87171"><CircleCloseFilled /></el-icon>
                    <div class="task-text">{{ t('aiGenerate.failText') }}</div>
                    <div class="task-error" data-test="ai-gen-task-error">{{ task.errorMsg || t('aiGenerate.unknownError') }}</div>
                    <div class="task-sub">
                      {{ task.errorCode ? t('aiGenerate.errCodePrefix', { code: task.errorCode }) : '' }}{{ t('aiGenerate.retriedTimes', { n: task.retryCnt }) }}
                    </div>
                    <el-button
                      type="primary" plain
                      :loading="retrying"
                      data-test="ai-gen-retry"
                      @click="retryTask"
                    >
                      <el-icon><RefreshRight /></el-icon>{{ t('aiGenerate.retryBtn') }}
                    </el-button>
                  </div>
                </template>
              </div>
              <ChatClarifyCard
                v-if="task.status === 6 && singleAskCard"
                :key="`single-ask-${singleAskKey}`"
                class="ai-gen-ask-card"
                data-test="ai-gen-ask-card"
                :card="singleAskCard"
                :running="false"
                @answer="answerSingleAsk"
              />
              <!-- R67 retention exit: a settled task whose ledger replays
                   empty keeps the retention sentence on screen instead of a
                   silent blank (the retention keys and the settings entry are
                   named by the shared sentence). -->
              <div
                v-if="singleTailExpired"
                class="task-sub ai-gen-tail-expired"
                data-test="ai-gen-single-tail-expired"
              >
                {{ t('runHistory.tailExpired', { param: 'ai.stream.event-retention-days' }) }}
              </div>
            </div>
          </template>
          <el-empty v-else :description="t('aiGenerate.emptySingleDesc')" :image-size="80">
            <template v-if="projectId && form.requirement.trim()">
              <div class="task-sub" data-test="ai-gen-empty-auto-hint">
                {{ autoEnumerate === 1 ? t('aiGenerate.autoEnumHintOnSingle') : t('aiGenerate.autoEnumHintOffSingle') }}
              </div>
              <el-button type="primary" plain @click="submit">
                {{ t('aiGenerate.submitNowBtn') }}
              </el-button>
            </template>
          </el-empty>
          </template>

          
          <template v-else-if="mode === 'batch'">
            <template v-if="batch">
              <div class="batch-progress-card">
                
                <el-progress
                  :percentage="batchProgressPercent"
                  :status="batchProgressStatus"
                  class="batch-progress-bar"
                />
                <!-- Server-assembled waiting notice (reason / backlog / recovery
                     estimate); rendered verbatim, no local copy of the sentence. -->
                <div
                  v-if="batch.queueNotice"
                  class="batch-queue-notice"
                  data-test="ai-gen-queue-notice"
                  role="status"
                >
                  <el-icon><Loading /></el-icon>
                  <span>{{ batch.queueNotice }}</span>
                </div>
                <div v-if="batch.failed > 0 && batch.done === 0" class="batch-unavailable" data-test="ai-gen-batch-unavailable">
                  <el-icon><WarningFilled /></el-icon>
                  {{ t('aiGenerate.unavailableTip') }}
                </div>
                <div v-else-if="batch.failed > 0" class="batch-partial-fail">
                  <el-icon><WarningFilled /></el-icon>
                  {{ t('aiGenerate.partialFailTip') }}
                </div>
                <!-- Reader scrolled up while rows kept arriving: the counter
                     names how many wait and the button returns to the newest
                     row (same follow widget as the process tail). -->
                <div
                  v-if="!batchListFollowing"
                  class="batch-follow-paused"
                  data-test="ai-gen-batch-follow-paused"
                  role="status"
                >
                  <span>{{ t('document.tailPaused') }}</span>
                  <el-tag size="small" type="warning" data-test="ai-gen-batch-follow-count">
                    {{ batchListUnread }}
                  </el-tag>
                  <el-button
                    size="small"
                    type="primary"
                    data-test="ai-gen-batch-jump-latest"
                    @click="resumeBatchListFollow()"
                  >
                    {{ t('document.tailJumpLatest') }}
                  </el-button>
                </div>
                <div
                  ref="batchListEl"
                  class="batch-item-list"
                  data-test="ai-gen-batch-items"
                  @scroll.passive="onBatchListScroll"
                >
                  <div v-for="(item, idx) in batch.items" :key="item.taskId" class="batch-item" :data-test="`ai-gen-batch-item-${idx}`">
                    <el-checkbox
                      v-if="item.status === 4"
                      class="batch-item-select"
                      :id="`ai-gen-batch-select-${item.taskId}`"
                      :model-value="retrySelected.includes(item.taskId)"
                      data-test="ai-gen-batch-select"
                      @change="toggleRetrySelect(item.taskId)"
                    />
                    <span class="batch-item-no">{{ idx + 1 }}</span>
                    <div class="batch-item-main">
                      <div class="batch-item-title" :title="item.requirementText">
                        {{ item.requirementText }}
                      </div>
                      <div class="batch-item-status">
                        <el-tag v-if="item.status === 1" size="small" type="info">{{ t('aiGenerate.stQueued') }}</el-tag>
                        <el-tag v-else-if="item.status === 2" size="small" type="warning">{{ t('aiGenerate.stRunning') }}</el-tag>
                        <el-tag v-else-if="item.status === 3" size="small" type="success">{{ t('aiGenerate.stDone') }}</el-tag>
                        <el-tag v-else-if="item.status === 5" size="small" type="info">{{ t('aiGenerate.stCancelled') }}</el-tag>
                        <el-tag v-else-if="item.status === 6" size="small" type="warning">{{ t('dict.ai.task.awaiting') }}</el-tag>
                        <el-tag v-else size="small" type="danger">{{ t('aiGenerate.stFailed') }}</el-tag>
                        <span v-if="item.status === 4 && item.errorMsg" class="batch-item-error" :title="item.errorMsg">
                          {{ item.errorMsg }}
                        </span>
                      </div>
                      <ChatClarifyCard
                        v-if="item.status === 6 && batchAskCards.get(item.taskId)"
                        :key="`batch-ask-${item.taskId}-${batchAskKeys[item.taskId] ?? 0}`"
                        class="ai-gen-batch-ask-card"
                        data-test="ai-gen-batch-ask-card"
                        :card="batchAskCards.get(item.taskId)!"
                        :running="false"
                        @answer="(option: string) => answerBatchAsk(item.taskId, option)"
                      />
                    </div>
                    <el-button
                      v-if="item.status === 3 && item.caseId"
                      type="primary"
                      link
                      size="small"
                      :data-test="`ai-gen-batch-open-${idx}`"
                      @click="router.push(`/cases/${item.caseId}`)"
                    >
                      {{ t('aiGenerate.openCaseShort') }}
                    </el-button>
                    <el-button
                      v-else-if="item.status === 4"
                      link
                      size="small"
                      :loading="retryingIds.includes(item.taskId)"
                      data-test="ai-gen-batch-retry-one"
                      @click="retryBatchItem(item.taskId)"
                    >
                      {{ t('aiGenerate.retryShort') }}
                    </el-button>
                    <el-button
                      v-else-if="item.status === 2"
                      link
                      size="small"
                      type="danger"
                      :loading="stoppingIds.includes(item.taskId)"
                      data-test="ai-gen-batch-stop-one"
                      @click="stopBatchItem(item.taskId)"
                    >
                      {{ t('aiGenerate.stopShort') }}
                    </el-button>
                    <el-button
                      v-else-if="item.status === 5"
                      link
                      size="small"
                      type="primary"
                      :loading="retryingIds.includes(item.taskId)"
                      data-test="ai-gen-batch-restart-one"
                      @click="retryBatchItem(item.taskId)"
                    >
                      {{ t('aiGenerate.restartShort') }}
                    </el-button>
                  </div>
                </div>
                <!-- Degrade banner: the semantic coverage check fell back to fragment
                     matching this round; the ledger carry the provider error and the fix
                     path, so the face names it instead of reporting a clean run. -->
                <el-alert
                  v-if="embeddingDegradeNotice"
                  class="batch-degrade-banner"
                  type="warning"
                  :closable="false"
                  show-icon
                  :title="t('aiGenerate.embeddingDegradeTitle')"
                  :description="embeddingDegradeNotice"
                  data-test="ai-gen-embedding-degrade-banner"
                />
                <!-- P4: one aggregated tail of every sub-task's ledger on
 the shared drawer (same component as extraction / steps). -->
                <TaskTailDrawer
                  v-if="batch"
                  :events="batchTailEvents"
                  :live="batchTailLive"
                  :expired="batchTailExpired"
                  retention-param="ai.stream.event-retention-days"
                  :can-stop="batchTailLive"
                  class="batch-tail-drawer"
                  @stop="stopRunningItems"
                />
                <div v-if="batch.failed > 0" class="batch-retry-failed">
                  <el-checkbox
                    class="batch-retry-select-all"
                    :model-value="allFailedSelected"
                    :indeterminate="retrySelectedCount > 0 && !allFailedSelected"
                    data-test="ai-gen-batch-select-all-failed"
                    @change="toggleSelectAllFailed"
                  >
                    {{ t('aiGenerate.previewSelectAll') }} {{ batchFailedIds.length }}
                  </el-checkbox>
                  <el-button
                    type="primary"
                    plain
                    :loading="retryFailedLoading"
                    data-test="ai-gen-batch-retry-failed"
                    @click="retryFailedItems"
                  >
                    <el-icon><RefreshRight /></el-icon>{{ t('aiGenerate.retryFailedBtn', { n: retryTargetCount }) }}
                  </el-button>
                  <span v-if="retryRunning" class="batch-retry-progress" data-test="ai-gen-batch-retry-progress">
                    {{ retryProgress?.done ?? 0 }}/{{ retryProgress?.total ?? 0 }}
                  </span>
                  <el-button
                    v-if="retryRunning"
                    size="small"
                    type="danger"
                    data-test="ai-gen-batch-retry-stop"
                    @click="stopRetryPass"
                  >
                    {{ t('aiGenerate.stopShort') }}
                  </el-button>
                  <span class="batch-retry-hint">{{ t('aiGenerate.retryFailedHint') }}</span>
                </div>
              </div>
            </template>
            <el-empty
              v-else
              :description="previewRunning ? t('aiGenerate.emptyBatchEnumRunningDesc') : t('aiGenerate.emptyBatchDesc')"
              :image-size="80"
            >
              <el-button
                v-if="projectId && filledBatchCount > 0 && !previewRunning"
                type="primary"
                plain
                @click="submitBatch"
              >
                {{ t('aiGenerate.modeBatch') }}
              </el-button>
            </el-empty>
          </template>

          <!-- Adaptive multi-round run: one blocking request carries all rounds,
               so the window shows a live elapsed beat while it runs and the
               settled transcript after. Server-side detail (per-round events)
               arrives with the result; nothing here invents intermediate rows. -->
          <template v-else>
            <div class="task-card adaptive-card" data-test="ai-gen-adaptive-progress">
              <template v-if="adaptiveRunning">
                <div class="task-running">
                  <el-icon class="spin-icon" :size="30"><Loading /></el-icon>
                  <div class="task-text">{{ t('aiGenerate.adaptiveRunningText') }}</div>
                  <el-progress :percentage="66" :indeterminate="true" :duration="2" :show-text="false" class="task-progress" />
                  <div class="task-sub" data-test="ai-gen-adaptive-elapsed">
                    {{ t('aiGenerate.adaptiveRunningElapsed', { seconds: adaptiveElapsed }) }}
                  </div>
                </div>
              </template>
              <template v-else-if="adaptiveResult">
                <div class="adaptive-result-head">
                  <el-tag :type="adaptiveStopTagType" data-test="ai-gen-adaptive-stop-reason">
                    {{ adaptiveStopText }}
                  </el-tag>
                  <span class="task-sub" data-test="ai-gen-adaptive-summary">
                    {{ t('aiGenerate.adaptiveRoundsSummary', { rounds: adaptiveResult.rounds, flat: adaptiveResult.flatRounds }) }}
                  </span>
                </div>
                <div
                  v-if="adaptiveResult.stopReason === 'BUDGET_EXHAUSTED'"
                  class="field-hint"
                  data-test="ai-gen-adaptive-budget-where"
                >
                  <el-icon><InfoFilled /></el-icon>
                  <span>{{ t('aiGenerate.adaptiveBudgetWhere') }}</span>
                </div>
                <div class="adaptive-transcript">
                  <div class="section-title">{{ t('aiGenerate.adaptiveTranscriptTitle') }}</div>
                  <pre class="adaptive-transcript-body" data-test="ai-gen-adaptive-transcript">{{ adaptiveResult.transcript }}</pre>
                </div>
              </template>
              <el-empty v-else :description="t('aiGenerate.adaptiveEmptyDesc')" :image-size="80" />
              <!-- R62/R67: the run's frames ride the shared tail drawer on its
                   anchor row — the same widget the single and batch faces use,
                   so an in-flight batch is observable and a settled one replays
                   without a second event channel. -->
              <TaskTailDrawer
                v-if="adaptiveTaskId"
                :events="adaptiveTailEvents"
                :live="adaptiveRunning"
                :expired="adaptiveTailExpired"
                retention-param="ai.stream.event-retention-days"
                :can-stop="false"
                class="adaptive-tail-drawer"
              />
            </div>
          </template>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { computed, h, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { bizErrorMsg } from '@/utils/bizError'
import {
  generateCases,
  retryAiTask,
  cancelAiTask,
  answerAiTaskAsk,
  estimateBatchGenerate,
  batchGenerateCases,
  getAiBatchLimit,
  getLatestGeneration,
  runScenarioPreview,
  listScenarioPreviews,
  anchorAdaptiveRound,
  runAdaptiveRound,
  type AdaptiveRoundResult,
  AI_TASK_STATUS,
} from '@/api/ai'
import { listRequirements, listUncoveredRequirements, type RequirementItem } from '@/api/requirement'
import { getCase } from '@/api/case'
import { caseLibraryRoute } from '@/utils/caseLoadFailure'
import { buildBatchPayload, chunkBatchRows, gapRemainingCount, parseRequirementIdsParam, rowsFromGapItems, type BatchRow, type AiBatchItemPayload } from '@/utils/aiBatchLinkage'
import {
  DEFAULT_SCENARIO_LABELS,
  buildPreviewRunPlan,
  enumeratePreviewPlan,
  defaultSelectedKeys,
  expandSelectedItems,
  newPreviewBatchId,
  requirementLinksByRowId,
  scenarioSelectionKey,
  mergeStreamedPreviewRows,
  scenarioPreviewWidth,
  type PreviewStepEvent,
  type ScenarioPreviewRow,
} from '@/utils/aiScenarioSelection'
import { useAiTaskPolling } from '@/composables/useAiTaskPolling'
import { adaptiveMaxRounds, loadAdaptiveRoundCap } from '@/composables/adaptiveRoundCap'
import { useWindowedList } from '@/composables/useWindowedList'
import { useAiBatchPolling } from '@/composables/useAiBatchPolling'
import { useScrollFollow } from '@/composables/useScrollFollow'
import { failedTaskIds, pruneRetrySelection, retryWidth, runRetryPass, selectAllFailed, toggleFailedSelection } from '@/utils/batchRetry'
import { mergeRemoteOptions } from '@/utils/selectorRemote'
import { useProjectPageContext } from '@/composables/useProjectPageContext'
import TaskTailDrawer from '@/components/TaskTailDrawer.vue'
import ChatClarifyCard from '@/components/ChatClarifyCard.vue'
import { useGenBatchEventTail } from '@/composables/useGenBatchEventTail'
import type { ClarifyCard } from '@/composables/chatDockReducer'
import { latestClarifyAsk, latestClarifyAskForScope } from '@/utils/clarifyAsk'
import { fetchTaskProcessEvents, mergeEvents, openTaskProcessEventTail, type ExtractionEvent, type TailHandle } from '@/api/taskEvents'
import { replayExpiryVerdict } from '@/composables/useTestRunTail'

const { t } = useI18n()

const route = useRoute()
const router = useRouter()
// Header context is the single ownership source (T396b): URL priority chain
// (?projectId deep link from the coverage matrix / doc suggestions) → primaryId.
// The legacy in-page project selector retired — a create wizard must not keep a
// second channel around the global context (ownership-echo iron rule 1).
const { projectId } = useProjectPageContext()

const form = ref<{ requirement: string; requirementId?: number }>({
  requirement: '',
  requirementId: undefined,
})
const requirements = ref<RequirementItem[]>([])
/** Project-wide requirement count from the server, so the empty hint never reads a page length. */
const requirementTotal = ref(0)
const requirementLoading = ref(false)
let requirementSearchTimer: ReturnType<typeof setTimeout> | null = null
const REQUIREMENT_PAGE_SIZE = 50
const REQUIREMENT_SEARCH_DEBOUNCE_MS = 250
/** Cross-page deep links carry a wanted requirement point (A3 loop) — prefill it once
 *  after the first requirement list lands; later context switches must not re-apply it. */
const prefillRequirementId = Number(route.query.requirementId)
let requirementPrefillDone = false
const submitting = ref(false)
const retrying = ref(false)

// ---------- adaptive multi-round mode ----------
// One blocking request runs the whole loop server-side; the window keeps an
// elapsed beat so a long run never looks frozen, then renders the settled
// transcript. The round cap is the server value (no local second default).
const adaptiveForm = ref({ seedScenario: '', acceptanceCriteria: '' })
const adaptiveRunning = ref(false)
const adaptiveResult = ref<AdaptiveRoundResult | null>(null)
const adaptiveElapsed = ref(0)
let adaptiveTimer: ReturnType<typeof setInterval> | null = null

// Anchor row of the current adaptive run. The page books it before submitting
// the round, so the shared tail drawer can follow the run while it is in
// flight and replay it after it settles (R62/R67) — the same widget the single
// and batch faces use, never a second event channel.
const adaptiveTaskId = ref<number | null>(null)
const adaptiveTailEvents = ref<ExtractionEvent[]>([])
const adaptiveTailExpired = ref(false)
let adaptiveTail: TailHandle | null = null

function closeAdaptiveTail(): void {
  if (adaptiveTail) adaptiveTail.close()
  adaptiveTail = null
  adaptiveTailEvents.value = []
  adaptiveTailExpired.value = false
  adaptiveTaskId.value = null
}

/**
 * Retention exit of the adaptive face: the trail always writes its opening
 * frame through the shared door, so an empty window on a run that finished
 * successfully means the retention sweeper retired the frames instead of the
 * run never having any (a failed run keeps the honest empty state).
 */
async function assessAdaptiveTailExpiry(): Promise<void> {
  adaptiveTailExpired.value = false
  if (!adaptiveResult.value || !adaptiveTaskId.value) return
  if (adaptiveTailEvents.value.length > 0) return
  try {
    const rows = await fetchTaskProcessEvents(adaptiveTaskId.value, 0)
    if (rows.length > 0) {
      adaptiveTailEvents.value = mergeEvents(adaptiveTailEvents.value, rows)
      return
    }
    adaptiveTailExpired.value = replayExpiryVerdict(0, 1)
  } catch {
    // A failed probe keeps the honest empty state instead of claiming expiry.
    adaptiveTailExpired.value = false
  }
}

watch(adaptiveRunning, running => {
  if (!running) void assessAdaptiveTailExpiry()
})

const ADAPTIVE_STOP_KEYS: Record<string, string> = {
  ALL_COVERED: 'aiGenerate.adaptiveStopAllCovered',
  FLAT: 'aiGenerate.adaptiveStopFlat',
  MAX_ROUNDS: 'aiGenerate.adaptiveStopMaxRounds',
  BUDGET_EXHAUSTED: 'aiGenerate.adaptiveStopBudgetExhausted',
}

const adaptiveStopText = computed(() => {
  const reason = adaptiveResult.value?.stopReason ?? ''
  const key = ADAPTIVE_STOP_KEYS[reason]
  return key ? t(key) : t('aiGenerate.adaptiveStopUnknown', { reason })
})

const adaptiveStopTagType = computed<'success' | 'warning' | 'info' | 'danger'>(() => {
  const reason = adaptiveResult.value?.stopReason
  if (reason === 'ALL_COVERED') return 'success'
  if (reason === 'BUDGET_EXHAUSTED') return 'danger'
  if (reason === 'MAX_ROUNDS') return 'warning'
  return 'info'
})

async function submitAdaptiveRound(): Promise<void> {
  const pid = projectId.value
  if (!pid || adaptiveRunning.value) return
  const seed = adaptiveForm.value.seedScenario.trim()
  if (!seed) return
  const criteria = adaptiveForm.value.acceptanceCriteria.trim()
  closeAdaptiveTail()
  adaptiveRunning.value = true
  adaptiveResult.value = null
  adaptiveElapsed.value = 0
  adaptiveTimer = setInterval(() => {
    adaptiveElapsed.value += 1
  }, 1000)
  try {
    // Book the anchor first: its id is what the tail drawer follows, so the
    // run's frames are observable while the blocking call is still in flight.
    const anchor = await anchorAdaptiveRound({ projectId: pid, seedScenario: seed })
    const anchoredTaskId = anchor?.taskId ?? 0
    if (anchoredTaskId > 0) {
      adaptiveTaskId.value = anchoredTaskId
      adaptiveTail = openTaskProcessEventTail(anchoredTaskId, 0, rows => {
        adaptiveTailEvents.value = mergeEvents(adaptiveTailEvents.value, rows)
      })
    }
    adaptiveResult.value = await runAdaptiveRound({
      projectId: pid,
      taskId: anchoredTaskId,
      targetType: 'api',
      seedScenario: seed,
      acceptanceCriteria: criteria || undefined,
    })
  } catch (e) {
    ElMessage.error(bizErrorMsg(e, t('aiGenerate.adaptiveFail')))
  } finally {
    adaptiveRunning.value = false
    if (adaptiveTimer) {
      clearInterval(adaptiveTimer)
      adaptiveTimer = null
    }
  }
}

onUnmounted(() => {
  if (adaptiveTimer) {
    clearInterval(adaptiveTimer)
    adaptiveTimer = null
  }
  closeAdaptiveTail()
})


const fromMatrixLink = computed(() => {
  const rid = Number(route.query.requirementId)
  return Number.isFinite(rid) && rid > 0
})

const taskIdRef = ref<number | null>(null)
const { task, startPolling } = useAiTaskPolling(taskIdRef)

// ---------- parked question card (single face) ----------
// The stage-1 tool loop can park on a clarification question instead of
// guessing; the card below the status block is the one door that resumes it.
// Frames ride the same task ledger the batch face reads (one pump, one folding
// rule), so nothing here opens a second event channel.
const singleTailEvents = ref<ExtractionEvent[]>([])
let singleTail: TailHandle | null = null
/** R67 retention exit of the single-task face: the shared verdict flips it
 *  when a settled task replays an empty ledger. The adaptive-round trail
 *  always writes its opening frame through the shared event door, so an
 *  empty window on a settled task means the retention sweeper retired the
 *  frames instead of the run never having any. */
const singleTailExpired = ref(false)

function closeSingleTail(): void {
  if (singleTail) singleTail.close()
  singleTail = null
  singleTailEvents.value = []
  singleTailExpired.value = false
}

async function assessSingleTailExpiry(): Promise<void> {
  singleTailExpired.value = false
  const current = task.value
  if (!current) return
  // Only a completed run proves frames landed (a failure before the first
  // frame is a different story and keeps the honest empty state).
  if (current.status !== 3) return
  if (singleTailEvents.value.length > 0) return
  try {
    const rows = await fetchTaskProcessEvents(current.id, 0)
    if (singleTailEvents.value.length > 0) return
    singleTailExpired.value = replayExpiryVerdict(rows.length, 1)
  } catch {
    // A failed probe keeps the honest empty state instead of claiming expiry.
    singleTailExpired.value = false
  }
}

watch(
  () => task.value?.status,
  status => {
    if (status === 3) void assessSingleTailExpiry()
  },
)

watch(
  () => task.value?.id,
  (id) => {
    closeSingleTail()
    if (!id) return
    singleTail = openTaskProcessEventTail(id, 0, (rows) => {
      singleTailEvents.value = mergeEvents(singleTailEvents.value, rows)
    })
  },
)
onUnmounted(closeSingleTail)

const singleAskCard = computed(() => latestClarifyAsk(singleTailEvents.value))
const singleAskKey = ref(0)
const singleAnswerBusy = ref(false)

async function answerSingleAsk(option: string): Promise<void> {
  const card = singleAskCard.value
  const current = task.value
  if (!card || !current || singleAnswerBusy.value) return
  singleAnswerBusy.value = true
  try {
    await answerAiTaskAsk(current.id, option)
    // Silent re-read: the resumed round flips the status and the answer frame
    // clears the card — no manual refresh anywhere.
    await startPolling()
  } catch (e) {
    // The card seals on the first press; a failed submission must be
    // answerable again, so remount it and name the failure.
    singleAskKey.value += 1
    ElMessage.error(bizErrorMsg(e, t('aiGenerate.awaitingAnswerFailed')))
  } finally {
    singleAnswerBusy.value = false
  }
}

const taskFinished = computed(() => task.value !== null && (task.value.status === 3 || task.value.status === 4))

/** Whether the case id carried by a finished task still opens. A cleaned sentinel used to
 *  produce a direct button that bounced the user into a 404 with a recycle-bin instruction;
 *  the door is now offered only after the existing case read confirms the row (no new channel). */
const caseProbe = ref<'idle' | 'checking' | 'openable' | 'blocked'>('idle')
const caseProbeMessage = ref<string | null>(null)

async function probeGeneratedCase(id: number): Promise<void> {
  caseProbe.value = 'checking'
  try {
    await getCase(id)
    caseProbe.value = 'openable'
    caseProbeMessage.value = null
  } catch (e) {
    caseProbe.value = 'blocked'
    caseProbeMessage.value = (e as Error).message || null
  }
}

watch(
  () => [task.value?.status, task.value?.caseId] as const,
  ([status, caseId]) => {
    if (status === 3 && typeof caseId === 'number' && caseId > 0) void probeGeneratedCase(caseId)
    else if (caseProbe.value !== 'idle') caseProbe.value = 'idle'
  },
)


const maxBatchRows = ref(500)
const mode = ref<'single' | 'batch' | 'adaptive'>('single')
const batchRows = ref<BatchRow[]>([{ text: '' }])
const batchScrollEl = ref<HTMLElement | null>(null)
// The batch editor holds one row per requirement point (the gap fill lands a
// full server page). Rendering every row kept the per-frame layout cost growing
// with the list length, so the rows window through the repo-wide virtualiser:
// DOM rows stay near the viewport while the scroll box keeps the full height.
const {
  visible: visibleBatchRows,
  padTop: batchPadTop,
  padBottom: batchPadBottom,
  start: batchWinStart,
  sync: syncBatchWindow,
  measurePitch: measureBatchPitch,
  resetWindow: resetBatchWindow,
} = useWindowedList(batchRows, {
  scroller: () => batchScrollEl.value,
  rowPitch: 76,
  buffer: 4,
})

const windowedBatchRows = computed(() =>
  visibleBatchRows.value.map((row, offset) => ({ row, index: batchWinStart.value + offset })),
)

function onBatchScroll(): void {
  syncBatchWindow()
  measureBatchPitch()
}

/** Re-anchor the window after the host scroll box mounts or its rows change. */
function refreshBatchWindow(anchor?: 'top' | 'bottom'): void {
  void nextTick(() => {
    if (!batchScrollEl.value) return
    if (anchor === 'top') resetBatchWindow()
    else if (anchor === 'bottom') batchScrollEl.value.scrollTop = batchScrollEl.value.scrollHeight
    syncBatchWindow()
    measureBatchPitch()
  })
}

watch(mode, (m) => {
  if (m === 'batch') refreshBatchWindow('top')
})
const batchSubmitting = ref(false)
const batchIdRef = ref<number | null>(null)
const { batch, pollFailures: batchPollFailures, readStalled: batchReadStalled, startPolling: startBatchPolling } = useAiBatchPolling(batchIdRef)

// Batch result list follow: keep the row that just changed in view while the
// batch runs; a reader who scrolled up keeps their place and gets a counter of
// what arrived meanwhile. Shared widget with the process tail (one behaviour,
// not two).
const batchListEl = ref<HTMLElement | null>(null)
const {
  following: batchListFollowing,
  unread: batchListUnread,
  onScroll: onBatchListScroll,
  resumeFollow: resumeBatchListFollow,
  notifyChange: notifyBatchListChange,
} = useScrollFollow({ el: () => batchListEl.value })
/** taskId -> last seen status, so only real transitions count as changes */
const seenBatchStatuses = new Map<number, number>()

function revealBatchItem(idx: number): void {
  void nextTick(() => {
    const list = batchListEl.value
    if (!list) return
    const row = list.querySelector<HTMLElement>(`[data-test="ai-gen-batch-item-${idx}"]`)
    if (!row) return
    const listRect = list.getBoundingClientRect()
    const rowRect = row.getBoundingClientRect()
    if (rowRect.bottom > listRect.bottom) list.scrollTop = list.scrollHeight
    else if (rowRect.top < listRect.top) list.scrollTop += rowRect.top - listRect.top - 8
  })
}

watch(
  () => batch.value?.items,
  (items) => {
    if (!items || items.length === 0) return
    const firstRead = seenBatchStatuses.size === 0
    const changed: number[] = []
    items.forEach((item, idx) => {
      if (seenBatchStatuses.get(item.taskId) === item.status) return
      seenBatchStatuses.set(item.taskId, item.status)
      if (!firstRead) changed.push(idx)
    })
    if (firstRead || changed.length === 0) return
    if (batchListFollowing.value) revealBatchItem(changed[changed.length - 1])
    else notifyBatchListChange(changed.length)
  },
)

// A new batch starts from a clean follow state (no leftovers from the last one)
watch(batchIdRef, () => {
  seenBatchStatuses.clear()
  resumeBatchListFollow()
})
// Aggregated live tail of the batch's sub-task ledgers .
const { events: batchTailEvents, live: batchTailLive, expired: batchTailExpired, assessExpiry: assessBatchTailExpiry } = useGenBatchEventTail(batch)
/** Newest degrade frame from any sub-task ledger (null when none this round). */
const embeddingDegradeNotice = computed<string | null>(() => {
  const hit = [...batchTailEvents.value].reverse()
    .find(e => e.level === 'warn' && String(e.summary ?? '').includes('语义覆盖核对不可用')) // no-cjk-keep: matches the ledger degrade notice wording
  return hit ? String(hit.summary) : null
})

// ---------- parked question cards (batch face) ----------
// One card per parked sub-task, folded from that task's own rows only (the
// aggregated ledger tags every row with its source id). A neighbouring task's
// question never surfaces under this row.
const batchAskCards = computed(() => {
  const map = new Map<number, ClarifyCard>()
  for (const item of batch.value?.items ?? []) {
    if (item.status !== 6) continue
    const card = latestClarifyAskForScope(batchTailEvents.value, item.taskId)
    if (card) map.set(item.taskId, card)
  }
  return map
})
const batchAskKeys = ref<Record<number, number>>({})
const batchAnswerBusy = ref<number[]>([])

async function answerBatchAsk(taskId: number, option: string): Promise<void> {
  if (batchAnswerBusy.value.includes(taskId)) return
  batchAnswerBusy.value = [...batchAnswerBusy.value, taskId]
  try {
    await answerAiTaskAsk(taskId, option)
    // Silent re-read keeps the progress numbers moving without a manual
    // refresh; the answer frame clears that row's card.
    await startBatchPolling()
  } catch (e) {
    batchAskKeys.value = { ...batchAskKeys.value, [taskId]: (batchAskKeys.value[taskId] ?? 0) + 1 }
    ElMessage.error(bizErrorMsg(e, t('aiGenerate.awaitingAnswerFailed')))
  } finally {
    batchAnswerBusy.value = batchAnswerBusy.value.filter((id) => id !== taskId)
  }
}
// R67 revisit door: once the batch settles, the still-in-flight window read
// gets a beat to land; an empty ledger with frames behind it swaps the
// drawer to the retention pointer instead of a blank box.
watch(batchTailLive, (isLive) => {
  if (isLive) return
  window.setTimeout(() => void assessBatchTailExpiry(), 1500)
}, { immediate: true })

const retryingIds = ref<number[]>([])
const retryFailedLoading = ref(false)
/** Ticked failed rows; pruned against the live failed set on every read so a
 *  row that already moved on can never be re-queued by a stale tick. */
const retrySelected = ref<number[]>([])
const retryRunning = ref(false)
const retryProgress = ref<{ done: number; total: number } | null>(null)
let retryController: AbortController | null = null

const batchListRows = computed(() => batch.value?.items ?? [])
const batchFailedIds = computed(() => failedTaskIds(batchListRows.value))
const retrySelectedCount = computed(() => pruneRetrySelection(retrySelected.value, batchFailedIds.value).length)
const allFailedSelected = computed(
  () => batchFailedIds.value.length > 0 && retrySelectedCount.value === batchFailedIds.value.length,
)
/** Count the retry door acts on: the ticks when any, otherwise every failed row. */
const retryTargetCount = computed(
  () => (retrySelectedCount.value > 0 ? retrySelectedCount.value : batchFailedIds.value.length),
)

function toggleRetrySelect(taskId: number): void {
  retrySelected.value = toggleFailedSelection(retrySelected.value, taskId, batchFailedIds.value)
}

function toggleSelectAllFailed(): void {
  retrySelected.value = selectAllFailed(retrySelected.value, batchFailedIds.value)
}

/** Stop door for the running pass: rows not yet sent keep their ticks. */
function stopRetryPass(): void {
  retryController?.abort()
}


const filledBatchCount = computed(
  () => batchRows.value.filter((r) => r.text.trim().length > 0).length,
)

// ---------- one-click case-gap handoff ----------
/** Count of this project's requirements with no covering live case, computed
 *  server-side (same coverage wording as the matrix — single source). The list
 *  page feeds the batch entry; the human gates after submit stay untouched. */
const GAP_FETCH_SIZE = 200
const gapCount = ref(0)
const gapItems = ref<RequirementItem[]>([])
/** Server page cursor of the gap list; the continue-fill entry advances it. */
const gapPage = ref(1)
/** Rows currently carried over from the gap list (drives the remaining count). */
const gapFilledRows = ref(0)
/** One-click fill state: button spinner plus the counted progress line. */
const gapFilling = ref(false)
const gapFillDone = ref(0)
const gapFillTarget = ref(0)

async function loadCaseGap(): Promise<void> {
  gapCount.value = 0
  gapItems.value = []
  gapPage.value = 1
  gapFilledRows.value = 0
  if (!projectId.value) return
  try {
    const res = await listUncoveredRequirements(projectId.value, 1, GAP_FETCH_SIZE)
    gapItems.value = res.list || []
    gapCount.value = res.total ?? gapItems.value.length
  } catch {
    gapCount.value = 0
    gapItems.value = []
  }
}

function nextFrame(): Promise<void> {
  return new Promise((resolve) => {
    if (typeof requestAnimationFrame === 'function') requestAnimationFrame(() => resolve())
    else window.setTimeout(resolve, 0)
  })
}

/** Append rows one chunk per animation frame; progress ticks after each chunk
 *  so the counted line moves while the list grows. */
async function appendRowsInFrames(rows: BatchRow[]): Promise<number> {
  let inserted = 0
  for (const chunk of chunkBatchRows(rows)) {
    batchRows.value.push(...chunk)
    inserted += chunk.length
    gapFillDone.value = inserted
    await nextFrame()
  }
  return inserted
}

const gapRemaining = computed(() => gapRemainingCount(gapCount.value, gapFilledRows.value))
const gapCanContinue = computed(
  () =>
    !gapFilling.value &&
    gapRemaining.value > 0 &&
    gapFilledRows.value > 0 &&
    batchRows.value.length < maxBatchRows.value,
)
const gapAtRowCap = computed(
  () => gapFilledRows.value > 0 && gapRemaining.value > 0 && batchRows.value.length >= maxBatchRows.value,
)

/** Fill the existing batch-creation rows with the gap requirements (title plus
 *  acceptance criteria when present — the same text channel as manual rows).
 *  User-typed rows are replaced only after an explicit confirm. The rows land
 *  in frame chunks and the receipt names both the filled count and the
 *  uncovered total, so a capped fill never reads as full coverage. */
async function applyGapPrefill(): Promise<void> {
  if (gapFilling.value) return
  if (gapItems.value.length === 0) await loadCaseGap()
  if (gapItems.value.length === 0) return
  if (filledBatchCount.value > 0) {
    try {
      await ElMessageBox.confirm(
        t('aiGenerate.gapReplaceTip', { n: filledBatchCount.value }),
        t('aiGenerate.gapReplaceTitle'),
        { type: 'warning' },
      )
    } catch {
      return
    }
  }
  // Feedback settles before the view swap: the spinner and the counted line are
  // part of the same update that brings the batch editor in, so the click never
  // spends a frame with no visible change.
  const rows = rowsFromGapItems(gapItems.value.slice(0, maxBatchRows.value), t('aiGenerate.gapAcPrefix'))
  gapFilling.value = true
  gapFillDone.value = 0
  gapFillTarget.value = rows.length
  mode.value = 'batch'
  batchRows.value = []
  gapFilledRows.value = 0
  refreshBatchWindow('top')
  try {
    const inserted = await appendRowsInFrames(rows)
    gapFilledRows.value = inserted
    refreshBatchWindow()
    ElMessage.success(t('aiGenerate.gapFilledDetail', { filled: inserted, total: gapCount.value }))
  } finally {
    gapFilling.value = false
  }
}

/** Continue-fill: pull the next server page of uncovered requirements and
 *  append it, still capped by the per-batch row limit. */
async function applyGapContinue(): Promise<void> {
  if (gapFilling.value || !projectId.value) return
  const room = maxBatchRows.value - batchRows.value.length
  if (room <= 0) return
  gapFilling.value = true
  try {
    const page = gapPage.value + 1
    const res = await listUncoveredRequirements(projectId.value, page, GAP_FETCH_SIZE)
    const items = (res.list || []).slice(0, room)
    if (items.length === 0) {
      ElMessage.info(t('aiGenerate.gapContinueEmpty'))
      return
    }
    gapPage.value = page
    const rows = rowsFromGapItems(items, t('aiGenerate.gapAcPrefix'))
    gapFillDone.value = 0
    gapFillTarget.value = rows.length
    const inserted = await appendRowsInFrames(rows)
    gapFilledRows.value += inserted
    ElMessage.success(t('aiGenerate.gapFilledDetail', { filled: gapFilledRows.value, total: gapCount.value }))
  } catch {
    ElMessage.error(t('aiGenerate.gapContinueFail'))
  } finally {
    gapFilling.value = false
  }
}

/** Progress percent: settled = done + failed + cancelled over total (stopped items are settled, not running). */
const batchProgressPercent = computed(() => {
  const b = batch.value
  if (!b || b.total === 0) return 0
  return Math.round(((b.done + b.failed + b.cancelled) / b.total) * 100)
})

const batchProgressStatus = computed(() => {
  const b = batch.value
  if (!b) return undefined
  if (b.failed > 0 && b.done === 0) return 'exception'
  if (b.done + b.failed + b.cancelled >= b.total) return 'success'
  return undefined
})


function onModeChange(): void {
  // View-only switch; taskIdRef / batchIdRef keep their server handles.
}


function batchIsLive(b: { pending: number; running: number } | null): boolean {
  return !!b && b.pending + b.running > 0
}


function taskIsLive(t: { status: number } | null): boolean {
  return !!t && (t.status === 1 || t.status === 2)
}

/**
 * Re-attach the generation queue after the user leaves and comes back:
 * one GET /ai/generation/latest per project segment, then hand the ids to the
 * same pollers the submit path uses. Live rows pick the visible mode; when
 * everything already settled, the newer ledger row wins so the panel shows
 * an honest last state instead of the blank start page. Recovery failure
 * lands as the empty panel with the network error surfaced by the request
 * layer — never a locally cached ghost.
 */
async function recoverGeneration(): Promise<void> {
  const pid = projectId.value
  if (!pid) return
  try {
    const latest = await getLatestGeneration(pid)
    const b = latest.batch
    const t = latest.task
    if (b) batchIdRef.value = b.id
    if (t) taskIdRef.value = t.id
    if (batchIsLive(b)) mode.value = 'batch'
    else if (taskIsLive(t)) mode.value = 'single'
    else if (b && t) mode.value = (b.createdAt ?? '') >= (t.createdAt ?? '') ? 'batch' : 'single'
    else if (b) mode.value = 'batch'
    if (b) await startBatchPolling()
    if (t) await startPolling()
  } catch {
    // The request layer already shows the failure; the panel stays honestly empty.
  }
}


watch([taskIdRef, batchIdRef], ([t, b]) => {
  const q = { ...route.query } as Record<string, string | string[] | undefined>
  if (t) q.task = String(t)
  else delete q.task
  if (b) q.batchId = String(b)
  else delete q.batchId
  void router.replace({ query: q })
})

function addBatchRow(): void {
  if (batchRows.value.length >= maxBatchRows.value) {
    ElMessage.warning(t('aiGenerate.rowLimitWarn', { max: maxBatchRows.value }))
    return
  }
  batchRows.value.push({ text: '' })
  refreshBatchWindow('bottom')
}

function removeBatchRow(idx: number): void {
  batchRows.value.splice(idx, 1)
  if (batchRows.value.length === 0) {
    batchRows.value.push({ text: '' })
  }
  refreshBatchWindow()
}

// ---------- stage0 scenario preview circle-selection (enumerate draft scenarios first, generate one task per kept scenario) ----------
/** true while the enumeration POSTs run line by line (synchronous chain, the spinner is the progress) */
const previewRunning = ref(false)
/**
 * Operator stop for the running pass. One controller per round: firing it stops
 * the plan from claiming new rows and drops the sockets of the rows in flight,
 * while rows already landed stay selectable (the ledger is the truth, not this
 * signal). The same controller is the shared base the batch retry path reuses,
 * so the page never grows a second cancellation scheme.
 */
let previewStopController: AbortController | null = null
/** true between the stop click and the pass settling: the button shows the stopping beat */
const previewStopping = ref(false)
/** rows the last stop left unenumerated, so the panel can offer to carry on */
const previewStoppedRemaining = ref(0)
/**
 * Pre-submit enumeration run state (R62 process visibility). The submit path
 * enumerates before the cost-confirm dialog, so this per-row stream is what
 * the right panel paints during that blind window: monotonic i/N badge, one
 * row per settled step with elapsed time and a plain failure reason. The
 * rendered tail is capped (old frames pruned in memory AND DOM together) and
 * the container keeps a fixed band height, so growth never stretches the
 * column. After the pass the detail stays visible for review (R67).
 */
const ENUM_PROGRESS_TAIL_CAP = 120
interface EnumRunState {
  total: number
  events: PreviewStepEvent[]
  /** ms of the last settled frame — the heartbeat counts from here */
  lastEventAt: number
}
const enumRun = ref<EnumRunState | null>(null)
/** seconds since the last settled frame while the pass still runs */
const enumIdleSeconds = ref(0)
let enumBeatTimer: ReturnType<typeof setInterval> | null = null
const enumDoneCount = computed(() => enumRun.value?.events.filter((e) => e.status === 'success').length ?? 0)
const enumFailedCount = computed(() => enumRun.value?.events.filter((e) => e.status === 'failed').length ?? 0)
/** plan seq -> the trimmed requirement line the operator filled for it */
function enumRowText(seq: number): string {
  const texts = filledRows.value.map((r) => r.text.trim()).filter((x) => x.length > 0)
  return texts[seq] ?? ''
}
const enumRunSubmitted = ref(false)
/** Stage narration after the run ends: selection/estimate window, then the
 *  submit hands progress over to the batch panel below (R62 item 3 — the
 *  tail window folds up but the story keeps being told, detail stays). */
const enumStage = computed(() => {
  if (previewRunning.value) return 'enumStageRunning'
  if (enumRunSubmitted.value) return 'enumStageSubmitted'
  return 'enumStageReview'
})
watch(previewRunning, (running) => {
  if (enumBeatTimer) {
    clearInterval(enumBeatTimer)
    enumBeatTimer = null
  }
  if (running) {
    enumBeatTimer = setInterval(() => {
      if (enumRun.value) {
        enumIdleSeconds.value = Math.floor((Date.now() - enumRun.value.lastEventAt) / 1000)
      }
    }, 1000)
  }
})
onUnmounted(() => {
  if (enumBeatTimer) clearInterval(enumBeatTimer)
  if (requirementSearchTimer) {
    clearTimeout(requirementSearchTimer)
    requirementSearchTimer = null
  }
})
/** Batch default-full-enumeration flag (K8 key echoed by /ai/batch/limit; shipped default on). */
const autoEnumerate = ref(1)
// Enumeration window width echoed by the shared batch defaults door; the
// conservative 1 (serial) survives only when an older admin/core sends no
// value, so the page never hardcodes a second default table.
const scenarioConcurrency = ref(1)
// Hot ceiling the plan width may rise to as rows grow (same door). 0 = older
// core without the echo: the base width then is the whole window, no fan-out.
const scenarioConcurrencyMax = ref(0)
/** preview group id of this round (client-side millisecond key, see the aiScenarioSelection module note) */
const previewBatchId = ref<number | null>(null)
/** preview rows read back: the server list is the single source of the matrix */
const previewRows = ref<ScenarioPreviewRow[]>([])
/** ticked scenario keys (default = everything selected, the operator only trims) */
const selectedKeys = ref<Set<string>>(new Set())
/** filled (non-blank) rows in fill order: shared basis for the run plan and the link re-attach */
const filledRows = computed(() => batchRows.value.filter((r) => r.text.trim().length > 0))
const previewActive = computed(() => previewRows.value.length > 0)
const previewLinks = computed(() => requirementLinksByRowId(filledRows.value, previewRows.value))
/** expanded submit items (N->N: one task per ticked scenario; rows with no tick contribute nothing) */
const expandedPreviewItems = computed<AiBatchItemPayload[]>(() =>
  previewActive.value
    ? expandSelectedItems(previewRows.value, selectedKeys.value, DEFAULT_SCENARIO_LABELS, previewLinks.value)
    : [],
)
const scenarioTotalCount = computed(() =>
  previewRows.value.reduce((n, r) => n + r.scenarios.length, 0),
)
const scenarioSelectedCount = computed(() => {
  let n = 0
  for (const r of previewRows.value) {
    r.scenarios.forEach((_, idx) => {
      if (selectedKeys.value.has(scenarioSelectionKey(r.id, idx))) n += 1
    })
  }
  return n
})

/** Row priority: the requirement view carries no priority column, so every line
 *  runs at the P1 middle — never invent a P0 to amplify the enumeration */
function priorityOf(_row: BatchRow): number {
  return 1
}

/** Coalesced mid-run read-back of the preview group: at most one read in flight,
 *  a settle that arrives during a read schedules exactly one follow-up, and a
 *  read that fails during the run is swallowed (the final read is authoritative,
 *  a mid-run read-back is a convenience and must never abort the pass). */
let previewSyncRunning = false
let previewSyncQueued = false
async function syncPreviewRowsWhileRunning(batchId: number): Promise<void> {
  if (previewSyncRunning) {
    previewSyncQueued = true
    return
  }
  previewSyncRunning = true
  try {
    do {
      previewSyncQueued = false
      let incoming: ScenarioPreviewRow[]
      try {
        incoming = (await listScenarioPreviews(batchId)) as ScenarioPreviewRow[]
      } catch {
        return
      }
      if (incoming.length === 0) continue
      const merged = mergeStreamedPreviewRows(previewRows.value, incoming, selectedKeys.value)
      previewBatchId.value = batchId
      previewRows.value = merged.rows
      selectedKeys.value = merged.selected
    } while (previewSyncQueued)
  } finally {
    previewSyncRunning = false
  }
}

/**
 * Run the stage0 preview: enumerate row by row, read the group back, start fully
 * selected. Returns the honest outcome so the default submit path can branch:
 * expanded = matrix on screen (fully selected), off = enumeration switch disabled
 * (legacy whole-row shape is the documented behavior), aborted = the enumeration
 * door answered nothing and rows failed (never masquerade, never silently legacy).
 */
async function startScenarioPreview(resume: boolean = false): Promise<'expanded' | 'off' | 'aborted' | 'stopped'> {
  if (!projectId.value) {
    ElMessage.warning(t('aiGenerate.needProject'))
    return 'aborted'
  }
  // Carrying on after a stop reuses the same group and skips the rows already on
  // the server, so a resumed pass never duplicates ledger rows for the same line.
  const landedSeqs = new Set(previewRows.value.map((r) => r.seq))
  const batchId = resume === true && previewBatchId.value !== null ? previewBatchId.value : newPreviewBatchId()
  const fullPlan = buildPreviewRunPlan(filledRows.value, {
    batchId,
    projectId: projectId.value,
    priorityOf,
  })
  const plan = resume ? fullPlan.filter((step) => !landedSeqs.has(step.seq)) : fullPlan
  if (plan.length === 0) {
    if (resume) return 'expanded'
    ElMessage.warning(t('aiGenerate.needOneReq'))
    return 'aborted'
  }
  previewRunning.value = true
  previewStopping.value = false
  previewStoppedRemaining.value = 0
  enumRun.value = { total: plan.length, events: [], lastEventAt: Date.now() }
  enumIdleSeconds.value = 0
  enumRunSubmitted.value = false
  if (!resume) {
    // A new preview round owns the matrix: rows of the previous round must not
    // linger as selectable work under the new batch id.
    previewBatchId.value = null
    previewRows.value = []
    selectedKeys.value = new Set()
  }
  const stopController = new AbortController()
  previewStopController = stopController
  try {
    const outcome = await enumeratePreviewPlan(plan, (step) => runScenarioPreview(step, stopController.signal), (event) => {
      const run = enumRun.value
      if (!run) return
      run.events.push(event)
      if (run.events.length > ENUM_PROGRESS_TAIL_CAP) {
        run.events.splice(0, run.events.length - ENUM_PROGRESS_TAIL_CAP)
      }
      run.lastEventAt = Date.now()
      enumIdleSeconds.value = 0
      // A settled row can be circled right away instead of waiting for the tail
      // row: the server lands rows one by one, so read the group back and fold
      // the new rows into the matrix. A failed read-back never aborts the pass —
      // the final read below stays the authoritative one.
      if (event.status === 'success') void syncPreviewRowsWhileRunning(batchId)
    }, scenarioPreviewWidth(plan.length, scenarioConcurrency.value, scenarioConcurrencyMax.value), stopController.signal)
    const rows = (await listScenarioPreviews(batchId)) as ScenarioPreviewRow[]
    if (outcome.stopped) {
      // Stop is a terminal state, not a failure: rows that landed stay in the
      // matrix and stay tickable, the panel is never disabled, and the rest can
      // be enumerated on demand. Reporting the cut as a provider error would
      // send the operator looking for a fault that never happened.
      if (rows.length > 0) {
        previewBatchId.value = batchId
        const merged = mergeStreamedPreviewRows(previewRows.value, rows, selectedKeys.value)
        previewRows.value = merged.rows
        selectedKeys.value = merged.selected
      }
      previewStoppedRemaining.value = outcome.remaining
      ElMessage.info(t('aiGenerate.previewStopped', { done: rows.length, total: plan.length }))
      return rows.length > 0 ? 'expanded' : 'stopped'
    }
    if (rows.length === 0) {
      previewBatchId.value = null
      previewRows.value = []
      selectedKeys.value = new Set()
      if (outcome.failures.length > 0) {
        // nothing survived the ledger and rows failed: report plainly,
        // never masquerade as the switch-off shape
        ElMessage.error(t('aiGenerate.previewAllFailed', { n: outcome.failures.length, total: plan.length }))
        return 'aborted'
      }
      // the retired door only answers from a pre-upgrade peer: name that plainly
      // and fall back to whole-row generation
      ElMessage.info(t('aiGenerate.previewLegacyFlowTip'))
      return 'off'
    }
    previewBatchId.value = batchId
    // Fold the authoritative list in the same way the mid-run read-backs did:
    // a row already circled keeps its ticks, rows that landed meanwhile join
    // fully selected. Re-selecting everything here would silently undo the
    // trims the operator made while the tail rows were still enumerating.
    const merged = mergeStreamedPreviewRows(previewRows.value, rows, selectedKeys.value)
    previewRows.value = merged.rows
    selectedKeys.value = merged.selected
    if (outcome.failures.length > 0) {
      // partial enumeration: the panel still activates on the rows that
      // landed, and the failed count is stated plainly — never swallowed
      ElMessage.warning(t('aiGenerate.previewPartial', {
        done: outcome.completed,
        failed: outcome.failures.length,
        total: plan.length,
      }))
    } else {
      ElMessage.success(t('aiGenerate.previewDone', { n: rows.length }))
    }
    return 'expanded'
  } finally {
    previewRunning.value = false
    previewStopping.value = false
    if (previewStopController === stopController) previewStopController = null
  }
}

/**
 * Stop the running pass. Claiming of new rows ends, rows already in flight have
 * their sockets dropped, and the group is read back so everything that landed
 * before the click is on screen and tickable. Never disables the panel and never
 * paints the cut as an error.
 */
function stopScenarioPreview(): void {
  if (!previewStopController || previewStopping.value) return
  previewStopping.value = true
  previewStopController.abort()
}

function toggleScenario(rowId: number, idx: number, checked: boolean): void {
  const next = new Set(selectedKeys.value)
  const key = scenarioSelectionKey(rowId, idx)
  if (checked) {
    next.add(key)
  } else {
    next.delete(key)
  }
  selectedKeys.value = next
}

/** keep or drop a whole row in at most two clicks */
function setRowSelection(row: ScenarioPreviewRow, checked: boolean): void {
  const next = new Set(selectedKeys.value)
  row.scenarios.forEach((_, idx) => {
    const key = scenarioSelectionKey(row.id, idx)
    if (checked) {
      next.add(key)
    } else {
      next.delete(key)
    }
  })
  selectedKeys.value = next
}

/** select all / clear across the matrix */
function setAllSelection(checked: boolean): void {
  selectedKeys.value = checked ? defaultSelectedKeys(previewRows.value) : new Set()
}

/** ticked count of one row (the collapsed header still reports the real number) */
function rowSelectedCount(row: ScenarioPreviewRow): number {
  let n = 0
  row.scenarios.forEach((_, idx) => {
    if (selectedKeys.value.has(scenarioSelectionKey(row.id, idx))) n += 1
  })
  return n
}

/** scenario kind word: single vocabulary = DEFAULT_SCENARIO_LABELS, no second table here */
function kindWord(kind: string): string {
  return DEFAULT_SCENARIO_LABELS.kindWords[kind] ?? kind
}

/** editing a source row invalidates the matrix at once (better the whole-row shape than a stale match) */
watch(
  () => batchRows.value.map((r) => r.text).join('\n'),
  () => {
    if (previewActive.value) {
      previewBatchId.value = null
      previewRows.value = []
      selectedKeys.value = new Set()
    }
  },
)


async function submitBatch(): Promise<void> {
  if (!projectId.value) {
    ElMessage.warning(t('aiGenerate.needProject'))
    return
  }
  const payload = buildBatchPayload(projectId.value, batchRows.value)
  if (payload.items.length === 0) {
    ElMessage.warning(t('aiGenerate.needOneReq'))
    return
  }
  if (previewActive.value && expandedPreviewItems.value.length === 0) {
    ElMessage.warning(t('aiGenerate.previewNoneSelected'))
    return
  }
  batchSubmitting.value = true
  try {
    // Default-full shape: a submit that never ran the circle-selection first
    // auto-enumerates the five scenario kinds and keeps everything selected,
    // so one requirement point becomes several cases by default. Key off =
    // the legacy whole-row submit; a dead enumeration door keeps the honest
    // promise of the existing failure copy — the submit continues row by row,
    // stated plainly inside the cost confirmation, never silently.
    let autoExpanded = false
    let autoEnumFailed = false
    if (!previewActive.value && autoEnumerate.value === 1) {
      const status = await startScenarioPreview()
      autoExpanded = status === 'expanded'
      autoEnumFailed = status === 'aborted'
    }
    // 1. cost estimate (pure calculation): the preview group adds the scenarios-x-rounds multipliers
    const est = await estimateBatchGenerate(
      previewActive.value ? { ...payload, previewBatchId: previewBatchId.value } : payload,
    )
    const multiplierLine =
      est.scenarioCount != null && est.deliberationRounds != null
        ? t('aiGenerate.confirmScenarioLine', { scenarios: est.scenarioCount, rounds: est.deliberationRounds })
        : ''
    // 2. the real submit payload is computed BEFORE the dialog: the cost
    //    confirmation must promise exactly the number of tasks that will run
    //    (server-side estimate.count carries raw rows, while a preview-active
    //    submit sends the expanded scenario items — reading est.count here
    //    promised fewer cases than were actually generated). Circle-selected
    //    submit sends the expanded items without previewBatchId (real task
    //    count, no double multiply). Key off = raw rows, legacy shape intact.
    const finalPayload = previewActive.value
      ? {
          projectId: projectId.value,
          requirements: expandedPreviewItems.value.map((item) => item.text),
          items: expandedPreviewItems.value,
        }
      : payload
    // 3. confirm dialog: one rendered row per fact group (count+limit,
    //    tokens+cost, optional multiplier/auto lines, footer note). The body
    //    is composed as element rows instead of an HTML string so the locale
    //    sentences stay plain text — html-message mode kept tripping the
    //    vue-i18n "Detected HTML in message" warning in every E2E collector.
    const confirmRows = [
      t('aiGenerate.confirmBodyA', {
        count: previewActive.value ? finalPayload.items.length : est.count,
        max: est.maxCount,
      }),
      t('aiGenerate.confirmBodyB', { tokens: est.estimatedTokens.toLocaleString(), cost: est.estimatedCostYuan.toFixed(4) }),
    ]
    if (multiplierLine) confirmRows.push(multiplierLine)
    if (autoExpanded) confirmRows.push(t('aiGenerate.confirmAutoLine'))
    if (autoEnumFailed) confirmRows.push(t('aiGenerate.confirmAutoFailedLine'))
    confirmRows.push(t('aiGenerate.confirmBodyC'))
    await ElMessageBox.confirm(
      h('div', { class: 'batch-confirm-body' }, confirmRows.map((row) => h('p', { class: 'batch-confirm-line' }, row))),
      t('aiGenerate.confirmTitle'),
      {
        confirmButtonText: t('aiGenerate.confirmOk'),
        cancelButtonText: t('aiGenerate.confirmCancel'),
        type: 'warning',
        customClass: 'batch-confirm-dialog',
      },
    )
    // 4. create after confirmation (idempotency key = projectId + requirement
    //    digests, so a double click can never burn the cost twice)
    const key = `batch:${projectId.value}:${finalPayload.requirements.map((r) => r.slice(0, 8)).join('|')}`
    const res = await batchGenerateCases(finalPayload, key)
    batchIdRef.value = res.batchId
    enumRunSubmitted.value = true
    await startBatchPolling()
    ElMessage.success(t('aiGenerate.batchSubmitted', { id: res.batchId, n: finalPayload.items.length }))
  } catch (err) {
    if (err instanceof Error && err.message === 'cancel') {
      return
    }
    throw err
  } finally {
    batchSubmitting.value = false
  }
}

/** Retry one failed item (only that task goes back to pending and re-queues). */
async function retryBatchItem(taskId: number): Promise<void> {
  if (retryingIds.value.includes(taskId)) return
  retryingIds.value = [...retryingIds.value, taskId]
  try {
    await retryAiTask(taskId)
    ElMessage.success(t('aiGenerate.itemRetried'))
    await startBatchPolling()
  } finally {
    retryingIds.value = retryingIds.value.filter((id) => id !== taskId)
  }
}

const stoppingTask = ref(false)
const stoppingIds = ref<number[]>([])

/** Stop the single live task behind the task card (cancel door; no second confirm —
 *  stopping writes no case data). The poller settles on status 5 after the call. */
async function stopCurrentTask(): Promise<void> {
  if (!task.value || stoppingTask.value) return
  stoppingTask.value = true
  try {
    await cancelAiTask(task.value.id)
    ElMessage.success(t('aiGenerate.stopOk'))
    await startPolling()
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('aiGenerate.stopFail')))
  } finally {
    stoppingTask.value = false
  }
}

/** Stop one running item inside the batch list (per-row door, one click). */
async function stopBatchItem(taskId: number): Promise<void> {
  if (stoppingIds.value.includes(taskId)) return
  stoppingIds.value = [...stoppingIds.value, taskId]
  try {
    await cancelAiTask(taskId)
    ElMessage.success(t('aiGenerate.stopOk'))
    await startBatchPolling()
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('aiGenerate.stopFail')))
  } finally {
    stoppingIds.value = stoppingIds.value.filter((id) => id !== taskId)
  }
}

/** Batch drawer stop door: one confirm names how many running items will stop, then
 *  each row is cancelled through the single-source door; partial failures are counted
 *  honestly instead of pretending everything stopped. */
async function stopRunningItems(): Promise<void> {
  const b = batch.value
  if (!b) return
  const runningIds = b.items.filter((it) => it.status === 2).map((it) => it.taskId)
  if (runningIds.length === 0) return
  try {
    await ElMessageBox.confirm(
      t('aiGenerate.stopBatchConfirmText', { n: runningIds.length }),
      t('aiGenerate.stopBatchConfirmTitle'),
      { type: 'warning' },
    )
  } catch {
    return
  }
  let stopped = 0
  let failed = 0
  for (const id of runningIds) {
    try {
      await cancelAiTask(id)
      stopped += 1
    } catch {
      failed += 1
    }
  }
  if (failed === 0) ElMessage.success(t('aiGenerate.stopOk'))
  else ElMessage.error(t('aiGenerate.stopPartialFail', { ok: stopped, fail: failed }))
  await startBatchPolling()
}


async function retryFailedItems(): Promise<void> {
  if (retryRunning.value) return
  const b = batch.value
  if (!b) return
  // Ticked rows win; with nothing ticked the door keeps its old meaning and
  // acts on every failed row — but through the same bounded, reported pass.
  const selected = pruneRetrySelection(retrySelected.value, batchFailedIds.value)
  const ids = selected.length > 0 ? selected : batchFailedIds.value
  if (ids.length === 0) return
  retryFailedLoading.value = true
  retryRunning.value = true
  retryProgress.value = { done: 0, total: ids.length }
  const controller = new AbortController()
  retryController = controller
  try {
    const outcome = await runRetryPass(
      ids,
      (taskId) => retryAiTask(taskId),
      (event) => {
        retryProgress.value = { done: event.settled, total: event.total }
        // An accepted row leaves the failed state at once so the list and the
        // tick column stay truthful while the pass runs; the poller confirms.
        const row = b.items.find((it) => it.taskId === event.taskId)
        if (row && event.ok) row.status = 1
      },
      retryWidth(scenarioConcurrencyMax.value || scenarioConcurrency.value, ids.length),
      controller.signal,
    )
    retrySelected.value = pruneRetrySelection(retrySelected.value, batchFailedIds.value)
    if (outcome.stopped) ElMessage.info(t('aiGenerate.stoppedText'))
    else if (outcome.failed > 0) {
      ElMessage.warning(t('aiGenerate.retryPartialFail', { ok: outcome.submitted, fail: outcome.failed }))
      if (outcome.submitted > 0) ElMessage.success(t('aiGenerate.failedRetried', { n: outcome.submitted }))
    } else ElMessage.success(t('aiGenerate.failedRetried', { n: outcome.submitted }))
  } finally {
    retryRunning.value = false
    retryFailedLoading.value = false
    retryProgress.value = null
    if (retryController === controller) retryController = null
    await startBatchPolling()
  }
}


/** Load the active requirement points of the current context project (A3 prefill applies once). */
async function loadRequirements(): Promise<void> {
  form.value.requirementId = undefined
  requirements.value = []
  requirementTotal.value = 0
  if (!projectId.value) return
  try {
    const res = await listRequirements({ projectId: projectId.value, status: 1, page: 1, size: REQUIREMENT_PAGE_SIZE })
    requirements.value = res.list || []
    requirementTotal.value = res.total ?? requirements.value.length
    if (!requirementPrefillDone && Number.isFinite(prefillRequirementId) && prefillRequirementId > 0) {
      requirementPrefillDone = true
      form.value.requirementId = prefillRequirementId
      await ensureRequirementOption(prefillRequirementId)
    }
  } catch {
    requirements.value = []
  }
}


/** Make sure a selected id keeps its label when it sits outside the loaded page. */
async function ensureRequirementOption(id: number): Promise<void> {
  if (!projectId.value || requirements.value.some((r) => r.id === id)) return
  try {
    const res = await listRequirements({ projectId: projectId.value, ids: [id] })
    const hit = (res.list || [])[0]
    if (hit) requirements.value = mergeRemoteOptions(requirements.value, id, [hit])
  } catch {
    // The select keeps its id; a later search still resolves the label.
  }
}


/** Server-side search for the requirement select (debounced while typing). */
function onRequirementRemote(keyword: string): void {
  if (requirementSearchTimer) clearTimeout(requirementSearchTimer)
  requirementSearchTimer = setTimeout(() => {
    requirementSearchTimer = null
    void searchRequirements(keyword)
  }, REQUIREMENT_SEARCH_DEBOUNCE_MS)
}


async function searchRequirements(keyword: string): Promise<void> {
  if (!projectId.value) return
  requirementLoading.value = true
  try {
    const res = await listRequirements({
      projectId: projectId.value,
      status: 1,
      keyword: keyword.trim() || undefined,
      page: 1,
      size: REQUIREMENT_PAGE_SIZE,
    })
    const page = res.list || []
    requirements.value = mergeRemoteOptions(page, form.value.requirementId, requirements.value)
    if (!keyword.trim()) requirementTotal.value = res.total ?? page.length
  } catch {
    // Keep the rows already on screen instead of blanking the list.
  } finally {
    requirementLoading.value = false
  }
}

// Context switches (header change or deep-link landing) reload the requirement list.
// : an old project's handles must not linger under a new context — the panel
// re-attaches to the new segment right away (handle-less recovery only; deep-link
// handles are applied in onMounted per explicit user intent).
watch(projectId, () => {
  void loadRequirements()
  void loadCaseGap()
  if (!route.query.batchId) {
    batchIdRef.value = null
    batch.value = null
  }
  if (!route.query.task) {
    taskIdRef.value = null
    task.value = null
  }
  void recoverGeneration()
})

/**
 * Single-line submit (idempotency key stays projectId + requirement digest).
 * With the default-enumeration switch on (shipped), a
 * single requirement rides the SAME door as the batch path: the text lands as
 * one batch row, the batch submit auto-enumerates the five scenario kinds and
 * goes out fully selected — one requirement point becomes several cases by
 * default. The legacy one-task-one-case shape stays only behind the switch off
 * (documented escape hatch, zero drift).
 */
async function submit(): Promise<void> {
  if (!projectId.value || !form.value.requirement.trim()) {
    ElMessage.warning(t('aiGenerate.needProjectAndReq'))
    return
  }
  if (autoEnumerate.value === 1) {
    const text = form.value.requirement.trim()
    const linked = form.value.requirementId ? Number(form.value.requirementId) : undefined
    batchRows.value = linked ? [{ text, requirementId: linked }] : [{ text }]
    mode.value = 'batch'
    await submitBatch()
    return
  }
  submitting.value = true
  try {
    const key = `gen:${projectId.value}:${form.value.requirement.trim().slice(0, 64)}`
    const res = await generateCases(
      {
        projectId: projectId.value,
        requirement: form.value.requirement.trim(),
        requirementId: form.value.requirementId,
      },
      key,
    )
    taskIdRef.value = res.taskId
    await startPolling()
    ElMessage.success(t('aiGenerate.taskSubmitted', { id: res.taskId }))
  } finally {
    submitting.value = false
  }
}


async function retryTask(): Promise<void> {
  if (!task.value) return
  retrying.value = true
  try {
    await retryAiTask(task.value.id)
    ElMessage.success(t('aiGenerate.taskRetried'))
    taskIdRef.value = task.value.id
    task.value = null
    await startPolling()
  } finally {
    retrying.value = false
  }
}

onMounted(async () => {
  void loadAdaptiveRoundCap()
  getAiBatchLimit()
    .then((r) => {
      if (r && Number.isFinite(r.maxCount) && r.maxCount > 0) maxBatchRows.value = r.maxCount
      // Absent echo (older core) keeps the shipped default of on.
      if (r && r.autoEnumerate === 0) autoEnumerate.value = 0
      // Enumeration window: only a positive echoed width opens the fan-out;
      // an absent or broken echo keeps the conservative serial shape.
      const width = r?.scenarioConcurrency
      if (width !== undefined && Number.isFinite(width) && width >= 1) scenarioConcurrency.value = Math.floor(width)
      // Adaptive ceiling: absent echo keeps 0, which pins the plan to the base
      // width (no wider than what the operator configured server-side).
      const ceiling = r?.scenarioConcurrencyMax
      if (ceiling !== undefined && Number.isFinite(ceiling) && ceiling >= 1) scenarioConcurrencyMax.value = Math.floor(ceiling)
    })
    .catch(() => undefined)
  const qTask = route.query.task
  if (qTask) {
    const id = Number(qTask)
    if (Number.isFinite(id) && id > 0) {
      taskIdRef.value = id
      await startPolling()
    }
  }
  const qBatch = Number(route.query.batchId)
  if (Number.isFinite(qBatch) && qBatch > 0) {
    batchIdRef.value = qBatch
    mode.value = 'batch'
    await startBatchPolling()
  }
  // A3 loop (coverage-matrix deep link): the composable already resolved ?projectId into the
  // header context (rule 1 of the priority chain); the requirement text still
  // lands on this page. The requirement-point prefill applies in loadRequirements
  // once its list arrives (the list fetch cannot race a bare watch here).
  const qRequirement = route.query.requirement
  if (qRequirement) {
    form.value.requirement = String(qRequirement)
  }
  // Initial pull for whatever projectId the context resolved at setup time
  // (watch(projectId) only covers later switches).
  await loadRequirements()
  void loadCaseGap()
  if (!route.query.task && !route.query.batchId) {
    await recoverGeneration()
  }
  // Deep-link hand-off (?requirementIds=1,2,3 from the requirement list or the
  // extraction confirm): the named points land as batch rows through the same
  // text channel as the gap fill. Rows gone from this project segment are
  // reported by honest count — never silently faked into the batch.
  const handoffIds = parseRequirementIdsParam(route.query.requirementIds)
  if (handoffIds.length > 0 && projectId.value) {
    try {
      const res = await listRequirements({ projectId: projectId.value, ids: handoffIds, size: handoffIds.length })
      const landed = res.list || []
      if (landed.length > 0) {
        batchRows.value = rowsFromGapItems(landed, t('aiGenerate.gapAcPrefix'))
        mode.value = 'batch'
        if (landed.length < handoffIds.length) {
          ElMessage.warning(t('aiGenerate.reqIdsMissing', { n: handoffIds.length - landed.length }))
        } else {
          ElMessage.success(t('aiGenerate.reqIdsFilled', { n: landed.length }))
        }
      } else {
        ElMessage.warning(t('aiGenerate.reqIdsMissing', { n: handoffIds.length }))
      }
    } catch {
      ElMessage.warning(t('aiGenerate.reqIdsLoadFail'))
    }
  }
})
</script>

<style scoped lang="scss">
/* height contract (11-20 R65 adoption): the page rides the theme fill
 block (root stretches to the working area, bottom gutter stays the 12px
 single source) instead of its own vh calc — the token formula left a 36px
 band below the fold and re-implemented what the theme now owns. Each
 region still flows inside its own scroll; the old fixed 440/320px caps
 stay retired. */
.ai-gen-root {
  min-height: 480px;
}

.ai-gen-row {
  flex: 1 1 0;
  min-height: 0;

  > .el-col {
    height: 100%;
    min-height: 0;
    display: flex;
    flex-direction: column;
  }
}

.ai-gen-root .page-card {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

/* One line for the section title AND the batch outcome summary (11-20 detail layout pass): the summary used to be its own band above the progress
   card — merged here to buy back vertical space for the queue. */
.batch-head-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 4px 16px;
  margin-bottom: 16px; /* keeps the band spacing the old title margin gave */

  .section-title {
    margin-bottom: 0;
  }
}

/* Left card (batch): the rows region takes all remaining height and scrolls
   inside; everything else (mode tabs, submit row) stays fixed. */
.ai-gen-form--batch {
  flex: 1 1 55%;
  min-height: 0;
  display: flex;
  flex-direction: column;

  > .el-form-item:last-child {
    flex: 1;
    min-height: 0;
    display: flex;
    flex-direction: column;
    margin-bottom: 0;
  }
}

.ai-gen-form--batch > .el-form-item:last-child :deep(.el-form-item__content) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

/* Left card (single): the whole form scrolls when the viewport band is short. */
.ai-gen-form--single {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
  margin-bottom: 16px;
}

.field-hint {
  font-size: 12px;
  color: var(--tp-text-secondary);
  margin-top: 4px;
}

.budget-tip {
  display: flex;
  gap: 10px;
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--tp-primary-weak);
  border: 1px solid var(--tp-border);
  color: var(--tp-text-secondary);
  margin-bottom: 16px;

  > .el-icon {
    margin-top: 2px;
    color: var(--tp-primary);
    flex-shrink: 0;
  }

  .budget-tip-title {
    font-weight: 600;
    color: var(--tp-text-primary);
    margin-bottom: 6px;
  }

  ul {
    margin: 0;
    padding-left: 18px;
    line-height: 1.8;
    font-size: 13px;
  }
}

.form-actions {
  display: flex;
  justify-content: flex-end;
  /* The action row must never be squeezed by the two flexible regions above
     it: on short viewports it collapsed and the circle-selection panel ended
     up covering the submit button. */
  flex: 0 0 auto;
  min-height: 40px;
  align-items: center;
}

.adaptive-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 260px;
}
.adaptive-tail-drawer {
  margin-top: 12px;
}
.adaptive-result-head {
  display: flex;
  align-items: center;
  gap: 12px;
}
.adaptive-transcript-body {
  margin: 8px 0 0;
  max-height: 360px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
}
.task-card {
  border-radius: 10px;
  border: 1px solid var(--tp-border);
  overflow: hidden;

  &.task-3 {
    border-color: rgba(52, 211, 153, 0.45);
  }

  &.task-4 {
    border-color: rgba(248, 113, 113, 0.45);
  }
}

.task-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 12px 14px;
  border-bottom: 1px solid var(--tp-border);
  background: var(--tp-bg-header);

  .task-id {
    margin-left: auto;
    font-size: 12px;
    color: var(--tp-text-secondary);
    font-family: ui-monospace, monospace;
  }
}

.task-body {
  padding: 24px 14px;
  display: flex;
  justify-content: center;
}

.task-pending,
.task-running,
.task-done,
.task-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  text-align: center;
  width: 100%;
}

.spin-icon {
  color: var(--tp-primary);
  animation: spin 1.2s linear infinite;
}

@keyframes spin {
  from {
    transform: rotate(0deg);
  }
  to {
    transform: rotate(360deg);
  }
}

.task-text {
  font-size: 16px;
  font-weight: 600;
}

.task-sub {
  font-size: 12px;
  color: var(--tp-text-secondary);
  line-height: 1.6;
}

.task-progress {
  width: 100%;
  max-width: 280px;
  margin-top: 4px;
}

.task-error {
  font-size: 13px;
  color: var(--tp-danger);
  background: rgba(248, 113, 113, 0.1);
  border-radius: 8px;
  padding: 8px 12px;
  max-width: 100%;
  word-break: break-all;
  line-height: 1.6;
}

.task-link {
  margin-top: 4px;
}


.ai-gen-mode {
  margin-bottom: 16px;
}

.batch-rows {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1;
  min-height: 0;
}

/* Persistent header row: the row counter stays visible while the list
   scrolls, so large batches (up to the K8 limit) remain navigable. */
.batch-rows-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.batch-rows-scroll {
  display: flex;
  flex-direction: column;
  gap: 8px;
  /* : fills the card's remaining height (was a 440px page cap) and
 flows inside — the card itself never grows past the content band. */
  flex: 1;
  min-height: 160px;
  overflow-y: auto;
  padding-right: 6px;
}

.batch-rows-pad {
  /* window spacer: occupies the rows outside the viewport so the scrollbar
     spans the full source without rendering them */
  flex: 0 0 auto;
}

.batch-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  flex: 0 0 auto;
}

.batch-row-no {
  flex-shrink: 0;
  width: 22px;
  height: 22px;
  margin-top: 6px;
  border-radius: 50%;
  background: var(--tp-primary-weak);
  color: var(--tp-primary);
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.batch-row-link-tag {
  /* the carried requirement-point link badge: fixed width, never squeezes the editor */
  flex-shrink: 0;
}

.batch-row-input {
  flex: 1;

  /* Taller line box: rows prefilled with title + acceptance-criteria
     lines read as two distinct lines instead of a dense block. */
  :deep(.el-textarea__inner) {
    line-height: 1.7;
  }
}

.batch-row .el-button {
  margin-top: 6px;
}

.batch-count {
  font-size: 12px;
  color: var(--tp-text-secondary);
}

/* Case-gap callout: separated from the title above and from the form below
   by its own surface, padding and margin — no longer a bare hint line. */
.case-gap-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 12px;
  padding: 8px 12px;
  border: 1px solid var(--tp-border);
  border-radius: 8px;
  background: var(--tp-primary-weak);
}

.batch-submit-tip {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--tp-text-secondary);
  margin-right: 12px;
}

.batch-auto-enum-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--tp-text-secondary);
}

.batch-submit-tip .el-icon {
  color: var(--tp-primary);
}
.scenario-panel {
  margin-top: 12px;
  padding: 12px;
  border: 1px solid var(--tp-border);
  border-radius: 8px;
  background: var(--tp-bg-elevated, transparent);
  /* : shares the left band with the rows region and flows inside — the
 circle-selection matrix of a 500-row batch must never grow the page. */
  flex: 1 1 45%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.scenario-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding-right: 4px;
}

.batch-tail-drawer {
  flex-shrink: 0;
}

.ai-gen-right-card.is-single {
  overflow-y: auto;
}
.scenario-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;
}
.scenario-panel-title {
  font-size: 13px;
  color: var(--tp-text-primary);
}
.scenario-row-title {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1;
}
.scenario-row-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  min-width: 0;
}
.scenario-row-count {
  margin-left: auto;
  font-size: 12px;
  color: var(--tp-text-secondary);
  flex-shrink: 0;
}
.scenario-row-toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 6px;
}
.scenario-check {
  display: flex;
  align-items: baseline;
  margin-bottom: 6px;
  min-width: 0;
}
.scenario-check :deep(.el-checkbox__label) {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  flex-wrap: wrap;
  white-space: normal;
  line-height: 1.5;
}
.scenario-kind {
  color: var(--tp-primary);
  font-size: 12px;
  flex-shrink: 0;
}
.scenario-anchor {
  color: var(--tp-text-secondary);
  font-size: 12px;
}
.scenario-residual {
  margin: 0 0 8px;
  padding: 8px;
  border-radius: 6px;
  background: var(--tp-warning-soft, rgba(230, 162, 60, 0.12));
  font-size: 12px;
  color: var(--tp-text-primary);
}
.scenario-residual ul {
  margin: 4px 0 0;
  padding-left: 18px;
}

/* Pre-submit enumeration tail window (R62): fixed band height, rows scroll
 inside, so the growing event stream can never stretch the right column. */
.enum-progress-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: var(--el-fill-color-lighter);
}

.enum-progress-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.enum-progress-title {
  font-size: 13px;
  font-weight: 600;
}

.enum-progress-badge {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--el-fill-color);
  color: var(--tp-text-secondary);
}

.enum-progress-badge.is-running {
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
}

.enum-progress-badge.is-done {
  background: var(--el-color-success-light-9);
  color: var(--el-color-success);
}

.enum-progress-badge.is-partial {
  background: var(--el-color-warning-light-9);
  color: var(--el-color-warning);
}

.enum-progress-stage {
  font-size: 12px;
  color: var(--tp-text-secondary);
}

.enum-progress-beat {
  font-size: 12px;
  color: var(--tp-text-secondary);
}

.enum-progress-list {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: 180px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.enum-progress-row {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 12px;
  line-height: 1.5;
}

.enum-row-no {
  color: var(--tp-text-secondary);
  flex: none;
}

.enum-row-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.enum-row-status {
  flex: none;
}

.enum-progress-row.is-success .enum-row-status {
  color: var(--el-color-success);
}

.enum-progress-row.is-failed .enum-row-status {
  color: var(--el-color-danger);
}

.enum-row-duration {
  flex: none;
  color: var(--tp-text-secondary);
}

.enum-row-reason {
  flex-basis: 100%;
  color: var(--el-color-danger);
  word-break: break-all;
}

.batch-progress-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  /* : the progress card fills the right column's band; the queue list
 flows inside (see .batch-item-list) instead of a 320px page cap. */
  flex: 1;
  min-height: 0;
}

.batch-progress-head {
  display: flex;
  align-items: baseline;
  gap: 12px;
  flex-wrap: wrap;
}

.batch-progress-count {
  font-size: 16px;
  font-weight: 600;
}

.batch-progress-sub {
  font-size: 12px;
  color: var(--tp-text-secondary);
}

.batch-unavailable,
.batch-partial-fail {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  padding: 8px 12px;
  border-radius: 8px;
  line-height: 1.6;
}

/* Follow paused while the queue kept moving: one compact line, never a modal */
.batch-follow-paused {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  padding: 6px 12px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
  color: var(--el-text-color-regular);
}

.batch-follow-paused :deep(.el-tag) {
  font-variant-numeric: tabular-nums;
}

.batch-unavailable {
  color: var(--tp-danger);
  background: rgba(248, 113, 113, 0.1);
}

.batch-partial-fail {
  color: var(--tp-warning);
  background: rgba(245, 158, 11, 0.1);
}

/* Waiting notice strip: neutral info tone, the sentence itself comes from
   the server so this only carries layout. */
.batch-queue-notice {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  font-size: 13px;
  padding: 8px 12px;
  border-radius: 8px;
  line-height: 1.6;
  color: var(--tp-text-secondary);
  background: rgba(96, 165, 250, 0.1);
}

.batch-item-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  /* : was a 320px cap — the queue is the page's most valuable surface on
 tall screens, it now grows to the band and scrolls internally. */
  flex: 1;
  min-height: 160px;
  overflow-y: auto;
  padding-right: 4px;
}

.batch-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid var(--tp-border);
  border-radius: 8px;
  background: var(--tp-bg-header);
}

.batch-item-no {
  flex-shrink: 0;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--tp-primary-weak);
  color: var(--tp-primary);
  font-size: 11px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.batch-item-main {
  flex: 1;
  min-width: 0;
}

.batch-item-title {
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.batch-item-status {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 2px;
}

.batch-item-error {
  font-size: 12px;
  color: var(--tp-danger);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 180px;
}

.batch-retry-failed {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-top: 4px;
}

.batch-retry-hint {
  font-size: 12px;
  color: var(--tp-text-secondary);
}

.task-cancelled {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 8px 0;
}

.task-stop {
  margin-top: 10px;
}

.batch-cancelled-count {
  margin-left: 8px;
  font-size: 12px;
  color: var(--tp-text-secondary);
}

.batch-awaiting-count {
  margin-left: 8px;
  font-size: 12px;
  color: var(--tp-warning);
}

/* Below the two-column breakpoint the row stacks into one column. Each column
   then takes its natural height and the page itself scrolls; the previous
   height:100% chain stretched both stacked columns to a full working-band
   height each (measured 1024x640: two 560px columns while the band is 584px)
   and squeezed the left card's regions at short viewports (batch form 352px
   at 1024x560). */
@media (max-width: 1199.98px) {
  .ai-gen-root {
    min-height: 0;
  }

  .ai-gen-row {
    flex: none;

    > .el-col {
      height: auto;
    }
  }

  .ai-gen-root .page-card {
    height: auto;
  }

  .ai-gen-form--batch,
  .scenario-panel {
    flex: none;
  }

  /* Narrow cards wrap the action row instead of pushing the buttons out. */
  .form-actions {
    flex-wrap: wrap;
    row-gap: 8px;
  }

  /* The matrix and the batch queue keep a bounded height of their own so a
     large batch never turns the whole page into one endless scroll. */
  .scenario-panel {
    min-height: 240px;
    max-height: 60vh;
  }

  .batch-item-list {
    min-height: 200px;
    max-height: 60vh;
  }
}

</style>
