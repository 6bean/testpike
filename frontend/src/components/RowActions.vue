<template>
  <div
    class="row-actions"
    data-test="row-actions"
    ref="rootEl"
  >
    <el-button
      v-for="a in rendered"
      :key="a.key"
      class="row-actions__item"
      link
      :type="a.type ?? 'primary'"
      :disabled="a.disabled"
      :data-test="`ra-${a.key}`"
      @click="fire(a)"
    >
      {{ a.label }}
    </el-button>
    <el-dropdown v-if="showMore" class="row-actions__more" trigger="click" @command="onCmd">
      <el-button link type="primary" data-test="ra-more">
        {{ moreText }}
        <el-icon class="row-actions__caret"><ArrowDown /></el-icon>
      </el-button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item
            v-for="a in overflow"
            :key="a.key"
            :command="a.key"
            :disabled="a.disabled"
            :data-test="`ra-${a.key}`"
            :style="a.type === 'danger' ? 'color: var(--el-color-danger)' : undefined"
          >
            {{ a.label }}
          </el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useI18n } from "vue-i18n";
import { ArrowDown } from "@element-plus/icons-vue";
import { ElMessageBox } from "element-plus";
import { useAuthStore } from "@/stores/auth";

export interface RowAction {
  key: string;
  label: string;
  
  type?: "primary" | "warning" | "danger" | "info" | "success";
  
  confirm?: string;
  
  disabled?: boolean;
  
  perm?: string;
}

const props = withDefaults(
  defineProps<{
    actions: RowAction[];
    
    max?: number;
    moreLabel?: string;
  }>(),
  { max: 3 }
);
const emit = defineEmits<{ (e: "command", key: string): void }>();
const auth = useAuthStore();
const { t } = useI18n();

const GAP_PX = 4;

const allowed = computed(() => props.actions.filter((a) => !a.perm || auth.hasPerm(a.perm)));
const cap = computed(() => Math.min(props.max, allowed.value.length));
const moreText = computed(() => props.moreLabel || t('common.more'));

const rootEl = ref<HTMLElement | null>(null);
/**
 * The host cell width decides how many links actually fit. Fixed operation
 * columns (100–250px across the site) are narrower than three CJK links plus
 * the "more" trigger, and the cell clips the overflow — the surplus actions
 * vanished instead of collapsing. Measure once per label set, then fold the
 * surplus into the "more" dropdown so nothing is ever cut off.
 */
const hostWidth = ref(0);
const itemWidths = ref<Record<string, number>>({});
const moreWidth = ref(0);
const measured = ref(false);

const widthKey = (a: RowAction): string => `${a.key}|${a.label}`;

const fitCount = computed(() => {
  const limit = cap.value;
  if (!measured.value || !hostWidth.value || !moreWidth.value) return limit;
  const widths = allowed.value.slice(0, limit).map((a) => itemWidths.value[widthKey(a)] ?? 0);
  if (widths.some((w) => !w)) return limit;
  const used = (n: number): number => {
    let sum = 0;
    for (let i = 0; i < n; i += 1) sum += widths[i] + (i > 0 ? GAP_PX : 0);
    return sum;
  };
  let fit = 0;
  while (fit < limit && used(fit + 1) <= hostWidth.value) fit += 1;
  // Anything left over needs the "more" trigger on the same line.
  if (allowed.value.length > fit) {
    const withMore = moreWidth.value + (fit > 0 ? GAP_PX : 0);
    while (fit > 0 && used(fit) + withMore > hostWidth.value) fit -= 1;
  }
  return fit;
});

const visible = computed(() => allowed.value.slice(0, fitCount.value));
const overflow = computed(() => allowed.value.slice(fitCount.value));
const rendered = computed(() => (measured.value ? visible.value : allowed.value.slice(0, cap.value)));
const showMore = computed(() => !measured.value || overflow.value.length > 0);

/** Re-read the host cell width (padding box -> content box). */
function readHostWidth(): void {
  const host = rootEl.value?.parentElement;
  if (!host) return;
  const cs = getComputedStyle(host);
  const pad = parseFloat(cs.paddingLeft || '0') + parseFloat(cs.paddingRight || '0');
  hostWidth.value = Math.max(0, host.clientWidth - pad);
}

/**
 * One measurement pass over the currently rendered set. Returns true when
 * every width needed for the fit decision was readable; the caller retries
 * while the table has not laid the cell out yet (clientWidth 0) instead of
 * falling back to a guess.
 */
function measureNow(): boolean {
  const root = rootEl.value;
  if (!root) return false;
  readHostWidth();
  const nodes = Array.from(root.querySelectorAll<HTMLElement>('.row-actions__item'));
  const next: Record<string, number> = {};
  let complete = nodes.length > 0 && hostWidth.value > 0;
  nodes.forEach((el, i) => {
    const a = allowed.value[i];
    if (!a) return;
    const w = el.offsetWidth;
    if (w > 0) next[widthKey(a)] = w;
    else complete = false;
  });
  const moreEl = root.querySelector<HTMLElement>('.row-actions__more .el-button');
  if (!moreEl) complete = false;
  else {
    const w = moreEl.offsetWidth;
    if (w > 0) moreWidth.value = w;
    else complete = false;
  }
  if (complete) {
    itemWidths.value = next;
    measured.value = true;
    scheduleSettleReads();
  }
  return complete;
}

let observer: ResizeObserver | null = null;
let frames = 0;
let settleTimers: Array<ReturnType<typeof setTimeout>> = [];

/**
 * Column widths settle after the table's own layout pass without resizing the
 * table box itself (el-table redistributes the fixed columns in place), so a
 * ResizeObserver on the table alone never fires for that shift. Re-read the
 * cell width over the next few hundred milliseconds instead.
 */
function scheduleSettleReads(): void {
  settleTimers.forEach((id) => clearTimeout(id));
  settleTimers = [];
  const read = (): void => readHostWidth();
  if (typeof requestAnimationFrame === 'function') requestAnimationFrame(read);
  [60, 200, 600, 1200].forEach((delay) => settleTimers.push(setTimeout(read, delay)));
}

function scheduleMeasure(): void {
  measured.value = false;
  frames = 0;
  void nextTick(() => {
    if (measureNow()) return;
    const retry = (): void => {
      if (measured.value || frames >= 60) return;
      frames += 1;
      if (measureNow()) return;
      if (typeof requestAnimationFrame === 'function') requestAnimationFrame(retry);
      else setTimeout(retry, 16);
    };
    if (typeof requestAnimationFrame === 'function') requestAnimationFrame(retry);
    else setTimeout(retry, 16);
  });
}

onMounted(() => {
  scheduleMeasure();
  // The cell can be laid out at a provisional width and re-measured by the
  // table afterwards (el-table sizes columns post-mount), so watch the table
  // itself — a stable node — and re-read the cell width on every pass.
  const anchor = rootEl.value?.closest('.el-table') ?? rootEl.value?.parentElement ?? null;
  if (anchor && typeof ResizeObserver !== 'undefined') {
    observer = new ResizeObserver(() => {
      if (!measured.value) {
        void nextTick(() => measureNow());
        return;
      }
      readHostWidth();
    });
    observer.observe(anchor);
  }
  if (typeof document !== 'undefined' && document.fonts?.ready) {
    void document.fonts.ready.then(() => {
      if (measured.value) scheduleMeasure();
    });
  }
});

onBeforeUnmount(() => {
  observer?.disconnect();
  observer = null;
  settleTimers.forEach((id) => clearTimeout(id));
  settleTimers = [];
});

watch(
  () => allowed.value.map((a) => widthKey(a)).join('~') + `#${moreText.value}`,
  () => scheduleMeasure()
);

function fire(a: RowAction): void {
  if (a.confirm) {
    ElMessageBox.confirm(a.confirm, t('components.confirmActionTitle'), { type: 'warning', confirmButtonText: t('common.confirm'), cancelButtonText: t('common.cancel') })
      .then(() => emit("command", a.key))
      .catch(() => undefined);
  } else {
    emit("command", a.key);
  }
}
function onCmd(key: string): void {
  const a = props.actions.find((x) => x.key === key);
  if (a) fire(a);
}
</script>

<style scoped>
.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  vertical-align: middle;
}
/* Element Plus carries a global `.el-button + .el-button { margin-left: 12px }`.
   Inside this flex row that margin stacks onto the 4px gap for adjacent link
   buttons (16px) while a button followed by the "more" dropdown keeps the
   plain 4px gap, so identical actions landed at different x positions row by
   row (vision audit: delete sat ~8px further right on some rows). The flex
   gap is the single spacing channel here — zero the inherited margin once,
   in the shared component, for every page. */
.row-actions .el-button + .el-button {
  margin-left: 0;
}
.row-actions__caret {
  margin-left: 2px;
}
</style>
