/**
 * Journey wall UI contract: no in-page program selector, header lens is the
 * only segment switch, and the pager ships the 20/50/100 ladder with 20 as the
 * default page size.
 *
 * The wall used to carry a second program picker inside its filter band — the
 * exact double-channel defect the header-lens ruling (R30/R40) forbids: the
 * header switcher already owns the segment, so a page-level picker let the same
 * segment be expressed twice and silently disagree. The contract is pinned two
 * ways:
 * 1. source text (the picker/test anchor must not come back, and the page must
 * read useProgramContextStore.activeProgramId instead of keeping a copy);
 * 2. behaviour on a real mount: the list request carries the lens id verbatim,
 * a lens flip refetches at page 1, a detached lens asks for nothing and
 * says how to get a program back, and the requested window is 20 rows.
 */
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia } from 'pinia'
import { describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import { createMemoryHistory, createRouter } from 'vue-router'
import 'element-plus/dist/index.css'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'
import DataTablePage from '@/components/DataTablePage.vue'
import EmptyState from '@/components/EmptyState.vue'
import RowActions from '@/components/RowActions.vue'
import TableSkeleton from '@/components/TableSkeleton.vue'
import TimeCell from '@/components/TimeCell.vue'
import { DEFAULT_PAGE_SIZES } from '@/composables/useClientPagination'
import { useAuthStore } from '@/stores/auth'
import { useProgramContextStore } from '@/stores/programContext'
import type { LoginUser, ProjectBrief, UserProgramView } from '@/api/auth'

/** Captured pageJourneys argument records, in call order. */
const pageCalls = vi.hoisted(() => [] as Record<string, unknown>[])

vi.mock('@/api/journey', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/journey')>()
  return {
    ...actual,
    pageJourneys: async (params: Record<string, unknown>) => {
      pageCalls.push(params)
      return { list: [], total: 0, page: 1, pageSize: 20 }
    },
    createJourney: async () => 1,
  }
})

import JourneyWallView from '@/views/journey/JourneyWallView.vue'

const WALL_SRC = import.meta.glob('../../src/views/journey/JourneyWallView.vue', {
  query: '?raw',
  import: 'default',
  eager: true,
})['../../src/views/journey/JourneyWallView.vue'] as string

const ZH_SRC = import.meta.glob('../../src/utils/locales/zh-CN.ts', {
  query: '?raw',
  import: 'default',
  eager: true,
})['../../src/utils/locales/zh-CN.ts'] as string

const EN_SRC = import.meta.glob('../../src/utils/locales/en-US.ts', {
  query: '?raw',
  import: 'default',
  eager: true,
})['../../src/utils/locales/en-US.ts'] as string

/** The `journeys: { ... }` block of a locale file (top-level, one level deep). */
function localeBlock(src: string): string {
  const start = src.indexOf('  journeys: {')
  expect(start).toBeGreaterThan(-1)
  const tail = src.slice(start)
  const end = tail.indexOf('\n  },')
  return tail.slice(0, end > 0 ? end : tail.length)
}

/** Inner text of every <div class="...cls..."> block via div pairing. */
function divRegion(src: string, cls: string): string[] {
  const out: string[] = []
  const open = new RegExp(`<div[^>]*class="[^"]*\\b${cls}\\b[^"]*"[^>]*>`, 'g')
  let m: RegExpExecArray | null
  while ((m = open.exec(src)) !== null) {
    const start = m.index + m[0].length
    let depth = 1
    let i = start
    const tok = /<div(?![-\w])|<\/div>/g
    tok.lastIndex = i
    let t: RegExpExecArray | null
    while (depth > 0 && (t = tok.exec(src)) !== null) {
      depth += t[0].startsWith('<div') ? 1 : -1
      i = t.index + t[0].length
    }
    out.push(src.slice(start, i))
  }
  return out
}

const GLOBAL_COMPONENTS: Record<string, unknown> = {
  TimeCell,
  EmptyState,
  TableSkeleton,
  RowActions,
  DataTablePage,
}

const PROGRAM_A = 7
const PROGRAM_B = 8

async function mountWall(activeProgramId: number | null) {
  localStorage.removeItem('tp_program_ctx_1')
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  const userId = 1
  auth.user = { userId, username: 'u1', roles: [] } as LoginUser
  auth.projects = [
    { projectId: 11, projectName: 'Proj-11', projectCode: 'p11' } as ProjectBrief,
  ]
  auth.programs = [
    { programId: PROGRAM_A, name: 'Prog-A', projectIds: [11] } as UserProgramView,
    { programId: PROGRAM_B, name: 'Prog-B', projectIds: [11] } as UserProgramView,
  ]
  const lens = useProgramContextStore(pinia)
  if (activeProgramId != null) lens.select(activeProgramId)

  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: { template: '<div/>' } },
      { path: '/:rest+', component: { template: '<div/>' } },
    ],
  })
  await router.push('/journeys')
  await router.isReady()

  const i18n = createI18n({ legacy: false, locale: 'zh-CN', fallbackLocale: 'zh-CN', messages: { 'zh-CN': zhCN } })
  const wrapper = mount(JourneyWallView, {
    global: { plugins: [pinia, ElementPlus, i18n, router], components: GLOBAL_COMPONENTS as never },
  })
  await flushPromises()
  return { wrapper, lens }
}

describe('journey wall: header lens is the only program switch', () => {
  it('renders no page-level program selector and no page-name row', () => {
    expect(WALL_SRC).not.toContain('journey-program-select')
    // No select control at all: the lens id arrives from the header, never from
    // a page-owned picker.
    expect(WALL_SRC).not.toContain('<el-select')
    // The retired /programs fetch only fed the picker and the program name echo.
    expect(WALL_SRC).not.toContain('listPrograms')
    // Page name lives on the global topbar; no title/description shell here.
    expect(WALL_SRC).not.toMatch(/<h[1-3][\s>]/)
    expect(WALL_SRC).not.toContain('page-title')
    expect(WALL_SRC).not.toContain('page-desc')
    // No local copy of the segment: the lens store is read, never mirrored.
    expect(WALL_SRC).not.toMatch(/const\s+programId\s*=\s*ref\(/)
    expect(WALL_SRC).toContain('useProgramContextStore')
    expect(WALL_SRC).toContain('activeProgramId')
    expect(WALL_SRC).toContain('watchProgramLens')
  })

  it('requests the lens program and refetches at page 1 when the lens flips', async () => {
    pageCalls.length = 0
    const { lens } = await mountWall(PROGRAM_A)
    expect(pageCalls[0]).toMatchObject({ programId: PROGRAM_A, page: 1 })

    lens.select(PROGRAM_B)
    await flushPromises()
    expect(pageCalls[1]).toMatchObject({ programId: PROGRAM_B, page: 1 })
  })

  it('asks for nothing and points at the header when the lens is detached', async () => {
    pageCalls.length = 0
    const { wrapper } = await mountWall(null)
    expect(pageCalls.length).toBe(0)
    expect(wrapper.find('[data-test="journey-create-disabled"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="journey-create"]').exists()).toBe(false)
    expect(wrapper.text()).toContain(zhCN.journeys.noProgramTitle)
  })

  it('enables the create door once a program is picked in the header', async () => {
    const { wrapper } = await mountWall(PROGRAM_A)
    expect(wrapper.find('[data-test="journey-create"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="journey-create-disabled"]').exists()).toBe(false)
  })
})

describe('journey wall: worst-scale window contract', () => {
  it('pages with the shared 20/50/100 ladder and defaults to 20 rows', async () => {
    expect(DEFAULT_PAGE_SIZES).toEqual([20, 50, 100])
    pageCalls.length = 0
    await mountWall(PROGRAM_A)
    expect(pageCalls[0].pageSize).toBe(20)
    expect(WALL_SRC).toContain('v-model:page-size')
    expect(WALL_SRC).toContain(':page-sizes="DEFAULT_PAGE_SIZES"')
    expect(WALL_SRC).toContain('DEFAULT_PAGE_SIZES[0]')
  })

  it('keeps the search door server-side and the query submit inline in the band', () => {
    // Screening is a list query (server-side), not a window-only filter.
    expect(WALL_SRC).toContain('keyword: keyword.value || undefined')
    // The submit button ends the filter group; the tail slot carries view state.
    const tailAt = WALL_SRC.indexOf('class="filter-bar-actions"')
    expect(tailAt).toBeGreaterThan(-1)
    expect(WALL_SRC.indexOf('data-test="journey-query"')).toBeLessThan(tailAt)
    expect(divRegion(WALL_SRC, 'filter-bar-actions').join('')).toContain('data-test="journey-refresh"')
    expect(WALL_SRC).not.toContain('header-actions')
  })
})

describe('journey wall copy: stated in plain words, both locales', () => {
  it('carries every page key in zh-CN and en-US', () => {
    const zh = localeBlock(ZH_SRC)
    const en = localeBlock(EN_SRC)
    for (const key of ['noProgramTitle', 'emptyFilteredTitle', 'createNeedProgram', 'emptyTitle', 'refresh']) {
      expect(zh, `zh-CN journeys.${key}`).toContain(`${key}:`)
      expect(en, `en-US journeys.${key}`).toContain(`${key}:`)
    }
  })

  it('keeps internal governance vocabulary out of the wall copy', () => {
    // Words that describe how the team tracks work, not what the user does.
    const banned = ['裁决', '收口', '单源', '棘轮', '拒件', '人话', '双通道']
    const copy = [localeBlock(ZH_SRC), localeBlock(EN_SRC)].join('\n')
    for (const word of banned) expect(copy).not.toContain(word)
  })
})
