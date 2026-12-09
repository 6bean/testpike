<script setup lang="ts">

import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { getProjects } from '@/api/project'

export interface ProjectOption {
  projectId: number
  projectName: string
  projectCode: string
}

const props = withDefaults(
  defineProps<{
    modelValue?: number | number[] | null
    
    placeholder?: string
    width?: string
    dataTest?: string
    disabled?: boolean
    
    autoSelectFirst?: boolean
    
    multiple?: boolean
    
    options?: ProjectOption[] | null
    /** Native id of the inner input, so an external <label for=...> can bind (wrapper div is not labelable) */
    inputId?: string
    /** Upper bound of option rows mounted in the dropdown. The static snapshot stays the full search set; only a bounded window of rows is rendered, so a large project list never turns select-open or shell mount into a long synchronous stall. */
    maxRenderOptions?: number
  }>(),
  { modelValue: null, placeholder: '', width: '220px', dataTest: '', disabled: false, autoSelectFirst: false, multiple: false, options: null, inputId: undefined, maxRenderOptions: 100 },
)

const emit = defineEmits<{
  (e: 'update:modelValue', v: number | number[] | null): void
  (e: 'change', v: number | number[] | null): void
}>()

const { t } = useI18n()
/** Current filter text typed into the select (empty = unfiltered) */
const query = ref('')
/** Fetched page in remote mode; the list endpoint already caps one page, so no second windowing is needed */
const remoteList = ref<ProjectOption[]>([])
const loading = ref(false)
let timer: ReturnType<typeof setTimeout> | null = null


function normalizeMultiple(v: unknown): number[] {
  if (!Array.isArray(v)) return []
  return v.filter((x): x is number => typeof x === 'number' && Number.isInteger(x) && x > 0)
}


function boundValue(): number | number[] | null {
  if (props.multiple) return normalizeMultiple(props.modelValue)
  return props.modelValue ?? null
}


function hasStaticSource(): boolean {
  return props.options !== null && props.options !== undefined
}


function selectedIds(): number[] {
  const v = boundValue()
  if (Array.isArray(v)) return v
  return typeof v === 'number' ? [v] : []
}


/**
 * Rows actually mounted in the dropdown: keyword-filtered window of the
 * search pool, plus any already-selected rows so el-select can resolve
 * their labels (a selected id outside the render window would otherwise
 * display as a bare number).
 */
const renderedOptions = computed<ProjectOption[]>(() => {
  const pool = hasStaticSource() ? props.options ?? [] : remoteList.value
  let visible: ProjectOption[]
  if (hasStaticSource()) {
    const kw = query.value.trim().toLowerCase()
    const matched = kw
      ? pool.filter(
          (o) => o.projectName.toLowerCase().includes(kw) || o.projectCode.toLowerCase().includes(kw),
        )
      : pool
    const cap = Math.max(0, props.maxRenderOptions)
    visible = matched.length > cap ? matched.filter((_o, idx) => idx < cap) : matched
  } else {
    visible = [...remoteList.value]
  }
  const shown = new Set(visible.map((o) => o.projectId))
  const missing = selectedIds()
    .filter((id) => !shown.has(id))
    .map((id) => pool.find((o) => o.projectId === id))
    .filter((o): o is ProjectOption => o !== undefined)
  return missing.length ? [...missing, ...visible] : visible
})


async function load(keyword = ''): Promise<void> {
  query.value = keyword
  if (hasStaticSource()) return
  const showLoading = keyword !== '' || remoteList.value.length === 0
  if (showLoading) loading.value = true
  try {
    const page = await getProjects({ page: 1, size: Math.max(1, props.maxRenderOptions), status: 1, keyword: keyword || undefined })
    remoteList.value = (page.list || []).map((p) => ({
      projectId: p.id,
      projectName: p.name,
      projectCode: p.code,
    }))
    if (props.autoSelectFirst && !props.multiple && !props.modelValue && remoteList.value.length > 0) {
      const first = remoteList.value[0].projectId
      emit('update:modelValue', first)
      emit('change', first)
    }
  } finally {
    if (showLoading) loading.value = false
  }
}


function onRemote(keyword: string): void {
  if (timer) clearTimeout(timer)
  timer = setTimeout(() => void load(keyword), 300)
}

function onUpdate(v: number | number[] | null): void {
  emit('update:modelValue', props.multiple ? normalizeMultiple(v) : v)
}

function onChange(v: number | number[] | null): void {
  emit('change', props.multiple ? normalizeMultiple(v) : v)
}

onMounted(() => void load())


defineExpose({ load })
</script>

<template>
  <el-select
    :model-value="boundValue()"
    filterable
    remote
    :remote-method="onRemote"
    :loading="loading"
    clearable
    :multiple="multiple"
    :collapse-tags="multiple"
    :collapse-tags-tooltip="multiple"
    :max-collapse-tags="multiple ? 1 : undefined"
    :placeholder="placeholder || t('common.selectProjectPlaceholder')"
    :style="{ width }"
    :disabled="disabled"
    :data-test="dataTest"
    :id="inputId"
    @update:model-value="onUpdate"
    @change="onChange"
  >
    <el-option v-for="p in renderedOptions" :key="p.projectId" :label="p.projectName" :value="p.projectId">
      <!-- flex layout with ellipsis on both segments: a long project name or
           code never overflows the option row (vision audit finding) -->
      <span class="tp-opt-name">{{ p.projectName }}</span>
      <span class="tp-opt-code">{{ p.projectCode }}</span>
    </el-option>
    <template #empty>
      <el-empty :image-size="40" :description="t('common.noData')" />
    </template>
  </el-select>
</template>

<style scoped>
/* Option row truncation (vision-audit fix): the name truncates with an
   ellipsis at a bounded width, the code stays pinned right. Pure span-level
   rules — the dropdown popper is teleported to <body>, so :deep selectors
   cannot reach the option <li> from a scoped component. */
.tp-opt-name {
  display: inline-block;
  max-width: 62%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}

.tp-opt-code {
  float: right;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}


:deep(.el-select__input:focus),
:deep(.el-select__inner:focus),
:deep(input:focus) {
  outline: none;
  box-shadow: none;
  border-color: transparent;
}
</style>
