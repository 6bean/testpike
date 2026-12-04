/**
 * Assertion re-judge and two-way assertion/response linkage contract.
 *
 * Pinned clauses (run console right column + detail drawer):
 *  1. only the editable mount carries the re-judge entry; the "what will be
 *     sent" preview stays read-only (honest absence, no dead buttons);
 *  2. the editor opens prefilled with the recorded assertion payload and its
 *     submit emits that exact text — the page posts it to the judge-only door,
 *     it is never re-judged on the client;
 *  3. clicking a failed assertion row highlights the response line that holds
 *     its JsonPath value (no re-matching: the path comes from the recorded row);
 *  4. a response field line carries an insert-as-assertion action that emits a
 *     template row of the documented shape (type/op/path/expect).
 */
import 'element-plus/dist/index.css'
import { mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import zhCN from '@/utils/locales/zh-CN'
import enUS from '@/utils/locales/en-US'

import ApiExchangePanel from '@/views/apitest/ApiExchangePanel.vue'
import type { ApiRunExchange } from '@/api/apiTest'

const EXCHANGE_REQUEST = '{"method":"GET","url":"https://dev.example.com/pr/api/v1/orders","headers":{},"body":""}'
const EXCHANGE_RESPONSE = '{"code":"50001","message":"order rejected","data":{"id":7}}'
const EXCHANGE_ASSERTIONS = '[{"type":"status","op":"eq","expect":200,"passed":true,"actual":200},'
  + '{"type":"body","op":"exact","path":"$.code","expect":"0","passed":false,"actual":"50001"}]'

function exchange(): ApiRunExchange {
  return {
    taskId: 31,
    request: EXCHANGE_REQUEST,
    response: EXCHANGE_RESPONSE,
    assertions: EXCHANGE_ASSERTIONS,
    truncated: false,
    rawBytes: 0,
  }
}

function factory(editable: boolean) {
  const i18n = createI18n({
    legacy: false,
    locale: 'zh-CN',
    messages: { 'zh-CN': zhCN, 'en-US': enUS },
  })
  return mount(ApiExchangePanel, {
    props: { exchange: exchange(), loading: false, errorText: '', editable },
    global: { plugins: [ElementPlus, i18n] },
    attachTo: document.body,
  })
}

describe('assertion re-judge contract', () => {
  it('keeps the read-only mount free of re-judge and insert actions', () => {
    const wrapper = factory(false)
    expect(wrapper.find('[data-test="apitest-exchange-rejudge-open"]').exists()).toBe(false)
    expect(wrapper.find('[data-test^="apitest-exchange-insert-"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('opens the editor prefilled with the recorded assertions and emits the edited text', async () => {
    const wrapper = factory(true)
    await wrapper.find('[data-test="apitest-exchange-rejudge-open"]').trigger('click')
    const area = wrapper.find('[data-test="apitest-exchange-rejudge-editor"]')
    expect(area.exists()).toBe(true)
    const prefilled = (area.element as HTMLTextAreaElement).value
    expect(prefilled).toBe(EXCHANGE_ASSERTIONS)
    await area.setValue('[{"type":"status","op":"eq","expect":201,"passed":true,"actual":201}]')
    await wrapper.find('[data-test="apitest-exchange-rejudge-submit"]').trigger('click')
    const emitted = wrapper.emitted('rejudge')
    expect(emitted).toHaveLength(1)
    expect(emitted?.[0]?.[0]).toContain('"expect":201')
    expect(wrapper.find('[data-test="apitest-exchange-rejudge-editor"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('highlights the response line addressed by a failed assertion row', async () => {
    const wrapper = factory(true)
    await wrapper.find('[data-test="apitest-exchange-assertion-row-2"]').trigger('click')
    const hit = wrapper.find('[data-test="apitest-exchange-response-hit"]')
    expect(hit.exists()).toBe(true)
    expect(hit.text()).toContain('code')
    expect(hit.text()).toContain('50001')
    wrapper.unmount()
  })

  it('emits an assertion template row from a response field line', async () => {
    const wrapper = factory(true)
    await wrapper.find('[data-test="apitest-exchange-insert-1"]').trigger('click')
    const emitted = wrapper.emitted('insert-assertion')
    expect(emitted).toHaveLength(1)
    const row = JSON.parse(String(emitted?.[0]?.[0]))
    expect(row).toMatchObject({ type: 'body', op: 'exact', path: '$.code', expect: '50001' })
    wrapper.unmount()
  })
})
