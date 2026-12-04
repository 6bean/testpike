/**
 * Immediate single-request run contract (api-testing workbench).
 *
 * Evidence defended: the admin bridge has carried single-request run doors for
 * a while (`POST/GET/DELETE /api/v1/apitest/runs`), yet the workbench only
 * offered whole-collection runs — a user tweaking one interface had to launch
 * the entire set. This contract pins the client mirror plus the two pure rules
 * the page leans on:
 *
 * 1. the run doors hit the admin bridge with the exact payload shape the
 *    controller declares (`{requestId, envId}`), never the internal core path;
 * 2. run status decoding is a pure, total mapping: known ledgers render their
 *    own words, an unknown code is shown verbatim instead of being dressed up
 *    as "queued" (honest-state rule), and the in-flight predicate drives the
 *    stop condition of the bounded poll so a finished run never keeps a timer.
 */
import { describe, expect, it, vi } from 'vitest'

const requestCalls: Array<Record<string, unknown>> = []
import { localeStampedHeadersMock } from '../fixtures/requestMock'
vi.mock('@/api/request', () => ({
  ...localeStampedHeadersMock,
  request: vi.fn((config: Record<string, unknown>) => {
    requestCalls.push(config)
    return Promise.resolve(null)
  }),
}))

import { clearRuns, createRun, deleteRun, getRun, listRunsByRequest } from '@/api/apiTest'
import { apiRunInFlight, apiRunStatusMeta } from '@/utils/apiRunStatus'

describe('single-request run doors', () => {
  it('posts the request id and environment id to the admin bridge', async () => {
    await createRun({ requestId: 12, envId: 7 })
    const cfg = requestCalls.at(-1)!
    expect(cfg.url).toBe('/apitest/runs')
    expect(cfg.method).toBe('post')
    expect(cfg.data).toEqual({ requestId: 12, envId: 7 })
  })

  it('reads one run, the request-level history, and the two delete doors', async () => {
    await getRun(33)
    expect(requestCalls.at(-1)).toMatchObject({ url: '/apitest/runs/33', method: 'get' })

    await listRunsByRequest(12)
    expect(requestCalls.at(-1)).toMatchObject({ url: '/apitest/runs', method: 'get', params: { requestId: 12 } })

    await deleteRun(33)
    expect(requestCalls.at(-1)).toMatchObject({ url: '/apitest/runs/33', method: 'delete' })

    await clearRuns(12)
    expect(requestCalls.at(-1)).toMatchObject({ url: '/apitest/runs', method: 'delete', params: { requestId: 12 } })
  })
})

describe('run status decoding', () => {
  it('maps every known ledger state to its own words and tag tone', () => {
    expect(apiRunStatusMeta(0)).toMatchObject({ labelKey: 'apitest.run.status.queued', tagType: 'info', terminal: false })
    expect(apiRunStatusMeta(1)).toMatchObject({ labelKey: 'apitest.run.status.passed', tagType: 'success', terminal: true })
    expect(apiRunStatusMeta(2)).toMatchObject({ labelKey: 'apitest.run.status.assertFailed', tagType: 'danger', terminal: true })
    expect(apiRunStatusMeta(3)).toMatchObject({ labelKey: 'apitest.run.status.executionError', tagType: 'danger', terminal: true })
    expect(apiRunStatusMeta(4)).toMatchObject({ labelKey: 'apitest.run.status.skipped', tagType: 'warning', terminal: true })
  })

  it('shows an unknown code verbatim rather than pretending it is queued', () => {
    const meta = apiRunStatusMeta(9)
    expect(meta.labelKey).toBe('apitest.run.status.unknown')
    expect(meta.tagType).toBe('info')
    expect(meta.raw).toBe(true)
    expect(meta.terminal).toBe(true)
  })

  it('treats only queued/running as in flight', () => {
    expect(apiRunInFlight(0)).toBe(true)
    expect(apiRunInFlight(1)).toBe(false)
    expect(apiRunInFlight(2)).toBe(false)
    expect(apiRunInFlight(null)).toBe(false)
    expect(apiRunInFlight(undefined)).toBe(false)
  })
})
