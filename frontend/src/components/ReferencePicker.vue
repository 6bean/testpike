<script setup lang="ts">
// Shared "insert reference" door (single source for every surface that lets
// a user reference environment parameters, test data, credentials, step
// variables, login states or page elements).
//
// Contract:
// - token shapes are produced only through the model (referenceForms single
//   source), so an inserted token always passes the backend save gate;
// - the key list of every tab is read live from the owning door, never a
//   hard-coded catalog;
// - picking a login state emits a bind intent (the script role scope owns
//   it), it never inserts text;
// - when the host has no focused input the door shows the same guidance the
//   perf wizard chip gives and blocks insertion until the target is ready.
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { getProjectEnvs } from '@/api/project'
import { listDataFactories } from '@/api/dataFactory'
import { listCredentials } from '@/api/appauto'
import { listSessionStates } from '@/api/sessionState'
import { webElementPages } from '@/api/webElements'
import type { ReferenceSource } from '@/utils/referencePickerModel'
import {
  credRows,
  dataRows,
  elemRows,
  envRows,
  filterRows,
  insertableToken,
  sessionRows,
  varRows,
  visibleTabs,
  type PickerRow,
  type SessionRow,
} from '@/utils/referencePickerModel'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    projectId: number
    /** Variables visible at the cursor position (host step tree owns them). */
    visibleVars?: string[]
    /** Present only when the step defines them; keeps advanced tabs honest. */
    globalKeys?: string[]
    runKeys?: string[]
    /** False = the host has no focused input to receive the insertion. */
    targetReady?: boolean
    /** Tabs the host can act on; a host without a bind consumer drops SESSION. */
    sources?: ReferenceSource[]
  }>(),
  { visibleVars: () => [], globalKeys: () => [], runKeys: () => [], targetReady: true },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'insert', token: string): void
  (e: 'bindSession', row: SessionRow): void
}>()

const { t } = useI18n()

/** Guard for the worst-case scale rule: the list stays searchable, capped. */
const MAX_ROWS = 200

/** Sources whose rows arrive through live list doors (probed on open). */
const REMOTE_SOURCES = ['ENV', 'DATA', 'CRED', 'SESSION', 'ELEM'] as const
type RemoteSource = (typeof REMOTE_SOURCES)[number]

const active = ref<ReferenceSource | null>(null)
const keyword = ref('')
const probing = ref(false)
const loading = ref(false)
/** Row counts per remote source; absent = still loading or the read failed. */
const remoteCounts = ref<Partial<Record<RemoteSource, number>>>({})
const failedSources = ref(new Set<ReferenceSource>())
const rowsBySource = ref<Partial<Record<ReferenceSource, PickerRow[]>>>({})

const tabs = computed(() =>
  visibleTabs(
    {
      varCount: props.visibleVars.length,
      globalKeys: props.globalKeys,
      runKeys: props.runKeys,
      remoteCounts: remoteCounts.value,
    },
    props.sources,
  ),
)

function tabLabel(source: ReferenceSource): string {
  const map: Record<string, string> = {
    ENV: 'referencePicker.tabs.env',
    DATA: 'referencePicker.tabs.data',
    CRED: 'referencePicker.tabs.cred',
    VAR: 'referencePicker.tabs.var',
    SESSION: 'referencePicker.tabs.session',
    ELEM: 'referencePicker.tabs.elem',
    GLOBAL: 'referencePicker.tabs.global',
    RUN: 'referencePicker.tabs.run',
  }
  return t(map[source])
}

function localRows(source: ReferenceSource | null): PickerRow[] {
  if (source === 'VAR') return varRows(props.visibleVars)
  if (source === 'GLOBAL') return varRows(props.globalKeys)
  if (source === 'RUN') return varRows(props.runKeys)
  return (source && rowsBySource.value[source]) || []
}

const shownRows = computed(() =>
  filterRows(localRows(active.value), keyword.value).slice(0, MAX_ROWS),
)

/** Read one remote source through the same door its tab lists. */
async function fetchRows(source: RemoteSource): Promise<PickerRow[]> {
  if (source === 'ENV') return envRows(await getProjectEnvs(props.projectId))
  if (source === 'DATA') {
    const page = await listDataFactories({ projectId: props.projectId, page: 1, size: MAX_ROWS })
    return dataRows(page.list ?? [])
  }
  if (source === 'CRED') return credRows(await listCredentials(props.projectId, true))
  if (source === 'SESSION') return sessionRows(await listSessionStates(props.projectId))
  return elemRows(await webElementPages(props.projectId))
}

/**
 * Probe every allowed remote door once when the door opens. The same row
 * lists decide tab visibility, so no second count endpoint exists (single
 * source rule); a failed read keeps its tab because failure is not emptiness.
 */
async function probeDoors() {
  probing.value = true
  await Promise.all(
    REMOTE_SOURCES.filter((source) => !props.sources || props.sources.includes(source)).map(
      async (source) => {
        try {
          const rows = await fetchRows(source)
          rowsBySource.value[source] = rows
          remoteCounts.value[source] = rows.length
          failedSources.value.delete(source)
        } catch {
          failedSources.value.add(source)
        }
      },
    ),
  )
  probing.value = false
  if (!active.value || !tabs.value.includes(active.value)) active.value = tabs.value[0] ?? null
}

const activeFailed = computed(() => active.value !== null && failedSources.value.has(active.value))

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    keyword.value = ''
    rowsBySource.value = {}
    remoteCounts.value = {}
    failedSources.value = new Set()
    active.value = null
    void probeDoors()
  },
)

async function retryActive() {
  const source = active.value
  if (!source || !REMOTE_SOURCES.includes(source as RemoteSource)) return
  loading.value = true
  failedSources.value.delete(source)
  try {
    const rows = await fetchRows(source as RemoteSource)
    rowsBySource.value[source] = rows
    remoteCounts.value[source as RemoteSource] = rows.length
  } catch {
    failedSources.value.add(source)
  } finally {
    loading.value = false
  }
}

function onTabChange(name: string | number) {
  active.value = String(name) as ReferenceSource
}

function onPick(row: PickerRow) {
  const source = active.value
  if (!props.targetReady || !source) return
  if (source === 'SESSION') {
    emit('bindSession', row as SessionRow)
    emit('update:modelValue', false)
    return
  }
  const token = insertableToken(source, row.key)
  if (!token) return
  emit('insert', token)
  emit('update:modelValue', false)
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    class="tp-dialog--md"
    top="8vh"
    :close-on-click-modal="true"
    :append-to-body="true"
    data-test="reference-picker"
    @update:model-value="emit('update:modelValue', Boolean($event))"
  >
    <template #header>
      <span class="rp-title">{{ t('referencePicker.title') }}</span>
    </template>

    <el-alert
      v-if="!targetReady"
      class="rp-no-target"
      type="info"
      :closable="false"
      show-icon
      :title="t('referencePicker.noTarget')"
      data-test="ref-pick-no-target"
    />
    <div v-else-if="active === 'SESSION'" class="rp-session-hint" data-test="ref-pick-session-hint">
      {{ t('referencePicker.sessionHint') }}
    </div>

    <el-input
      v-model="keyword"
      class="rp-search"
      :placeholder="t('referencePicker.search')"
      clearable
      data-test="ref-pick-search"
    />

    <div class="rp-body">
      <div v-if="probing" class="rp-probing" v-loading="true" data-test="ref-pick-loading" />
      <el-empty
        v-else-if="tabs.length === 0"
        :description="t('referencePicker.allEmpty')"
        :image-size="60"
        data-test="ref-pick-empty"
      />
      <template v-else>
        <el-tabs :model-value="active" class="rp-tabs" @tab-change="onTabChange">
          <el-tab-pane
            v-for="tab in tabs"
            :key="tab"
            :name="tab"
            :label="tabLabel(tab)"
          >
            <!-- Only the active pane keeps rows mounted. Element Plus keeps
                 visited panes in the DOM, so without this gate every pane
                 would duplicate the active tab's row list (strict-mode
                 collisions and duplicated a11y nodes). -->
            <div v-if="tab === active" v-loading="loading" class="rp-rows" :data-test="`ref-pick-rows-${tab.toLowerCase()}`">
              <div class="rp-error" data-test="ref-pick-error" v-if="activeFailed">
                <span>{{ t('referencePicker.loadFailed') }}</span>
                <el-button size="small" type="primary" link @click="retryActive">
                  {{ t('referencePicker.retry') }}
                </el-button>
              </div>
              <template v-else>
                <button
                  v-for="row in shownRows"
                  :key="row.key"
                  type="button"
                  class="rp-row"
                  :disabled="!targetReady"
                  :data-test="`ref-pick-row-${row.key}`"
                  @click="onPick(row)"
                >
                  <span class="rp-row-label">{{ row.label }}</span>
                  <span v-if="row.sub" class="rp-row-sub">{{ row.sub }}</span>
                </button>
                <el-empty
                  v-if="!loading && shownRows.length === 0"
                  :description="t('referencePicker.empty')"
                  :image-size="60"
                  data-test="ref-pick-empty"
                />
              </template>
            </div>
          </el-tab-pane>
        </el-tabs>
      </template>
    </div>
  </el-dialog>
</template>

<style scoped>
.rp-title {
  font-weight: 600;
}
.rp-search {
  margin-bottom: 8px;
}
.rp-session-hint {
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
/* Height capped by the design: growth of rows scrolls inside the card,
   the dialog box itself never grows past this cap. */
.rp-body {
  max-height: 420px;
  display: flex;
  flex-direction: column;
}
.rp-tabs {
  flex: 1;
  min-height: 0;
}
.rp-rows {
  max-height: 320px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.rp-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 32px;
  padding: 4px 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: transparent;
  cursor: pointer;
  text-align: left;
  font: inherit;
  color: inherit;
}
.rp-row:hover:not(:disabled) {
  border-color: var(--el-color-primary);
}
.rp-row:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}
.rp-row-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.rp-error {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 12px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
</style>
