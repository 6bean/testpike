<script setup lang="ts">
/**
 * Single-source option list for every assignable-member picker in the case
 * domain (case edit form assignee select, batch-assign dialog): same
 * tester/test_lead roster semantics, same name + role option row. New
 * surfaces consume this instead of copying the markup (R40).
 */
interface MemberOption {
  userId: number | string
  nickName?: string | null
  username?: string | null
  roleLabel?: string | null
}

defineProps<{ members: MemberOption[] }>()
</script>

<template>
  <el-option
    v-for="m in members"
    :key="m.userId"
    :label="m.nickName || m.username"
    :value="m.userId"
  >
    <span>{{ m.nickName || m.username }}</span>
    <span class="text-secondary member-options__role">{{ m.roleLabel }}</span>
  </el-option>
</template>

<style scoped>
.member-options__role {
  float: right;
  font-size: 12px;
}
</style>
