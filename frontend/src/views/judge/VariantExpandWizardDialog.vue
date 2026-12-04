<!--
  Variant-expansion wizard (judge evaluation-set page dialog):
  ① pick the seed source (the current set version or one requirement point),
  tick registered strategies from the catalog read port and set how many
  rows to produce; ② watch the accepted batch tail its process frames in
  the shared windowed drawer until it seals — the produced rows are then
  published as a new immutable version of the target set server-side.

  Contract notes:
  - The strategy list is the ai-service catalog relayed untouched: a newly
    registered catalog row reaches this dialog with no front-end change
    (registry door, same rule as the prompt-template list).
  - A closed model-driven strategy stays visible but unselectable, and its
    hint names the exact parameter key plus the settings path (R32/R63).
  - The requirement source warns that draft answers still need a human
    review — the wizard never hides that behind a silent pass.
  - Progress rides the shared tail foundation (useTestRunTail over
    TaskTailDrawer): one cursor channel, constant window height, no
    manual-refresh wording (R62/R67).
  - Ceiling refusals from the server are echoed as-is; the page never
    mirrors the hot-key value so no second default lives here (R48).
-->
<template>
  <el-dialog
    :model-value="modelValue"
    :title="t('judge.evalset.variantExpand.title')"
    class="tp-dialog--lg"
    append-to-body
    data-test="variant-wizard-dialog"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @closed="resetAll"
  >
    <el-steps :active="step" align-center class="variant-steps">
      <el-step :title="t('judge.evalset.variantExpand.step1')" />
      <el-step :title="t('judge.evalset.variantExpand.step2')" />
    </el-steps>

    <!-- Step 1: source + strategies + count -->
    <template v-if="step === 0">
      <el-form label-position="top">
        <!-- Composite radio group has no single labelable control, so the
             caption is rendered as the form-item label markup without a
             <label for> association (a label pointing at a non-labelable
             target is a browser form-association warning, R4 zero
             tolerance); the group carries the accessible name itself. -->
        <div class="el-form-item">
          <div class="el-form-item__label" id="variant-source-caption">
            {{ t('judge.evalset.variantExpand.sourceLabel') }}
          </div>
          <div class="el-form-item__content">
            <el-radio-group role="radiogroup" aria-labelledby="variant-source-caption"
                            v-model="sourceType" data-test="variant-source-radio">
              <el-radio value="evalset">{{ t('judge.evalset.variantExpand.sourceEvalset') }}</el-radio>
              <el-radio value="requirement">{{ t('judge.evalset.variantExpand.sourceRequirement') }}</el-radio>
            </el-radio-group>
          </div>
        </div>

        <template v-if="sourceType === 'requirement'">
          <el-form-item :label="t('judge.evalset.variantExpand.reqLabel')">
            <el-select
              v-model="requirementId"
              filterable
              remote
              reserve-keyword
              :remote-method="searchRequirements"
              :loading="reqLoading"
              :placeholder="t('judge.evalset.variantExpand.reqPlaceholder')"
              class="w-full"
              data-test="variant-req-select"
            >
              <el-option v-for="r in reqOptions" :key="r.id" :label="reqOptionLabel(r)" :value="r.id" />
            </el-select>
            <p class="mode-hint" data-test="variant-draft-hint">
              {{ t('judge.evalset.variantExpand.draftAnswerHint') }}
            </p>
          </el-form-item>
        </template>

        <el-form-item :label="t('judge.evalset.variantExpand.strategyLabel')" for="variant-strategy-input">
          <el-select
            id="variant-strategy-input"
            v-model="strategyCodes"
            multiple
            filterable
            :loading="strategiesLoading"
            :placeholder="t('judge.evalset.variantExpand.strategyPlaceholder')"
            class="w-full"
            data-test="variant-strategy-select"
          >
            <el-option
              v-for="s in strategies"
              :key="s.code"
              :label="s.code"
              :value="s.code"
              :disabled="strategyDoorState(s).disabled"
            >
              <div class="strategy-option" :data-test="`variant-strategy-${s.code}`">
                <span>{{ s.code }}</span>
                <el-tag v-if="s.kind === 'llm'" size="small" type="warning">{{ t('judge.evalset.variantExpand.kindLlm') }}</el-tag>
                <span v-else class="strategy-kind">{{ t('judge.evalset.variantExpand.kindDeterministic') }}</span>
                <span
                  v-if="strategyDoorState(s).disabled"
                  class="strategy-off"
                  data-test="variant-strategy-off-hint"
                >
                  {{ t('judge.evalset.variantExpand.strategyOff', { key: strategyDoorState(s).hintText || '-' }) }}
                </span>
              </div>
            </el-option>
          </el-select>
          <p v-if="!strategiesLoading && !strategies.length" class="mode-hint" data-test="variant-strategy-empty">
            {{ t('judge.evalset.variantExpand.strategyLoadFailed') }}
          </p>
        </el-form-item>

        <el-form-item :label="t('judge.evalset.variantExpand.countLabel')">
          <el-input-number
            v-model="count"
            :min="1"
            controls-position="right"
            :aria-label="t('judge.evalset.variantExpand.countLabel')"
            data-test="variant-count-input"
          />
          <p class="mode-hint">{{ t('judge.evalset.variantExpand.countHint') }}</p>
        </el-form-item>
      </el-form>

      <p v-if="projectId == null" class="mode-hint" data-test="variant-no-project">
        {{ t('judge.evalset.variantExpand.noProject') }}
      </p>
    </template>

    <!-- Step 2: accepted batch tail (shared windowed drawer, single cursor) -->
    <template v-else>
      <div class="batch-face">
        <p class="mode-hint" data-test="variant-batch-id">
          {{ t('judge.evalset.variantExpand.batchLabel', { id: batchId }) }}
        </p>
        <el-tag v-if="tailRunning" type="warning" size="small" data-test="variant-tail-badge">
          {{ t('judge.evalset.variantExpand.running') }}
        </el-tag>
        <el-tag v-else type="success" size="small" data-test="variant-tail-sealed">
          {{ t('judge.evalset.variantExpand.sealed') }}
        </el-tag>
      </div>
      <TaskTailDrawer
        v-bind="tailDrawerProps"
        data-test="variant-tail-window"
      />
    </template>

    <!-- Actions live in the dialog footer slot, outside the scrollable body:
         under the height cap the body scrolls while the buttons stay pinned
         (the shape the shared R81 geometry gauge measures). -->
    <template #footer>
      <div v-if="step === 0" class="wizard-actions">
        <el-button @click="close">{{ t('common.cancel') }}</el-button>
        <span v-if="!ready" class="guard-hint" data-test="variant-submit-guard">{{ guardText }}</span>
        <el-button
          type="primary"
          :loading="submitting"
          :disabled="!ready"
          data-test="variant-submit-btn"
          @click="startExpand"
        >
          {{ t('judge.evalset.variantExpand.submitBtn') }}
        </el-button>
      </div>
      <div v-else class="wizard-actions">
        <el-button data-test="variant-close-btn" @click="close">
          {{ t('judge.evalset.variantExpand.closeBtn') }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import TaskTailDrawer from '@/components/TaskTailDrawer.vue'
import { listRequirements } from '@/api/requirement'
import type { RequirementItem } from '@/api/requirement'
import {
  getVariantExpandEvents, listVariantStrategies, strategyDoorState, submitVariantExpand,
} from '@/api/evalSet'
import type { VariantStrategy } from '@/api/evalSet'
import { bizErrorMsg } from '@/utils/bizError'
import { useTailReplayDoor } from '@/composables/useTestRunTail'

const props = defineProps<{
  modelValue: boolean
  /** R30: the project segment rides the global header context. */
  projectId: number | null | undefined
  defaultSetName: string
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'accepted', batchId: string): void
  (e: 'sealed'): void
}>()

const { t } = useI18n()

const step = ref(0)
const sourceType = ref<'evalset' | 'requirement'>('evalset')
const requirementId = ref<number | undefined>(undefined)
const reqOptions = ref<RequirementItem[]>([])
const reqLoading = ref(false)
const strategies = ref<VariantStrategy[]>([])
const strategiesLoading = ref(false)
const strategyCodes = ref<string[]>([])
const count = ref(20)
const submitting = ref(false)
const batchId = ref('')

const ready = computed(() => submitting.value === false
  && (props.projectId ?? null) !== null
  && props.defaultSetName.trim() !== ''
  && strategyCodes.value.length > 0
  && count.value >= 1
  && (sourceType.value === 'evalset' || requirementId.value != null))

const guardText = computed(() => {
  if (props.defaultSetName.trim() === '') return t('judge.evalset.variantExpand.guardSet')
  if (strategyCodes.value.length === 0) return t('judge.evalset.variantExpand.guardStrategy')
  if (sourceType.value === 'requirement' && requirementId.value == null) return t('judge.evalset.variantExpand.guardReq')
  return t('judge.evalset.variantExpand.guardProject')
})

function reqOptionLabel(r: RequirementItem): string {
  const title = (r.title ?? '').replace(/\s+/g, ' ').slice(0, 60)
  return `#${r.id} · ${title || '-'}`
}

async function searchRequirements(keyword: string) {
  if (props.projectId == null) return
  reqLoading.value = true
  try {
    const res = await listRequirements({
      projectId: props.projectId, keyword: keyword || undefined, page: 1, size: 50,
    })
    reqOptions.value = res.list ?? []
  } catch {
    reqOptions.value = []
  } finally {
    reqLoading.value = false
  }
}

async function loadStrategies() {
  strategiesLoading.value = true
  try {
    strategies.value = await listVariantStrategies()
  } catch {
    strategies.value = []
  } finally {
    strategiesLoading.value = false
  }
}

// One cursor channel over the shared replay door base (R40): the window
// policy and the drawer bindings live once in useTailReplayDoor.
const tailDoor = useTailReplayDoor(
  (token, cursor) => getVariantExpandEvents(token, cursor, 50),
  'ai.stream.event-retention-days',
)
const { events: tailEvents, running: tailRunning,
  drawerProps: tailDrawerProps, openTailRun } = tailDoor

async function startExpand() {
  if (!ready.value || props.projectId == null) return
  submitting.value = true
  try {
    batchId.value = await submitVariantExpand({
      projectId: props.projectId,
      sourceType: sourceType.value,
      setName: props.defaultSetName.trim(),
      requirementId: sourceType.value === 'requirement' ? requirementId.value ?? null : null,
      strategies: [...strategyCodes.value],
      count: count.value,
    })
    emit('accepted', batchId.value)
    step.value = 1
    // Freshly accepted: the batch may still be running, so the tail opens
    // with the patient follow budget.
    await openTailRun(batchId.value, true)
    // A batch that sealed during the hand-off must not keep a live badge.
    if (!tailRunning.value) emit('sealed')
  } catch (err: any) {
    // Server refusals (ceiling, empty source, unknown strategy) carry their
    // own three-element reason — shown as-is, the choice stays on screen.
    ElMessage.error(bizErrorMsg(err, t('judge.evalset.variantExpand.submitFailed')))
  } finally {
    submitting.value = false
  }
}

function close() {
  emit('update:modelValue', false)
}

function resetAll() {
  step.value = 0
  batchId.value = ''
  strategyCodes.value = []
  requirementId.value = undefined
  count.value = 20
  tailEvents.value = []
}

watch(() => props.modelValue, (open) => {
  if (open) {
    if (!strategies.value.length) loadStrategies()
    if (props.projectId != null && sourceType.value === 'requirement' && !reqOptions.value.length) {
      searchRequirements('')
    }
  }
})

// Sealing while the dialog is open hands the parent one silent re-read cue
// (the produced version lands in the set; the operator waits for nothing).
watch(tailRunning, (live, prev) => {
  if (prev && !live && batchId.value) emit('sealed')
})
</script>

<style scoped>
.variant-steps { margin-bottom: 16px; }
.w-full { width: 100%; }
.mode-hint { margin: 4px 0 0; font-size: 12px; opacity: 0.75; }
.strategy-option { display: flex; align-items: center; gap: 8px; }
.strategy-kind { font-size: 12px; opacity: 0.65; }
.strategy-off { font-size: 12px; color: var(--el-color-warning); }
.batch-face { display: flex; align-items: center; gap: 8px; margin-bottom: 8px; }
.wizard-actions { display: flex; justify-content: flex-end; align-items: center; gap: 8px; }
.guard-hint { margin-right: 12px; font-size: 12px; color: var(--el-color-warning); }
</style>
