<!-- Web element ledger page (WE batch S0 . Default view = page-folded
 roll-up (one row per canonical page key with lifecycle counts); expanding a
 page lists its elements with the ordered anchors behind the edit dialog.
 State machine and CAS checks live server-side (core webelement service) —
 this page mirrors, never re-implements. Reference counts stay a labelled
 placeholder until S1 wires the case-to-element relation (no fake numbers).
 Worst-scale caliber: folded pages keep the outer table per-page small; the
 inner table is scoped to one page group at a time. Filter state mirrors to
 the URL so refresh/back/share restore the same view (R22 F group). -->
<template>
  <div class="page-root web-element-ledger-page" data-test="web-element-ledger-page">
    <div class="page-card">
      <div class="filter-bar" data-test="ledger-filter-bar">
        <el-input
          v-model="keyword"
          class="cond-keyword"
          clearable
          :placeholder="t('webElement.searchPlaceholder')"
          data-test="ledger-keyword"
          @keyup.enter="applyFilters"
          @clear="applyFilters"
        />
        <el-select
          v-model="stateFilter"
          class="cond-state"
          clearable
          :placeholder="t('webElement.stateFilterPlaceholder')"
          data-test="ledger-state-filter"
          @change="applyFilters"
        >
          <el-option
            v-for="s in WEB_ELEMENT_STATES"
            :key="s"
            :label="stateLabel(s)"
            :value="s"
          />
        </el-select>
        <el-button type="primary" :icon="Search" :loading="loading" data-test="ledger-query-btn" @click="applyFilters">
          {{ t('webElement.query') }}
        </el-button>
        <div class="filter-bar-actions">
          <el-tooltip :content="t('components.ownerEcho.pickInHeader')" placement="bottom" :disabled="!!projectId">
            <span>
              <el-button data-test="ledger-create-btn" type="primary" :icon="Plus"
                :disabled="!projectId" @click="openCreate">
                {{ t('webElement.create') }}
              </el-button>
            </span>
          </el-tooltip>
          
          <el-tooltip :content="t('components.ownerEcho.pickInHeader')" placement="bottom" :disabled="!!projectId">
            <span>
              <el-button data-test="ledger-survey-btn" :icon="Compass" :disabled="!projectId"
                @click="openSurvey">
                {{ t('webElement.survey.button') }}
              </el-button>
            </span>
          </el-tooltip>
          <!-- : live badge on the same cursor channel the tail window
 follows — running until the terminal frame collapses it -->
          <el-tag v-if="surveyTailRunning" size="small" type="warning" effect="light"
            data-test="ledger-survey-live" class="ledger-survey-live">
            {{ t('webElement.survey.tailRunning') }}
          </el-tag>
          <!-- Try-one door: only meaningful once a survey session exists, so the
               button stays absent until this page knows one (dispatch ack or a
               deep-linked run) instead of failing on the core admission gate -->
          <el-button v-if="probeSessionId" data-test="ledger-survey-probe-btn"
            :loading="probing" @click="runProbe">
            {{ t('webElement.survey.probeButton') }}
          </el-button>
          <el-tag v-if="siteSurveyLive" size="small" type="warning" effect="light"
            data-test="ledger-site-live" class="ledger-survey-live">
            {{ t('siteProfile.siteLive') }}
          </el-tag>
          
          <el-tooltip :content="t('components.ownerEcho.pickInHeader')" placement="bottom" :disabled="!!projectId">
            <span>
              <el-button data-test="ledger-census-ledger-btn" :icon="Tickets" :disabled="!projectId"
                :loading="censusPosting === 'ledger'" @click="runCensusPosting('ledger')">
                {{ t('webElement.census.ledgerBtn') }}
              </el-button>
            </span>
          </el-tooltip>
          <el-tooltip :content="t('components.ownerEcho.pickInHeader')" placement="bottom" :disabled="!!projectId">
            <span>
              <el-button data-test="ledger-census-script-btn" :icon="Switch" :disabled="!projectId"
                :loading="censusPosting === 'script'" @click="runCensusPosting('script')">
                {{ t('webElement.census.scriptBtn') }}
              </el-button>
            </span>
          </el-tooltip>
          <!-- Site profile drawer entry: the management door for whole-site
               survey profiles, kept in the shared trailing action slot -->
          <el-tooltip :content="t('components.ownerEcho.pickInHeader')" placement="bottom" :disabled="!!projectId">
            <span>
              <el-button data-test="ledger-profile-btn" :icon="Collection" :disabled="!projectId"
                @click="profileDrawerVisible = true">
                {{ t('siteProfile.entry') }}
              </el-button>
            </span>
          </el-tooltip>
          <el-button :icon="Refresh" :loading="loading" data-test="ledger-refresh-btn" @click="load">
            {{ t('webElement.refresh') }}
          </el-button>
          <!-- R25 mode declaration (scope-aware single control, TB group): no tabs
               and exactly one page-level table, so the settings popover equals the
               table scope; show/hide, order, pinning and density persist per user
               through the shared useColumnConfig piece. -->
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

      <el-alert type="info" show-icon :closable="false" class="usage-alert" data-test="ledger-usage-alert">
        <template #default>{{ t('webElement.usageHint') }}</template>
      </el-alert>

      <!-- WE-S7 health board: storm cards (one per storming page, the two
           lists side by side, never pooled), the self-heal rate card (rate
           and evidence count read together per §8.4) and the batch
           trial-run suggestion card. A failed read hides the board — it
           never fabricates readings. -->
      <div
        v-if="!loading && projectId && (stormCards.length > 0 || healSummary)"
        class="ledger-board"
        data-test="ledger-health-board"
      >
        <el-card
          v-for="card in stormCards"
          :key="card.pageKey"
          shadow="never"
          class="ledger-board-card"
          data-test="ledger-storm-card"
        >
          <template #header>
            <span class="board-card-title">{{ t('webElement.board.stormTitle') }} · {{ card.pageKey }}</span>
          </template>
          <div class="board-list-row">
            <span class="board-list-label">{{ t('webElement.board.stormStale') }}</span>
            <el-tag v-for="entry in card.stale" :key="`stale-${entry.id}`" type="danger" size="small" effect="plain">
              {{ entry.name }}
            </el-tag>
            <span v-if="card.stale.length === 0" class="board-empty">-</span>
          </div>
          <div class="board-list-row">
            <span class="board-list-label">{{ t('webElement.board.stormBreaking') }}</span>
            <el-tag v-for="entry in card.breaking" :key="`break-${entry.id}`" type="warning" size="small" effect="plain">
              {{ entry.name }}
            </el-tag>
            <span v-if="card.breaking.length === 0" class="board-empty">-</span>
          </div>
        </el-card>
        <el-card shadow="never" class="ledger-board-card" data-test="ledger-heal-rate-card">
          <template #header>
            <span class="board-card-title">{{ t('webElement.board.healTitle') }}</span>
          </template>
          <div class="board-metrics">
            <span class="board-list-label">{{ t('webElement.board.healRateLabel') }}</span>
            <strong data-test="ledger-heal-rate">{{ healSummary ? formatHealRate(healSummary.healRate) : '-' }}</strong>
            <span class="board-list-label">{{ t('webElement.board.healEvidenceLabel') }}</span>
            <strong data-test="ledger-heal-evidence-count">{{ healSummary ? healSummary.evidenceRowCount : '-' }}</strong>
          </div>
          <p class="board-hint">{{ t('webElement.board.healHint') }}</p>
        </el-card>
        <el-card
          v-if="trialRows.length > 0"
          shadow="never"
          class="ledger-board-card"
          data-test="ledger-trial-suggest-card"
        >
          <template #header>
            <span class="board-card-title">{{ t('webElement.board.trialTitle') }}</span>
          </template>
          <div class="board-trial-list">
            <span v-for="row in trialRows" :key="`trial-${row.pageKey}-${row.elementId}`" class="board-trial-item">
              {{ row.elementName }}
              <el-tag v-if="row.stale" size="small" type="danger" effect="plain">{{ t('webElement.board.stormStale') }}</el-tag>
              <el-tag v-if="row.breaking" size="small" type="warning" effect="plain">{{ t('webElement.healthAboutToBreak') }}</el-tag>
            </span>
          </div>
          <p class="board-hint">{{ t('webElement.board.trialHint') }}</p>
        </el-card>
      </div>

      <div v-if="!loading && !projectId" class="empty-box" data-test="ledger-empty-no-project">
        <EmptyState
          :title="t('webElement.noProjectTitle')"
          :hint="t('webElement.noProjectHint')"
        />
      </div>

      <TableSkeleton v-else-if="loading" :rows="5" />

      <div v-else-if="visibleGroups.length === 0" class="empty-box" data-test="ledger-empty">
        <EmptyState
          :title="t('webElement.emptyTitle')"
          :hint="t('webElement.emptyHint')"
          :action-label="projectId ? t('webElement.create') : ''"
          @action="openCreate"
        />
      </div>

      <el-table
        v-else
        border
        :data="visibleGroups"
        :size="colCfg.state.density"
        row-key="pageKey"
        class="pages-table"
        data-test="ledger-pages-table"
        @sort-change="onSortChange"
      >
        <el-table-column type="expand">
          <template #default="{ row }">
            
            <div v-if="pendingCandidatesOf(row.pageKey) > 0" class="candidate-head"
              data-test="ledger-candidate-head">
              <span class="candidate-head-text">
                {{ t('webElement.survey.batchLine', { n: pendingCandidatesOf(row.pageKey) }) }}
              </span>
              <span class="candidate-head-actions">
                <el-tag
                  v-if="approveLedgerPage === row.pageKey && approveProgress.running.value"
                  size="small"
                  type="info"
                  data-test="ledger-approve-progress"
                >
                  {{ t('webElement.survey.approveProgress', { done: approveProgress.done.value, total: approveProgress.total.value }) }}
                </el-tag>
                <el-tag
                  v-else-if="approveLedgerPage === row.pageKey && approveProgress.finishedWithFailures.value"
                  size="small"
                  type="danger"
                  data-test="ledger-approve-failed-count"
                >
                  {{ t('webElement.survey.approveFailedCount', { n: approveProgress.failureCount.value }) }}
                </el-tag>
                <el-button link type="success" :loading="approveProgress.running.value"
                  data-test="ledger-approve-all" @click="approveAll(row.pageKey)">
                  {{ t('webElement.survey.batchConfirm') }}
                </el-button>
              </span>
            </div>
            <div
              v-if="approveLedgerPage === row.pageKey && approveProgress.failureCount.value > 0"
              class="approve-failures"
              data-test="ledger-approve-failures"
            >
              <div v-for="fr in approveFailedRows" :key="fr.id" class="approve-failure-line">
                <span class="approve-failure-name">{{ fr.name }}</span>
                <span class="approve-failure-reason">{{ fr.reason }}</span>
                <el-button link type="primary" :data-test="`ledger-approve-retry-${fr.id}`"
                  @click="retryApproveRow(fr.id)">
                  {{ t('webElement.survey.approveRetry') }}
                </el-button>
              </div>
            </div>
            <el-table
              border
              :data="row.elements"
              class="elements-table"
              :data-test="`ledger-elements-${row.pageKey}`"
            >
              <el-table-column prop="name" :label="t('webElement.col.name')" min-width="160" />
              <el-table-column :label="t('webElement.col.state')" width="110">
                <template #default="{ row: el }">
                  <el-tag :type="stateTagType(el.state)" size="small">{{ stateLabel(el.state) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column :label="t('webElement.col.health')" width="130">
                <template #default="{ row: el }">
                  <span v-if="!healthByElement.get(el.id)" data-test="ledger-health-dash">-</span>
                  <template v-else>
                    <el-tag :type="healthTagType(healthByElement.get(el.id)!.badge)" size="small"
                      data-test="ledger-health-badge">
                      {{ healthText(healthByElement.get(el.id)) }}
                    </el-tag>
                    <el-tag v-if="healthByElement.get(el.id)!.aboutToBreak" type="danger" effect="plain"
                      size="small" data-test="ledger-health-breaking">
                      {{ t('webElement.healthAboutToBreak') }}
                    </el-tag>
                  </template>
                </template>
              </el-table-column>
              <el-table-column :label="t('webElement.col.confidence')" width="110">
                <template #default="{ row: el }">{{ el.confidence.toFixed(2) }}</template>
              </el-table-column>
              <el-table-column :label="t('webElement.col.hits')" width="110">
                <template #default="{ row: el }">{{ el.hitCount }} / {{ el.missCount }}</template>
              </el-table-column>
              <el-table-column :label="t('webElement.col.anchors')" width="110">
                <template #default="{ row: el }">{{ el.anchors.length }}</template>
              </el-table-column>
              <el-table-column :label="t('webElement.col.updated')" width="170">
                <template #default="{ row: el }"><TimeCell :iso="el.updatedAt" /></template>
              </el-table-column>
              <el-table-column :label="t('webElement.col.actions')" width="320" fixed="right">
                <template #default="{ row: el }">
                  <el-button
                    link
                    type="primary"
                    :icon="EditPen"
                    data-test="ledger-edit-anchors"
                    @click="openAnchors(el)"
                  >
                    {{ t('webElement.action.editAnchors') }}
                  </el-button>
                  <!-- Door covers every origin the SERVER transition table
                       allows for ->CONFIRMED (candidate and stale): a stale
                       row that survived re-survey is re-confirmed through
                       this same button. Refusal stays server-side. -->
                  <el-button
                    v-if="el.state === 0 || el.state === 2"
                    link
                    type="success"
                    data-test="ledger-confirm"
                    @click="moveState(el, 1)"
                  >
                    {{ t('webElement.action.confirm') }}
                  </el-button>
                  <el-button
                    v-if="el.state === 1"
                    link
                    type="warning"
                    data-test="ledger-mark-stale"
                    @click="moveState(el, 2)"
                  >
                    {{ t('webElement.action.markStale') }}
                  </el-button>
                  <el-button
                    v-if="el.state !== 3"
                    link
                    type="danger"
                    data-test="ledger-retire"
                    @click="retire(el)"
                  >
                    {{ t('webElement.action.retire') }}
                  </el-button>
                </template>
              </el-table-column>
            </el-table>
          </template>
        </el-table-column>
        <el-table-column
          v-for="col in colCfg.visibleColumns.value"
          :key="col.key"
          :prop="col.key"
          :fixed="col.fixed || false"
          :label="t(col.labelKey)"
          :width="col.width ?? undefined"
          :min-width="col.width ? undefined : LEDGER_FLEX_MIN[col.key] ?? 120"
          :sortable="SORTABLE_KEYS.includes(col.key) ? 'custom' : false"
          :show-overflow-tooltip="col.key === 'pageKey'"
        >
          <template #default="{ row }">
            <template v-if="col.key === 'total'">{{ row.total }}</template>
            <el-tag v-else-if="col.key === 'candidateCount'" size="small" type="info">{{ row.candidateCount }}</el-tag>
            <el-tag v-else-if="col.key === 'confirmedCount'" size="small" type="success">{{ row.confirmedCount }}</el-tag>
            <el-tag v-else-if="col.key === 'staleCount'" size="small" type="warning">{{ row.staleCount }}</el-tag>
            <el-tag v-else-if="col.key === 'retiredCount'" size="small">{{ row.retiredCount }}</el-tag>
            <template v-else>{{ row[col.key] }}</template>
          </template>
        </el-table-column>
      </el-table>

      <!-- segment c3 (R62): survey tail window — auto-opened on dispatch,
 constant height comes from the shared drawer (260px list cap),
 scroll-up pauses the follow, the terminal frame collapses it -->
      <TaskTailDrawer
        v-if="surveyTailOpen"
        :events="surveyTailEvents"
        :live="surveyTailRunning"
        :stalled="surveyTailStalled"
        :interrupted="surveyTailInterrupted"
        :heartbeat-seconds="tailHeartbeatSeconds"
        :first-frame-ms="tailFirstFrameMs"
        class="ledger-survey-tail"
        data-test="ledger-survey-tail"
      />

      <el-dialog
        v-model="createVisible"
        :title="t('webElement.createTitle')"
        class="tp-dialog--lg"
        data-test="ledger-create-dialog"
      >
        <ProjectOwnerEcho />
        <el-form label-position="top" class="create-form">
          <el-form-item :label="t('webElement.form.name')" required>
            <el-input v-model="createForm.name" maxlength="120" data-test="ledger-form-name" />
          </el-form-item>
          <el-form-item :label="t('webElement.form.pageUrl')" required>
            <el-input
              v-model="createForm.pageUrl"
              placeholder="https://example.com/orders/detail"
              data-test="ledger-form-url"
            />
            <div class="form-hint">{{ t('webElement.form.pageUrlHint') }}</div>
          </el-form-item>
          <el-form-item :label="t('webElement.form.anchors')">
            <WebElementAnchorEditor v-model="createForm.anchors" />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button data-test="ledger-create-cancel" @click="createVisible = false">
            {{ t('webElement.cancel') }}
          </el-button>
          <el-button type="primary" :loading="saving" data-test="ledger-create-submit" @click="submitCreate">
            {{ t('webElement.create') }}
          </el-button>
        </template>
      </el-dialog>

      <el-dialog
        v-model="probeVisible"
        :title="t('webElement.survey.probeTitle')"
        data-test="ledger-survey-probe-dialog"
      >
        <template v-if="probeResult">
          <div class="probe-grid" data-test="ledger-survey-probe-result">
            <div class="probe-row">
              <span class="probe-label">{{ t('webElement.survey.probeUrl') }}</span>
              <code>{{ probeResult.method }} {{ probeResult.url }}</code>
            </div>
            <div class="probe-row">
              <span class="probe-label">{{ t('webElement.survey.probeStatus') }}</span>
              <span>{{ probeResult.summary }} · {{ probeResult.statusCode }} ·
                {{ t('webElement.survey.probeElapsed', { ms: probeResult.elapsedMillis }) }}</span>
            </div>
            <div class="probe-row">
              <span class="probe-label">{{ t('webElement.survey.probeAuth', { state: '' }) }}</span>
              <span>{{ probeResult.authHeaderApplied
                ? t('webElement.survey.probeAuthApplied')
                : t('webElement.survey.probeAuthNone') }}</span>
            </div>
            <div v-if="probeResult.maskedEntries > 0" class="probe-row" data-test="ledger-survey-probe-masked">
              <span>{{ t('webElement.survey.probeMasked', { n: probeResult.maskedEntries }) }}</span>
            </div>
            <div v-if="probeResult.authRetried" class="probe-row" data-test="ledger-survey-probe-retried">
              <el-tag size="small" type="warning">{{ t('webElement.survey.probeRetried') }}</el-tag>
            </div>
          </div>
          <div v-if="probeGuidance" class="probe-guidance" data-test="ledger-survey-probe-guidance">
            <span>{{ probeGuidance }}</span>
            <el-button v-if="probeGuidanceTarget === 'ledger'" size="small" type="primary" plain
              data-test="ledger-survey-probe-ledger" @click="goLoginLedger">
              {{ t('webElement.survey.probeOpenLedger') }}
            </el-button>
          </div>
          <el-alert v-if="probeFailed" type="warning" :closable="false" show-icon
            class="probe-hint" data-test="ledger-survey-probe-hint"
            :title="t('webElement.survey.probeFailedHint')" />
          <div v-if="probeFailed" class="probe-actions" data-test="ledger-survey-probe-draft-actions">
            <el-button size="small" type="primary" :loading="probeDrafting"
              data-test="ledger-survey-probe-to-draft" @click="toCaseDraftFromProbe">
              {{ t('webElement.survey.probeToDraft') }}
            </el-button>
          </div>
        </template>
        <template #footer>
          <el-button data-test="ledger-survey-probe-close" @click="probeVisible = false">
            {{ t('webElement.cancel') }}
          </el-button>
        </template>
      </el-dialog>

      <el-dialog
        v-model="surveyVisible"
        :title="t('webElement.survey.title')"
        class="tp-dialog--lg survey-dialog"
        align-center
        data-test="ledger-survey-dialog"
      >
        <ProjectOwnerEcho />
        <el-form label-position="top" class="create-form survey-form">
          <div class="survey-grid">
            <el-form-item>
              <template #label>
                <span class="survey-label-help">
                  {{ t('webElement.survey.method') }}
                  <el-tooltip :content="t('webElement.survey.methodHint')" placement="top">
                    <el-icon class="survey-label-help__icon" data-test="ledger-survey-method-hint">
                      <QuestionFilled />
                    </el-icon>
                  </el-tooltip>
                </span>
              </template>
              <!-- One page address is surveyed with exactly one verb: a URL
                   cannot answer GET and POST as the same request, so the menu
                   is single-select. -->
              <el-select v-model="surveyForm.method"
                data-test="ledger-survey-method" :disabled="surveying">
                <el-option v-for="m in SURVEY_METHODS" :key="m" :label="m" :value="m" />
              </el-select>
            </el-form-item>
            <el-form-item :label="t('webElement.survey.url')" required>
              <el-input
                v-model="surveyForm.startUrl"
                :placeholder="t('webElement.survey.urlPlaceholder')"
                data-test="ledger-survey-url"
              />
            </el-form-item>
          </div>
          <div class="form-hint">{{ t('webElement.survey.urlHint') }}</div>

          <!-- Headers: one row per name/value pair; sensitive values are shown
               masked on screen and masked again in every stored copy. -->
          <el-form-item :label="t('webElement.survey.headers')">
            <div v-for="(h, i) in surveyForm.headers" :key="i" class="survey-kv-row">
              <el-input v-model="h.name" :placeholder="t('webElement.survey.headerName')"
                :data-test="`ledger-survey-header-name-${i}`" />
              <el-input v-model="h.value" :placeholder="t('webElement.survey.headerValue')"
                type="password" show-password :data-test="`ledger-survey-header-value-${i}`" />
              <el-button link type="danger" :data-test="`ledger-survey-header-remove-${i}`"
                @click="removeHeaderRow(i)">{{ t('webElement.survey.removeRow') }}</el-button>
            </div>
            <el-button link type="primary" icon="Plus" data-test="ledger-survey-header-add"
              @click="addHeaderRow">{{ t('webElement.survey.addHeader') }}</el-button>
            <div class="form-hint">{{ t('webElement.survey.headersHint') }}</div>
          </el-form-item>

          <!-- Body: only verbs that carry one; JSON document and form fields
               are mutually exclusive, exactly like the server judgement. -->
          <el-form-item v-if="surveyBodyAllowed" :label="t('webElement.survey.body')">
            <el-radio-group v-model="surveyForm.bodyMode" data-test="ledger-survey-body-mode">
              <el-radio-button value="json">{{ t('webElement.survey.bodyJson') }}</el-radio-button>
              <el-radio-button value="form">{{ t('webElement.survey.bodyForm') }}</el-radio-button>
            </el-radio-group>
            <el-input
              v-if="surveyForm.bodyMode === 'json'"
              v-model="surveyForm.bodyJson"
              type="textarea"
              :autosize="{ minRows: 4, maxRows: 10 }"
              :placeholder="t('webElement.survey.bodyJsonPlaceholder')"
              data-test="ledger-survey-body-json"
            />
            <template v-else>
              <div v-for="(f, i) in surveyForm.formFields" :key="i" class="survey-kv-row">
                <el-input v-model="f.name" :placeholder="t('webElement.survey.fieldName')"
                  :data-test="`ledger-survey-field-name-${i}`" />
                <el-input v-model="f.value" :placeholder="t('webElement.survey.fieldValue')"
                  type="password" show-password :data-test="`ledger-survey-field-value-${i}`" />
                <el-button link type="danger" :data-test="`ledger-survey-field-remove-${i}`"
                  @click="removeFormRow(i)">{{ t('webElement.survey.removeRow') }}</el-button>
              </div>
              <el-button link type="primary" icon="Plus" data-test="ledger-survey-field-add"
                @click="addFormRow">{{ t('webElement.survey.addField') }}</el-button>
            </template>
            <div class="form-hint">{{ t('webElement.survey.bodyHint') }}</div>
          </el-form-item>

          <!-- Login state: the project ledger rows; the name is the handle the
               survey binds, so the menu sends the name, never a raw secret. -->
          <el-form-item :label="t('webElement.survey.auth')">
            <el-select v-model="surveyForm.loginStateName" clearable filterable
              :placeholder="t('webElement.survey.authNone')"
              data-test="ledger-survey-login-state" class="survey-auth-select">
              <el-option v-for="s in surveyLoginStates" :key="s.id"
                :label="s.accountLabel ? `${s.stateName} · ${s.accountLabel}` : s.stateName"
                :value="s.stateName" />
            </el-select>
            <div class="form-hint">{{ t('webElement.survey.authHint') }}</div>
          </el-form-item>

          <!-- Production guard: write verbs aimed at production targets need a
               per-request confirmation; the server refuses otherwise. -->
          <el-form-item v-if="surveyWriteMethod">
            <el-checkbox v-model="surveyForm.confirmProductionWrite"
              data-test="ledger-survey-confirm-prod">
              {{ t('webElement.survey.confirmProdWrite') }}
            </el-checkbox>
            <div class="form-hint">{{ t('webElement.survey.confirmProdWriteHint') }}</div>
          </el-form-item>
        </el-form>
        <!-- Pre-dispatch test console (R62/R67): one real exchange per ticked
             verb on its own process window, followed in place so the operator
             debugs the request inside the dialog instead of dispatching a
             survey first. The shared drawer keeps its constant-height, windowed
             list and pause-on-scroll follow; the terminal frame settles it. -->
        <div v-if="tryOpen" class="survey-try-console" data-test="ledger-survey-try-console">
          <div class="survey-try-meta">
            <span class="survey-try-meta-title">{{ t('webElement.survey.tryConsole') }}</span>
            <el-tag size="small" :type="tryRunning ? 'warning' : 'info'" effect="light"
              data-test="ledger-survey-try-stage">
              {{ tryRunning ? t('webElement.survey.tryRunning') : t('webElement.survey.tryEnded') }}
            </el-tag>
            <span v-if="tryMethodsLabel" class="survey-try-methods" data-test="ledger-survey-try-methods">
              {{ tryMethodsLabel }}
            </span>
            <el-tag v-if="tryDirty && !tryRunning" size="small" type="info" effect="plain"
              data-test="ledger-survey-try-dirty">
              {{ t('webElement.survey.tryDirty') }}
            </el-tag>
            <span class="survey-try-spacer" />
            <el-select v-if="tryRuns.length > 0" v-model="tryRunPick" size="small" clearable filterable
              class="survey-try-history" :placeholder="t('webElement.survey.tryHistory')"
              data-test="ledger-survey-try-history" @change="replayTryRun">
              <el-option v-for="run in tryRuns" :key="run.runToken" :value="run.runToken"
                :label="tryRunLabel(run)" />
            </el-select>
          </div>
          <TaskTailDrawer
            :events="tryEvents"
            :live="tryRunning"
            :doors="tryDoors"
            :stalled="tryStalled"
            :interrupted="tryInterrupted"
            :heartbeat-seconds="tailHeartbeatSeconds"
            :first-frame-ms="tailFirstFrameMs"
            :expired="tryExpired"
            :retention-param="TRY_RETENTION_PARAM"
            :list-height="200"
            data-test="ledger-survey-try-tail"
          />
        </div>
        <template #footer>
          <el-button data-test="ledger-survey-cancel" @click="surveyVisible = false">
            {{ t('webElement.cancel') }}
          </el-button>
          <el-button v-if="tryRuns.length > 0" link type="primary"
            data-test="ledger-survey-try-history-open" @click="openTryHistory">
            {{ t('webElement.survey.tryHistoryOpen', { n: tryRuns.length }) }}
          </el-button>
          <el-button :loading="tryBusy" data-test="ledger-survey-test" @click="testSurvey">
            {{ t('webElement.survey.test') }}
          </el-button>
          <el-button type="primary" :loading="surveying" data-test="ledger-survey-submit" @click="submitSurvey">
            {{ t('webElement.survey.submit') }}
          </el-button>
        </template>
      </el-dialog>

      
      <el-dialog
        v-model="censusVisible"
        :title="censusKind === 'script' ? t('webElement.census.scriptTitle') : t('webElement.census.ledgerTitle')"
        class="tp-dialog--md"
        data-test="ledger-census-dialog"
      >
        <ProjectOwnerEcho />
        <el-descriptions :column="1" border size="small" data-test="ledger-census-counts">
          <el-descriptions-item :label="t('webElement.census.entries')">
            {{ censusResult?.entries ?? 0 }}
          </el-descriptions-item>
          <el-descriptions-item :label="t('webElement.census.posted')">
            {{ censusResult?.posted ?? 0 }}
          </el-descriptions-item>
          <el-descriptions-item :label="t('webElement.census.alreadyPending')">
            {{ censusResult?.alreadyPending ?? 0 }}
          </el-descriptions-item>
          <el-descriptions-item v-if="censusKind === 'ledger'" :label="t('webElement.census.alreadyLedgered')">
            {{ censusResult?.alreadyLedgered ?? 0 }}
          </el-descriptions-item>
          <template v-else>
            <el-descriptions-item :label="t('webElement.census.scriptsScanned')">
              {{ censusResult?.scriptsScanned ?? 0 }}
            </el-descriptions-item>
            <el-descriptions-item :label="t('webElement.census.skippedNotLedgered')">
              {{ censusResult?.skippedNotLedgered ?? 0 }}
            </el-descriptions-item>
          </template>
        </el-descriptions>
        <div class="form-hint">{{ censusKind === 'script' ? t('webElement.census.scriptGateHint') : t('webElement.census.gateHint') }}</div>
        <template #footer>
          <el-button type="primary" data-test="ledger-census-close" @click="censusVisible = false">
            {{ t('webElement.census.closeBtn') }}
          </el-button>
        </template>
      </el-dialog>

      <el-dialog
        v-model="anchorsVisible"
        :title="t('webElement.anchorsTitle')"
        :class="anchorsSparse ? 'tp-dialog--md' : 'tp-dialog--lg'"
        data-test="ledger-anchors-dialog"
      >
        <div class="anchors-body" :class="{ 'is-dense': !anchorsSparse }">
        <!-- MCP tail package 1: referencing-case list over the anchor ledger.
             Bounded page, no second index, no drawer-side counters; the server
             guards membership by the element's owning project. -->
        <div class="refs-list" data-test="ledger-refs-list">
          <div class="refs-list-title">{{ t('webElement.refs.title') }}</div>
          <el-table
            v-if="refs.rows.length"
            :data="refs.rows"
            size="small"
            border
            data-test="ledger-refs-table"
          >
            <el-table-column :label="t('webElement.refs.colCaseNo')" prop="caseNo" width="120" />
            <el-table-column :label="t('webElement.refs.colCaseTitle')" prop="caseTitle" min-width="180" />
            <el-table-column :label="t('webElement.refs.colVersion')" width="72">
              <template #default="{ row }">v{{ row.caseVersion }}</template>
            </el-table-column>
            <el-table-column :label="t('webElement.refs.colStep')" prop="stepNo" width="64" />
            <el-table-column :label="t('webElement.refs.colDesc')" prop="stepDescription" min-width="200" />
          </el-table>
          <div v-else class="refs-list-empty" data-test="ledger-refs-empty">
            {{ refs.failed ? t('webElement.refs.loadFailed') : t('webElement.refs.empty') }}
          </div>
          <el-pagination
            v-if="refs.total > refs.pageSize"
            class="pagination-bar"
            layout="prev, pager, next"
            size="small"
            :current-page="refs.page"
            :page-size="refs.pageSize"
            :total="refs.total"
            data-test="ledger-refs-pager"
            @current-change="loadReferencingCases"
          />
        </div>
        <div class="anchors-head">
          <el-input
            v-if="anchorTarget"
            v-model="renameDraft"
            maxlength="120"
            class="anchors-rename-input"
            data-test="ledger-rename-input"
            @keyup.enter="submitRename"
          />
          <el-button
            v-if="anchorTarget"
            size="small"
            :disabled="!renameDirty"
            :loading="renaming"
            data-test="ledger-rename-submit"
            @click="submitRename"
          >
            {{ t('webElement.action.rename') }}
          </el-button>
          <el-tag v-if="anchorTarget" :type="stateTagType(anchorTarget.state)" size="small">
            {{ stateLabel(anchorTarget.state) }}
          </el-tag>
        </div>
        <WebElementAnchorEditor v-if="anchorTarget" v-model="anchorsDraft" />
        <div v-if="anchorTarget" class="locate-panel" data-test="ledger-locate-panel">
          <div class="locate-panel-label">{{ t('webElement.locate.urlLabel') }}</div>
          <el-input
            v-model="locatePageUrl"
            placeholder="https://example.com/orders/detail"
            data-test="ledger-locate-url"
          />
          <div class="locate-panel-hint">{{ t('webElement.locate.urlHint') }}</div>
        </div>

        <!-- Locate test result card + its own process tail (R62/R63): dispatch
             opens the window before the round trip; the card replays the
             per-anchor report once the run seals. One row per anchor, with the
             fix sentence of every miss shown in place. The block lives inside
             the editor dialog on purpose: while the modal is open the page
             behind it is dimmed and takes no pointer events, so a page-level
             card would be visible but unreachable. -->
        <div v-if="locateCard" class="locate-card" data-test="ledger-locate-card">
          <div class="locate-card-head">
            <span class="locate-card-url">{{ t('webElement.locate.cardTitle', { url: locateCard.pageUrl }) }}</span>
            <el-tag size="small" :type="locateCard.hits > 0 ? 'success' : 'info'" data-test="ledger-locate-summary">
              {{ t('webElement.locate.cardSummary', { tried: locateCard.tried, hits: locateCard.hits }) }}
            </el-tag>
          </div>
          <div v-if="locateCard.dropped > 0" class="locate-card-hint" data-test="ledger-locate-dropped">
            {{ t('webElement.locate.dropped', { n: locateCard.dropped }) }}
          </div>
          <div class="locate-rows">
            <div v-for="(row, idx) in locateCard.rows" :key="idx" class="locate-row" data-test="ledger-locate-row">
              <span class="locate-row-index">{{ idx + 1 }}</span>
              <span class="locate-row-anchor" data-test="ledger-locate-anchor">
                {{ t('webElement.locate.anchorLabel', { type: row.type, value: row.value }) }}
              </span>
              <el-tag size="small" :type="row.hit ? 'success' : 'info'">
                {{ row.hit ? t('webElement.locate.hit') : t('webElement.locate.miss') }}
              </el-tag>
              <span class="locate-row-elapsed">{{ t('webElement.locate.elapsed', { ms: row.elapsedMs }) }}</span>
              <span class="locate-row-guidance">{{ locateGuidance(row) }}</span>
            </div>
          </div>
        </div>
        <div v-else-if="locateNoReport" class="locate-card locate-card-warn" data-test="ledger-locate-no-report">
          {{ t('webElement.locate.noReport') }}
        </div>
        <div v-if="locateRuns.length > 0" class="locate-history" data-test="ledger-locate-history-row">
          <el-select
            v-model="locateRunPick"
            size="small"
            clearable
            filterable
            class="locate-history-pick"
            :placeholder="t('webElement.locate.history')"
            data-test="ledger-locate-history"
            @change="replayLocateRun"
          >
            <el-option
              v-for="run in locateRuns"
              :key="run.runToken"
              :value="run.runToken"
              :label="locateRunLabel(run)"
            />
          </el-select>
        </div>
        <TaskTailDrawer
          v-if="locateTailOpen"
          :events="locateTailEvents"
          :live="locateTailRunning"
          :stalled="locateTailStalled"
          :interrupted="locateTailInterrupted"
          :heartbeat-seconds="tailHeartbeatSeconds"
          :first-frame-ms="tailFirstFrameMs"
          :expired="locateTailExpired"
          :retention-param="LOCATE_RETENTION_PARAM"
          class="ledger-locate-tail"
          data-test="ledger-locate-tail"
        />

        <div class="heal-recent" data-test="ledger-heal-recent">
          <div class="heal-recent-title">{{ t('webElement.heal.recentTitle') }}</div>
          <el-table
            v-if="healRecent.rows.length"
            :data="healRecent.rows"
            size="small"
            border
            data-test="ledger-heal-recent-table"
          >
            <el-table-column :label="t('webElement.heal.colTime')" width="150">
              <template #default="{ row }">{{ fmtHealTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column :label="t('webElement.heal.colStep')" prop="stepNo" width="70" />
            <el-table-column :label="t('webElement.heal.colDiff')" min-width="220">
              <template #default="{ row }">
                <span class="heal-anchor-cell">{{ healAnchorDiffText(row) }}</span>
              </template>
            </el-table-column>
          </el-table>
          <div v-else class="heal-recent-empty" data-test="ledger-heal-recent-empty">
            {{ healRecent.failed ? t('webElement.heal.loadFailed') : t('webElement.heal.empty') }}
          </div>
          <el-pagination
            v-if="healRecent.total > healRecent.pageSize"
            class="pagination-bar"
            layout="prev, pager, next"
            size="small"
            :current-page="healRecent.page"
            :page-size="healRecent.pageSize"
            :total="healRecent.total"
            data-test="ledger-heal-recent-pager"
            @current-change="loadHealRecent"
          />
        </div>
        </div>
        <template #footer>
          <el-button :loading="locating" data-test="ledger-locate-test" @click="runLocateTest">
            {{ t('webElement.locate.testButton') }}
          </el-button>
          <el-button data-test="ledger-anchors-cancel" @click="anchorsVisible = false">
            {{ t('webElement.cancel') }}
          </el-button>
          <el-button type="primary" :loading="saving" data-test="ledger-anchors-submit" @click="submitAnchors">
            {{ t('webElement.action.saveAnchors') }}
          </el-button>
        </template>
      </el-dialog>

      <!-- Site profile drawer: read + CRUD door for survey profiles; the
 project segment follows the header context through the prop -->
      <SiteProfileDrawer v-model="profileDrawerVisible" :project-id="projectId" :initial-run-id="surveyRunFromUrl" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { useProjectPageContext } from '@/composables/useProjectPageContext'
import { useBatchProgress } from '@/composables/useBatchProgress'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search, EditPen, Compass, Tickets, Switch, Collection, QuestionFilled } from '@element-plus/icons-vue'
import EmptyState from '@/components/EmptyState.vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import TimeCell from '@/components/TimeCell.vue'
import ProjectOwnerEcho from '@/components/ProjectOwnerEcho.vue'
import ColumnSettings from '@/components/ColumnSettings.vue'
import { useColumnConfig, type ColumnDef } from '@/composables/useColumnConfig'
import WebElementAnchorEditor from './WebElementAnchorEditor.vue'
import TaskTailDrawer from '@/components/TaskTailDrawer.vue'
import SiteProfileDrawer from './SiteProfileDrawer.vue'
import { listSiteSurveyRuns } from '@/api/siteProfiles'
import { listSessionStates, type LoginStateRow } from '@/api/sessionState'
import { useTestRunTail } from '@/composables/useTestRunTail'
import type { AiTaskRunRow } from '@/api/taskEvents'
import { getExecTask } from '@/api/executor'
import {
  fetchLocateProcessEvents,
  isLocateEndRow,
  testWebElementLocate,
  type WebElementLocateRun,
} from '@/api/webElements'
import { locateSettleState, parseLocateReport, type LocateAnchorRow, type LocateReport } from '@/utils/locateResult'
import { loadTailWindowConfig, surveyTailCap, tailFirstFrameMs, tailHeartbeatSeconds, tailTerminalDwellMs } from '@/composables/tailWindowConfig'
import { bizErrorMsg } from '@/utils/bizError'
import {
  webElementPages,
  webElementHealth,
  webElementCreate,
  webElementRename,
  webElementUpdateAnchors,
  webElementChangeState,
  webElementHealEvidenceByElement,
  webElementReferencingCasesByElement,
  webElementSurvey,
  probeWebElementSurvey,
  toCaseDraftFromSurveyProbe,
  fetchSurveyProcessEvents,
  tryWebElementSurvey,
  fetchSurveyTryProcessEvents,
  listSurveyTryRuns,
  listLocateRuns,
  surveyTryTrailDoors,
  isSurveyTerminalRow,
  SURVEY_METHODS,
  isSurveyWriteMethod,
  webElementCensusLedgerDrafts,
  webElementCensusScriptRefDrafts,
  webElementStorms,
  WEB_ELEMENT_STATES,
  type CensusPostingResult,
  type WebElementAnchor,
  type RevisionStormRow,
  type StepHealEvidenceRow,
  type ReferencingCaseRow,
  type WebElementHealthRow,
  type WebElementLedgerRow,
  type WebElementSurveyProbeResult,
  type WebElementPageGroup,
} from '@/api/webElements'
import { formatHealRate, healAnchorDiffText } from '@/utils/webElementHealReport'
import {
  buildStormCards,
  buildTrialSuggestions,
  healthTagType,
  summarizeSliceHeal,
  type SliceHealSummary,
} from '@/utils/webElementLedgerBoard'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { projectId, followTick } = useProjectPageContext()

const loading = ref(false)
const saving = ref(false)
const groups = ref<WebElementPageGroup[]>([])
/* Site profile drawer visibility (whole-site survey profiles management door) */
const profileDrawerVisible = ref(false)
/* R67 revisit door: ?surveyRun=<id> deep-links straight into one record's
   replay, and a running whole-site survey keeps a badge on this page.
   Closing the drawer strips the parameter — the URL stays the single source
   for what is open. */
const surveyRunFromUrl = computed<number | null>(() =>
  route.query.surveyRun === undefined || route.query.surveyRun === ''
    ? null : Number(route.query.surveyRun))
const siteSurveyLive = ref(false)
async function checkSiteSurveyLive() {
  if (!projectId.value) {
    siteSurveyLive.value = false
    return
  }
  try {
    const rs = await listSiteSurveyRuns(projectId.value, 20)
    siteSurveyLive.value = rs.some((r) => r.status === 'running')
  } catch {
    siteSurveyLive.value = false
  }
}
void checkSiteSurveyLive()
watch(surveyRunFromUrl, (v) => {
  if (v !== null) profileDrawerVisible.value = true
}, { immediate: true })
watch(profileDrawerVisible, (v) => {
  if (v) return
  if (route.query.surveyRun !== undefined) {
    const q = { ...route.query }
    delete q.surveyRun
    router.replace({ query: q })
  }
  void checkSiteSurveyLive()
})
/* WE-S7 health overlay keyed by elementId. A failed read leaves the map
   empty and the column shows the honest dash — never a fake green. */
const healthByElement = ref<Map<number, WebElementHealthRow>>(new Map())

/* WE-S7 board readings. Storm rows share the health read-door posture: a
   failed read hides the cards, the board never fabricates. The heal probe
   walks the bounded per-element evidence pages (§8.4 batch caliber — no
   project-level heal door exists yet; the cap keeps this auxiliary read
   off the critical path). */
const HEAL_PROBE_CAP = 8
const HEAL_PROBE_PAGE_SIZE = 20
const storms = ref<RevisionStormRow[]>([])
const healPages = ref<Map<number, StepHealEvidenceRow[]>>(new Map())
const nameById = computed(() => {
  const map = new Map<number, string>()
  for (const group of groups.value) {
    for (const el of group.elements) map.set(el.id, el.name)
  }
  return map
})
/* Two lists side by side per storming page, never pooled into one count. */
const stormCards = computed(() => buildStormCards(storms.value, nameById.value))
const trialRows = computed(() => buildTrialSuggestions(stormCards.value))
const healSummary = computed<SliceHealSummary | null>(() =>
  healPages.value.size > 0 ? summarizeSliceHeal(healPages.value) : null,
)

/* Badge → el-tag color now lives in utils/webElementLedgerBoard (single
   source, contract-pinned code table); the server owns the green/yellow/
   red judgement — this page only maps it. */

function healthText(row: WebElementHealthRow | undefined): string {
  return row ? t(`webElement.healthBadge.${row.badge}`) : '-'
}
const keyword = ref(String(route.query.kw ?? ''))
const stateFilter = ref<number | undefined>(
  route.query.state === undefined ? undefined : Number(route.query.state),
)

/** Page-level column configuration (shared piece, per-user persistence). */
const LEDGER_COLUMNS: ColumnDef[] = [
  { key: 'pageKey', labelKey: 'webElement.col.pageKey', width: null },
  { key: 'total', labelKey: 'webElement.col.total', width: 90 },
  { key: 'candidateCount', labelKey: 'webElement.col.candidate', width: 90 },
  { key: 'confirmedCount', labelKey: 'webElement.col.confirmed', width: 90 },
  { key: 'staleCount', labelKey: 'webElement.col.stale', width: 90 },
  { key: 'retiredCount', labelKey: 'webElement.col.retired', width: 90 },
]
/** Flexible columns fall back to min-width when no explicit width is set. */
const LEDGER_FLEX_MIN: Record<string, number> = { pageKey: 260 }
const colCfg = useColumnConfig('web-element-ledger', LEDGER_COLUMNS)
/** Popover rows (column state merged with labelKey for rendering). */
const settingsRows = computed(() =>
  colCfg.state.columns.map((c) => ({ ...c, labelKey: LEDGER_COLUMNS.find((d) => d.key === c.key)!.labelKey })),
)

/** Columns the header sort may drive. The roll-up endpoint returns the whole
 * project segment at once (no paging), so sorting the fully-loaded set locally
 * orders the entire window — same effect as a server-side ORDER BY, and it
 * never sorts "only the rows on screen". */
const SORTABLE_KEYS = ['pageKey', 'total', 'candidateCount', 'confirmedCount', 'staleCount', 'retiredCount']
const sortState = ref<{ prop: string; order: string | null }>({ prop: '', order: null })
function onSortChange({ prop, order }: { prop: string; order: string | null }): void {
  sortState.value = { prop: SORTABLE_KEYS.includes(prop) ? prop : '', order }
}

const STATE_LABELS: Record<number, string> = {
  0: 'webElement.state.candidate',
  1: 'webElement.state.confirmed',
  2: 'webElement.state.stale',
  3: 'webElement.state.retired',
}
function stateLabel(s: number) {
  return t(STATE_LABELS[s] ?? 'webElement.state.candidate')
}
function stateTagType(s: number) {
  return s === 1 ? 'success' : s === 2 ? 'warning' : s === 3 ? 'info' : 'info'
}

const visibleGroups = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  const st = stateFilter.value
  const filtered = groups.value
    .map((g) => ({
      ...g,
      elements: g.elements.filter(
        (el) =>
          (st === undefined || st === null || el.state === st) &&
          (kw === '' || el.name.toLowerCase().includes(kw) || g.pageKey.toLowerCase().includes(kw)),
      ),
    }))
    .filter((g) => g.elements.length > 0)
  const { prop, order } = sortState.value
  if (!prop || !order) return filtered
  const dir = order === 'ascending' ? 1 : -1
  return filtered.slice().sort((a, b) => {
    const va = a[prop as keyof typeof a]
    const vb = b[prop as keyof typeof b]
    if (typeof va === 'number' && typeof vb === 'number') return (va - vb) * dir
    return String(va ?? '').localeCompare(String(vb ?? '')) * dir
  })
})

function applyFilters() {
  router.replace({
    query: {
      ...route.query,
      kw: keyword.value.trim() || undefined,
      state: stateFilter.value === undefined ? undefined : String(stateFilter.value),
    },
  })
}

async function load() {
  if (!projectId.value) {
    groups.value = []
    return
  }
  loading.value = true
  try {
    groups.value = await webElementPages(projectId.value)
    // Read-door failure degrades the column to dashes, the ledger itself
    // stays usable (no error toast for an auxiliary overlay read).
    try {
      const healthRows = await webElementHealth(projectId.value)
      healthByElement.value = new Map(healthRows.map((h) => [h.elementId, h]))
    } catch {
      healthByElement.value = new Map()
    }
    // Board reads degrade independently: no storms + no heal pages = the
    // whole board row is simply absent (never a card full of fake zeros).
    try {
      storms.value = await webElementStorms(projectId.value)
    } catch {
      storms.value = []
    }
    const probeIds = groups.value
      .flatMap((g) => g.elements.map((e) => e.id))
      .slice(0, HEAL_PROBE_CAP)
    const pages = new Map<number, StepHealEvidenceRow[]>()
    await Promise.all(
      probeIds.map(async (id) => {
        try {
          const page = await webElementHealEvidenceByElement(id, 1, HEAL_PROBE_PAGE_SIZE)
          pages.set(id, Array.isArray(page.items) ? page.items : [])
        } catch {
          pages.set(id, [])
        }
      }),
    )
    healPages.value = pages
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('webElement.msg.loadFailed')))
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(followTick, load)

const createVisible = ref(false)
const createForm = reactive<{ name: string; pageUrl: string; anchors: WebElementAnchor[] }>({
  name: '',
  pageUrl: '',
  anchors: [],
})
function openCreate() {
  createForm.name = ''
  createForm.pageUrl = ''
  createForm.anchors = []
  createVisible.value = true
}
async function submitCreate() {
  if (!projectId.value) return
  if (!createForm.name.trim() || !createForm.pageUrl.trim()) {
    ElMessage.warning(t('webElement.form.required'))
    return
  }
  saving.value = true
  try {
    await webElementCreate({
      projectId: projectId.value,
      name: createForm.name.trim(),
      pageUrl: createForm.pageUrl.trim(),
      anchors: createForm.anchors,
    })
    ElMessage.success(t('webElement.msg.created'))
    createVisible.value = false
    await load()
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('webElement.msg.saveFailed')))
  } finally {
    saving.value = false
  }
}

const anchorsVisible = ref(false)
const anchorTarget = ref<WebElementLedgerRow | null>(null)
const anchorsDraft = ref<WebElementAnchor[]>([])
// Rename door : the name in this dialog header is the
// editable truth — script references address elements by name, so fixing a
// mis-named row happens here instead of re-creating the element.
const renameDraft = ref('')
const renaming = ref(false)
const renameDirty = computed(() => {
  const target = anchorTarget.value
  const next = renameDraft.value.trim()
  return !!target && next.length > 0 && next !== target.name
})
function openAnchors(el: WebElementLedgerRow) {
  anchorTarget.value = el
  anchorsDraft.value = el.anchors.map((a) => ({ ...a }))
  // Page-folded keys may already be a full address; prefill then, otherwise
  // leave the field for the operator to fill (the door names the fix either way).
  locatePageUrl.value = /^https?:\/\//i.test(el.pageKey ?? '') ? el.pageKey : ''
  locateElementId.value = el.id
  locateRuns.value = []
  locateRunPick.value = null
  void loadLocateRuns(el.id)
  renameDraft.value = el.name
  anchorsVisible.value = true
  void loadHealRecent(1)
  void loadReferencingCases(1)
}

// ---------- Referencing-case read (MCP tail package 1): bounded page over
// the anchor ledger, the drawer stores no counters of its own ----------
const refs = reactive<{
  rows: ReferencingCaseRow[]
  total: number
  page: number
  pageSize: number
  failed: boolean
}>({ rows: [], total: 0, page: 1, pageSize: 10, failed: false })
async function loadReferencingCases(page: number) {
  const target = anchorTarget.value
  if (!target) return
  try {
    const data = await webElementReferencingCasesByElement(target.id, page, refs.pageSize)
    refs.rows = data.items
    refs.total = data.total
    refs.page = data.page
    refs.failed = false
  } catch {
    // Read failure never blocks anchor editing: honest empty state with a
    // retry path (R63), never a fake "no references" answer.
    refs.rows = []
    refs.total = 0
    refs.failed = true
  }
}

const healRecent = reactive<{
  rows: StepHealEvidenceRow[]
  total: number
  page: number
  pageSize: number
  failed: boolean
}>({ rows: [], total: 0, page: 1, pageSize: 10, failed: false })
async function loadHealRecent(page: number) {
  const target = anchorTarget.value
  if (!target) return
  try {
    const data = await webElementHealEvidenceByElement(target.id, page, healRecent.pageSize)
    healRecent.rows = data.items
    healRecent.total = data.total
    healRecent.page = data.page
    healRecent.failed = false
  } catch {
    healRecent.rows = []
    healRecent.total = 0
    healRecent.failed = true
  }
}
function fmtHealTime(v?: string | null): string {
  return v ? v.replace('T', ' ').slice(0, 19) : '-'
}
// Shape guard (R group R1): the anchors dialog picks its width tier by content
// density. With both bounded sections empty the 1080 tier renders a flat wide
// strip (measured aspect 2.69 > 1.8), so the sparse face drops to the 720 tier
// (≈1.80, back in range) while the dense face keeps the large tier and pins a
// floor height instead of leaving dead width. Tiers stay theme-single-source.
const anchorsSparse = computed(() => refs.rows.length === 0 && healRecent.rows.length === 0)
async function submitAnchors() {
  const target = anchorTarget.value
  if (!target) return
  saving.value = true
  try {
    await webElementUpdateAnchors(target.id, anchorsDraft.value, target.revision)
    ElMessage.success(t('webElement.msg.anchorsSaved'))
    anchorsVisible.value = false
    await load()
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('webElement.msg.saveFailed')))
  } finally {
    saving.value = false
  }
}

async function submitRename() {
  const target = anchorTarget.value
  const next = renameDraft.value.trim()
  if (!target) return
  if (!next) {
    ElMessage.warning(t('webElement.msg.renameBlank'))
    return
  }
  renaming.value = true
  try {
    const updated = await webElementRename(target.id, next, target.revision)
    anchorTarget.value = updated
    renameDraft.value = updated.name
    ElMessage.success(t('webElement.msg.renamed'))
    await load()
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('webElement.msg.saveFailed')))
  } finally {
    renaming.value = false
  }
}

async function moveState(el: WebElementLedgerRow, targetState: number) {
  try {
    await webElementChangeState(el.id, targetState, el.revision)
    ElMessage.success(t('webElement.msg.stateMoved', { name: el.name }))
    await load()
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('webElement.msg.stateFailed')))
  }
}

async function retire(el: WebElementLedgerRow) {
  try {
    await ElMessageBox.confirm(
      t('webElement.retireConfirm', { name: el.name }),
      t('webElement.action.retire'),
      { type: 'warning' },
    )
  } catch {
    return
  }
  await moveState(el, 3)
}

// segment c3 (R62): one cursor channel for the survey tail — the shared
// useTestRunTail base driven in asynchronous mode through the admin read
// door. Dispatch opens the tail window itself; the terminal frame collapses
// it and the ledger silently re-reads (no manual-refresh instruction).
// segment d adds the sliding-window doors: memory tail-cap trim (hot key
// element.survey.tail-cap) + heartbeat/interrupted signals for the drawer.
void loadTailWindowConfig()
const surveyTailBase = useTestRunTail(
  (runToken, cursor) => fetchSurveyProcessEvents(Number(runToken), cursor),
  {
    terminal: isSurveyTerminalRow, emptyGracePolls: 600, maxPolls: 2400, closeOnTerminal: true,
    terminalDwellMs: () => tailTerminalDwellMs.value,
    cap: () => surveyTailCap.value,
    heartbeatMs: () => tailHeartbeatSeconds.value * 1000,
  },
)
const {
  events: surveyTailEvents, running: surveyTailRunning,
  drawerOpen: surveyTailOpen, stalled: surveyTailStalled, interrupted: surveyTailInterrupted,
  openRun, beginPending, cancelPending,
} = surveyTailBase
const surveyVisible = ref(false)
const surveying = ref(false)
/** One editable name/value row (headers and form fields share the shape). */
interface SurveyKvRow { name: string; value: string }
const surveyForm = reactive({
  /** One page address = one verb: a URL cannot answer GET and POST as the
   *  same request, so the menu is single-select and the dispatch opens one
   *  session for exactly this verb. */
  method: 'GET' as string,
  startUrl: '',
  headers: [] as SurveyKvRow[],
  bodyMode: 'json' as 'json' | 'form',
  bodyJson: '',
  formFields: [] as SurveyKvRow[],
  loginStateName: null as string | null,
  confirmProductionWrite: false,
})
/** Login-state rows of the current project; the menu shows the ledger names
 *  (the handle the survey binds), never a raw secret. */
const surveyLoginStates = ref<LoginStateRow[]>([])
/** Body controls only matter for verbs that carry one (GET/DELETE lead with
 *  path and query, so an empty body group would be dead UI for them). */
const surveyBodyAllowed = computed(() => surveyForm.method === 'POST'
  || surveyForm.method === 'PUT' || surveyForm.method === 'PATCH')
const surveyWriteMethod = computed(() => isSurveyWriteMethod(surveyForm.method))

function addHeaderRow() { surveyForm.headers.push({ name: '', value: '' }) }
function removeHeaderRow(index: number) { surveyForm.headers.splice(index, 1) }
function addFormRow() { surveyForm.formFields.push({ name: '', value: '' }) }
function removeFormRow(index: number) { surveyForm.formFields.splice(index, 1) }

/** Collapse editable rows into a name→value map; blank names are dropped, and
 *  a repeated name is refused here because the server would keep only one of
 *  them (two rows for one header is always a typo, never intent). */
function surveyRowsToMap(rows: SurveyKvRow[], kind: 'header' | 'field'): Record<string, string> | null {
  const out: Record<string, string> = {}
  const seen = new Set<string>()
  for (const row of rows) {
    const name = row.name.trim()
    if (!name) continue
    const key = name.toLowerCase()
    if (seen.has(key)) {
      ElMessage.warning(kind === 'header'
        ? t('webElement.survey.duplicateHeader', { name })
        : t('webElement.survey.duplicateField', { name }))
      return null
    }
    seen.add(key)
    out[name] = row.value
  }
  return out
}

function resetSurveyForm() {
  surveyForm.method = 'GET'
  surveyForm.startUrl = ''
  surveyForm.headers = []
  surveyForm.bodyMode = 'json'
  surveyForm.bodyJson = ''
  surveyForm.formFields = []
  surveyForm.loginStateName = null
  surveyForm.confirmProductionWrite = false
}

function openSurvey() {
  resetSurveyForm()
  // A fresh dialog starts clean: no console from a previous open, and the
  // project's test history is loaded so the revisit door is available even
  // before this session runs anything.
  tryOpen.value = false
  tryTestedSignature.value = ''
  tryMethods.value = []
  tryRunPick.value = null
  void loadTryRuns()
  surveyVisible.value = true
  void loadSurveyLoginStates()
}

async function loadSurveyLoginStates() {
  const pid = projectId.value
  if (!pid) { surveyLoginStates.value = []; return }
  try {
    surveyLoginStates.value = await listSessionStates(pid, true)
  } catch {
    surveyLoginStates.value = []
  }
}

/** Payload the survey form produces; both the test door and the dispatch door
 *  consume this one reading, so they can never judge the same form differently
 *  (R40: one validation source, no second copy in the test button). */
interface SurveyPayload {
  projectId: number
  startUrl: string
  method: string
  headers?: Record<string, string>
  bodyJson?: string
  formFields?: Record<string, string>
  authMode: 'none' | 'login-state'
  loginStateName: string | null
  confirmProductionWrite?: boolean
}

/**
 * Validate the form in place (R63: name the field, then the next action) and
 * return the payload. Null means the form refused and the caller stops.
 */
function readSurveyPayload(): SurveyPayload | null {
  const pid = projectId.value
  if (!pid) return null
  const url = surveyForm.startUrl.trim()
  if (!url) {
    ElMessage.warning(t('webElement.survey.emptyUrl'))
    return null
  }
  const headers = surveyRowsToMap(surveyForm.headers, 'header')
  if (headers === null) return null
  // Single verb by design: a page address answers one request shape, so the
  // menu cannot tick GET and POST at once.
  const method = surveyForm.method
  if (!(SURVEY_METHODS as readonly string[]).includes(method)) {
    ElMessage.warning(t('webElement.survey.methodRequired'))
    return null
  }
  let bodyJson: string | undefined
  let formFields: Record<string, string> | undefined
  if (surveyBodyAllowed.value) {
    if (surveyForm.bodyMode === 'json') {
      const raw = surveyForm.bodyJson.trim()
      if (raw) {
        try {
          JSON.parse(raw)
        } catch (err) {
          ElMessage.warning(t('webElement.survey.invalidJson', {
            reason: err instanceof Error ? err.message : String(err),
          }))
          return null
        }
        bodyJson = raw
      }
    } else {
      const fields = surveyRowsToMap(surveyForm.formFields, 'field')
      if (fields === null) return null
      if (Object.keys(fields).length > 0) formFields = fields
    }
  }
  return {
    projectId: pid,
    startUrl: url,
    method,
    headers: Object.keys(headers).length > 0 ? headers : undefined,
    bodyJson,
    formFields,
    authMode: surveyForm.loginStateName ? 'login-state' : 'none',
    loginStateName: surveyForm.loginStateName,
    confirmProductionWrite: surveyForm.confirmProductionWrite || undefined,
  }
}

async function submitSurvey() {
  if (!projectId.value) return
  const payload = readSurveyPayload()
  if (!payload) return
  surveying.value = true
  // r4 fix (R62): open the tail window BEFORE the dispatch round trip.
  // The r4 red measured the first server frame at 3378ms — every millisecond
  // of that was user-visible nothing, because the drawer and the badge were
  // gated on the POST ack. Pending mode shows the badge plus the drawer's
  // honest waiting frame instantly (first-frame degrade text past the
  // budget); the acknowledged session id continues the same cursor stream.
  beginPending()
  surveyVisible.value = false
  try {
    const ack = await webElementSurvey(payload)
    probeSessionId.value = ack.sessionId
    ElMessage.success(t('webElement.survey.dispatched', { id: ack.sessionId }))
    void openRun({ runToken: String(ack.sessionId) }).then(() => load())
  } catch (err) {
    cancelPending()
    ElMessage.error(bizErrorMsg(err, t('webElement.msg.saveFailed')))
  } finally {
    surveying.value = false
  }
}

// ---------------------------------------------------------------------------
// Pre-dispatch test console (survey dialog): one real exchange per ticked verb
// on the test face's own process window. The dialog follows it in place, so a
// wrong address, header or login state is caught before a survey is dispatched.
// Same tail base as every other window (R40): no second poller, no second
// renderer; the memory cap, heartbeat and first-frame budget ride the shared
// hot keys, and the terminal frame settles the follow.
// ---------------------------------------------------------------------------
const TRY_RETENTION_PARAM = 'ai.stream.event-retention-days'
const surveyTryBase = useTestRunTail(
  (runToken, cursor) => (projectId.value
    ? fetchSurveyTryProcessEvents(runToken, projectId.value, cursor)
    : Promise.resolve([])),
  {
    // This face always writes a terminal frame (success or failure), so the
    // window settles on the end mark rather than on an error row: the verdict
    // sentence of the run stays the last thing the operator reads.
    terminal: (row) => row.level === 'terminal',
    emptyGracePolls: 120,
    maxPolls: 1200,
    cap: () => surveyTailCap.value,
    heartbeatMs: () => tailHeartbeatSeconds.value * 1000,
  },
)
const {
  events: tryEvents, running: tryRunning, drawerOpen: tryOpen,
  stalled: tryStalled, interrupted: tryInterrupted, expired: tryExpired,
  beginPending: tryBeginPending, cancelPending: tryCancelPending,
  openRun: tryOpenRun, readSnapshot: tryReadSnapshot,
  noteReplayExpiry: tryNoteReplayExpiry,
} = surveyTryBase

// Locate test door of one element. Dispatch opens the run's own process window
// before the round trip (R62); once the stream seals, the per-anchor report is
// read from the run record and shown as a result card with the fix sentence of
// every miss (R63). Wording stays single-source: frames for the stream, the
// locale track for the card labels and reason sentences.
const locateTailBase = useTestRunTail(
  (runToken, cursor) => fetchLocateProcessEvents(locateElementId.value ?? 0, runToken, cursor),
  {
    terminal: isLocateEndRow, emptyGracePolls: 600, maxPolls: 2400, closeOnTerminal: true,
    terminalDwellMs: () => tailTerminalDwellMs.value,
    cap: () => surveyTailCap.value,
    heartbeatMs: () => tailHeartbeatSeconds.value * 1000,
  },
)
const tryDoors = computed(() => (projectId.value ? surveyTryTrailDoors(projectId.value) : undefined))
const tryLoading = ref(false)
/** One busy flag for the button: request in flight or the run still following. */
const tryBusy = computed(() => tryLoading.value || tryRunning.value)
/** Methods the last test sent (menu order), shown in the console header. */
const tryMethods = ref<string[]>([])
const tryMethodsLabel = computed(() => (tryMethods.value.length === 0
  ? '' : t('webElement.survey.tryMethods', { list: tryMethods.value.join(' / ') })))
/** Recent test runs of this project (revisit list, newest first). */
const tryRuns = ref<AiTaskRunRow[]>([])
const tryRunPick = ref<string | null>(null)
/** Form snapshot the last test was started with; a changed form shows the
 *  "params changed" tag so the console is never mistaken for the new values. */
const tryTestedSignature = ref('')
const tryDirty = computed(() => Boolean(tryOpen.value)
  && tryTestedSignature.value !== '' && surveyFormSignature() !== tryTestedSignature.value)

/** Raw form fingerprint (no validation side effects, safe on every keystroke). */
function surveyFormSignature(): string {
  return JSON.stringify({
    method: surveyForm.method,
    startUrl: surveyForm.startUrl.trim(),
    headers: surveyForm.headers.map((h) => [h.name.trim(), h.value]),
    bodyMode: surveyForm.bodyMode,
    bodyJson: surveyForm.bodyJson,
    formFields: surveyForm.formFields.map((f) => [f.name.trim(), f.value]),
    loginStateName: surveyForm.loginStateName,
    confirmProductionWrite: surveyForm.confirmProductionWrite,
  })
}

/** One run-list label: clock time plus the frame count of that run. Single
 *  source for every revisit list on this page (test console and locate card). */
function runRowLabel(run: AiTaskRunRow, framesKey: string): string {
  const stamp = run.lastAt ?? ''
  const cut = stamp.indexOf('T')
  const clock = cut >= 0 ? stamp.slice(cut + 1, cut + 9) : stamp
  return `${clock} · ${t(framesKey, { n: run.eventCount })}`
}
function tryRunLabel(run: AiTaskRunRow): string {
  return runRowLabel(run, 'webElement.survey.tryRunFrames')
}
function locateRunLabel(run: AiTaskRunRow): string {
  return runRowLabel(run, 'webElement.locate.runFrames')
}

async function loadTryRuns() {
  const pid = projectId.value
  if (!pid) { tryRuns.value = []; return }
  try {
    tryRuns.value = await listSurveyTryRuns(pid, 20)
  } catch {
    tryRuns.value = []
  }
}

/** Past locate runs of the element being edited (revisit list, newest first). */
async function loadLocateRuns(elementId: number) {
  try {
    locateRuns.value = await listLocateRuns(elementId, 20)
  } catch {
    locateRuns.value = []
  }
}

/** Replay a sealed locate run into the same window (R67 revisit entry): a
 *  replay is not a live follow, so the buffer is filled once and no poller
 *  stays armed. The per-anchor card belongs to the run just dispatched, so a
 *  replay clears it rather than showing another run's rows. */
async function replayLocateRun(runToken: string | null) {
  if (!runToken || locateTailRunning.value) return
  const run = locateRuns.value.find((row) => row.runToken === runToken)
  locateRunPick.value = runToken
  locateRun.value = null
  locateReport.value = null
  locateNoReport.value = false
  locateTailOpen.value = true
  await readLocateSnapshot(runToken)
  noteLocateReplayExpiry(run?.eventCount)
}

async function testSurvey() {
  if (!projectId.value) return
  const payload = readSurveyPayload()
  if (!payload) return
  tryTestedSignature.value = surveyFormSignature()
  tryMethods.value = [payload.method]
  tryRunPick.value = null
  tryLoading.value = true
  // Open the console before the round trip: the waiting frame is on screen
  // instantly and the first server frame continues the same cursor stream.
  tryBeginPending()
  try {
    const ack = await tryWebElementSurvey(payload)
    void tryOpenRun({ runToken: ack.runToken }).then(() => loadTryRuns())
  } catch (err) {
    tryCancelPending()
    ElMessage.error(bizErrorMsg(err, t('webElement.survey.tryFailed')))
  } finally {
    tryLoading.value = false
  }
}

/** Replay a finished test run into the same console (R67 revisit entry). */
async function replayTryRun(runToken: string | null) {
  if (!runToken || tryRunning.value) return
  const pid = projectId.value
  if (!pid) return
  const run = tryRuns.value.find((row) => row.runToken === runToken)
  tryMethods.value = []
  tryTestedSignature.value = ''
  tryRunPick.value = runToken
  // A replay is not a live follow: open the window statically, then fill the
  // buffer once (readSnapshot). No poller stays armed for a sealed run.
  tryOpen.value = true
  await tryReadSnapshot(runToken)
  tryNoteReplayExpiry(run?.eventCount)
}

/** Open the console on the newest finished test without re-running anything. */
function openTryHistory() {
  const newest = tryRuns.value[0]
  if (newest) void replayTryRun(newest.runToken)
}

// Locate tail bindings: the merge with the pre-dispatch console kept both tail
// bases and this block lost its opening header, which broke the whole module.
const LOCATE_RETENTION_PARAM = 'ai.stream.event-retention-days'
const {
  events: locateTailEvents, running: locateTailRunning, drawerOpen: locateTailOpen,
  stalled: locateTailStalled, interrupted: locateTailInterrupted, expired: locateTailExpired,
  openRun: openLocateTail, beginPending: beginLocatePending, cancelPending: cancelLocatePending,
  readSnapshot: readLocateSnapshot, noteReplayExpiry: noteLocateReplayExpiry,
} = locateTailBase
/** Past locate runs of the element being edited (revisit list, newest first). */
const locateRuns = ref<AiTaskRunRow[]>([])
const locateRunPick = ref<string | null>(null)
const locating = ref(false)
const locateElementId = ref<number | null>(null)
const locatePageUrl = ref('')
const locateRun = ref<WebElementLocateRun | null>(null)
const locateReport = ref<LocateReport | null>(null)
const locateNoReport = ref(false)
/** Executor reason codes the card knows how to phrase; anything else keeps the
 *  raw code visible through the generic sentence (never a blank line). */
const LOCATE_REASONS = ['anchor_not_found', 'anchor_selector_error', 'anchor_rel_not_tried']
const locateCard = computed(() => {
  const run = locateRun.value
  const report = locateReport.value
  if (!run || !report || report.rows.length === 0) return null
  return {
    pageUrl: run.pageUrl,
    tried: report.rows.length,
    hits: report.rows.filter((row) => row.hit).length,
    dropped: report.dropped,
    rows: report.rows,
  }
})
function locateGuidance(row: LocateAnchorRow): string {
  if (row.hit) return t('webElement.locate.reason.hit', { n: row.candidates })
  if (!row.reason) return t('webElement.locate.reason.anchor_not_found')
  return LOCATE_REASONS.includes(row.reason)
    ? t(`webElement.locate.reason.${row.reason}`)
    : t('webElement.locate.reason.unknown', { code: row.reason })
}
/** Dispatch one real locate test with the rows currently in the editor. */
async function runLocateTest() {
  const target = anchorTarget.value
  if (!target) return
  const pageUrl = locatePageUrl.value.trim()
  if (!/^https?:\/\//i.test(pageUrl)) {
    ElMessage.warning(t('webElement.locate.badUrl', {
      url: pageUrl || t('webElement.locate.emptyUrl'),
    }))
    return
  }
  const anchors = anchorsDraft.value.map((a) => ({
    type: a.type, value: a.value, strength: a.strength, note: a.note,
  }))
  if (anchors.length === 0 || anchors.some((a) => !a.type || !a.value.trim())) {
    ElMessage.warning(t('webElement.locate.anchorIncomplete'))
    return
  }
  locating.value = true
  locateElementId.value = target.id
  locateRun.value = null
  locateReport.value = null
  locateNoReport.value = false
  // Same posture as the survey door: the window opens before the POST, so the
  // kickoff is on screen from the first millisecond. The dialog stays open: the
  // per-anchor card is rendered inside it and closing would hide the result.
  beginLocatePending()
  try {
    const ack = await testWebElementLocate({ elementId: target.id, pageUrl, anchors })
    locateRun.value = ack
    ElMessage.success(t('webElement.locate.dispatched', { n: ack.anchorsTried }))
    void openLocateTail({ runToken: ack.runToken })
      .then(() => readLocateReport(ack, locateTailEvents.value))
      .then(() => loadLocateRuns(target.id))
      .catch(() => { locateNoReport.value = true })
  } catch (err) {
    cancelLocatePending()
    ElMessage.error(bizErrorMsg(err, t('webElement.locate.failed')))
  } finally {
    locating.value = false
  }
}
// Replay the per-anchor report once the stream seals: the run record carries
// the executor's ordered rows (hit / candidates / elapsed / reason code). The
// read is awaited after the follow settles because the shared tail base appends
// frames to its buffer in place (a watcher over that buffer never fires), and
// the record can land a beat after the sealed frame, so the read is bounded
// rather than single-shot.
const LOCATE_READ_ATTEMPTS = 3
const LOCATE_READ_RETRY_MS = 800
function sleepLocate(ms: number): Promise<void> {
  return new Promise((done) => setTimeout(done, ms))
}
async function readLocateReport(run: WebElementLocateRun, frames: Array<{ level: string }>): Promise<void> {
  if (locateSettleState(frames) !== 'sealed') {
    // An error frame carries its own reason on the stream; a follow that never
    // sealed leaves the honest pointer instead of a fabricated card.
    locateNoReport.value = true
    return
  }
  for (let attempt = 0; attempt < LOCATE_READ_ATTEMPTS; attempt++) {
    try {
      const task = await getExecTask(run.execTaskId)
      const report = parseLocateReport(task)
      if (report.rows.length > 0) {
        locateReport.value = report
        locateNoReport.value = false
        return
      }
    } catch {
      // Unreadable record: the pointer below names the retry, never a blank.
    }
    if (attempt < LOCATE_READ_ATTEMPTS - 1) await sleepLocate(LOCATE_READ_RETRY_MS)
  }
  locateNoReport.value = true
}

// Try-one door: sends the request this survey session froze at dispatch time
// once. The frames land on the same survey tail the collection writes, so the
// result card and the tail drawer read one channel (no second poller).
const probeSessionId = ref<number | null>(null)
const probing = ref(false)
const probeVisible = ref(false)
const probeResult = ref<WebElementSurveyProbeResult | null>(null)
const probeFailed = computed(() => {
  const r = probeResult.value
  return r !== null && (r.statusCode < 200 || r.statusCode >= 300)
})
/** Guidance sentence the result card shows: the locale track keyed by the
 *  server's stable guidance key, falling back to the server sentence when the
 *  key is unknown to this build (never a blank line). */
const probeGuidanceSuffix = computed(() => {
  const key = probeResult.value?.guidanceKey ?? ''
  const cut = key.lastIndexOf('.')
  return cut >= 0 ? key.slice(cut + 1) : ''
})
const probeGuidance = computed(() => {
  const suffix = probeGuidanceSuffix.value
  const r = probeResult.value
  if (!suffix || !r) return ''
  const key = `webElement.survey.guidance.${suffix}`
  const text = t(key, { code: r.statusCode, method: r.method, url: r.url })
  return text === key ? r.guidance : text
})
/** Expired or refused answers are fixed in the login-state ledger, so the card
 *  gives the one-click way there. */
const probeGuidanceTarget = computed(() =>
  ['auth_expired', 'refused'].includes(probeGuidanceSuffix.value) ? 'ledger' : '')
function goLoginLedger() {
  void router.push('/login-states')
}
watch(surveyRunFromUrl, (v) => {
  if (v !== null && v > 0) probeSessionId.value = v
}, { immediate: true })
async function runProbe() {
  const id = probeSessionId.value
  if (!id || probing.value) return
  probing.value = true
  try {
    const answer = await probeWebElementSurvey(id)
    probeResult.value = answer
    probeVisible.value = true
    void openRun({ runToken: String(answer.sessionId) })
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('webElement.survey.probeNoSession')))
  } finally {
    probing.value = false
  }
}

/** Single-flight conversion of the failed try into a pending case draft: the
 *  card is a proposal, the draft still waits for the one-click confirmation on
 *  the draft side before any case is written. */
const probeDrafting = ref(false)
async function toCaseDraftFromProbe() {
  const id = probeSessionId.value
  const result = probeResult.value
  if (!id || !result || probeDrafting.value) return
  probeDrafting.value = true
  try {
    await toCaseDraftFromSurveyProbe(id, result.statusCode)
    ElMessage.success(t('webElement.survey.probeToDraftOk'))
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('webElement.survey.probeToDraftFailed')))
  } finally {
    probeDrafting.value = false
  }
}

type CensusKind = 'ledger' | 'script'
const censusPosting = ref<CensusKind | null>(null)
const censusVisible = ref(false)
const censusKind = ref<CensusKind>('ledger')
const censusResult = ref<CensusPostingResult | null>(null)
/** One synchronous counting round: the door answers the idempotency account,
 *  the page shows it verbatim — nothing is rewritten here, cards await the
 *  draft-card human gate like every other write path. */
async function runCensusPosting(kind: CensusKind) {
  if (!projectId.value || censusPosting.value) return
  censusPosting.value = kind
  try {
    const result = kind === 'ledger'
      ? await webElementCensusLedgerDrafts(projectId.value)
      : await webElementCensusScriptRefDrafts(projectId.value)
    censusKind.value = kind
    censusResult.value = result
    censusVisible.value = true
  } catch (err) {
    ElMessage.error(bizErrorMsg(err, t('webElement.census.failed')))
  } finally {
    censusPosting.value = null
  }
}

/** Unfiltered candidate count of one folded page (batch line must not shrink
 *  under the current state filter — the approve set is the whole page). */
function pendingCandidatesOf(pageKey: string): number {
  const group = groups.value.find((g) => g.pageKey === pageKey)
  return group ? group.elements.filter((el) => el.state === 0).length : 0
}

/** Per-row ledger for the approve fan-out (R40 single source with the
 *  case-detail baseline face — one cursor, no page-local counters). */
const approveProgress = useBatchProgress()
/** The badge belongs to the page group that started the batch (control scope
 *  equals effect scope, R25); the cursor itself is shared. */
const approveLedgerPage = ref<string | null>(null)
const approveFailedRows = computed(() =>
  Object.entries(approveProgress.failures.value).map(([id, reason]) => ({
    id: Number(id),
    name: ledgerElementName(Number(id)),
    reason,
  })),
)
function ledgerElementName(elId: number): string {
  for (const g of groups.value) {
    const hit = g.elements.find((el) => el.id === elId)
    if (hit) return hit.name
  }
  return `#${elId}`
}
/** One-click approve for the whole page: each row rides the existing CAS
 *  state door (server-side transition table + element-ledger audit event per
 *  row) — no second write path; failed rows keep a named reason plus a retry
 *  door in the ledger, never swallowed counts. */
async function approveAll(pageKey: string) {
  if (approveProgress.running.value) return
  const group = groups.value.find((g) => g.pageKey === pageKey)
  const targets = group ? group.elements.filter((el) => el.state === 0) : []
  if (targets.length === 0) {
    ElMessage.info(t('webElement.survey.batchNothing'))
    return
  }
  approveLedgerPage.value = pageKey
  approveProgress.begin(targets.length)
  for (const el of targets) {
    try {
      await webElementChangeState(el.id, 1, el.revision)
      approveProgress.succeed(el.id)
    } catch (err) {
      approveProgress.fail(el.id, bizErrorMsg(err, t('webElement.survey.approveRowFailed')))
    }
  }
  try {
    await load()
  } catch {
    // reload failure keeps the per-row ledger already visible on screen
  }
  const fail = approveProgress.failureCount.value
  const ok = approveProgress.total.value - fail
  ElMessage[fail > 0 ? 'warning' : 'success'](
    fail > 0
      ? t('webElement.survey.batchPartial', { ok, fail })
      : t('webElement.survey.batchDone', { ok }),
  )
}
/** Retry one failed candidate through the same state door. The ledger entry
 *  clears only on success, so a still-failing row keeps its named reason. */
async function retryApproveRow(elId: number) {
  approveProgress.retryStart(elId)
  let revision = -1
  for (const g of groups.value) {
    const hit = g.elements.find((el) => el.id === elId)
    if (hit) {
      revision = hit.revision
      break
    }
  }
  try {
    await webElementChangeState(elId, 1, revision)
    approveProgress.succeed(elId)
  } catch (err) {
    approveProgress.fail(elId, bizErrorMsg(err, t('webElement.survey.approveRowFailed')))
  }
  try {
    await load()
  } catch {
    // the ledger stays authoritative even when the list reload fails
  }
}

void WEB_ELEMENT_STATES
</script>

<style scoped>
.web-element-ledger-page .usage-alert {
  margin-bottom: 12px;
}
.probe-grid {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.probe-row {
  display: flex;
  gap: 12px;
  align-items: baseline;
}
.probe-label {
  flex: 0 0 96px;
  color: var(--el-text-color-secondary);
}
.probe-row code {
  word-break: break-all;
}
.probe-hint {
  margin-top: 12px;
}
.probe-guidance {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-top: 12px;
  line-height: 1.6;
  word-break: break-word;
}
.survey-grid {
  display: grid;
  grid-template-columns: 140px minmax(0, 1fr);
  gap: 12px;
  align-items: start;
}
.survey-form :deep(.el-form-item) {
  margin-bottom: 14px;
}
.survey-kv-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.4fr) 64px;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}
.survey-auth-select {
  width: 100%;
}
/* Survey dialog: the form keeps its own scroll area and the test console stays
   pinned at the bottom, so the dialog never grows past the viewport and the
   process frames remain visible while the operator edits the request (R65/R81:
   no nested phantom scrollbar — the form only scrolls once its own content
   really exceeds the remaining height). */
:deep(.survey-dialog .el-dialog__body) {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: calc(100vh - 200px);
  overflow: hidden;
}
:deep(.survey-dialog .survey-form) {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  padding-right: 4px;
}
.survey-try-console {
  flex: 0 0 auto;
  border-top: 1px dashed var(--el-border-color-lighter);
  padding-top: 10px;
}
.survey-try-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 28px;
  margin-bottom: 6px;
}
.survey-try-meta-title {
  font-size: 13px;
  font-weight: 600;
}
.survey-try-methods {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}
.survey-try-spacer {
  flex: 1;
}
.survey-try-history {
  width: 190px;
}
.pages-table {
  margin-top: 4px;
}
.elements-table {
  margin: 0 12px;
}
.candidate-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 4px 12px 0;
  font-size: 13px;
}
.candidate-head-text {
  color: var(--el-text-color-secondary);
}
.candidate-head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.approve-failures {
  margin: 0 12px 6px;
  padding: 6px 10px;
  border: 1px solid var(--el-color-danger-light-7);
  border-radius: 6px;
  background: var(--el-color-danger-light-9);
}
.approve-failure-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  line-height: 1.9;
}
.approve-failure-name {
  font-weight: 600;
}
.approve-failure-reason {
  flex: 1;
  color: var(--el-text-color-secondary);
}
.empty-box {
  padding: 24px 0;
}
.create-form .form-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.anchors-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 8px 0 12px;
  font-weight: 600;
}
.anchors-rename-input {
  max-width: 320px;
  font-weight: 400;
}
/* Dense face floor (R1): header+body+footer at this floor clears ~640px, so
   the 1080 width lands at aspect ≈1.7 inside the 1.2–1.8 target band. The
   sparse face must NOT take the floor (R3: short content never stretches into
   dead space) — that is why the gate rides the same anchorsSparse switch. */
.anchors-body.is-dense {
  min-height: 480px;
}
.refs-list {
  margin-bottom: 8px;

  .refs-list-title {
    font-size: 13px;
    font-weight: 600;
    margin-bottom: 6px;
  }

  .refs-list-empty {
    font-size: 12px;
    color: var(--el-text-color-secondary);
    padding: 6px 0;
  }
}
.heal-recent {
  margin-top: 12px;

  .heal-recent-title {
    font-size: 13px;
    font-weight: 600;
    margin-bottom: 6px;
  }

  .heal-recent-empty {
    font-size: 12px;
    color: var(--el-text-color-secondary);
    padding: 6px 0;
  }

  .heal-anchor-cell {
    font-family: var(--tp-font-mono, monospace);
    word-break: break-all;
  }
}
.ledger-board {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 12px;
}
.ledger-board-card {
  flex: 1 1 280px;
  max-width: 420px;
}
.board-card-title {
  font-size: 13px;
  font-weight: 600;
}
.board-list-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 6px;
}
.board-list-label {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.board-empty {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.board-metrics {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
}
.board-trial-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.board-trial-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
}
.board-hint {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.survey-label-help {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.survey-label-help__icon {
  color: var(--el-text-color-secondary);
  cursor: help;
}
.locate-history {
  margin: 8px 0;
}

.ledger-locate-tail {
  margin-top: 16px;
}
/* Locate test panel inside the element editor: page address plus one hint
   line (R63: the hint names where to fix, never a bare field). */
.locate-panel {
  margin-top: 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.locate-panel-label {
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.locate-panel-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}
/* Result card: one row per anchor, guidance wraps instead of forcing a
   horizontal scrollbar (R81/R65). */
.locate-card {
  margin-top: 16px;
  padding: 12px 16px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  background: var(--el-bg-color);
}
.locate-card-warn {
  color: var(--el-color-warning);
}
.locate-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}
.locate-card-url {
  min-width: 0;
  overflow-wrap: anywhere;
}
.locate-card-hint {
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.locate-rows {
  margin-top: 8px;
  display: flex;
  flex-direction: column;
}
.locate-row {
  display: grid;
  grid-template-columns: 32px minmax(0, 1.2fr) 72px 96px minmax(0, 2fr);
  align-items: start;
  gap: 12px;
  padding: 8px 0;
  border-top: 1px solid var(--el-border-color-lighter);
  font-size: 13px;
}
.locate-row > * {
  min-width: 0;
}
.locate-row-index {
  color: var(--el-text-color-secondary);
}
.locate-row-anchor {
  overflow-wrap: anywhere;
  font-family: var(--el-font-family-mono, monospace);
}
.locate-row-elapsed {
  color: var(--el-text-color-secondary);
}
.locate-row-guidance {
  color: var(--el-text-color-regular);
  overflow-wrap: anywhere;
  line-height: 1.5;
}
</style>
