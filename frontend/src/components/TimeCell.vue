<template>
  <span class="time-cell" :title="mode === 'absolute' ? '' : absolute">{{ display }}</span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { timeAgo } from '@/utils/timeAgo'

// Canonical prop is `iso`. `value` stays as a tolerated alias so a call site that
// reaches for it cannot silently render an empty cell (that is how two run-history
// columns went blank on screen while the data was present).
// Two render modes, one formatter:
//   relative (default) — elapsed human words, right for "last seen" style cells;
//   absolute — yyyy-MM-dd HH:mm:ss, right where two distinct instants must stay
//     distinguishable on screen (a run's start vs its last activity collapse into
//     the same relative wording when they happened minutes apart, which is exactly
//     how the run-history columns once read as duplicates).
const props = defineProps<{
  iso?: string | null
  value?: string | null
  mode?: 'relative' | 'absolute'
}>()
const raw = computed(() => props.iso ?? props.value ?? null)

const absolute = computed(() => (raw.value ? raw.value.replace('T', ' ').slice(0, 19) : '-'))
const display = computed(() => (props.mode === 'absolute' ? absolute.value : timeAgo(raw.value)))
</script>

<style scoped>
.time-cell {
  font-variant-numeric: tabular-nums;
  color: var(--tp-text-secondary);
}
</style>
