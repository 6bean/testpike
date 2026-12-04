<!--
  Picture-text confirmation queue (T743c): one document's image-text match
  candidates, answered with one click per row. Low-confidence semantic picks
  land here instead of being attached silently; the ledger (core) owns
  ordering, page clamping and refusals — this face only mirrors them.
  Geometry is constant (fixed width + capped table height) so hundreds of
  candidates never stretch the dialog (worst-case scale rule).
-->
<template>
  <el-dialog
    v-model="visible"
    :title="t('document.imgQueue.title', { name: docName || `#${docId ?? '-'}` })"
    class="tp-dialog--lg"
    data-test="img-queue-dialog"
    @closed="onClosed"
  >
    <div class="img-queue-toolbar">
      <el-radio-group
        v-model="status"
        size="small"
        data-test="img-queue-status-filter"
        @change="load(1)"
      >
        <el-radio-button value="pending_confirm">{{ t('document.imgQueue.statusPending') }}</el-radio-button>
        <el-radio-button value="linked">{{ t('document.imgQueue.statusLinked') }}</el-radio-button>
        <el-radio-button value="rejected">{{ t('document.imgQueue.statusRejected') }}</el-radio-button>
      </el-radio-group>
      <div class="img-queue-toolbar-actions">
        <el-button
          size="small"
          data-test="img-queue-vision-ledger-btn"
          @click="visionOpen = true"
        >{{ t('document.visionLedger.entry') }}</el-button>
        <el-button
          :icon="Refresh"
          size="small"
          data-test="img-queue-refresh-btn"
          @click="load()"
        >{{ t('document.refresh') }}</el-button>
      </div>
    </div>

    <el-table
      v-loading="loading"
      border
      :data="rows"
      row-key="linkId"
      max-height="430"
      class="data-table"
      data-test="img-queue-table"
    >
      <el-table-column :label="t('document.imgQueue.colPicture')" min-width="150"
        data-test="img-queue-col-picture">
        <template #default="{ row }">
          <el-tooltip :content="t('document.imgQueue.viewOriginal')" placement="top">
            <el-button
              link
              type="primary"
              size="small"
              class="img-queue-picture"
              :loading="viewing[row.linkId] === 'loading'"
              data-test="img-queue-picture-link"
              @click="openOriginal(row)"
            >{{ row.fileName }}</el-button>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column :label="t('document.imgQueue.colSummary')" min-width="230">
        <template #default="{ row }">
          <span class="img-queue-summary" data-test="img-queue-summary">{{ row.summary || t('document.imgQueue.summaryMissing') }}</span>
          <el-tag
            v-if="row.supplement"
            size="small"
            type="warning"
            class="img-queue-supplement-mark"
            data-test="img-queue-supplement-mark"
          >{{ t('document.imgQueue.supplementMark') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('document.imgQueue.colChapter')" min-width="140"
        data-test="img-queue-col-chapter">
        <template #default="{ row }">
          <el-tooltip :content="t('document.imgQueue.compareTooltip')" placement="top">
            <el-button
              link
              type="primary"
              size="small"
              class="img-queue-chapter"
              data-test="img-queue-chapter-link"
              @click="openCompare(row)"
            >{{ row.chapter || '-' }}</el-button>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column :label="t('document.imgQueue.colChannel')" width="110" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="row.channel === 'anchor' ? 'success' : 'info'" data-test="img-queue-channel">
            {{ channelLabel(row.channel) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('document.imgQueue.colConfidence')" width="90" align="right">
        <template #default="{ row }">
          <span data-test="img-queue-confidence">{{ Math.round(row.confidence * 100) }}%</span>
        </template>
      </el-table-column>
      <el-table-column prop="createdAt" :label="t('document.imgQueue.colTime')" width="160" align="center">
        <template #default="{ row }">{{ row.createdAt ? formatLocalDateTime(row.createdAt) : '-' }}</template>
      </el-table-column>
      <el-table-column :label="t('document.imgQueue.colRerun')" width="110" align="center">
        <template #default="{ row }">
          <el-tooltip
            :disabled="canWrite"
            :content="t('document.imgQueue.gateHint')"
            placement="top"
          >
            <span>
              <el-tag
                v-if="rerunning[row.linkId]"
                size="small"
                type="info"
                data-test="img-queue-rerun-pending"
              >{{ t('document.imgQueue.rerunInFlight') }}</el-tag>
              <el-button
                v-else
                link
                type="primary"
                size="small"
                :disabled="!canWrite || !!busy[row.linkId]"
                data-test="img-queue-rerun-btn"
                @click="rerun(row)"
              >{{ t('document.imgQueue.rerunBtn') }}</el-button>
            </span>
          </el-tooltip>
        </template>
      </el-table-column>
      <el-table-column :label="t('document.operation')" width="150" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === 'pending_confirm'">
            <el-tooltip
              :disabled="canWrite"
              :content="t('document.imgQueue.gateHint')"
              placement="top"
            >
              <span class="img-queue-actions">
                <el-button
                  type="primary"
                  size="small"
                  plain
                  :disabled="!canWrite || busy[row.linkId]"
                  :loading="busy[row.linkId] === 'confirm'"
                  data-test="img-queue-confirm-btn"
                  @click="answer(row, 'confirm')"
                >{{ t('document.imgQueue.confirmBtn') }}</el-button>
                <el-button
                  type="warning"
                  size="small"
                  plain
                  :disabled="!canWrite || busy[row.linkId]"
                  :loading="busy[row.linkId] === 'reject'"
                  data-test="img-queue-reject-btn"
                  @click="answer(row, 'reject')"
                >{{ t('document.imgQueue.rejectBtn') }}</el-button>
              </span>
            </el-tooltip>
          </template>
          <span v-else class="img-queue-answered" data-test="img-queue-answered">{{
            row.status === 'linked' ? t('document.imgQueue.statusLinked') : t('document.imgQueue.statusRejected')
          }}</span>
        </template>
      </el-table-column>
      <template #empty>
        <el-empty :description="emptyHint" data-test="img-queue-empty" />
      </template>
    </el-table>

    <AppPaginationBar
      v-model:page="page"
      v-model:size="size"
      :total="total"
      data-test="img-queue-pagination"
      @current-change="load()"
      @size-change="load(1)"
    />

    <!-- Original-picture viewer: the clicked name answers the stored bytes
         through one signed read, so the reviewer checks the picture itself
         without leaving the queue (same viewer as the execution evidence). -->
    <el-image-viewer
      v-if="viewerUrl"
      :url-list="[viewerUrl]"
      hide-on-click-modal
      teleported
      data-test="img-queue-viewer"
      @close="viewerUrl = ''"
    />

    <!-- Comparison window: picture + source chapter + summary side by side,
         opened from the chapter cell (one window instead of three hops). -->
    <ImageLinkCompareDialog
      v-model="compareOpen"
      :doc-id="docId"
      :row="compareRow"
      :can-write="canWrite"
      @changed="load()"
    />

    <!-- Vision analysis ledger for this document's pictures: booked runs with
         answers, token cost and honest re-run answers (existing door or reason). -->
    <VisionRunLedgerDrawer
      v-model="visionOpen"
      target-type="document-image"
      :target-id="docId"
      :can-rerun="canWrite"
    />
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import AppPaginationBar from '@/components/AppPaginationBar.vue'
import ImageLinkCompareDialog from '@/components/ImageLinkCompareDialog.vue'
import VisionRunLedgerDrawer from '@/components/VisionRunLedgerDrawer.vue'
import { useI18n } from 'vue-i18n'
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { bizErrorMsg } from '@/utils/bizError'
import { formatLocalDateTime } from '@/utils/localDateTime'
import {
  confirmImageLink,
  fetchImageLinkQueue,
  fetchImageLinkViewUrl,
  rejectImageLink,
  rerunImageLinkTranscription,
  type ImageLinkQueueRow,
} from '@/api/document'

const props = defineProps<{
  modelValue: boolean
  docId: number | null
  docName?: string
  canWrite: boolean
}>()
const emit = defineEmits<{ 'update:modelValue': [boolean] }>()

const { t } = useI18n()
const visible = computed({
  get: () => props.modelValue,
  set: (v: boolean) => emit('update:modelValue', v),
})

const status = ref('pending_confirm')
const rows = ref<ImageLinkQueueRow[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
/** linkId -> last submitted door; keeps a double click from firing twice (R22 F5). */
const busy = reactive<Record<number, 'confirm' | 'reject' | undefined>>({})
/** linkId -> original-picture read in flight; the same click never fires twice. */
const viewing = reactive<Record<number, 'loading' | undefined>>({})
/** Signed url of the picture the reviewer asked to see (empty = viewer closed). */
const viewerUrl = ref('')
/** Comparison window state: the row whose picture / chapter / summary are compared. */
const compareOpen = ref(false)
const compareRow = ref<ImageLinkQueueRow | null>(null)
/** Vision ledger drawer of this document's pictures (booked runs + re-run answers). */
const visionOpen = ref(false)
/** linkId -> generation token of the rerun this row started here (absent = none). */
const rerunning = reactive<Record<number, string | undefined>>({})
/** Row state captured when the rerun started; a change means the new summary landed. */
const rerunBaseline = reactive<Record<number, { summary: string | null; ocrStatus: number | null | undefined } | undefined>>({})
const RERUN_POLL_MS = 6000
const RERUN_POLL_MAX = 15
let rerunTimer: ReturnType<typeof setTimeout> | null = null
let rerunPolls = 0

const emptyHint = computed(() => {
  if (status.value === 'pending_confirm') {
    return t('document.imgQueue.emptyPending')
  }
  return t('document.imgQueue.emptyStatus', { s: status.value === 'linked'
    ? t('document.imgQueue.statusLinked')
    : t('document.imgQueue.statusRejected') })
})

function channelLabel(channel: string): string {
  if (channel === 'anchor') return t('document.imgQueue.channelAnchor')
  if (channel === 'semantic') return t('document.imgQueue.channelSemantic')
  return channel
}

async function load(targetPage = page.value): Promise<void> {
  if (!props.docId) return
  page.value = targetPage
  loading.value = true
  try {
    const view = await fetchImageLinkQueue(props.docId, status.value, targetPage, size.value)
    rows.value = view.items
    total.value = view.total
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.loadFail')))
  } finally {
    loading.value = false
  }
}

/**
 * Original-picture read of one row: the clicked picture name opens the stored
 * bytes in the shared image viewer, so the reviewer judges the very picture
 * before answering. Failures stay readable with the retry entry named.
 */
async function openOriginal(row: ImageLinkQueueRow): Promise<void> {
  if (!props.docId || viewing[row.linkId]) return
  viewing[row.linkId] = 'loading'
  try {
    viewerUrl.value = await fetchImageLinkViewUrl(props.docId, row.linkId)
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.viewOriginalFail', { file: row.fileName })))
  } finally {
    viewing[row.linkId] = undefined
  }
}

/**
 * Comparison window of one row: picture, the matched chapter's source text and
 * the generated summary in one place, so the reviewer compares instead of
 * remembering (the chapter cell is the standing entry).
 */
function openCompare(row: ImageLinkQueueRow): void {
  compareRow.value = row
  compareOpen.value = true
}

async function answer(row: ImageLinkQueueRow, door: 'confirm' | 'reject'): Promise<void> {
  if (!props.docId || busy[row.linkId]) return
  busy[row.linkId] = door
  try {
    if (door === 'confirm') {
      await confirmImageLink(props.docId, row.linkId)
      ElMessage.success(t('document.imgQueue.confirmOk', { file: row.fileName, chapter: row.chapter || '-' }))
    } else {
      await rejectImageLink(props.docId, row.linkId)
      ElMessage.success(t('document.imgQueue.rejectOk', { file: row.fileName }))
    }
    // Answered rows leave the pending page; re-read silently, no manual step.
    await load()
  } catch (e: unknown) {
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.answerFail')))
  } finally {
    busy[row.linkId] = undefined
  }
}

/**
 * Single-picture rerun: only this picture goes back to the transcription queue
 * and the rest of the document stays as it is. The receipt names the run, and
 * while it settles the row keeps a visible in-progress tag backed by a bounded
 * silent re-read, so the reviewer never has to click a refresh step and the
 * timer can never outlive the dialog.
 */
async function rerun(row: ImageLinkQueueRow): Promise<void> {
  if (!props.docId || rerunning[row.linkId] || busy[row.linkId]) return
  rerunning[row.linkId] = 'sending'
  try {
    const receipt = await rerunImageLinkTranscription(props.docId, row.linkId)
    rerunning[row.linkId] = receipt.parseToken || 'pending'
    rerunBaseline[row.linkId] = { summary: row.summary, ocrStatus: row.ocrStatus }
    ElMessage.success(t('document.imgQueue.rerunOk', { file: row.fileName }))
    scheduleRerunPoll()
  } catch (e: unknown) {
    rerunning[row.linkId] = undefined
    ElMessage.error(bizErrorMsg(e, t('document.imgQueue.rerunFail', { file: row.fileName })))
  }
}

function scheduleRerunPoll(): void {
  if (rerunTimer) return
  rerunPolls = 0
  rerunTimer = setTimeout(pollRerun, RERUN_POLL_MS)
}

/** Silent re-read while a rerun is in flight; stops at the cap or once every tag resolved. */
async function pollRerun(): Promise<void> {
  rerunTimer = null
  if (!props.modelValue || !props.docId) {
    clearRerunTags()
    return
  }
  rerunPolls += 1
  try {
    const view = await fetchImageLinkQueue(props.docId, status.value, page.value, size.value)
    rows.value = view.items
    total.value = view.total
  } catch {
    // Keep the tag and retry next round; a read failure never fakes a settled run.
  }
  const fresh = new Map(rows.value.map((r) => [r.linkId, r]))
  for (const key of Object.keys(rerunning)) {
    const linkId = Number(key)
    const token = rerunning[linkId]
    if (!token || token === 'sending') continue
    const now = fresh.get(linkId)
    const before = rerunBaseline[linkId]
    if (!now || !before || now.summary !== before.summary || now.ocrStatus !== before.ocrStatus) {
      delete rerunning[linkId]
      delete rerunBaseline[linkId]
    }
  }
  if (Object.keys(rerunning).length === 0) return
  if (rerunPolls >= RERUN_POLL_MAX) {
    clearRerunTags()
    return
  }
  rerunTimer = setTimeout(pollRerun, RERUN_POLL_MS)
}

function clearRerunTags(): void {
  if (rerunTimer) {
    clearTimeout(rerunTimer)
    rerunTimer = null
  }
  for (const key of Object.keys(rerunning)) {
    const linkId = Number(key)
    delete rerunning[linkId]
    delete rerunBaseline[linkId]
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      status.value = 'pending_confirm'
      void load(1)
    }
  },
)

function onClosed(): void {
  rows.value = []
  total.value = 0
  viewerUrl.value = ''
  compareOpen.value = false
  compareRow.value = null
  clearRerunTags()
}

onBeforeUnmount(() => {
  clearRerunTags()
})
</script>

<style scoped>
.img-queue-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.img-queue-summary {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.img-queue-actions {
  display: inline-flex;
  gap: 8px;
}
/* Long picture names stay inside the column: the name is a link button, so
   the cell owns the ellipsis instead of stretching the table (worst-scale rule). */
.img-queue-picture {
  max-width: 100%;
  overflow: hidden;
}
.img-queue-picture :deep(span) {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
/* Chapter cell: same ellipsis discipline as the picture name (link inside a cell). */
.img-queue-chapter {
  max-width: 100%;
  overflow: hidden;
}
.img-queue-chapter :deep(span) {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.img-queue-answered {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
