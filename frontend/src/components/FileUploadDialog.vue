<template>
  <el-dialog
    :model-value="visible"
    :title="title"
    class="tp-dialog--md"
    destroy-on-close
    :close-on-click-modal="false"
    data-test="file-upload-dialog"
    @update:model-value="visible = $event"
  >
    <div
      class="file-upload-body file-upload-drop-host"
      :class="{ 'is-dragover': dragActive }"
      data-test="file-upload-drop-host"
      @dragenter.prevent="onHostDragEnter"
      @dragover.prevent="onHostDragOver"
      @dragleave="onHostDragLeave"
      @drop.prevent="onHostDrop"
    >
      <slot name="extra" />

      <!-- Blocking guidance (upload-set door): the reason the submit is
           withheld shows directly under the control that owns the
           requirement, so the reading order is prerequisite first, file
           second (vision audit 11-29: the row sat under the drop zone and
           read as part of it instead of as guidance for the selector). -->
      <div v-if="submitError" class="file-upload-hint" data-test="file-upload-hint">
        {{ submitError }}
      </div>

      <!-- Selection echo (R71): picking or dropping a file must be visible in
           the dialog itself — before this fix the only cue was the footer
           button unlocking, which reads as "the dialog does not react".
           Multiple mode renders one row per picked file with its own
           remove entry, plus a single clear-all exit. -->
      <div
        v-for="(f, i) in echoFiles"
        :key="`sel-${i}`"
        class="file-upload-selected"
        data-test="file-upload-selected"
      >
        <el-icon class="file-upload-selected-icon"><Document /></el-icon>
        <span class="file-upload-selected-name">{{ f.name }}</span>
        <span class="file-upload-selected-size">{{ formatSize(f.size) }}</span>
        <el-button
          text
          type="primary"
          size="small"
          data-test="file-upload-remove"
          @click="removeAt(i)"
        >{{ t('uploadDialog.removeFile') }}</el-button>
      </div>
      <div v-if="multiple && files.length > 1" class="file-upload-clear-row">
        <el-button
          text
          size="small"
          data-test="file-upload-clear-all"
          @click="clearAll"
        >{{ t('uploadDialog.clearAll') }}</el-button>
      </div>

      <!-- Partial-failure surface (R63): rejected files row out with
           name + reason + a one-click single-file retry; a bad file never
           voids its siblings. -->
      <div
        v-for="f in failures"
        :key="`fail-${f.index}`"
        class="file-upload-failure-row"
        data-test="file-upload-failure-row"
      >
        <span class="file-upload-failure-name">{{ f.fileName }}</span>
        <span class="file-upload-failure-reason">{{ f.reason }}</span>
        <el-button
          size="small"
          type="primary"
          text
          data-test="file-upload-retry"
          @click="retryFile(f)"
        >{{ t('uploadDialog.retryFile') }}</el-button>
      </div>

      <div class="file-upload-drop-wrap" data-test="file-upload-drop">
        <el-upload
          ref="uploadRef"
          drag
          :auto-upload="false"
          :accept="accept"
          :multiple="multiple"
          :show-file-list="false"
          :on-change="onFileChange"
        >
          <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
          <div class="el-upload__text">{{ t('uploadDialog.dropHint') }}</div>
          <template #tip>
            <div class="el-upload__tip">
              <slot name="tip">{{ tip }}</slot>
              <!-- Batch ceiling is declared before submit, not only at
                   rejection time. -->
              <div v-if="multiple" class="file-upload-batch-line" data-test="file-upload-batch-hint">
                {{ t('uploadDialog.batchMaxHint', { max: maxFiles }) }}
              </div>
            </div>
          </template>
        </el-upload>
      </div>

      <el-alert v-if="error" type="error" :closable="false" class="file-upload-error" data-test="file-upload-error">
        {{ error }}
      </el-alert>

      
      <div v-if="uploading" class="file-upload-progress-row" data-test="file-upload-progress">
        <el-progress :percentage="progress" :stroke-width="10" />
        <span class="text-secondary">{{ t('uploadDialog.uploading') }} {{ progress }}%</span>
      </div>
    </div>

    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button
        type="primary"
        :loading="uploading"
        :disabled="!files.length || !!submitError"
        data-test="file-upload-submit"
        @click="submit"
      >{{ submitText || t('components.uploadSubmit') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">

import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, type UploadFile, type UploadFiles, type UploadInstance } from 'element-plus'
import { Document, UploadFilled } from '@element-plus/icons-vue'

type ProgressFn = (percent: number) => void

/** One rejected file surfaced by the batch channel (mirrors the admin DTO). */
interface BatchFailureRow {
  index: number
  fileName: string
  reason: string
  messageKey?: string | null
  params?: unknown[]
}

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    title: string
    
    accept: string
    
    maxSizeMb?: number
    
    tip?: string
    submitText?: string
    /**
     * Optional blocking guidance from the host page: a non-empty message
     * keeps the submit door shut and shows the reason inside the dialog
     * (used by the document upload door to require a document set).
     */
    submitError?: string
    
    uploadFn: (file: File, onProgress: ProgressFn) => Promise<unknown>
    /**
     * Multi-select mode: when true the dialog keeps every picked file
     * instead of collapsing to one. Default false; the other four consumers
     * keep their proven single-file behavior untouched.
     */
    multiple?: boolean
    /** Client-side pick ceiling in multiple mode; the server ceiling is
     *  upload.batch.max-files and stays authoritative (hot-configurable). */
    maxFiles?: number
    /** Batch channel provided by the host (e.g. api.uploadDocumentsBatch).
     *  When set, multiple-mode submits post the whole selection once. */
    batchUploadFn?: (files: File[], onProgress: ProgressFn) => Promise<{
      total: number
      successCount: number
      failureCount: number
      failures?: BatchFailureRow[]
    }>
  }>(),
  { maxSizeMb: 50, tip: '', submitError: '', multiple: false, maxFiles: 50 },
)

const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  
  (e: 'uploaded', res: unknown): void
}>()

const { t } = useI18n()

const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

// Single source for the selection: one File slot in classic mode, an ordered
// set in multiple mode. `file` stays as the derived head so any external
// assumptions (none today) keep reading the same value.
const files = ref<File[]>([])
const failures = ref<BatchFailureRow[]>([])
const file = computed(() => files.value[0] ?? null)
const echoFiles = computed(() => (props.multiple ? files.value : files.value.slice(0, 1)))
const uploading = ref(false)
const progress = ref(0)
const error = ref('')
const uploadRef = ref<UploadInstance>()
const dragDepth = ref(0)
const dragActive = computed(() => dragDepth.value > 0)

function hasFiles(e: DragEvent): boolean {
  return Array.from(e.dataTransfer?.types ?? []).includes('Files')
}

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

watch(visible, (v) => {
  if (!v) {
    files.value = []
    failures.value = []
    uploading.value = false
    progress.value = 0
    error.value = ''
    dragDepth.value = 0
  }
})

// While the dialog is open, never let the browser hijack a file drop
// (opening the file in a tab reads as "the dialog crashed / did nothing").
// Capture phase only calls preventDefault, so the inner el-upload dragger
// still runs its own handlers untouched.
function guardGlobalFileDrag(e: DragEvent): void {
  if (hasFiles(e)) e.preventDefault()
}
watch(visible, (v) => {
  if (v) {
    document.addEventListener('dragover', guardGlobalFileDrag, true)
    document.addEventListener('drop', guardGlobalFileDrag, true)
  } else {
    document.removeEventListener('dragover', guardGlobalFileDrag, true)
    document.removeEventListener('drop', guardGlobalFileDrag, true)
  }
})
onBeforeUnmount(() => {
  document.removeEventListener('dragover', guardGlobalFileDrag, true)
  document.removeEventListener('drop', guardGlobalFileDrag, true)
})

// Whole-dialog drop target (R71): the dashed dragger used to be the only
// droppable rectangle, so dragging into the dialog body did nothing.
function onHostDragEnter(e: DragEvent): void {
  if (hasFiles(e)) dragDepth.value += 1
}
function onHostDragOver(e: DragEvent): void {
  if (hasFiles(e)) e.dataTransfer && (e.dataTransfer.dropEffect = 'copy')
}
function onHostDragLeave(): void {
  dragDepth.value = Math.max(0, dragDepth.value - 1)
}
function onHostDrop(e: DragEvent): void {
  dragDepth.value = 0
  const host = e.currentTarget as HTMLElement | null
  const target = e.target as HTMLElement | null
  // Drops landing on the dragger are already handled by el-upload itself
  // (the event bubbles here too) — do not double-process.
  if (host && target && host.contains(target) && target.closest('.el-upload')) return
  takeFiles(Array.from(e.dataTransfer?.files ?? []))
}

/**
 * Single intake path for every selection gesture (drop, picker, tests):
 * multiple mode keeps the whole set through the same per-file verdicts,
 * classic mode collapses to one file; one rule ladder, no second source.
 */
function takeFiles(list: File[]): void {
  if (props.multiple) {
    acceptMany(list)
  } else {
    acceptFile(list[0] ?? null)
  }
}

function rejectedByFormat(f: File): boolean {
  const lower = f.name.toLowerCase()
  return !props.accept
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean)
    .some((ext) => lower.endsWith(ext))
}

function acceptFile(f: File | null): void {
  error.value = ''
  files.value = []
  failures.value = []
  if (!f) return
  if (rejectedByFormat(f)) {
    const dot = f.name.lastIndexOf('.')
    const ext = dot >= 0 ? f.name.slice(dot).toLowerCase() : f.name
    error.value = t('uploadDialog.typeRejected', { ext })
    return
  }
  if (f.size > props.maxSizeMb * 1024 * 1024) {
    error.value = t('uploadDialog.sizeRejected', { mb: props.maxSizeMb })
    return
  }
  files.value = [f]
}

/**
 * Multi-select validation: every picked file is checked with the same
 * format/size verdicts as single mode — no second rule ladder — and the
 * client ceiling names both the limit and the carried count (R63). The
 * server ceiling upload.batch.max-files stays authoritative above this.
 */
function acceptMany(list: File[]): void {
  error.value = ''
  failures.value = []
  const good: File[] = []
  for (const f of list) {
    if (rejectedByFormat(f)) {
      const dot = f.name.lastIndexOf('.')
      const ext = dot >= 0 ? f.name.slice(dot).toLowerCase() : f.name
      error.value = t('uploadDialog.typeRejected', { ext })
      continue
    }
    if (f.size > props.maxSizeMb * 1024 * 1024) {
      error.value = t('uploadDialog.sizeRejected', { mb: props.maxSizeMb })
      continue
    }
    good.push(f)
  }
  if (good.length > props.maxFiles) {
    files.value = []
    error.value = t('uploadDialog.tooManyPicked', { max: props.maxFiles, count: good.length })
    return
  }
  files.value = good
}

function onFileChange(uploadFile: UploadFile, uploadFiles: UploadFiles): void {
  if (props.multiple) {
    // Element Plus hands the raw set through its internal list; take every
    // raw file observed on this change instead of collapsing to one.
    const raws = uploadFiles
      .map((u) => u.raw as File | undefined)
      .filter((r): r is File => r instanceof File)
    const picked = raws.length ? raws : ([uploadFile.raw as File | undefined].filter((r) => r instanceof File) as File[])
    acceptMany(picked)
    return
  }
  if (uploadFiles.length > 1) {
    uploadFiles.splice(0, uploadFiles.length - 1)
  }
  acceptFile(uploadFile.raw ?? null)
}

function removeAt(i: number): void {
  files.value = files.value.filter((_, idx) => idx !== i)
  if (!files.value.length) {
    uploadRef.value?.clearFiles()
    failures.value = []
  }
}

function clearAll(): void {
  files.value = []
  failures.value = []
  error.value = ''
  uploadRef.value?.clearFiles()
}

/**
 * Partial-failure retry: resend only the rejected file through the proven
 * single-file channel, then re-read the selection against what the batch
 * actually accepted (the batch's own index numbers refer to the selection).
 */
async function retryFile(row: BatchFailureRow): Promise<void> {
  const target = lastSelection.value[row.index - 1]
  uploading.value = true
  try {
    await props.uploadFn(target ?? { name: row.fileName } as File, (p) => { progress.value = p })
    failures.value = failures.value.filter((f) => f !== row)
    files.value = files.value.filter((_, idx) => idx !== row.index - 1)
    ElMessage.success(t('uploadDialog.retryOk', { name: row.fileName }))
  } catch (e) {
    ElMessage.error((e as Error).message || row.reason)
  } finally {
    uploading.value = false
  }
}

// Snapshot of the last submitted selection so failure rows can map their
// 1-based index back to the real File for a retry.
const lastSelection = ref<File[]>([])

async function submit(): Promise<void> {
  if (!files.value.length) return
  uploading.value = true
  progress.value = 0
  error.value = ''
  failures.value = []
  lastSelection.value = [...files.value]
  try {
    if (props.multiple && props.batchUploadFn) {
      const res = await props.batchUploadFn([...files.value], (p) => { progress.value = p })
      emit('uploaded', res)
      if (res.failureCount > 0 && Array.isArray(res.failures)) {
        // Siblings landed — keep the dialog open showing exactly what to fix.
        const bad = res.failures
        failures.value = bad
        files.value = files.value.filter((_, idx) => !bad.some((f) => f.index - 1 === idx))
      } else {
        visible.value = false
      }
      return
    }
    const res = await props.uploadFn(files.value[0], (p) => { progress.value = p })
    visible.value = false
    emit('uploaded', res)
  } catch (e) {
    const msg = (e as Error).message || t('uploadDialog.failUnknown')
    error.value = msg
    ElMessage.error(msg)
  } finally {
    uploading.value = false
  }
}

// Test seam: the intake path stays one function for real gestures and for
// headless fixtures (browsers refuse to synthesize a populated DataTransfer).
defineExpose({ takeFiles })
</script>

<style scoped>
/* Vertical rhythm inside the upload dialog is theme-token driven, not per-page:
   the extra-form row, the drop zone, the inline error and the progress row are
   adjacent blocks, so the shared band gap token carries every gap between them
   (previously the first two sat flush at 0px and each lower block patched its
   own margin-top). Single source = --tp-band-gap in theme.scss. */
.file-upload-body {
  display: flex;
  flex-direction: column;
  gap: var(--tp-band-gap);
}
/* Whole-dialog drop host (R71): a transparent dashed frame fills the dialog
   body at rest and lights up while a file drag hovers the dialog, so the
   droppable area is discoverable instead of being only the inner dragger
   rectangle.
   Negative-margin bleed removed (R81, 11-29 user report): Element Plus keeps
   the dialog inset on .el-dialog (root padding), so the body box is flush
   content area; the old `margin: -10px; padding: 10px` pushed the host box
   past the body's edges inside the theme-wide `overflow-y: auto` body. The
   top edge got clipped and the bottom leaked ~10px of scrollable area, which
   rendered as a permanent vertical scrollbar on a dialog holding three
   fields. Zero margin keeps the whole frame visible and spill-free. */
.file-upload-drop-host {
  border: 2px dashed transparent;
  border-radius: 8px;
  margin: 0;
  padding: 10px;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}
.file-upload-drop-host.is-dragover {
  border-color: var(--el-color-primary);
  background-color: var(--el-color-primary-light-9);
}
.file-upload-selected {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding: 8px 12px;
  border-radius: 6px;
  background: var(--el-fill-color-light);
}
.file-upload-selected-icon {
  color: var(--el-color-primary);
  flex: none;
}
.file-upload-selected-name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}
.file-upload-selected-size {
  flex: none;
  color: var(--tp-text-secondary);
  font-size: 12px;
}
.file-upload-drop-wrap {
  width: 100%;
}
/* Partial-failure rows: name + reason + retry, one row per rejected
   file so the fix path never reads as a generic "upload failed". */
.file-upload-failure-row {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding: 6px 12px;
  border-radius: 6px;
  background: var(--el-color-danger-light-9);
  font-size: 13px;
}
.file-upload-failure-name {
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.file-upload-failure-reason {
  flex: 1;
  min-width: 0;
  color: var(--el-color-danger);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.file-upload-clear-row {
  display: flex;
  justify-content: flex-end;
}
/* Blocking-guidance row: same rhythm as the error alert, softer tone because
   it is pre-submit guidance, not a failure that already happened. */
.file-upload-hint {
  padding: 6px 10px;
  border-radius: 6px;
  background: var(--el-color-warning-light-9);
  color: var(--el-color-warning);
  font-size: 13px;
}
/* Bottom rhythm: the Element Plus defaults (40px dragger
   padding, UA-driven tip margin) left a loose zone between the drop rect and
   the footer buttons on every consumer page. Pin the vertical padding tight
   and fix the hint margin so the format text sits directly above the action
   area. Display-only change in the shared component = single source. */
:deep(.el-upload-dragger) {
  padding: 24px 10px;
}
:deep(.el-dialog__footer) {
  padding-bottom: 20px;
}
:deep(.el-upload__tip) {
  margin-top: 8px;
  margin-bottom: 0;
}
.file-upload-progress-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.text-secondary {
  color: var(--tp-text-secondary);
  font-size: 12px;
  white-space: nowrap;
}
</style>
