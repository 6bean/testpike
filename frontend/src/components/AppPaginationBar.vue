<!-- Shared pagination bar: single-source markup for list surfaces so every
     table footer keeps the same size options, layout and reset semantics. -->
<template>
  <div class="pagination-bar">
    <el-pagination
      v-if="total > 0"
      v-model:current-page="page"
      v-model:page-size="size"
      :total="total"
      :page-sizes="pageSizes"
      layout="total, sizes, prev, pager, next"
      :data-test="dataTest"
      @current-change="onCurrentChange"
      @size-change="onSizeChange"
    />
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    total: number
    pageSizes?: number[]
    dataTest?: string
  }>(),
  { pageSizes: () => [10, 20, 50], dataTest: 'pagination-bar' }
)

const emit = defineEmits<{
  (e: 'current-change', page: number): void
  (e: 'size-change', size: number): void
}>()

const page = defineModel<number>('page', { required: true })
const size = defineModel<number>('size', { required: true })

function onCurrentChange(next: number): void {
  emit('current-change', next)
}

function onSizeChange(next: number): void {
  emit('size-change', next)
}
</script>
