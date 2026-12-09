<script setup lang="ts">
/**
 * The full-field case edit form (single source).
 *
 * Rendered by both surfaces: the management-list create/edit dialog and the
 * detail page inline editor. Owning the form here is what guarantees "every
 * editable case field is editable in both places" stays true — title,
 * precondition, expected result, priority, confidence, end type, automation
 * trio (target/engine/env profile), phase, mock binding, tags, assignee and
 * the step editor (drag reorder + insert-reference) exist exactly once.
 *
 * The parent keeps session concerns: draft guard/bar, review lock banners,
 * similarity gate, save buttons. The `banner` slot renders above the fields.
 */
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { Delete, Plus, Rank } from '@element-plus/icons-vue'
import type { CaseEditAnchors, CaseEditFormModel } from '@/utils/caseEditForm'
import type { CaseItem } from '@/api/case'
import { CONFIDENCE_LABEL, END_TYPE_LABEL, PHASE_LABEL, PRIORITY_LABEL } from '@/api/case'
import { bizErrorMsg } from '@/utils/bizError'
import { isMobileFamilyTarget } from '@/utils/automationTarget'
import { listAppautoEnvProfiles, type AppautoEnvProfile } from '@/api/appauto'
import { getProjectMembers, type ProjectMember } from '@/api/project'
import { createTag, listTags } from '@/api/tags'
import AssignableMemberOptions from '@/components/AssignableMemberOptions.vue'
import { filterAssignableMembers } from '@/utils/projectMembers'
import AppautoEnginePicker from '@/components/AppautoEnginePicker.vue'
import MockSpacePicker from '@/components/MockSpacePicker.vue'
import ReferencePicker from '@/components/ReferencePicker.vue'
import type { ReferenceSource } from '@/utils/referenceForms'
import { moveInPlace } from '@/composables/useStepDragSort'

const props = defineProps<{
  form: CaseEditFormModel
  projectId: number | null
  mode: 'create' | 'edit'
  /** Server row the form was hydrated from (edit posture; null on create). */
  baseline?: CaseItem | null
  /** Literal data-test values, kept per surface so pinned e2e anchors survive. */
  anchors: CaseEditAnchors
}>()

const { t } = useI18n()
const formRef = ref()
const rules = computed(() => ({
  title: [{ required: true, message: t('case.titleRequired'), trigger: 'blur' }],
}))

/** Validate + scroll-to-error through the inner el-form. */
async function validate(): Promise<boolean> {
  if (!formRef.value) return false
  return formRef.value.validate().catch(() => false)
}

defineExpose({ validate })

// ---------- automation trio (target / engine / env profile) ----------
const appautoProfiles = ref<AppautoEnvProfile[]>([])

async function loadAppautoProfiles(): Promise<void> {
  if (!props.projectId) {
    appautoProfiles.value = []
    return
  }
  try {
    appautoProfiles.value = await listAppautoEnvProfiles(props.projectId)
  } catch {
    appautoProfiles.value = []
  }
}

function onAutomationTargetChange(): void {
  props.form.appautoEngine = null
  if (isMobileFamilyTarget(props.form.automationTarget)) void loadAppautoProfiles()
}

watch(() => props.form.automationTarget, (target) => {
  if (isMobileFamilyTarget(target)) void loadAppautoProfiles()
})

// ---------- tags (allow-create rides the same dictionary door as the list) ----------
const projectTags = ref<Array<{ id: number; name: string; type: number }>>([])

async function loadProjectTags(): Promise<void> {
  if (!props.projectId) {
    projectTags.value = []
    return
  }
  try {
    projectTags.value = (await listTags(props.projectId)) || []
  } catch {
    projectTags.value = []
  }
}

/** allow-create hands back typed strings; materialize them as tag rows so
 *  only numeric ids stay on the wire (blank/spurious entries drop out). */
async function onTagsChange(): Promise<void> {
  if (!props.projectId) return
  const tags = props.form.tagIds
  for (let i = 0; i < tags.length; i++) {
    const v = tags[i]
    if (typeof v === 'number') continue
    const name = String(v).trim()
    if (!name) {
      tags.splice(i, 1)
      i--
      continue
    }
    try {
      const created = await createTag({ projectId: props.projectId, name, type: 4 })
      tags[i] = created.id
      if (!projectTags.value.some((x) => x.id === created.id)) {
        projectTags.value.push(created)
      }
    } catch (e) {
      tags.splice(i, 1)
      i--
      ElMessage.error(bizErrorMsg(e, t('tag.createFail')))
    }
  }
}

// ---------- assignee (tester/test_lead roles, same predicate as before) ----------
const members = ref<ProjectMember[]>([])
const assignableMembers = computed(() => filterAssignableMembers(members.value))

async function loadMembers(): Promise<void> {
  if (!props.projectId) {
    members.value = []
    return
  }
  try {
    members.value = await getProjectMembers(props.projectId)
  } catch {
    members.value = []
  }
}

onMounted(() => {
  void loadProjectTags()
  void loadMembers()
  if (isMobileFamilyTarget(props.form.automationTarget)) void loadAppautoProfiles()
})
watch(() => props.projectId, () => {
  void loadProjectTags()
  void loadMembers()
})

// ---------- step editor: drag reorder + insert-reference door ----------
const dragIdx = ref(-1)
const movedIdx = ref(-1)

function onDragStart(idx: number): void {
  dragIdx.value = idx
  movedIdx.value = idx
}

function onDragOver(idx: number): void {
  if (dragIdx.value < 0 || dragIdx.value === idx) return
  moveInPlace(props.form.steps, dragIdx.value, idx)
  props.form.steps.forEach((s, i) => { s.stepNo = i + 1 })
  dragIdx.value = idx
  movedIdx.value = idx
}

function onDragEnd(): void {
  dragIdx.value = -1
  movedIdx.value = -1
}

function addStep(): void {
  props.form.steps.push({ stepNo: props.form.steps.length + 1, description: '', isAssert: 0 })
}

function removeStep(idx: number): void {
  props.form.steps.splice(idx, 1)
  props.form.steps.forEach((s, i) => { s.stepNo = i + 1 })
  movedIdx.value = -1
}

const REF_SOURCES: ReferenceSource[] = ['ENV', 'DATA', 'CRED', 'ELEM']
const refVisible = ref(false)
const refIdx = ref<number | null>(null)

function openRefPicker(idx: number): void {
  refIdx.value = idx
  refVisible.value = true
}

function onRefInsert(token: string): void {
  const step = refIdx.value === null ? undefined : props.form.steps[refIdx.value]
  if (!step) return
  step.description += token
}
</script>

<template>
  <el-form ref="formRef" :model="form" :rules="rules" label-width="100px" class="edit-form" scroll-to-error data-test="case-edit-form">
    <slot name="banner" />
    <el-form-item :label="t('case.title')" prop="title">
      <el-input v-model="form.title" maxlength="300" show-word-limit :data-test="anchors.title" />
    </el-form-item>
    <el-form-item :label="t('case.precondition')">
      <el-input v-model="form.precondition" type="textarea" :rows="2" :data-test="anchors.precondition" />
    </el-form-item>
    <el-form-item :label="t('case.expectedResult')">
      <el-input v-model="form.expectedResult" type="textarea" :rows="2" :data-test="anchors.expected" />
    </el-form-item>
    <!-- for="" opts out of label[for] association: el-radio-group's root is a
         DIV, and Blink requires a labelable target for label[for]. Empty for=
         switches Element Plus to its group pattern — label renders as a div
         and the radiogroup gets aria-labelledby (accessible shape). -->
    <el-form-item :label="t('case.priority')" for="" :data-test="anchors.priority">
      <!-- id="" prevents the form label for= from targeting the non-labelable radiogroup div -->
      <el-radio-group id="" v-model="form.priority">
        <el-radio-button v-for="i in [0, 1, 2]" :key="i" :value="i">{{ PRIORITY_LABEL[i] }}</el-radio-button>
      </el-radio-group>
    </el-form-item>
    <el-form-item :label="t('case.confidence')" for="" :data-test="anchors.confidence">
      <!-- id="" prevents the form label for= from targeting the non-labelable radiogroup div -->
      <el-radio-group id="" v-model="form.confidence">
        <el-radio-button v-for="i in [1, 2, 3]" :key="i" :value="i">{{ CONFIDENCE_LABEL[i] }}</el-radio-button>
      </el-radio-group>
    </el-form-item>
    <el-form-item :label="t('case.endType')" :data-test="anchors.endType">
      <el-select v-model="form.endType" style="width: 160px">
        <el-option v-for="(label, key) in END_TYPE_LABEL" :key="key" :label="label" :value="key" />
      </el-select>
    </el-form-item>
    <el-form-item :label="t('appauto.picker.targetLabel')" for="">
      <!-- id="" prevents the form label for= from targeting the non-labelable radiogroup div -->
      <el-radio-group id="" v-model="form.automationTarget" :data-test="anchors.automationTarget" @change="onAutomationTargetChange">
        <el-radio-button value="web">{{ t('appauto.picker.targetWeb') }}</el-radio-button>
        <el-radio-button value="app">{{ t('appauto.picker.targetApp') }}</el-radio-button>
        <el-radio-button value="mp">{{ t('appauto.picker.targetMp') }}</el-radio-button>
        <el-radio-button value="harmony">{{ t('appauto.picker.targetHarmony') }}</el-radio-button>
      </el-radio-group>
      <span class="form-tip">{{ t('appauto.picker.targetTip') }}</span>
    </el-form-item>
    <template v-if="isMobileFamilyTarget(form.automationTarget)">
      <el-form-item :label="t('appauto.picker.engineLabel')" :data-test="anchors.appautoEngineItem">
        <div class="engine-picker-wrap">
          <AppautoEnginePicker v-model="form.appautoEngine" :target="form.automationTarget" />
        </div>
      </el-form-item>
      <el-form-item :label="t('appauto.picker.profileLabel')">
        <el-select
          v-model="form.appautoEnvProfileId"
          clearable
          :placeholder="t('appauto.picker.profilePlaceholder')"
          style="width: 280px"
          filterable
          :data-test="anchors.appautoProfile"
        >
          <el-option v-for="p in appautoProfiles" :key="p.id" :label="p.name" :value="p.id" />
        </el-select>
        <span class="form-tip">{{ t('appauto.picker.profileTip') }}</span>
      </el-form-item>
    </template>
    <el-form-item :label="t('case.phase')">
      <el-select v-model="form.phase" clearable :placeholder="t('case.phasePlaceholder')" style="width: 160px" :data-test="anchors.phase">
        <el-option v-for="i in [1, 2, 3, 4]" :key="i" :label="PHASE_LABEL[i]" :value="i" />
      </el-select>
      <span class="form-tip">{{ t('case.phaseTip') }}</span>
    </el-form-item>
    <!-- declarative mock binding: one dropdown, live rule/traffic thumbnails,
         draft & retired spaces taught as unbindable up front. -->
    <el-form-item :label="t('case.mockSpaceLabel')" :data-test="anchors.mockSpaceItem">
      <MockSpacePicker v-model="form.mockSpaceId" :project-id="projectId ?? 0" />
      <span class="form-tip">{{ t('case.mockSpaceTip') }}</span>
    </el-form-item>
    <el-form-item :label="t('case.tags')">
      <el-select
        v-model="form.tagIds"
        multiple
        filterable
        allow-create
        default-first-option
        :reserve-keyword="false"
        style="width: 100%"
        :data-test="anchors.tags"
        @change="onTagsChange"
      >
        <el-option v-for="tag in projectTags" :key="tag.id" :label="tag.name" :value="tag.id" />
      </el-select>
      <div class="form-tip">{{ t('case.tagFormHint') }}</div>
    </el-form-item>
    <el-form-item :label="t('case.assignFormLabel')">
      <el-select v-model="form.assigneeId" clearable filterable :placeholder="t('case.assignFormPlaceholder')" style="width: 100%" :data-test="anchors.assignee">
        <AssignableMemberOptions :members="assignableMembers" />
      </el-select>
      <div v-if="!assignableMembers.length" class="text-secondary hint-sm">
        {{ t('case.noAssignableTester') }}
      </div>
    </el-form-item>
    <el-form-item :label="t('case.steps')">
      <div class="steps-editor" :data-test="anchors.steps">
        <div v-for="(step, idx) in form.steps" :key="idx" class="step-row"
          :class="{ 'is-moved': movedIdx === idx }"
          :data-test="anchors.stepRow"
          @dragover.prevent="onDragOver(idx)"
          @drop.prevent="onDragEnd"
          @dragend="onDragEnd"
        >
          <span class="step-grip" draggable="true" :aria-label="t('caseDetail.dragStepAria', { n: idx + 1 })" :data-test="anchors.stepGrip" @dragstart="onDragStart(idx)">
            <el-icon><Rank /></el-icon>
          </span>
          <span class="step-idx">{{ idx + 1 }}</span>
          <el-input
            v-model="step.description"
            class="step-desc-input"
            :data-test="anchors.stepDesc"
            :placeholder="t('case.stepAction')"
          />
          <el-button size="small" plain class="step-ref-btn" :data-test="anchors.stepInsertRef" @click="openRefPicker(idx)">
            {{ t('referencePicker.trigger') }}
          </el-button>
          <!-- id="" prevents the form label for= from targeting the non-labelable radiogroup div -->
          <el-radio-group id="" v-model="step.isAssert">
            <el-radio-button :value="0">{{ t('case.stepAction') }}</el-radio-button>
            <el-radio-button :value="1">{{ t('caseDetail.assert') }}</el-radio-button>
          </el-radio-group>
          <el-button link type="danger" :icon="Delete" @click="removeStep(idx)" />
        </div>
        <el-button size="small" :icon="Plus" :data-test="anchors.addStep" @click="addStep">
          {{ mode === 'create' ? t('case.createStep') : t('caseDetail.addStep') }}
        </el-button>
      </div>
    </el-form-item>
    <ReferencePicker
      v-model="refVisible"
      :project-id="projectId ?? 0"
      :sources="REF_SOURCES"
      :target-ready="refIdx !== null"
      @insert="onRefInsert"
    />
  </el-form>
</template>

<style scoped lang="scss">
.edit-form {
  margin-top: 4px;
}

.steps-editor {
  width: 100%;

  .step-row {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 8px;

    &.is-moved {
      outline: 1px dashed var(--el-color-warning);
      outline-offset: 2px;
    }

    .step-grip {
      display: inline-flex;
      align-items: center;
      color: var(--el-text-color-placeholder);
      cursor: grab;
      flex-shrink: 0;

      &:hover {
        color: var(--el-color-primary);
      }
    }

    .step-idx {
      width: 20px;
      text-align: center;
      color: var(--tp-text-secondary);
      font-weight: 600;
    }

    /* The description is the row's primary text field: it stretches into the
       leftover width instead of parking at a fixed width with dead space. */
    .step-desc-input {
      flex: 1;
      min-width: 220px;
    }

    .step-ref-btn {
      flex-shrink: 0;
    }

    .el-radio-group {
      flex-shrink: 0;
    }
  }
}

.engine-picker-wrap {
  width: 100%;
}

/* Option-row role badge now lives inside MemberOptionRow.vue (shared); the
   empty-roster hint style stays here. */
.hint-sm {
  font-size: 12px;
  line-height: 1.6;
}

.form-tip {
  color: var(--tp-text-secondary);
  font-size: 12px;
  line-height: 1.6;
}
</style>
