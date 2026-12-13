<!--
 Side-by-side comparison of one picture-text candidate : the picture,
 the matched chapter's source text and the generated summary in ONE window,
 so the reviewer compares the three faces at once instead of hopping between
 dialogs. Answering stays one click inside this window (accept / reject) and
 a missing face offers its own fill-in entry (re-parse the document), so the
 comparison never dead-ends.
 Geometry is constant (fixed pane height, three columns) — long chapters
 scroll inside their own pane and never stretch the dialog.
-->
<template>
  <el-dialog
    v-model="visible"
    :title="t('document.imgQueue.compareTitle', { name: row?.fileName || '-' })"
    class="tp-dialog--xl"
    append-to-body
    data-test="img-compare-dialog"
    @closed="onClosed"
  >
    <div class="compare-meta">
      <span data-test="img-compare-chapter">
        {{ t('document.imgQueue.colChapter') }}：{{ row?.chapter || '-' }}
      </span>
      <el-tag size="small" :type="row?.channel === 'anchor' ? 'success' : 'info'" data-test="img-compare-channel">
        {{ channelLabel }}
      </el-tag>
      <span data-test="img-compare-confidence">
        {{ t('document.imgQueue.colConfidence') }}：{{ confidenceText }}
      </span>
    </div>

    <el-tabs v-model="activeTab" class="compare-tabs" data-test="img-compare-tabs">
    <el-tab-pane :label="t('document.imgQueue.compareTabCompare')" name="compare">
    <div class="compare-grid">
      <!-- pane 1: the picture itself -->
      <section class="compare-pane" data-test="img-compare-pane-image">
        <header class="compare-pane__head">{{ t('document.imgQueue.comparePaneImage') }}</header>
        <div class="compare-pane__body compare-pane__body--center">
          <el-image
            v-if="pictureUrl"
            :src="pictureUrl"
            :preview-src-list="[pictureUrl]"
            preview-teleported
            fit="contain"
            class="compare-picture"
            data-test="img-compare-picture"
          />
          <el-skeleton v-else-if="pictureLoading" :rows="4" animated />
          <div v-else class="compare-missing" data-test="img-compare-image-fail">
            <span>{{ t('document.imgQueue.compareImageFail') }}</span>
            <el-button link type="primary" size="small" @click="loadPicture">
              {{ t('document.imgQueue.compareRetry') }}
            </el-button>
          </div>
        </div>
      </section>

      <!-- pane 2: the matched chapter's source text -->
      <section class="compare-pane" data-test="img-compare-pane-doc">
        <header class="compare-pane__head">{{ t('document.imgQueue.comparePaneDoc') }}</header>
        <div class="compare-pane__body">
          <el-skeleton v-if="docLoading" :rows="5" animated />
          <template v-else-if="chunk && chunk.found !== false">
            <div class="compare-doc-chapter" data-test="img-compare-doc-chapter">
              {{ chunk.chapter }} · {{ t('document.imgQueue.compareDocSeq', { n: chunk.seq }) }}
            </div>
            <p v-for="(nb, i) in chunk.preceding || []" :key="`pre-${i}`" class="compare-doc-pre">
              {{ nb.content }}
            </p>
            <p class="compare-doc-text" data-test="img-compare-doc-text">{{ chunk.content }}</p>
          </template>
          <div v-else class="compare-missing" data-test="img-compare-doc-missing">
            <span>{{ t('document.imgQueue.compareDocMissing') }}</span>
          </div>
        </div>
      </section>

      <!-- pane 3: the generated summary -->
      <section class="compare-pane" data-test="img-compare-pane-summary">
        <header class="compare-pane__head">{{ t('document.imgQueue.comparePaneSummary') }}</header>
        <div class="compare-pane__body">
          <p v-if="row?.summary" class="compare-doc-text" data-test="img-compare-summary-text">
            {{ row.summary }}
          </p>
          <div v-else class="compare-missing" data-test="img-compare-summary-missing">
            <span>{{ t('document.imgQueue.compareSummaryMissing') }}</span>
            <el-button
              link
              type="primary"
              size="small"
              :loading="filling"
              :disabled="!docId || filling"
              data-test="img-compare-fill-btn"
              @click="fillSummary"
            >{{ t('document.imgQueue.compareFill') }}</el-button>
          </div>

          <!-- Words the picture carries but the summary never wrote: a
               deterministic comparison against the archived OCR text (no model
               call). Each word is one click away from the supplement box. -->
          <div v-if="gapKeywords.length" class="compare-gap" data-test="img-compare-gap">
            <div class="compare-gap__head">
              <span class="compare-gap__title" data-test="img-compare-gap-title">
                {{ t('document.imgQueue.compareGapTitle', { n: gapKeywords.length }) }}
              </span>
              <span class="compare-hint" data-test="img-compare-gap-source">{{ t('document.imgQueue.compareGapSource') }}</span>
            </div>
            <div class="compare-gap__chips">
              <el-button
                v-for="word in gapKeywords"
                :key="word"
                size="small"
                text
                type="primary"
                class="compare-gap__chip"
                :title="t('document.imgQueue.compareGapAdopt')"
                :disabled="!canWrite"
                data-test="img-compare-gap-word"
                @click="adoptKeyword(word)"
              >{{ word }}</el-button>
            </div>
          </div>
          <p v-else-if="gapReasonText" class="compare-note" data-test="img-compare-gap-reason">
            {{ gapReasonText }}
          </p>

          <!-- Reviewer supplement: the card is structural, so what the picture
               says beyond it is written here and travels with the attach. -->
          <div class="compare-supplement" data-test="img-compare-supplement">
            <div class="compare-supplement__head">
              <span>{{ t('document.imgQueue.comparePaneSupplement') }}</span>
              <el-button
                v-if="canWrite && !editingSupplement"
                link
                type="primary"
                size="small"
                data-test="img-compare-supplement-edit"
                @click="startSupplement"
              >{{ supplement ? t('document.imgQueue.compareSupplementEdit') : t('document.imgQueue.compareSupplementAdd') }}</el-button>
            </div>
            <template v-if="editingSupplement">
              <el-input
                v-model="supplementDraft"
                type="textarea"
                :rows="4"
                maxlength="4000"
                show-word-limit
                ref="supplementInputRef"
                data-test="img-compare-supplement-input"
              />
              <div class="compare-supplement__actions">
                <el-button size="small" :disabled="savingSupplement" @click="editingSupplement = false">
                  {{ t('common.cancel') }}
                </el-button>
                <el-button
                  size="small"
                  type="primary"
                  :loading="savingSupplement"
                  data-test="img-compare-supplement-save"
                  @click="saveSupplement"
                >{{ t('document.imgQueue.compareSupplementSave') }}</el-button>
              </div>
            </template>
            <p v-else-if="supplement" class="compare-doc-text" data-test="img-compare-supplement-text">
              {{ supplement }}
            </p>
            <p v-else class="compare-note" data-test="img-compare-supplement-empty">
              {{ t('document.imgQueue.compareSupplementEmpty') }}
            </p>
          </div>
        </div>
      </section>
    </div>
    </el-tab-pane>

    <!-- OCR text layer: the characters the engine actually read off the
         picture, shown next to the summary so the two can be cross-checked.
         The queue row carries only the archive state and a count; the full
         text of this one row is read through its own door when the tab opens. -->
    <el-tab-pane name="ocr">
      <template #label>
        <span data-test="img-compare-tab-ocr">{{ t('document.imgQueue.compareTabOcr') }}</span>
      </template>
      <div class="compare-pane compare-pane--ocr" data-test="img-compare-pane-ocr">
        <header class="compare-pane__head">
          <span>{{ t('document.imgQueue.comparePaneOcr') }}</span>
          <span class="compare-pane__tools">
            <span v-if="ocrView && ocrView.status === 1" class="compare-hint" data-test="img-compare-ocr-meta">
              {{ t('document.imgQueue.compareOcrMeta', { engine: ocrView.engine || '-', chars: ocrView.textChars }) }}
            </span>
            <el-button
              v-if="ocrView && ocrView.status === 1"
              link
              type="primary"
              size="small"
              data-test="img-compare-ocr-copy"
              @click="copyOcrText"
            >{{ t('document.imgQueue.compareOcrCopy') }}</el-button>
          </span>
        </header>
        <div class="compare-pane__body">
          <el-skeleton v-if="ocrLoading" :rows="6" animated />
          <p v-else-if="ocrView && ocrView.status === 1" class="compare-doc-text compare-ocr-text" data-test="img-compare-ocr-text">{{ ocrView.text }}</p>
          <div v-else-if="ocrView" class="compare-missing" data-test="img-compare-ocr-error">
            <span>{{ ocrMissText }}</span>
            <el-button
              link
              type="primary"
              size="small"
              :disabled="!docId || filling"
              :loading="filling"
              @click="fillSummary"
            >{{ t('document.imgQueue.compareOcrRetry') }}</el-button>
          </div>
          <div v-else-if="ocrRefusal" class="compare-missing" data-test="img-compare-ocr-error">
            <span>{{ ocrRefusal }}</span>
            <el-button link type="primary" size="small" @click="reloadOcr">
              {{ t('document.imgQueue.compareOcrReload') }}
            </el-button>
          </div>
          <div v-else class="compare-missing" data-test="img-compare-ocr-missing">
            <span>{{ ocrNotArchivedText }}</span>
            <el-button
              link
              type="primary"
              size="small"
              :disabled="!docId || filling"
              :loading="filling"
              @click="fillSummary"
            >{{ t('document.imgQueue.compareOcrRetry') }}</el-button>
          </div>
        </div>
      </div>
    </el-tab-pane>
    </el-tabs>

    <template #footer>
      <div class="compare-footer">
        <span class="compare-hint">{{ t('document.imgQueue.compareHint') }}</span>
        <span class="compare-actions">
          <template v-if="row?.status === 'pending_confirm'">
            <el-button
              type="primary"
              :disabled="!canWrite || !!answering"
              :loading="answering === 'confirm'"
              data-test="img-compare-accept-btn"
              @click="answer('confirm')"
            >{{ t('document.imgQueue.confirmBtn') }}</el-button>
            <el-button
              type="warning"
              plain
              :disabled="!canWrite || !!answering"
              :loading="answering === 'reject'"
              data-test="img-compare-reject-btn"
              @click="answer('reject')"
            >{{ t('document.imgQueue.rejectBtn') }}</el-button>
          </template>
          <el-button
            type="primary"
            plain
            :disabled="!canWrite || rerunning"
            :loading="rerunning"
            data-test="img-compare-rerun-btn"
            @click="rerunPicture"
          >{{ t('document.imgQueue.rerunBtn') }}</el-button>
          <el-button data-test="img-compare-close-btn" @click="visible = false">
            {{ t('common.close') }}
          </el-button>
        </span>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { bizErrorMsg } from '@/utils/bizError'
import {
  confirmImageLink,
  fetchImageLinkOcrText,
  fetchImageLinkViewUrl,
  getDocumentChunk,
  reparseDocument,
  rejectImageLink,
  rerunImageLinkTranscription,
  saveImageLinkSupplement,
  type DocumentChunk,
  type ImageLinkOcrText,
  type ImageLinkQueueRow,
} from '@/api/document'

const props = defineProps<{
  modelValue: boolean
  docId: number | null
  row: ImageLinkQueueRow | null
  canWrite: boolean
}>()
const emit = defineEmits<{
  'update:modelValue': [boolean]
  /** The row was answered or the document re-parsed: the queue re-reads itself. */
  changed: []
}>()

const { t } = useI18n()
const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

const pictureUrl = ref('')
const pictureLoading = ref(false)
const chunk = ref<DocumentChunk | null>(null)
const docLoading = ref(false)
const answering = ref<'confirm' | 'reject' | ''>('')
/** Single-picture rerun in flight; the dialog closes once the run is submitted. */
const rerunning = ref(false)
const filling = ref(false)
/** Reviewer supplement: shown when stored, editable in place (write gate = verdict gate). */
const supplement = ref('')
const supplementDraft = ref('')
const editingSupplement = ref(false)
const savingSupplement = ref(false)
/** Focus target so a gap word click lands the caret in the supplement box. */
const supplementInputRef = ref<{ focus: () => void } | null>(null)
/** Comparison face vs the archived OCR text layer of the same row. */
const activeTab = ref<'compare' | 'ocr'>('compare')
const ocrView = ref<ImageLinkOcrText | null>(null)
const ocrLoading = ref(false)
const ocrLoaded = ref(false)
const ocrRefusal = ref('')

const channelLabel = computed(() => {
  const channel = props.row?.channel
  if (channel === 'anchor') return t('document.imgQueue.channelAnchor')
  if (channel === 'semantic') return t('document.imgQueue.channelSemantic')
  return channel || '-'
})
const confidenceText = computed(() => {
  const value = props.row?.confidence
  return typeof value === 'number' ? `${Math.round(value * 100)}%` : '-'
})

/** Two honest miss shapes: the engine read nothing usable, or the read itself failed. */
const ocrMissText = computed(() => {
  const view = ocrView.value
  if (!view) return ''
  if (view.status === 3) return t('document.imgQueue.compareOcrFailed', { reason: view.error || '-' })
  return t('document.imgQueue.compareOcrEmpty')
})
/** Never archived: the queue row's own state answers, naming the switch and the way to turn it on. */
const ocrNotArchivedText = computed(() =>
  t('errors.document.imageLink.ocr_not_archived', [props.row?.linkId ?? '-']))

/** Words the picture carries but the summary never wrote (read on dialog open). */
const gapKeywords = computed(() => ocrView.value?.missingKeywords || [])
/** An empty gap list names its own cause, so a blank section is never a dead end. */
const gapReasonText = computed(() => {
  if (!props.row) return ''
  if (props.row.ocrStatus == null) return t('document.imgQueue.compareGapNoOcr')
  const view = ocrView.value
  if (!view || gapKeywords.value.length) return ''
  if (view.missingReason === 'no-ocr-text') return t('document.imgQueue.compareGapNoOcr')
  if (view.missingReason === 'no-summary') return t('document.imgQueue.compareGapNoSummary')
  return ''
})

/** Picture read: one signed url per open, so a stale dialog never holds an expired link. */
async function loadPicture(): Promise<void> {
  if (!props.docId || !props.row) return
  pictureLoading.value = true
  try {
    pictureUrl.value = await fetchImageLinkViewUrl(props.docId, props.row.linkId)
  } catch {
    pictureUrl.value = ''
  } finally {
    pictureLoading.value = false
  }
}

async function loadDoc(): Promise<void> {
  if (!props.docId || !props.row) return
  docLoading.value = true
  try {
    chunk.value = await getDocumentChunk(props.docId, props.row.chunkId)
  } catch {
    chunk.value = null
  } finally {
    docLoading.value = false
  }
}

/**
   * Archived OCR text of the row under review, read on demand when the text tab
   * opens. A row whose queue state says nothing was ever archived answers from
   * that state instead of firing a door that can only refuse.
   */
async function loadOcr(): Promise<void> {
  if (ocrLoaded.value) return
  ocrLoaded.value = true
  ocrRefusal.value = ''
  if (!props.docId || !props.row || props.row.ocrStatus == null) return
  ocrLoading.value = true
  try {
    ocrView.value = await fetchImageLinkOcrText(props.docId, props.row.linkId)
  } catch (e: unknown) {
    ocrRefusal.value = bizErrorMsg(e, t('document.imgQueue.compareOcrReadFail'))
  } finally {
    ocrLoading.value = false
  }
}

/** Re-ask the text door after a transient read failure. */
function reloadOcr(): void {
  ocrLoaded.value = false
  ocrView.value = null
  void loadOcr()
}

/** Copy the whole text in one click, so it can be pasted next to the summary. */
async function copyOcrText(): Promise<void> {
  const text = ocrView.value?.text || ''
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(t('document.imgQueue.compareOcrCopied'))
  } catch {
    ElMessage.warning(t('document.imgQueue.compareOcrCopyFail'))
  }
}

/** Open the supplement editor with what is stored (or empty). */
function startSupplement(): void {
  supplementDraft.value = supplement.value
  editingSupplement.value = true
}

/**
 * Fold one missing word into the reviewer supplement: open the editor if it is
 * closed, append on its own line (no duplicate), and put the caret there so
 * the reviewer keeps typing instead of hunting for the box.
 */
function adoptKeyword(word: string): void {
  if (!props.canWrite || !word) return
  if (!editingSupplement.value) startSupplement()
  const lines = supplementDraft.value.split('\n').map((line) => line.trim())
  if (!lines.includes(word)) {
    supplementDraft.value = supplementDraft.value.trim()
      ? `${supplementDraft.value.replace(/\s+$/, '')}\n${word}`
      : word
  }
  void nextTick(() => supplementInputRef.value?.focus())
}

/**
 * Save the reviewer supplement: the text lands on the picture asset and is
 * merged into downstream generation, so a blank text clears it on purpose.
 */
async function saveSupplement(): Promise<void> {
  if (!props.docId || !props.row || savingSupplement.value) return
  savingSupplement.value = true
  try {
    const saved = await saveImageLinkSupplement(props.docId, props.row.linkId, supplementDraft.value)
    supplement.value = saved || ''
    editingSupplement.value = false
    ElMessage.success(t('document.imgQueue.compareSupplementSaved'))
    emit('changed')
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.compareSupplementSaveFail')))
  } finally {
    savingSupplement.value = false
  }
}

/** One-click fill-in for a missing summary: re-parse the document through its own door. */
async function fillSummary(): Promise<void> {
  if (!props.docId || filling.value) return
  filling.value = true
  try {
    await reparseDocument(props.docId)
    ElMessage.success(t('document.imgQueue.compareFillDone'))
    emit('changed')
    visible.value = false
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.compareFillFail')))
  } finally {
    filling.value = false
  }
}

/** Single-picture rerun of the row under review: only this picture regenerates. */
async function rerunPicture(): Promise<void> {
  if (!props.docId || !props.row || rerunning.value) return
  rerunning.value = true
  try {
    await rerunImageLinkTranscription(props.docId, props.row.linkId)
    ElMessage.success(t('document.imgQueue.rerunOk', { file: props.row.fileName }))
    emit('changed')
    visible.value = false
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.rerunFail', { file: props.row.fileName })))
  } finally {
    rerunning.value = false
  }
}

/** One-click verdict inside the comparison: no need to reopen the queue. */
async function answer(door: 'confirm' | 'reject'): Promise<void> {
  if (!props.docId || !props.row || answering.value) return
  answering.value = door
  try {
    if (door === 'confirm') {
      await confirmImageLink(props.docId, props.row.linkId)
      ElMessage.success(t('document.imgQueue.confirmOk', {
        file: props.row.fileName, chapter: props.row.chapter || '-',
      }))
    } else {
      await rejectImageLink(props.docId, props.row.linkId)
      ElMessage.success(t('document.imgQueue.rejectOk', { file: props.row.fileName }))
    }
    emit('changed')
    visible.value = false
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.answerFail')))
  } finally {
    answering.value = ''
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      pictureUrl.value = ''
      chunk.value = null
      supplement.value = props.row?.supplement || ''
      supplementDraft.value = ''
      editingSupplement.value = false
      activeTab.value = 'compare'
      ocrView.value = null
      ocrRefusal.value = ''
      ocrLoaded.value = false
      void loadPicture()
      void loadDoc()
      // The gap list under the summary rides the same archived-text door, so
      // it is read on open rather than waiting for the text tab.
      void loadOcr()
    }
  },
)

/** The text door fires only when the reviewer actually opens the text tab. */
watch(activeTab, (tab) => {
  if (tab === 'ocr') void loadOcr()
})

function onClosed(): void {
  pictureUrl.value = ''
  chunk.value = null
  supplement.value = ''
  supplementDraft.value = ''
  editingSupplement.value = false
  activeTab.value = 'compare'
  ocrView.value = null
  ocrRefusal.value = ''
  ocrLoaded.value = false
}
</script>

<style scoped>
.compare-meta {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.compare-grid {
  display: grid;
  /* minmax(0, …) keeps long unbreakable content (URLs, wide tables) inside its
     own pane instead of forcing the whole grid wider than the dialog. */
  grid-template-columns: minmax(0, 1.05fr) minmax(0, 1.1fr) minmax(0, 1fr);
  gap: 12px;
}
.compare-pane {
  display: flex;
  flex-direction: column;
  /* Fixed at the ordinary scale, shrinks with the window so the dialog body
     never scrolls as a whole (each pane keeps its own scroll). */
  height: min(440px, max(180px, calc(85vh - 230px)));
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  overflow: hidden;
  background: var(--el-fill-color-blank);
}
/* The text tab rides one pane under the tab strip, so its height pays for it. */
.compare-pane--ocr {
  height: min(440px, max(180px, calc(85vh - 276px)));
}
.compare-pane__head {
  flex: none;
  padding: 8px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  background: var(--el-fill-color-light);
}
.compare-pane--ocr .compare-pane__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.compare-pane__tools {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-weight: 400;
}
.compare-ocr-text {
  font-variant-numeric: tabular-nums;
}
.compare-pane__body {
  flex: 1;
  min-height: 0;
  padding: 12px;
  overflow: auto;
}
.compare-pane__body--center {
  display: flex;
  align-items: center;
  justify-content: center;
}
.compare-picture {
  max-width: 100%;
  max-height: 100%;
}
.compare-doc-chapter {
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.compare-doc-pre {
  margin: 0 0 8px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-placeholder);
  white-space: pre-wrap;
  word-break: break-word;
}
.compare-doc-text {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-word;
}
.compare-missing {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.compare-note {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.compare-gap {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--el-border-color-light);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.compare-gap__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}
.compare-gap__title {
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.compare-gap__chips {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.compare-gap__chip {
  margin: 0;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
}
.compare-supplement {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--el-border-color-light);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.compare-supplement__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}
.compare-supplement__actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.compare-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.compare-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.compare-actions {
  display: inline-flex;
  gap: 8px;
}
</style>
