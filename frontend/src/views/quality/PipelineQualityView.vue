<!--
  tp-column-config-exempt: this surface is a fixed tile grid of the ten AI
  pipeline quality accounts (the set is an enumerable contract of the producing
  services, not a growing ledger), so column settings would hide mandatory
  disclosure rows; same posture as the golden-pack page, registered in the
  chain carrier.
-->
<!--
  tp-scale-exempt: the worst-scale layout question does not open a new shape
  on this surface because every repeating shape here is bounded at the source:
  the account grid is the fixed ten producing ledgers (enumerable contract,
  never grows), the trend table is clamped server-side to 1..24 monthly
  buckets, and the alert strip is two fixed rows (extraction fidelity against
  its existing retention floor, judge calibration against the published
  qualification flag). The worst-scale E2E case still runs against this page to
  pin those clamps, so this note records why a bigger fixture cannot change
  the layout rather than skipping the check.
-->
<!--
  AI pipeline quality overview (read-only).
  - One screen answers "is what the AI produced trustworthy, and what did it
    cost": fidelity of document extraction, element anchor coverage, grounding
    injection in chat, judge agreement, golden-route pass rate, mutation kill
    rate plus the cost / calls / latency accounts of the billing month.
  - Every number is re-read live from its producing ledger by the quality
    door; this page stores nothing and judges nothing by itself.
  - Scope follows the global header project (useProjectPageContext, R30);
    the whole-platform scope is offered only to system administrators and is
    honestly disabled for everyone else (R25).
  - Worst-case size form (S family): the account set is bounded at ten tiles
    by the producing-service contract, so no pagination is needed; each tile
    discloses numerator / denominator / sample size and source ledger instead
    of a bare ratio, and a 0 / 0 tile says "no sample" instead of a bare zero.
  - Trend and alerts sit under the tiles: a month table with inline bars for
    the latest six months (shape aid only, no new chart dependency) plus
    alert rows judged against the existing floor keys; the verdict machine
    words OK / BREACH / NO_DATA are mapped through the language files. The
    trend window follows the latest months and is independent from the
    billing-month picker above.
  - Page state (scope / month) lives in the URL query so reload, back and
    share restore the same view (F group).
-->
<template>
  <div class="page-root" data-test="quality-pipeline-page">
    <div class="page-card">
      <div class="filter-bar">
        <el-radio-group v-model="scope" size="default" data-test="quality-scope-switch">
          <el-radio-button value="project" data-test="quality-scope-project">
            {{ t('quality.scopeProject') }}
          </el-radio-button>
          <el-tooltip
            :content="t('quality.scopePlatformLocked')"
            placement="bottom"
            :disabled="auth.isAdmin"
          >
            <span>
              <el-radio-button value="platform" :disabled="!auth.isAdmin" data-test="quality-scope-platform">
                {{ t('quality.scopePlatform') }}
              </el-radio-button>
            </span>
          </el-tooltip>
        </el-radio-group>
        <el-date-picker
          v-model="month"
          type="month"
          value-format="YYYY-MM"
          :clearable="false"
          :editable="false"
          style="width: 150px"
          :placeholder="t('quality.monthPh')"
          data-test="quality-month"
        />
        <el-button type="primary" :icon="Search" data-test="quality-query" @click="onQuery">
          {{ t('quality.query') }}
        </el-button>
        <div class="filter-bar-actions">
          <el-button :icon="Refresh" :loading="loading" data-test="quality-refresh" @click="load">
            {{ t('quality.refresh') }}
          </el-button>
        </div>
      </div>

      <EmptyState
        v-if="scope === 'project' && projectId == null"
        :title="t('quality.noProjectTitle')"
        :hint="t('quality.noProjectHint')"
      />
      <TableSkeleton v-else-if="loading" :cols="5" data-test="quality-skeleton" />
      <template v-else>
        <div class="account-grid" data-test="quality-grid">
          <div
            v-for="row in accounts"
            :key="row.metric"
            class="account-tile"
            :class="`is-${row.state.toLowerCase()}`"
            :data-test="`quality-tile-${row.metric}`"
          >
            <div class="tile-head">
              <span class="tile-name">{{ metricLabel(row.metric) }}</span>
              <el-tag :type="stateTagType(row.state)" size="small" effect="light">
                {{ stateLabel(row.state) }}
              </el-tag>
            </div>
            <div class="tile-value" data-test="quality-value">
              {{ formatValue(row) }}
            </div>
            <div class="tile-ratio" data-test="quality-ratio">
              <template v-if="row.numerator != null && row.denominator != null && row.denominator > 0">
                {{ row.numerator }} / {{ row.denominator }}
              </template>
              <template v-else-if="row.numerator != null && row.denominator === 0">
                {{ t('quality.noSampleRatio') }}
              </template>
              <template v-else-if="row.sampleSize != null">
                {{ t('quality.sampleUnit', { n: row.sampleSize }) }}
              </template>
              <template v-else>—</template>
            </div>
            <p class="tile-hint">{{ metricHint(row.metric) }}</p>
            <p v-if="caliberNote(row.metric)" class="tile-caliber" :data-test="`quality-caliber-${row.metric}`">
              <el-tooltip :content="caliberTip(row.metric)" placement="top" :show-after="120">
                <span class="caliber-text">{{ caliberNote(row.metric) }}</span>
              </el-tooltip>
            </p>
            <div class="tile-source" data-test="quality-source">
              {{ t('quality.sourceLabel') }}{{ sourceText(row.source) }}
            </div>
          </div>
        </div>

        <h3 class="section-title" data-test="quality-alerts-title">{{ t('quality.alertTitle') }}</h3>
        <ul v-if="alerts.length" class="alert-list" data-test="quality-alerts">
          <li
            v-for="a in alerts"
            :key="`${a.metric}:${a.floorKey}`"
            class="alert-row"
            :data-test="`quality-alert-${a.metric}`"
          >
            <el-tag :type="alertTagType(a.state)" size="small" effect="light">
              {{ stateLabel(a.state) }}
            </el-tag>
            <span class="alert-metric">{{ metricLabel(a.metric) }}</span>
            <span class="alert-detail" data-test="quality-alert-detail">{{ alertDetail(a) }}</span>
            <span class="alert-source">{{ t('quality.sourceLabel') }}{{ sourceText(a.source) }}</span>
          </li>
        </ul>
        <p v-else class="section-empty" data-test="quality-alerts-empty">{{ t('quality.alertEmpty') }}</p>

        <h3 class="section-title" data-test="quality-trend-title">
          {{ t('quality.trendTitle', { n: insightMonths }) }}
        </h3>
        <table v-if="trendRows.length" class="trend-table" data-test="quality-trend">
          <thead>
            <tr>
              <th scope="col" class="trend-metric-col">{{ t('quality.trendMetricColumn') }}</th>
              <th v-for="m in trendMonths" :key="m" scope="col" class="trend-month-col">{{ m }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in trendRows" :key="row.metric" :data-test="`quality-trend-row-${row.metric}`">
              <th scope="row" class="trend-metric">{{ metricLabel(row.metric) }}</th>
              <td v-for="cell in row.cells" :key="cell.month" :data-test="`quality-trend-cell-${row.metric}-${cell.month}`">
                <template v-if="cell.display == null">—</template>
                <template v-else>
                  <span class="trend-track" aria-hidden="true">
                    <span class="trend-bar" :style="{ width: `${cell.barPercent}%` }"></span>
                  </span>
                  <span class="trend-num">{{ cell.display }}</span>
                </template>
              </td>
            </tr>
          </tbody>
        </table>
        <p v-else class="section-empty" data-test="quality-trend-empty">{{ t('quality.trendEmpty') }}</p>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { Refresh, Search } from '@element-plus/icons-vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import EmptyState from '@/components/EmptyState.vue'
import { useProjectPageContext } from '@/composables/useProjectPageContext'
import { useProjectContextStore } from '@/stores/projectContext'
import { useAuthStore } from '@/stores/auth'
import { getQualityPipeline, getQualityInsight, type QualityPipelineAccount, type QualityAlertEntry, type QualityTrendPoint } from '@/api/quality'

const { t, te } = useI18n()
const route = useRoute()
const router = useRouter()
const { projectId } = useProjectPageContext()
const ctx = useProjectContextStore()
const auth = useAuthStore()

type Scope = 'project' | 'platform'

const loading = ref(false)
const accounts = ref<QualityPipelineAccount[]>([])
const alerts = ref<QualityAlertEntry[]>([])
const trendPoints = ref<QualityTrendPoint[]>([])
const insightMonths = ref(6)
const scope = ref<Scope>('project')
const month = ref(currentMonth())

function currentMonth(): string {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
}

function metricLabel(metric: string): string {
  const key = `quality.metrics.${metric}`
  return te(key) ? t(key) : metric
}

function sourceText(source: string): string {
  const key = `quality.sources.${source}`
  return te(key) ? t(key) : source
}

function metricHint(metric: string): string {
  const key = `quality.metricHints.${metric}`
  return te(key) ? t(key) : ''
}

// Accounting-basis disclosure for ratio tiles whose numerator is a call-ledger
// sum: a visible one-liner on the tile plus, on hover, the full note
// covering what the numerator adds up, why the reading can pass 100% and how
// to cross-check it. Keyed like the hints, so tiles without a registered
// note render unchanged; no aggregation value is recomputed here.
function caliberNote(metric: string): string {
  const key = `quality.caliberNotes.${metric}`
  return te(key) ? t(key) : ''
}
function caliberTip(metric: string): string {
  const key = `quality.caliberTips.${metric}`
  return te(key) ? t(key) : ''
}

function stateLabel(state: string): string {
  const key = `quality.states.${state}`
  return te(key) ? t(key) : state
}

function stateTagType(state: string): 'success' | 'info' | 'warning' {
  if (state === 'OK') return 'success'
  if (state === 'AWAITING_SOURCE') return 'warning'
  return 'info'
}

function formatUnit(value: number | null, unit: string): string | null {
  if (value == null) return null
  if (unit === 'currency') return `¥${value.toFixed(2)}`
  if (unit === 'millis') return `${value.toFixed(0)} ms`
  if (unit === 'percent') return `${value}%`
  return String(value)
}

function formatValue(row: QualityPipelineAccount): string {
  return formatUnit(row.value, row.unit) ?? '—'
}

function alertTagType(state: string): 'success' | 'danger' | 'info' {
  if (state === 'OK') return 'success'
  if (state === 'BREACH') return 'danger'
  return 'info'
}

/** One honest sentence per alert: the number, the floor, or the owning rule. */
function alertDetail(a: QualityAlertEntry): string {
  if (a.state === 'NO_DATA') return t('quality.alertNoData')
  const actual = formatUnit(a.actual, 'percent')
  const floor = formatUnit(a.floorValue, 'percent')
  if (actual != null && floor != null) return t('quality.alertCompare', { actual, floor })
  if (actual != null) return t('quality.alertActualOnly', { actual })
  return t('quality.alertRuleOnly', { rule: a.floorKey })
}

const trendMonths = computed(() => {
  const set = new Set(trendPoints.value.map((p) => p.month))
  return [...set].sort()
})

interface TrendCell {
  month: string
  display: string | null
  barPercent: number
}

/**
 * Month table rows: one row per account series. The inline bar is a shape
 * aid only — percent series map 0-100 directly, amount series scale against
 * the row maximum; a month without a value stays an honest dash.
 */
const trendRows = computed(() => {
  const months = trendMonths.value
  const byMetric = new Map<string, QualityTrendPoint[]>()
  for (const p of trendPoints.value) {
    const list = byMetric.get(p.metric)
    if (list) list.push(p)
    else byMetric.set(p.metric, [p])
  }
  const rows: { metric: string; cells: TrendCell[] }[] = []
  for (const [metric, points] of byMetric) {
    const unit = points[0]?.unit ?? 'count'
    const valueByMonth = new Map(points.map((p) => [p.month, p]))
    const numeric = points.map((p) => p.value).filter((v): v is number => v != null)
    const rowMax = numeric.length ? Math.max(...numeric) : 0
    const cells: TrendCell[] = months.map((m) => {
      const p = valueByMonth.get(m)
      const display = p ? formatUnit(p.value, unit) : null
      let barPercent = 0
      if (p?.value != null) {
        barPercent = unit === 'percent'
          ? Math.min(100, Math.max(0, p.value))
          : rowMax > 0
            ? Math.min(100, Math.round((p.value / rowMax) * 100))
            : 0
      }
      return { month: m, display, barPercent }
    })
    rows.push({ metric, cells })
  }
  return rows
})

function effectiveProjectId(): number | null {
  return scope.value === 'project' ? projectId.value ?? null : null
}

async function load(): Promise<void> {
  if (scope.value === 'project' && projectId.value == null) {
    accounts.value = []
    alerts.value = []
    trendPoints.value = []
    return
  }
  loading.value = true
  try {
    const view = await getQualityPipeline(month.value, effectiveProjectId())
    accounts.value = view.accounts ?? []
  } catch {
    // The refusal sentence (name plus entry path) is rendered by the shared
    // response handler; the grid stays on its last honest state.
    accounts.value = []
  } finally {
    loading.value = false
  }
  void loadInsight()
}

/**
 * Trend and alert window follows the latest months, independent from the
 * billing-month picker; a failure keeps the last honest rows and the shared
 * response handler shows the reason.
 */
async function loadInsight(): Promise<void> {
  try {
    const insight = await getQualityInsight(6, effectiveProjectId())
    alerts.value = insight.alerts ?? []
    trendPoints.value = insight.trend ?? []
    insightMonths.value = insight.months ?? 6
  } catch {
    alerts.value = []
    trendPoints.value = []
  }
}

// Page state (F group): scope and month restore from the URL query.
function readQuery(): void {
  const q = route.query
  if (q.scope === 'platform' || q.scope === 'project') scope.value = q.scope as Scope
  if (typeof q.month === 'string' && /^\d{4}-\d{2}$/.test(q.month)) month.value = q.month
}

function syncQuery(): void {
  const query: Record<string, string> = { scope: scope.value, month: month.value }
  if (scope.value === 'project' && projectId.value != null) query.projectId = String(projectId.value)
  void router.replace({ query })
}

function onQuery(): void {
  syncQuery()
  void load()
}

watch(scope, (next) => {
  if (next === 'platform' && !auth.isAdmin) scope.value = 'project'
})

onMounted(() => {
  readQuery()
  if (scope.value === 'project' && projectId.value == null && auth.isAdmin) {
    scope.value = 'platform'
  }
  syncQuery()
  void load()
})

// Header project switch follows immediately (R30: the header is the only
// project-scope control).
watch(projectId, () => {
  if (scope.value === 'project') {
    syncQuery()
    void load()
  }
})
</script>

<style scoped>
.account-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 12px;
}
.account-tile {
  border: 1px solid var(--tp-border-color, #dcdfe6);
  border-radius: 8px;
  padding: 12px 14px;
  background: var(--tp-bg-elevated, #fff);
}
.tile-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.tile-name {
  font-weight: 600;
  font-size: 14px;
}
.tile-value {
  font-size: 26px;
  font-weight: 700;
  margin: 6px 0 2px;
  font-variant-numeric: tabular-nums;
}
.account-tile.is-no_data .tile-value,
.account-tile.is-awaiting_source .tile-value {
  color: var(--tp-text-secondary, #8a94a6);
}
.tile-ratio {
  font-size: 12px;
  color: var(--tp-text-secondary, #8a94a6);
  font-variant-numeric: tabular-nums;
}
.tile-hint {
  margin: 6px 0 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--tp-text-secondary, #8a94a6);
}
.tile-caliber {
  margin: 0 0 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--tp-text-tertiary, #a8abb2);
}
.tile-caliber .caliber-text {
  border-bottom: 1px dotted currentColor;
  cursor: help;
}
.tile-source {
  font-size: 11px;
  color: var(--tp-text-tertiary, #a8abb2);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.section-title {
  margin: 18px 0 8px;
  font-size: 14px;
  font-weight: 600;
}
.alert-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.alert-row {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
}
.alert-metric {
  font-weight: 600;
}
.alert-detail {
  color: var(--tp-text-secondary, #8a94a6);
  font-variant-numeric: tabular-nums;
}
.alert-source {
  margin-left: auto;
  font-size: 11px;
  color: var(--tp-text-tertiary, #a8abb2);
  max-width: 240px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.section-empty {
  margin: 4px 0 8px;
  font-size: 12px;
  color: var(--tp-text-secondary, #8a94a6);
}
.trend-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}
.trend-table th,
.trend-table td {
  padding: 6px 8px;
  border-bottom: 1px solid var(--tp-border-color, #dcdfe6);
  text-align: left;
  font-weight: 400;
}
.trend-metric {
  font-weight: 600;
  white-space: nowrap;
}
.trend-month-col {
  font-variant-numeric: tabular-nums;
}
.trend-track {
  display: inline-block;
  width: 64px;
  height: 6px;
  background: var(--tp-fill-light, #f0f2f5);
  border-radius: 3px;
  margin-right: 6px;
  vertical-align: middle;
}
.trend-bar {
  display: block;
  height: 100%;
  background: var(--el-color-primary);
  border-radius: 3px;
}
.trend-num {
  font-variant-numeric: tabular-nums;
}
</style>
