/**
 * Operation-column fit contract (shared RowActions).
 *
 * Report: on the extraction page the operation column cut its own content off —
 * three CJK links plus the "more" trigger need ~290px, the column is 250px, and
 * the cell clips the overflow, so the "more" door was pinned entirely outside
 * the visible box (measured 0 of 50px visible). A fixed set of links must never
 * be clipped: whatever does not fit folds into the "more" dropdown.
 *
 * Pinned clauses:
 *  1. in a narrow cell the rendered links plus the "more" trigger stay inside
 *     the cell's content box (no overflow, nothing hidden);
 *  2. folding is by measured width, not by a page-level magic max — every
 *     action stays reachable: visible links + dropdown items = the full set;
 *  3. in a wide cell nothing folds: all links render, no "more" trigger.
 */
import 'element-plus/dist/index.css'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import { defineComponent, h } from 'vue'
import { createPinia } from 'pinia'
import RowActions from '@/components/RowActions.vue'
import type { RowAction } from '@/components/RowActions.vue'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'

const ACTIONS: RowAction[] = [
  { key: 'extract', label: '提取需求点' },
  { key: 'reanalyze', label: '分析文档变更', type: 'warning' },
  { key: 'parseDetail', label: '解析详情' },
  { key: 'delete', label: '删除文档', type: 'danger' },
]

/** Mirrors the el-table cell the component lives in (padding box + clipping). */
function mountInCell(contentWidth: number, actions: RowAction[] = ACTIONS, max?: number) {
  const i18n = createI18n({
    legacy: false,
    locale: 'zh-CN',
    messages: { 'zh-CN': zhCN, 'en-US': enUS },
  })
  const Host = defineComponent({
    setup() {
      return () =>
        h(
          'div',
          {
            class: 'cell',
            style: {
              width: `${contentWidth + 24}px`,
              padding: '0 12px',
              overflow: 'hidden',
              whiteSpace: 'normal',
            },
          },
          [h(RowActions, { actions, max })]
        )
    },
  })
  return mount(Host, {
    global: { plugins: [ElementPlus, i18n, createPinia()] },
    attachTo: document.body,
  })
}

async function settle(): Promise<void> {
  const frame = (): Promise<void> => new Promise((resolve) => requestAnimationFrame(() => resolve()))
  for (let i = 0; i < 6; i += 1) await frame()
  await new Promise((resolve) => setTimeout(resolve, 120))
  for (let i = 0; i < 3; i += 1) await frame()
}

function geometry(root: Element) {
  const cell = root.parentElement as HTMLElement
  const cs = getComputedStyle(cell)
  const cellBox = cell.getBoundingClientRect()
  const contentRight = cellBox.right - parseFloat(cs.paddingRight)
  const links = Array.from(root.querySelectorAll<HTMLElement>('.row-actions__item'))
  const more = root.querySelector<HTMLElement>('[data-test="ra-more"]')
  const moreBox = more ? more.getBoundingClientRect() : null
  return {
    links: links.map((el) => el.innerText.trim()),
    linkOverflow: links.map((el) => Math.round(el.getBoundingClientRect().right - contentRight)),
    rowOverflow: Math.round(root.getBoundingClientRect().right - contentRight),
    moreInside: moreBox ? moreBox.right <= cellBox.right + 0.5 : null,
  }
}

describe('operation column fits its content', () => {
  it('folds the surplus links into "more" instead of clipping them', async () => {
    const wrapper = mountInCell(226)
    await settle()
    const root = wrapper.find('[data-test="row-actions"]').element
    const g = geometry(root)
    // Nothing may stick out of the cell: that is what hid the "more" door.
    expect(g.rowOverflow).toBeLessThanOrEqual(0)
    expect(Math.max(...g.linkOverflow)).toBeLessThanOrEqual(0)
    expect(g.moreInside).toBe(true)
    // The fold is real (fewer links than actions) …
    expect(g.links.length).toBeLessThan(ACTIONS.length)
    // … and nothing is lost: every action is still reachable.
    document.querySelectorAll('[data-test="ra-more"]').forEach((el) => el.dispatchEvent(new MouseEvent('click', { bubbles: true })))
    await settle()
    const dropdownKeys = Array.from(document.querySelectorAll('.el-dropdown-menu__item')).map((el) => el.textContent?.trim())
    expect(dropdownKeys).toEqual(expect.arrayContaining(ACTIONS.slice(g.links.length).map((a) => a.label)))
    wrapper.unmount()
  })

  it('renders every link when the cell is wide enough', async () => {
    const wrapper = mountInCell(600, ACTIONS, ACTIONS.length)
    await settle()
    const root = wrapper.find('[data-test="row-actions"]').element
    const g = geometry(root)
    expect(g.links).toEqual(ACTIONS.map((a) => a.label))
    expect(g.moreInside).toBeNull()
    expect(g.rowOverflow).toBeLessThanOrEqual(0)
    wrapper.unmount()
  })
})
