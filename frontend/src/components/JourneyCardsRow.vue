<template>
  <div class="page-card journey-row" data-test="journey-cards-row">
    <div class="journey-head">
      <span class="journey-title">{{ t('journey.sectionTitle') }}</span>
      <span class="journey-hint text-secondary">{{ t('journey.sectionHint') }}</span>
    </div>
    <div class="journey-cards">
      <div
        v-for="j in quickJourneys"
        :key="j.id"
        class="journey-card clickable"
        :data-test="`journey-card-${j.id}`"
        @click="goJourney(j)"
      >
        <div class="journey-card-top">
          <el-icon :size="20" color="var(--tp-primary)"><component :is="j.icon" /></el-icon>
          <span class="journey-card-title">{{ t(j.titleKey) }}</span>
        </div>
        <div class="journey-steps">
          <span
            v-for="s in j.steps"
            :key="s.probeKey"
            class="journey-step"
            :class="stepClass(j, s.probeKey)"
            :data-test="`journey-step-${j.id}-${s.probeKey}`"
          >
            <el-icon v-if="stepDone(j, s.probeKey)" :size="12"><Select /></el-icon>
            {{ t(s.labelKey) }}
            <em v-if="stepUnreachable(j, s.probeKey)" class="step-unreachable">（{{ t('journey.unreachable') }}）</em>
            <em v-else-if="stepNeedDevice(j, s.probeKey)" class="step-need-device-mark" :data-test="`journey-step-need-device-${j.id}-${s.probeKey}`">（{{ t('journey.stepNeedDevice') }}）</em>
          </span>
        </div>
        <!-- Vision remediation B2 (layout revised for board reachability):
             the device setup route keeps a one-line summary plus a
             disclosure toggle instead of an inline walkthrough, and the panel
             now sits ABOVE the progress/foot block so the foot lines of every
             card in a row end aligned. -->
        <div v-if="hasDeviceGuide(j)" class="journey-device-guide" data-test="journey-device-guide">
          <button
            type="button"
            class="guide-toggle"
            :data-test="`journey-device-guide-toggle-${j.id}`"
            :aria-expanded="guideOpen.has(j.id) ? 'true' : 'false'"
            @click.stop="toggleGuide(j.id)"
          >
            {{ t('journey.deviceGuideReason') }}
            <el-icon class="guide-toggle-caret" :class="{ 'is-open': guideOpen.has(j.id) }"><ArrowDown /></el-icon>
          </button>
          <div v-show="guideOpen.has(j.id)" class="guide-detail" :data-test="`journey-device-guide-detail-${j.id}`">
            <p class="guide-path">{{ t('journey.deviceGuidePath') }}</p>
            <p class="guide-ayout text-secondary">{{ t('journey.deviceGuideWayOut') }}</p>
          </div>
        </div>
        <div class="journey-card-bottom">
          <el-progress
            :percentage="progressFor(j).percent"
            :stroke-width="6"
            :status="progressStatus(j)"
            :format="() => progressLabel(j)"
            data-test="journey-progress"
          />
          <div class="journey-card-foot">{{ footText(j) }}</div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">

import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ArrowDown, Select } from '@element-plus/icons-vue'
import { quickJourneys, computeJourneyProgress, missingHardwareSteps, type JourneyProgress, type QuickJourney } from '@/config/journeys'
import { runJourneyProbes } from '@/utils/journeyProbes'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const { t } = useI18n()
const authStore = useAuthStore()

const outcomes = ref<Record<string, { ok: boolean; count: number }>>({})

const guideOpen = ref(new Set<string>())

function toggleGuide(id: string): void {
  const next = new Set(guideOpen.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  guideOpen.value = next
}

const probeProjectId = computed(() => authStore.projects[0]?.projectId ?? null)

const progressCache = computed(() => {
  const map = new Map<string, JourneyProgress>()
  for (const j of quickJourneys) map.set(j.id, computeJourneyProgress(j, outcomes.value))
  return map
})

function progressFor(j: QuickJourney): JourneyProgress {
  return progressCache.value.get(j.id) ?? { doneSteps: 0, totalSteps: j.steps.length, percent: 0, unreachable: false }
}

function stepOutcome(probeKey: string) {
  return outcomes.value[probeKey]
}

function stepDone(j: QuickJourney, probeKey: string): boolean {
  const o = stepOutcome(probeKey)
  return !!o && o.ok && o.count > 0
}

function stepUnreachable(j: QuickJourney, probeKey: string): boolean {
  const o = stepOutcome(probeKey)
  return !!o && !o.ok
}


function stepNeedDevice(j: QuickJourney, probeKey: string): boolean {
  return missingHardwareSteps(j, outcomes.value).includes(probeKey)
}


function hasDeviceGuide(j: QuickJourney): boolean {
  return missingHardwareSteps(j, outcomes.value).length > 0
}

function stepClass(j: QuickJourney, probeKey: string): string {
  if (stepUnreachable(j, probeKey)) return 'step-bad'
  if (stepNeedDevice(j, probeKey)) return 'step-need-device'
  if (stepDone(j, probeKey)) return 'step-done'
  return 'step-todo'
}

function progressStatus(j: QuickJourney): 'success' | 'warning' | undefined {
  const p = progressFor(j)
  if (p.percent === 100) return 'success'
  if (p.unreachable) return 'warning'
  return undefined
}

function footText(j: QuickJourney): string {
  const p = progressFor(j)
  if (p.unreachable) return t('journey.unreachable')
  if (p.percent === 100) return t('journey.doneMark')
  // Segment F3: the done/total fraction is told once, on the progress bar label;
  // the foot line carries only the action verb (r20 re-score named the foot
  // repeating the bar's fraction right above it).
  return t(j.goActionKey)
}

function progressLabel(j: QuickJourney): string {
  const p = progressFor(j)
  return `${p.doneSteps}/${p.totalSteps}`
}

function goJourney(j: QuickJourney): void {
  router.push(j.targetPath)
}

onMounted(async () => {
  try {
    await authStore.loadMe()
  } catch {
    // Snapshot refresh is best-effort here; probe runs still read the stored
    // projects, and a failing /users/me surfaces on the pages that mutate.
  }
  await refreshProbes()
  document.addEventListener('visibilitychange', onVisibility)
})

onBeforeUnmount(() => {
  document.removeEventListener('visibilitychange', onVisibility)
  if (hwTimer) {
    clearInterval(hwTimer)
    hwTimer = null
  }
})


async function refreshProbes(): Promise<void> {
  const keys = quickJourneys.flatMap((j) => j.steps.map((s) => s.probeKey))
  const gate = { hasPerm: (code: string) => authStore.hasPerm(code), projectIds: authStore.projects.map((p) => p.projectId) }
  outcomes.value = await runJourneyProbes(keys, probeProjectId.value, gate)
  syncHwPolling()
}


const HW_POLL_MS = 60_000
let hwTimer: ReturnType<typeof setInterval> | null = null

function hwPending(): boolean {
  return quickJourneys.some((j) => missingHardwareSteps(j, outcomes.value).length > 0)
}

function syncHwPolling(): void {
  if (hwPending() && !hwTimer) hwTimer = setInterval(() => void refreshProbes(), HW_POLL_MS)
  else if (!hwPending() && hwTimer) {
    clearInterval(hwTimer)
    hwTimer = null
  }
}

function onVisibility(): void {
  if (document.visibilityState === 'visible') void refreshProbes()
}
</script>

<style scoped lang="scss">
.journey-row {
  .journey-head {
    display: flex;
    align-items: baseline;
    gap: 10px;
    margin-bottom: 12px;
  }

  .journey-title {
    font-size: 16px;
    font-weight: 600;
  }

  .journey-hint {
    font-size: 11px;
  }
}

.journey-cards {
  display: grid;
  /* Vision remediation B4: auto-fit let six cards wrap as 5+1 and strand the
     last one beside empty space. Fixed three-up keeps the grid 3x2 on wide
     screens (two balanced rows), 2-up on medium, single column on narrow. */
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;

  @media (max-width: 1280px) {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  @media (max-width: 860px) {
    grid-template-columns: minmax(0, 1fr);
  }
}

.journey-card {
  border: 1px solid var(--tp-border, rgb(128 128 128 / 18%));
  border-radius: 10px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  transition: transform 0.15s ease;

  &:hover {
    transform: translateY(-2px);
    box-shadow: 0 6px 18px rgb(0 0 0 / 18%);
  }
}

.journey-card-top {
  display: flex;
  align-items: center;
  gap: 8px;
}

.journey-card-title {
  font-size: 13px;
  font-weight: 600;
}

.journey-steps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
}

.journey-step {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 10px;
  background: var(--tp-bg-elevated, rgb(128 128 128 / 12%));
  /* Vision remediation B6: unchecked step pills put secondary text on the
     elevated background under WCAG AA in both themes. The resting state now
     uses the primary text color plus an outline so every pill stays legible;
     state colors below still carry done/bad/need-device semantics. */
  color: var(--tp-text-primary);
  border: 1px solid var(--tp-border, rgb(128 128 128 / 28%));

  &.step-done {
    color: var(--tp-success);
  }

  &.step-bad {
    color: var(--tp-warning);
  }

  &.step-need-device {
    color: var(--tp-warning);
    border: 1px solid var(--tp-warning);
  }

  &.step-need-device::before {
    content: '';
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: var(--tp-warning);
  }

  .step-unreachable,
  .step-need-device-mark {
    font-style: normal;
    font-size: 11px;
  }
}

/* Board reachability: the progress bar and foot line sit in one bottom
   block that flex pins to the card bottom, so every card in a grid row ends
   on the same lines. The foot drops the secondary token — on the dark
   elevated card it measured under AA — and uses the primary text color at a
   smaller size instead (B6 pill precedent: readability first, hierarchy via
   size). */
.journey-card-bottom {
  margin-top: auto;
  display: flex;
  flex-direction: column;
  gap: 8px;

  /* The default track nearly vanished against the elevated card on both
     themes; a stronger fill keeps the 0 state tellable apart from partial
     progress, and the done/total label sits beside the bar. */
  :deep(.el-progress-bar__outer) {
    background: rgb(128 128 128 / 40%);
  }

  :deep(.el-progress__text) {
    color: var(--tp-text-primary);
    font-size: 12px !important;
  }
}

.journey-card-foot {
  font-size: 11px;
  color: var(--tp-text-primary);
}

.journey-device-guide {
  margin-top: 0;
}

/* Segment F3: the device-guide toggle joins the step-pill outline family
   (same radius and padding) so the guide line stops adding a taller band
   that misaligns the row the vision re-score named. */
.guide-toggle {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border: 1px solid var(--tp-warning);
  border-radius: 10px;
  background: transparent;
  color: var(--tp-warning);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  text-align: left;

  &:hover {
    background: var(--tp-bg-elevated, rgb(128 128 128 / 10%));
  }
}

.guide-toggle-caret {
  transition: transform 0.15s ease;

  &.is-open {
    transform: rotate(180deg);
  }
}

.guide-detail {
  padding: 6px 8px;
  border-left: 2px solid var(--tp-warning);
  border-radius: 4px;
  background: var(--tp-bg-elevated, rgb(128 128 128 / 10%));

  p {
    margin: 0 0 2px;
    font-size: 11px;
    line-height: 1.5;
  }
}
</style>
