<!--
  Evidence-grade distribution strip (shared face).
  What it does: renders one small tag per grade bucket (label + count) behind a
  fixed title, used wherever a page must disclose how its numbers rest on the
  0..3 evidence-grade axis (coverage matrix columns, test-report buckets).
  Why shared: the matrix and the report drawer carried the same strip twice;
  the second consumer triggers the single-source extraction rule (R40).
  Contract: bucket wording and tag color come only from the single-source maps
  in '@/api/case' (never re-derived here); rows whose grade axis is null
  (snapshots stored before the axis existed) fall back to their stored label
  with a neutral tag so history replays honestly.
  Boundary: display only - the caller owns the payload vector; this component
  never computes buckets. Callers pass their own data-test ids so existing
  spectra keep pinning the exact same attributes.
-->
<template>
  <div class="grade-strip" :data-test="testId">
    <span class="grade-strip__title">{{ title }}</span>
    <el-tag
      v-for="(g, i) in items"
      :key="`${g.grade ?? 'legacy'}-${i}`"
      size="small"
      :effect="effect"
      :type="g.grade == null ? 'info' : (EVIDENCE_GRADE_TYPE[g.grade] ?? 'info')"
      class="grade-strip__chip"
      :data-test="`${chipPrefix}-${g.grade ?? 'legacy'}`"
    >{{ chipLabel(g) }} {{ g.count }}</el-tag>
  </div>
</template>

<script setup lang="ts">
import { EVIDENCE_GRADE_LABEL, EVIDENCE_GRADE_TYPE } from '@/api/case'

interface GradeStripItem {
  grade: number | null
  count: number
  label?: string
}

withDefaults(
  defineProps<{
    title: string
    items: GradeStripItem[]
    testId: string
    chipPrefix: string
    effect?: 'dark' | 'light' | 'plain'
  }>(),
  { effect: 'light' },
)

function chipLabel(g: GradeStripItem): string {
  if (g.grade == null) return g.label ?? String(g.count)
  return EVIDENCE_GRADE_LABEL[g.grade] ?? g.label ?? String(g.grade)
}
</script>

<style scoped>
.grade-strip {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 13px;
}
.grade-strip__title {
  color: var(--el-text-color-secondary);
}
.grade-strip__chip {
  font-variant-numeric: tabular-nums;
}
</style>
