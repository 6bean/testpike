<script setup lang="ts">
/**
 * Right-hand results column of the api-testing workbench.
 *
 * One column, two stacked blocks: the latest run of the open request and the
 * server-resolved "what will be sent" preview of the current form. Both blocks
 * mount the shared exchange panel, so the column, the full-screen drawer and
 * the preview drawer can never drift apart. The narrow viewport reuses this
 * same component inside a workspace tab (single rendering source); nothing
 * here decides widths or visibility — the page owns that.
 */
import { useI18n } from 'vue-i18n'
import type { ApiRunExchange } from '@/api/apiTest'
import ApiExchangePanel from '@/views/apitest/ApiExchangePanel.vue'

defineProps<{
  exchange: ApiRunExchange | null
  loading: boolean
  errorText: string
  hasRun: boolean
  statusLabel: string
  statusTagType: 'success' | 'info' | 'warning' | 'danger' | 'primary'
  durationMs: number | null
  previewExchange: ApiRunExchange | null
  previewLoading: boolean
  previewError: string
  previewShown: boolean
  /** Latest-run block is the run console mount: assertions can be re-judged. */
  editable?: boolean
}>()

defineEmits<{
  (e: 'preview'): void
  (e: 'full-open'): void
  (e: 'rejudge', assertionsJson: string): void
}>()

const { t } = useI18n()
</script>

<template>
  <div class="ap-result-pane" data-test="apitest-result-panel">
    <div class="ap-result-head">
      <span class="ap-caption">{{ t('apitest.run.resultPanelTitle') }}</span>
      <el-tag v-if="hasRun" size="small" :type="statusTagType" data-test="apitest-result-status">
        {{ statusLabel }}
      </el-tag>
      <span v-if="durationMs !== null" class="ap-result-duration" data-test="apitest-result-duration">
        {{ t('apitest.run.duration', { ms: durationMs }) }}
      </span>
      <span class="ap-result-head-gap"></span>
      <el-button
        v-if="hasRun"
        size="small"
        text
        data-test="apitest-result-full-open"
        @click="$emit('full-open')"
      >
        {{ t('apitest.run.resultPanelFull') }}
      </el-button>
    </div>
    <ApiExchangePanel
      :exchange="exchange"
      :loading="loading"
      :error-text="errorText"
      :editable="editable"
      @rejudge="(value) => $emit('rejudge', value)"
    />

    <div class="ap-result-head ap-result-head--preview">
      <span class="ap-caption">{{ t('apitest.run.previewTitle') }}</span>
      <span class="ap-result-head-gap"></span>
      <el-button
        size="small"
        data-test="apitest-result-preview-btn"
        :loading="previewLoading"
        @click="$emit('preview')"
      >
        {{ t('apitest.run.resultPanelPreviewRun') }}
      </el-button>
    </div>
    <p class="ap-result-hint" data-test="apitest-result-preview-hint">
      {{ t('apitest.run.previewHint') }}
    </p>
    <ApiExchangePanel
      v-if="previewShown"
      :exchange="previewExchange"
      :loading="previewLoading"
      :error-text="previewError"
      response-hidden
    />
    <p v-else class="ap-result-hint" data-test="apitest-result-preview-empty">
      {{ t('apitest.run.resultPanelPreviewEmpty') }}
    </p>
  </div>
</template>

<style scoped>
.ap-result-pane {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.ap-result-head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 24px;
}

.ap-result-head--preview {
  margin-top: 4px;
  padding-top: 10px;
  border-top: 1px solid var(--el-border-color-lighter);
}

.ap-result-head-gap {
  flex: 1 1 auto;
}

.ap-result-duration {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.ap-result-hint {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
</style>
