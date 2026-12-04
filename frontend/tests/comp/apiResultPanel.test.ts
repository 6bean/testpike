/**
 * Right-hand results column contract (api-testing workbench).
 *
 * The column puts the latest run and the send preview beside the editor so the
 * change -> run -> read -> change loop closes on one screen. Pinned clauses:
 *  1. the column renders the shared exchange panel with the latest run payload
 *     and the status/duration chips;
 *  2. the preview block stays a hint until a preview was asked for, then mounts
 *     the same panel in preview mode (response section omitted);
 *  3. the page wires the column, its grabber, the narrow tab with the new-result
 *     dot, and both entry points feed the same component (single source).
 */
import 'element-plus/dist/index.css'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'

import ApiResultPane from '@/views/apitest/ApiResultPane.vue'
import viewRaw from '@/views/apitest/ApiTestView.vue?raw'
import type { ApiRunExchange } from '@/api/apiTest'

const TEST_REQUEST = '{"method":"GET","url":"https://dev.example.com/pr/api/v1/items",'
  + '"headers":{"X-Trace":"on"},"body":{}}'
const TEST_RESPONSE = '{"code":"0","data":[]}'
const TEST_ASSERTIONS = '[{"type":"status","op":"eq","expect":200,"passed":true,"actual":200}]'

function exchange(withResponse: boolean): ApiRunExchange {
  return {
    taskId: 7,
    request: TEST_REQUEST,
    response: withResponse ? TEST_RESPONSE : '',
    assertions: TEST_ASSERTIONS,
    truncated: false,
    rawBytes: 0,
  }
}

function factory(overrides: Record<string, unknown> = {}) {
  const i18n = createI18n({
    legacy: false,
    locale: 'zh-CN',
    messages: { 'zh-CN': zhCN, 'en-US': enUS },
  })
  return mount(ApiResultPane, {
    props: {
      exchange: exchange(true),
      loading: false,
      errorText: '',
      hasRun: true,
      statusLabel: 'passed',
      statusTagType: 'success',
      durationMs: 128,
      previewExchange: null,
      previewLoading: false,
      previewError: '',
      previewShown: false,
      ...overrides,
    },
    global: { plugins: [ElementPlus, i18n] },
    attachTo: document.body,
  })
}

describe('results column', () => {
  it('renders the latest run exchange with its status and duration', () => {
    const wrapper = factory()
    expect(wrapper.find('[data-test="apitest-result-status"]').text()).toBe('passed')
    expect(wrapper.find('[data-test="apitest-result-duration"]').text()).toContain('128')
    expect(wrapper.find('[data-test="apitest-exchange-response"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="apitest-exchange-response-body"]').text()).toContain('"code": "0"')
    wrapper.unmount()
  })

  it('hides the run chips and the full-screen door when no run exists', () => {
    const wrapper = factory({ hasRun: false, exchange: null, durationMs: null })
    expect(wrapper.find('[data-test="apitest-result-status"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="apitest-result-full-open"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="apitest-exchange-empty"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('keeps the preview block a hint until a preview is requested', () => {
    const empty = factory()
    expect(empty.find('[data-test="apitest-result-preview-empty"]').exists()).toBe(true)
    empty.unmount()

    const shown = factory({
      previewShown: true,
      previewExchange: exchange(false),
    })
    expect(shown.find('[data-test="apitest-result-preview-empty"]').exists()).toBe(false)
    // only the run block keeps a response section; the preview block omits it
    expect(shown.findAll('[data-test="apitest-exchange-response"]')).toHaveLength(1)
    expect(shown.text()).toContain('dev.example.com/pr/api/v1/items')
    shown.unmount()
  })

  it('asks the page for a preview and for the full-screen view', async () => {
    const wrapper = factory()
    await wrapper.find('[data-test="apitest-result-preview-btn"]').trigger('click')
    await wrapper.find('[data-test="apitest-result-full-open"]').trigger('click')
    const events = wrapper.emitted()
    expect(events.preview).toHaveLength(1)
    expect(events['full-open']).toHaveLength(1)
    wrapper.unmount()
  })
})

describe('page wiring', () => {
  it('mounts the column, its grabber and the narrow tab with the new-result dot', () => {
    expect(viewRaw).toContain('data-test="apitest-result-column"')
    expect(viewRaw).toContain('data-test="apitest-result-resizer"')
    expect(viewRaw).toContain('data-test="apitest-result-tab"')
    expect(viewRaw).toContain('data-test="apitest-result-badge"')
    expect(viewRaw).toContain('data-test="apitest-workspace-pane-results"')
  })

  it('feeds both shapes from the same component and the same preview door', () => {
    const mounts = viewRaw.match(/<ApiResultPane/g) ?? []
    expect(mounts).toHaveLength(2)
    expect(viewRaw).toContain("@preview=\"openDraftPreview('panel')\"")
    expect(viewRaw).toContain('@full-open="openExchange(currentRun)"')
    expect(viewRaw).toContain('readResultPanelPct(')
    expect(viewRaw).toContain('writeResultPanelPct(')
  })
})
