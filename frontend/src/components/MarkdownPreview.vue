<template>
 
  <div class="markdown-preview" data-test="markdown-preview">
    <!-- Block-level incremental rendering (streaming smoothness): the answer
         grows at its tail only, so every sealed block keeps its own node and
         only the open tail is repainted. The legacy whole-body v-html swap
         rebuilt the ENTIRE answer DOM on every token frame — the clumped
         "block by block" paint this closes. GFM pipe tables and all other
         block kinds render through the single-source lexer in
         '@/utils/markdownBlocks' (escape-first: zero v-html injection
         surface). display:contents keeps the layout identical to direct
         children. -->
    <div v-for="(html, i) in blocks" :key="i" class="md-block" v-html="html" />
  </div>
</template>

<script setup lang="ts">

import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { splitMarkdownBlocks, renderMarkdownBlock } from '@/utils/markdownBlocks'

const props = defineProps<{ source: string | null | undefined }>()
const { t } = useI18n()

/** Rendered html per top-level block; sealed blocks hit the module memo. */
const blocks = computed<string[]>(() => {
  const src = props.source ?? ''
  if (!src.trim()) return [`<p class="md-empty">${t('components.mdEmpty')}</p>`]
  return splitMarkdownBlocks(src).map((raw) => renderMarkdownBlock(raw))
})
</script>

<style scoped>
.markdown-preview {
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
  /* Report bodies are number-heavy; tabular figures keep columns aligned
     inside tables and inline stats (vision re-score finding). */
  font-variant-numeric: tabular-nums;
}
.markdown-preview > .md-block {
  /* Layout-neutral wrapper: painted children behave as direct members. */
  display: contents;
}
.markdown-preview :deep(h1),
.markdown-preview :deep(h2),
.markdown-preview :deep(h3),
.markdown-preview :deep(h4),
.markdown-preview :deep(h5),
.markdown-preview :deep(h6) {
  margin: 16px 0 8px;
  font-weight: 600;
}
.markdown-preview :deep(h1) { font-size: 20px; }
.markdown-preview :deep(h2) { font-size: 16px; }
.markdown-preview :deep(h3) { font-size: 15px; }
.markdown-preview :deep(p) { margin: 6px 0; }
.markdown-preview :deep(ul),
.markdown-preview :deep(ol) {
  margin: 6px 0;
  padding-left: 22px;
}
.markdown-preview :deep(code) {
  padding: 2px 4px;
  border-radius: 4px;
  background: var(--tp-fill-color-light, rgba(127, 127, 127, 0.1));
  font-family: var(--el-font-family-mono, monospace);
  font-size: 13px;
}
.markdown-preview :deep(pre.md-code) {
  padding: 10px 12px;
  border: 1px solid var(--tp-border-color);
  border-radius: 6px;
  background: var(--tp-fill-color-light, rgba(127, 127, 127, 0.06));
  overflow: auto;
  white-space: pre-wrap;
}
.markdown-preview :deep(pre.md-code code) {
  padding: 0;
  background: transparent;
}
.markdown-preview :deep(hr) {
  border: none;
  border-top: 1px solid var(--tp-border-color);
  margin: 12px 0;
}
/* Pipe tables render as real grids : bordered header row and
 per-cell padding; wide tables scroll inside the preview instead of
 overflowing the bubble. */
.markdown-preview {
  overflow-x: auto;
}
/* Worst-scale containment: a failure list can run to dozens of rows, so the
   grid scrolls inside its own area with the header row pinned instead of
   stretching the answer bubble. */
.markdown-preview :deep(.md-table-wrap) {
  overflow: auto;
  max-height: 360px;
  margin: 6px 0;
}
.markdown-preview :deep(table.md-table) {
  /* separate (not collapse) keeps the sticky header's borders painted while
     body rows scroll underneath it */
  border-collapse: separate;
  border-spacing: 0;
  border-top: 1px solid var(--tp-border-color);
  border-left: 1px solid var(--tp-border-color);
  font-size: 12px;
}
.markdown-preview :deep(table.md-table th),
.markdown-preview :deep(table.md-table td) {
  border-right: 1px solid var(--tp-border-color);
  border-bottom: 1px solid var(--tp-border-color);
  padding: 4px 8px;
  text-align: left;
}
.markdown-preview :deep(.md-table .md-cell--right) {
  text-align: right;
}
.markdown-preview :deep(.md-table .md-cell--center) {
  text-align: center;
}
.markdown-preview :deep(table.md-table th) {
  /* Solid bubble-coloured base + the usual translucent fill on top: a
     transparent header lets scrolling rows show through the pinned row. */
  background-color: var(--tp-bg-card);
  background-image: linear-gradient(var(--tp-fill-color, rgba(128, 128, 128, 0.08)), var(--tp-fill-color, rgba(128, 128, 128, 0.08)));
  font-weight: 600;
}
.markdown-preview :deep(table.md-table thead th) {
  position: sticky;
  top: 0;
  z-index: 1;
}
.markdown-preview :deep(a) {
  color: var(--el-color-primary);
}
.markdown-preview :deep(.md-empty) {
  color: var(--tp-text-secondary);
}
</style>
