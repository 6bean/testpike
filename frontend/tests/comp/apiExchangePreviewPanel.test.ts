/**
 * "What will be sent" preview contract (api-testing workbench).
 *
 * The preview reuses the recorded-exchange panel — one rendering source, so the
 * preview and the post-run exchange can never drift. Pinned clauses:
 *  1. the preview shows the four request segments (method / url / headers /
 *     body) and the assertion rows, decoded from the server payload verbatim;
 *  2. the response section is omitted in preview mode (nothing was sent), while
 *     the normal exchange mode keeps it;
 *  3. a masked header value is rendered as received — the panel never unmasks
 *     nor re-derives a credential;
 *  4. the page wires both draft doors (run draft, what will be sent) and the
 *     preview drawer, and the run panel carries the draft badge for a draft row.
 */
import 'element-plus/dist/index.css'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'

import ApiExchangePanel from '@/views/apitest/ApiExchangePanel.vue'
import viewRaw from '@/views/apitest/ApiTestView.vue?raw'
import type { ApiRunExchange } from '@/api/apiTest'

const PREVIEW_REQUEST = '{"method":"POST","url":"https://dev.example.com/pr/api/v1/orders?page=1",'
  + '"headers":{"Authorization":"Bear***MASKED***","Content-Type":"application/json"},'
  + '"body":{"sku":"A-1","qty":2}}'
const PREVIEW_ASSERTIONS = '[{"type":"status","op":"eq","expect":200,"passed":true,"actual":200},'
  + '{"type":"body","op":"exact","path":"$.code","expect":"0","passed":false,"actual":"50001"}]'

function previewExchange(): ApiRunExchange {
  return {
    taskId: 0,
    request: PREVIEW_REQUEST,
    response: '',
    assertions: PREVIEW_ASSERTIONS,
    truncated: false,
    rawBytes: 0,
  }
}

function factory(exchange: ApiRunExchange, responseHidden: boolean) {
  const i18n = createI18n({
    legacy: false,
    locale: 'zh-CN',
    messages: { 'zh-CN': zhCN, 'en-US': enUS },
  })
  return mount(ApiExchangePanel, {
    props: { exchange, loading: false, errorText: '', responseHidden },
    global: { plugins: [ElementPlus, i18n] },
    attachTo: document.body,
  })
}

describe('what-will-be-sent preview', () => {
  it('renders method, url, headers and body from the server payload', () => {
    const wrapper = factory(previewExchange(), true)
    expect(wrapper.find('[data-test="apitest-exchange-request-method"]').text()).toBe('POST')
    expect(wrapper.find('[data-test="apitest-exchange-request-url"]').text())
      .toBe('https://dev.example.com/pr/api/v1/orders?page=1')
    const headerRows = wrapper.findAll('[data-test="apitest-exchange-request-headers"] tbody tr')
    expect(headerRows).toHaveLength(2)
    expect(wrapper.text()).toContain('Content-Type')
    expect(wrapper.find('[data-test="apitest-exchange-request-body"]').text()).toContain('"sku": "A-1"')
    wrapper.unmount()
  })

  it('renders the recorded verdicts without judging again', () => {
    const wrapper = factory(previewExchange(), true)
    const rows = wrapper.findAll('[data-test^="apitest-exchange-assertion-row-"]')
    expect(rows).toHaveLength(2)
    expect(wrapper.find('[data-test="apitest-exchange-assertion-verdict-1"]').text()).toBe('通过')
    expect(wrapper.find('[data-test="apitest-exchange-assertion-verdict-2"]').text()).toBe('未通过')
    wrapper.unmount()
  })

  it('omits the response section in preview mode and keeps it for a real exchange', () => {
    const preview = factory(previewExchange(), true)
    expect(preview.find('[data-test="apitest-exchange-response"]').exists()).toBe(false)
    preview.unmount()

    const exchange = factory({ ...previewExchange(), response: '{"code":"0"}' }, false)
    expect(exchange.find('[data-test="apitest-exchange-response"]').exists()).toBe(true)
    expect(exchange.find('[data-test="apitest-exchange-response-body"]').text()).toContain('"code": "0"')
    exchange.unmount()
  })

  it('shows a masked header value as received', () => {
    const wrapper = factory(previewExchange(), true)
    expect(wrapper.text()).toContain('Bear***MASKED***')
    wrapper.unmount()
  })
})

describe('page wiring', () => {
  it('offers both draft doors, the preview drawer and the draft badge', () => {
    expect(viewRaw).toContain('data-test="apitest-preview-btn"')
    expect(viewRaw).toContain('data-test="apitest-draft-run-btn"')
    expect(viewRaw).toContain('data-test="apitest-preview-drawer"')
    expect(viewRaw).toContain('data-test="apitest-run-draft-badge"')
    // the preview drawer mounts the shared panel in preview mode
    expect(viewRaw).toContain('response-hidden')
  })

  it('feeds the draft payload from the editor form in the server shape', () => {
    expect(viewRaw).toContain('createDraftRun(')
    expect(viewRaw).toContain('previewDraftRun(')
    expect(viewRaw).toContain('urlPath: formUrlPath.value')
    expect(viewRaw).toContain("parseJsonText(formAuth.value, '{}')")
  })
})
