/**
 * ProjectSelect render-window contract (static snapshot mode).
 *
 * Root cause pinned by profiling: the header shell passed the whole visible
 * project snapshot (thousands of rows) into el-select as mounted options;
 * el-select's option registration is quadratic in the option count, so the
 * synchronous mount cost froze the app shell for seconds on every boot.
 *
 * What must never regress:
 * 1. full snapshot is never bulk-mounted — the dropdown renders at most
 *    maxRenderOptions rows (default 100) plus selected rows;
 * 2. the snapshot stays the full search set — a keyword matching a row far
 *    beyond the head window makes that row reachable in the dropdown;
 * 3. a selected id outside the head window is always present in the render
 *    set, so the trigger resolves its label instead of a bare number;
 * 4. remote mode keeps paging through the list endpoint with the same cap.
 */
import 'element-plus/dist/index.css'
import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'

const api = vi.hoisted(() => ({ getProjects: vi.fn() }))
vi.mock('@/api/project', async (importOriginal) => ({
  ...(await importOriginal<Record<string, unknown>>()),
  getProjects: api.getProjects,
}))

import ProjectSelect from '@/components/ProjectSelect.vue'

function option(i: number, over: Record<string, unknown> = {}) {
  return { projectId: i, projectName: `Proj ${i}`, projectCode: `P${i}`, ...over }
}

function snapshot(count: number, needleIndex: number) {
  const rows = Array.from({ length: count }, (_, k) => option(k + 1))
  rows[needleIndex - 1] = option(needleIndex, { projectName: 'Needle far tail' })
  return rows
}

function factory(props: Record<string, unknown>) {
  const i18n = createI18n({
    legacy: false, locale: 'zh-CN', fallbackLocale: 'zh-CN',
    messages: { 'zh-CN': zhCN, 'en-US': enUS },
  })
  return mount(ProjectSelect, {
    props: { 'data-test': 'proj-select', ...props },
    global: { plugins: [i18n, ElementPlus] },
  })
}

function dropdownRows(): Element[] {
  return Array.from(document.querySelectorAll('.el-select-dropdown__item'))
}

function dropdownTexts(): string[] {
  return dropdownRows().map((r) => r.textContent || '')
}

async function openDropdown(w: ReturnType<typeof factory>) {
  await w.find('.el-select__wrapper').trigger('click')
  await vi.waitFor(() => { expect(dropdownRows().length).toBeGreaterThan(0) })
}

beforeEach(() => {
  document.body.innerHTML = ''
  vi.clearAllMocks()
  api.getProjects.mockResolvedValue({ list: [], total: 0 })
})

describe('static snapshot never bulk-mounts', () => {
  it('renders at most the window while the snapshot is far larger', async () => {
    const w = factory({ modelValue: null, options: snapshot(500, 430) })
    await flushPromises()
    await openDropdown(w)
    expect(dropdownRows().length).toBeLessThanOrEqual(100)
    expect(dropdownRows().length).toBeGreaterThan(0)
  })

  it('caps the head window by maxRenderOptions when configured', async () => {
    const w = factory({ modelValue: null, options: snapshot(500, 430), maxRenderOptions: 20 })
    await flushPromises()
    await openDropdown(w)
    expect(dropdownRows().length).toBeLessThanOrEqual(20)
  })
})

describe('snapshot stays the full search set', () => {
  it('a keyword typed into the select surfaces a row far beyond the head window', async () => {
    const w = factory({ modelValue: null, options: snapshot(500, 430) })
    await flushPromises()
    await openDropdown(w)
    const input = w.find('input')
    await input.setValue('needle')
    await vi.waitFor(() => {
      expect(dropdownTexts().some((t) => t.includes('Needle far tail'))).toBe(true)
    }, { timeout: 3000 })
    expect(dropdownRows().length).toBeLessThanOrEqual(100)
  })

  it('a keyword matching nothing honest-empties the dropdown instead of falling back to the head window', async () => {
    const w = factory({ modelValue: null, options: snapshot(500, 430) })
    await flushPromises()
    await openDropdown(w)
    const input = w.find('input')
    await input.setValue('no-such-project-xyz')
    await vi.waitFor(() => {
      expect(dropdownTexts().some((t) => t.includes('Proj 1'))).toBe(false)
    }, { timeout: 3000 })
  })
})

describe('selected row is always in the render set', () => {
  it('single mode resolves the label of a selected id outside the head window', async () => {
    const w = factory({ modelValue: 477, options: snapshot(500, 430) })
    await flushPromises()
    expect(w.text()).toContain('Proj 477')
    await openDropdown(w)
    expect(dropdownTexts().some((t) => t.includes('Proj 477'))).toBe(true)
    expect(dropdownRows().length).toBeLessThanOrEqual(101)
  })

  it('multiple mode keeps every selected id mounted outside the head window', async () => {
    const w = factory({ modelValue: [477, 488], options: snapshot(500, 430), multiple: true })
    await flushPromises()
    await openDropdown(w)
    expect(dropdownTexts().some((t) => t.includes('Proj 477'))).toBe(true)
    expect(dropdownTexts().some((t) => t.includes('Proj 488'))).toBe(true)
    expect(dropdownRows().length).toBeLessThanOrEqual(102)
  })
})

describe('remote mode keeps its contract', () => {
  it('requests one page sized by the render cap', async () => {
    api.getProjects.mockResolvedValue({ list: [{ id: 5, name: 'Remote five', code: 'R5' }], total: 1 })
    factory({ modelValue: null, options: null, maxRenderOptions: 30 })
    await flushPromises()
    expect(api.getProjects).toHaveBeenCalledWith(
      expect.objectContaining({ page: 1, size: 30, status: 1 }),
    )
  })
})
