<template>
  <el-select
    class="shared-asset-picker"
    :model-value="modelValue ?? undefined"
    :size="size"
    filterable
    remote
    reserve-keyword
    :remote-method="onSearch"
    :loading="loading"
    :placeholder="placeholder"
    :data-test="dataTest"
    @visible-change="onVisibleChange"
    @change="onChange"
  >
    <template v-if="grouped">
      <el-option-group v-for="g in groups" :key="g.kind" :label="kindLabel(g.kind)">
        <el-option
          v-for="o in g.options"
          :key="o.assetRowId"
          :value="o.assetRowId"
          :label="optionLabel(o)"
          :data-test="`${optionTestPrefix}-${o.assetRowId}`"
        >
          <div class="sap-opt">
            <span class="sap-opt-name">{{ o.name }}</span>
            <span v-if="showOwnerVersion" class="sap-opt-meta">{{ ownerVersionText(o) }}</span>
          </div>
        </el-option>
      </el-option-group>
    </template>
    <template v-else>
      <el-option
        v-for="o in flatOptions"
        :key="o.assetRowId"
        :value="o.assetRowId"
        :label="optionLabel(o)"
        :data-test="`${optionTestPrefix}-${o.assetRowId}`"
      >
        <div class="sap-opt">
          <span class="sap-opt-name">{{ o.name }}</span>
          <span v-if="showOwnerVersion" class="sap-opt-meta">{{ ownerVersionText(o) }}</span>
        </div>
      </el-option>
    </template>
    <el-option
      v-if="statusHint"
      :value="null"
      disabled
      :label="statusHint"
      data-test="shared-asset-picker-hint"
    />
  </el-select>
</template>

<script setup lang="ts">
/**
 * Shared-asset picker, one implementation for every screen that selects a pool
 * asset (step editor overlay, journey target). The option set comes from the
 * admin pool list with server-side keyword search, so a picker is never limited
 * to whatever one preloaded page happened to contain; when the first page is
 * shorter than the total, the list says so instead of quietly dropping rows.
 * Row shapes, published-head filtering and insert descriptors stay in
 * utils/assetRef (R40) — this component only drives the query and renders.
 */
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { getSharedAsset, listSharedAssets } from '@/api/sharedAsset'
import {
  buildAssetGroups,
  type AssetOption,
  type AssetRowLike,
} from '@/utils/assetRef'
import { buildSharedAssetQuery, sharedAssetPickerHint } from '@/utils/sharedAssetQuery'

const props = withDefaults(
  defineProps<{
    modelValue: number | null
    kind?: string
    grouped?: boolean
    size?: 'small' | 'default' | 'large'
    placeholder: string
    dataTest?: string
    optionTestPrefix?: string
    showOwnerVersion?: boolean
    pageSize?: number
  }>(),
  {
    kind: '',
    grouped: false,
    size: 'default',
    dataTest: 'shared-asset-picker',
    optionTestPrefix: 'shared-asset-option',
    showOwnerVersion: true,
    pageSize: 200,
  },
)

const emit = defineEmits<{
  'update:modelValue': [value: number | null]
  picked: [option: AssetOption]
}>()

const { t } = useI18n()

const rows = ref<AssetRowLike[]>([])
const loading = ref(false)
const total = ref(0)
const keyword = ref('')
const loadedOnce = ref(false)
const resolvedLabel = ref('')
let requestSeq = 0

const groups = computed(() => buildAssetGroups(rows.value))
const flatOptions = computed(() => groups.value.flatMap((g) => g.options))

const statusHint = computed(() => {
  const hint = sharedAssetPickerHint({
    loading: loading.value,
    keyword: keyword.value,
    shown: rows.value.length,
    total: total.value,
  })
  if (hint === 'no-match') return t('asset.pickerNoMatch', { keyword: keyword.value })
  if (hint === 'truncated') {
    return t('asset.pickerTruncated', { total: total.value, shown: rows.value.length })
  }
  return ''
})

function kindLabel(kind: string): string {
  return t(`asset.kind.${kind}`)
}

function ownerVersionText(o: AssetOption): string {
  return t('stepTree.assetRefOwnerVersion', { owner: o.ownerProjectName, version: o.assetVersion })
}

function optionLabel(o: AssetOption): string {
  return props.showOwnerVersion
    ? `${o.name} · ${o.ownerProjectName} · v${o.assetVersion}`
    : o.name
}

async function query(term: string): Promise<void> {
  const seq = ++requestSeq
  loading.value = true
  try {
    const page = await listSharedAssets(
      buildSharedAssetQuery({ kind: props.kind, keyword: term, pageSize: props.pageSize }),
    )
    if (seq !== requestSeq) return
    rows.value = page.list ?? []
    total.value = page.total ?? rows.value.length
    loadedOnce.value = true
  } catch {
    if (seq !== requestSeq) return
    // A failed catalog read keeps the last good option set; the select stays usable.
    ElMessage.warning(t('asset.pickerLoadFailed'))
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function onVisibleChange(visible: boolean): void {
  if (visible && !loadedOnce.value) void query('')
}

function onSearch(term: string): void {
  keyword.value = term
  void query(term)
}

function onChange(value: number | null): void {
  emit('update:modelValue', value ?? null)
  const hit = flatOptions.value.find((o) => o.assetRowId === value)
  if (hit) {
    emit('picked', hit)
  } else if (value !== null && value !== undefined) {
    void resolveSelected(value)
  }
}

/**
 * Edited rows arrive with an id but no catalog page loaded yet; read that one
 * row so the closed select shows its name instead of a bare number.
 */
async function resolveSelected(id: number): Promise<void> {
  const row = await readRow(id)
  if (row && !rows.value.some((r) => r.id === row.id)) {
    rows.value = [row, ...rows.value]
  }
}

async function readRow(id: number): Promise<AssetRowLike | null> {
  try {
    return await getSharedAsset(id)
  } catch {
    return null
  }
}

watch(
  () => props.modelValue,
  async (value) => {
    if (value === null || value === undefined) {
      resolvedLabel.value = ''
      return
    }
    const known = flatOptions.value.find((o) => o.assetRowId === value)
    if (known) {
      resolvedLabel.value = optionLabel(known)
      return
    }
    const row = await readRow(value)
    if (row) {
      if (!rows.value.some((r) => r.id === row.id)) rows.value = [row, ...rows.value]
      resolvedLabel.value = row.name
    }
  },
  { immediate: true },
)

defineExpose({ reload: () => query(keyword.value) })
</script>

<style scoped>
.sap-opt {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}
.sap-opt-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sap-opt-meta {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
