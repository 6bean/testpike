/**
 *
 * Why this test exists: the two columns carry different business meanings —
 * "start" is the run's first frame, "last activity" is its newest frame. They used
 * to render through the relative-time wording, so a run that finished a minute
 * after it started showed the identical string in both cells and read as a
 * duplicated column. Pinned clauses:
 * 1. both cells render the absolute instant to the second (YYYY-MM-DD HH:mm:ss);
 * 2. the two cells render the row's own firstAt / lastAt — never the same field;
 * 3. TimeCell keeps relative wording for its default mode (other call sites
 * must not change behaviour), and its absolute mode drops the redundant
 * tooltip because the visible text already is the absolute instant.
 */
import 'element-plus/dist/index.css'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'

import RunHistoryDialog, { type RunHistoryRow } from '@/components/RunHistoryDialog.vue'
import TimeCell from '@/components/TimeCell.vue'

function i18n() {
  return createI18n({ legacy: false, locale: 'zh-CN', messages: { 'zh-CN': zhCN, 'en-US': enUS } })
}

function row(): RunHistoryRow {
  return {
    runToken: 'run-abc',
    eventCount: 7,
    hasError: false,
    firstAt: '2026-12-02T03:41:09',
    lastAt: '2026-12-02T03:44:15',
  }
}

async function mountedDialog() {
  const wrapper = mount(RunHistoryDialog, {
    props: {
      modelValue: false,
      loadRuns: async () => [row()],
      fetchFrames: async () => [],
      retentionParam: 'ai.stream.event-retention-days',
    },
    global: { plugins: [ElementPlus, i18n()] },
    attachTo: document.body,
  })
  await wrapper.vm.$nextTick()
  // the dialog loads on the closed→open transition, mirroring the page's own call
  await wrapper.setProps({ modelValue: true })
  // el-dialog teleports its body, so the cells live under document.body, not the wrapper
  for (let i = 0; i < 20; i += 1) {
    await new Promise((resolve) => setTimeout(resolve, 10))
    await wrapper.vm.$nextTick()
    if (document.querySelector('[data-test="run-history-start-run-abc"]')) break
  }
  return wrapper
}

describe('run history time columns', () => {
  it('renders both instants absolutely, to the second, from distinct fields', async () => {
    const wrapper = await mountedDialog()
    const start = document.querySelector('[data-test="run-history-start-run-abc"]')
    const last = document.querySelector('[data-test="run-history-last-run-abc"]')
    expect(start).not.toBeNull()
    expect(last).not.toBeNull()
    expect((start as HTMLElement).textContent).toBe('2026-12-02 03:41:09')
    expect((last as HTMLElement).textContent).toBe('2026-12-02 03:44:15')
    expect((start as HTMLElement).textContent).not.toBe((last as HTMLElement).textContent)
    wrapper.unmount()
  })

  it('keeps relative wording as the default TimeCell mode', () => {
    const wrapper = mount(TimeCell, {
      props: { iso: '2026-12-02T03:41:09' },
      global: { plugins: [i18n()] },
    })
    expect(wrapper.text()).not.toMatch(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/)
    expect(wrapper.attributes('title')).toBe('2026-12-02 03:41:09')
    wrapper.unmount()
  })

  it('absolute mode shows the instant and needs no tooltip repeat', () => {
    const wrapper = mount(TimeCell, {
      props: { iso: '2026-12-02T03:41:09', mode: 'absolute' },
      global: { plugins: [i18n()] },
    })
    expect(wrapper.text()).toBe('2026-12-02 03:41:09')
    expect(wrapper.attributes('title')).toBe('')
    wrapper.unmount()
  })
})
