<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ArrowRight, Clock, Star, StarFilled } from '@element-plus/icons-vue'
import {
  favoriteTarget, listFavorites,
  FAVORITE_TYPE_LABEL, type FavoriteItem,
} from '@/api/favorite'
import { getRecentVisits } from '@/composables/useRecentVisits'

const router = useRouter()
const { t } = useI18n()

const favorites = ref<FavoriteItem[]>([])
const recent = ref<FavoriteItem[]>([])
const loading = ref(true)

// Board reachability: the fixed-height panel scrolls, but a long ledger must
// also be reachable through an explicit door that names how many rows are
// hidden — so both lists window at SHOW_LIMIT rows until expanded in place.
const SHOW_LIMIT = 8
const favExpanded = ref(false)
const recentExpanded = ref(false)

function windowed(rows: FavoriteItem[], expanded: boolean): FavoriteItem[] {
  return expanded ? rows : rows.slice(0, SHOW_LIMIT)
}

const visibleFavorites = computed(() => windowed(favorites.value, favExpanded.value))
const visibleRecent = computed(() => windowed(recent.value, recentExpanded.value))
const hiddenFavorites = computed(() => Math.max(favorites.value.length - SHOW_LIMIT, 0))
const hiddenRecent = computed(() => Math.max(recent.value.length - SHOW_LIMIT, 0))

function toggleFavorites(): void {
  favExpanded.value = !favExpanded.value
}

function toggleRecent(): void {
  recentExpanded.value = !recentExpanded.value
}

async function load(): Promise<void> {
  loading.value = true
  try {
    favorites.value = await listFavorites()
  } catch {
    favorites.value = []
  } finally {
    loading.value = false
  }
  recent.value = getRecentVisits()
}

function go(item: FavoriteItem): void {
  void router.push(favoriteTarget(item))
}

onMounted(() => void load())
defineExpose({ load })
</script>

<template>
  <el-row :gutter="16" class="fav-row" data-test="favorite-section">
    
    <el-col :xs="24" :sm="12">
      <div class="page-card section-card">
        <div class="section-title">
          <el-icon color="var(--tp-warning)"><StarFilled /></el-icon>
          {{ t('favorite.myFavorites') }}
        </div>
        <div v-if="loading" class="fav-empty text-secondary">{{ t('common.loading') }}</div>
        <div v-else-if="favorites.length === 0" class="fav-empty text-secondary" data-test="favorite-empty">
          {{ t('favorite.noFavoriteHint') }}
        </div>
        <!-- Vision remediation B7: the favorites/recent columns grew without a
             bound (50-200 rows would stretch the section forever). The row
             list now sits in a fixed-height panel with inner scrolling, so the
             dashboard keeps one honest viewport per section. -->
        <div v-else class="fav-list" data-test="favorite-list">
          <div
            v-for="item in visibleFavorites"
            :key="`f-${item.entityType}-${item.entityId}`"
            class="fav-item"
            data-test="favorite-item"
            @click="go(item)"
          >
            <el-tag size="small">{{ FAVORITE_TYPE_LABEL[item.entityType] }}</el-tag>
            <span class="fav-title" :title="item.title">{{ item.title }}</span>
            <span v-if="item.subtitle" class="fav-sub mono text-secondary">{{ item.subtitle }}</span>
            <el-icon class="fav-go"><ArrowRight /></el-icon>
          </div>
        </div>
        <button
          v-if="favorites.length > SHOW_LIMIT"
          type="button"
          class="fav-more"
          data-test="favorite-more"
          @click="toggleFavorites"
        >
          {{ favExpanded ? t('favorite.collapseList') : t('favorite.showMore', { n: hiddenFavorites }) }}
        </button>
      </div>
    </el-col>
    
    <el-col :xs="24" :sm="12">
      <div class="page-card section-card">
        <div class="section-title">
          <el-icon><Clock /></el-icon>
          {{ t('favorite.recentVisits') }}
        </div>
        <div v-if="recent.length === 0" class="fav-empty text-secondary" data-test="recent-empty">
          {{ t('favorite.noRecentHint') }}
        </div>
        <div v-else class="fav-list" data-test="recent-list">
          <div
            v-for="item in visibleRecent"
            :key="`r-${item.entityType}-${item.entityId}`"
            class="fav-item"
            data-test="recent-item"
            @click="go(item)"
          >
            <el-icon class="fav-star-off"><Star /></el-icon>
            <span class="fav-title" :title="item.title">{{ item.title }}</span>
            <span class="fav-time text-secondary">{{ item.favoritedAt }}</span>
          </div>
        </div>
        <button
          v-if="recent.length > SHOW_LIMIT"
          type="button"
          class="fav-more"
          data-test="recent-more"
          @click="toggleRecent"
        >
          {{ recentExpanded ? t('favorite.collapseList') : t('favorite.showMore', { n: hiddenRecent }) }}
        </button>
      </div>
    </el-col>
  </el-row>
</template>

<style scoped lang="scss">
/* Segment F4 (B7 family re-check): both halves of the row share one height and
   the 12/12 split keeps the two cards equal-width, matching the stat row's
   grid rhythm above. The old `.fav-row + .bottom-row` selector matched no
   element in this component's scope (dead rule, removed per R31). */
.fav-row .section-card {
  min-height: 180px;
  height: 100%;
}

.section-card {
  .section-title {
    display: flex;
    align-items: center;
    gap: 6px;
    font-size: 16px;
    font-weight: 600;
    margin-bottom: 12px;
  }
}

.fav-empty {
  padding: 24px 0;
  text-align: center;
  font-size: 13px;
}

.fav-list {
  max-height: 300px;
  overflow-y: auto;
}

.fav-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 4px;
  border-bottom: 1px solid var(--tp-border, rgb(128 128 128 / 15%));
  cursor: pointer;

  &:last-child {
    border-bottom: none;
  }

  &:hover .fav-title {
    color: var(--tp-primary, #38bdf8);
  }
}

.fav-title {
  flex: 1;
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.fav-sub {
  font-size: 12px;
  flex-shrink: 0;
}

.fav-time {
  font-size: 12px;
  flex-shrink: 0;
}

.fav-go {
  flex-shrink: 0;
  color: var(--tp-text-secondary);
}

.fav-star-off .el-icon {
  color: var(--tp-text-secondary);
}

.fav-more {
  width: 100%;
  margin-top: 6px;
  padding: 6px 4px;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: var(--tp-primary, #38bdf8);
  font-size: 12px;
  cursor: pointer;

  &:hover {
    background: var(--tp-bg-elevated, rgb(128 128 128 / 10%));
  }
}
</style>
