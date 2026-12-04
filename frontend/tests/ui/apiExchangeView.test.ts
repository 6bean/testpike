/**
 * Exchange view contract (api-testing workbench).
 *
 * The drawer renders what the executor recorded; it must not re-judge a row.
 * Shapes below are copied from a live snapshot row (request / assertions
 * columns decoded verbatim), so a future schema drift shows up here first.
 */
import { describe, expect, it } from 'vitest'
import {
  assertionPayloadUnstructured,
  parseAssertionRows,
  parseRequestView,
} from '@/utils/exchangeView'

const LIVE_REQUEST = '{"method":"GET","url":"https://platform.example.com/pr/api/v1/auth/me","headers":{"Authorization":"Beare****"},"body":null}'
const LIVE_ASSERTIONS = '[{"type":"status","op":"eq","expect":401,"passed":false,"actual":200}]'

describe('request view', () => {
  it('splits a recorded request into method, url, header rows and body', () => {
    const view = parseRequestView(LIVE_REQUEST)
    expect(view.parseFailed).toBe(false)
    expect(view.method).toBe('GET')
    expect(view.url).toBe('https://platform.example.com/pr/api/v1/auth/me')
    expect(view.headers).toEqual([{ name: 'Authorization', value: 'Beare****' }])
    expect(view.bodyText).toBe('')
  })

  it('keeps an object body as pretty text and a plain text payload verbatim', () => {
    const withBody = parseRequestView('{"method":"POST","url":"/x","body":{"a":1}}')
    expect(withBody.bodyText).toContain('"a": 1')

    const plain = parseRequestView('GET /health')
    expect(plain.parseFailed).toBe(true)
    expect(plain.bodyText).toBe('GET /health')
  })

  it('never unmasks a header value it received', () => {
    const view = parseRequestView(LIVE_REQUEST)
    expect(view.headers[0].value).toBe('Beare****')
  })
})

describe('assertion rows', () => {
  it('mirrors the recorded verdict instead of judging again', () => {
    const rows = parseAssertionRows(LIVE_ASSERTIONS)
    expect(rows).toHaveLength(1)
    // expect 401, actual 200: the snapshot already decided the row failed.
    expect(rows[0]).toMatchObject({
      type: 'status',
      op: 'eq',
      expectText: '401',
      actualText: '200',
      passed: false,
    })
  })

  it('carries the locating operand per row type', () => {
    const rows = parseAssertionRows(
      '[{"type":"body","op":"exact","path":"$.data.id","expect":"9","passed":true,"actual":"9"},'
        + '{"type":"header","op":"contains","name":"content-type","expect":"json","passed":true,"actual":"application/json"},'
        + '{"type":"extract","path":"$.data.token","saveAs":"TOKEN","passed":true,"actual":"abc"}]',
    )
    expect(rows[0].target).toBe('$.data.id')
    expect(rows[1].target).toBe('content-type')
    expect(rows[2].target).toBe('$.data.token -> TOKEN')
    expect(rows.every((row) => row.passed)).toBe(true)
  })

  it('reports an unstructured payload so the drawer keeps the raw text', () => {
    expect(assertionPayloadUnstructured('not json')).toBe(true)
    expect(assertionPayloadUnstructured('{"type":"status"}')).toBe(true)
    expect(assertionPayloadUnstructured(LIVE_ASSERTIONS)).toBe(false)
    expect(assertionPayloadUnstructured('')).toBe(false)
    expect(parseAssertionRows('not json')).toEqual([])
  })
})
