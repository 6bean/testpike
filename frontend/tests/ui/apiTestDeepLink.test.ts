import { describe, expect, it } from 'vitest'

import {
  applyApiTestDeepLink,
  parseApiTestDeepLink,
} from '@/utils/apiTestDeepLink'

describe('API-test workbench addressable state', () => {
  it('reads a set and a request target from a plain query', () => {
    expect(parseApiTestDeepLink({ collectionId: '12', requestId: '345' })).toEqual({
      collectionId: 12,
      requestId: 345,
      tab: 'form',
    })
  })

  it('drops non-positive and non-numeric targets instead of half-landing', () => {
    expect(parseApiTestDeepLink({ collectionId: '0', requestId: 'abc' })).toEqual({
      collectionId: null,
      requestId: null,
      tab: 'form',
    })
    expect(parseApiTestDeepLink({ collectionId: '-3' })).toEqual({
      collectionId: null,
      requestId: null,
      tab: 'form',
    })
  })

  it('reads the first value when the router hands an array', () => {
    expect(parseApiTestDeepLink({ collectionId: ['7', '8'] })).toEqual({
      collectionId: 7,
      requestId: null,
      tab: 'form',
    })
  })

  it('reads a known workspace pane and falls back to the editor for an unknown one', () => {
    expect(parseApiTestDeepLink({ tab: 'history' }).tab).toBe('history')
    expect(parseApiTestDeepLink({ tab: 'process' }).tab).toBe('process')
    expect(parseApiTestDeepLink({ tab: 'nope' }).tab).toBe('form')
    expect(parseApiTestDeepLink({ tab: ['history', 'form'] }).tab).toBe('history')
  })

  it('clears the request target when another set is picked', () => {
    const next = applyApiTestDeepLink(
      { collectionId: '1', requestId: '5', projectCode: 'demo', keyword: 'k' },
      { collectionId: 2 },
    )
    expect(next).toEqual({ collectionId: '2', projectCode: 'demo', keyword: 'k' })
  })

  it('lands a set switch back on the editor pane, dropping a stale pane key', () => {
    const next = applyApiTestDeepLink(
      { collectionId: '1', requestId: '5', tab: 'history' },
      { collectionId: 2 },
    )
    expect(next).toEqual({ collectionId: '2' })
  })

  it('keeps the owning set when a request is opened', () => {
    const next = applyApiTestDeepLink({ collectionId: '1' }, { requestId: 9 })
    expect(next).toEqual({ collectionId: '1', requestId: '9' })
  })

  it('removes the key when a target is explicitly cleared', () => {
    const next = applyApiTestDeepLink({ collectionId: '1', requestId: '9' }, { requestId: null })
    expect(next).toEqual({ collectionId: '1' })
  })

  it('writes a non-default pane and drops the key when the editor is picked again', () => {
    expect(applyApiTestDeepLink({ requestId: '9' }, { tab: 'process' })).toEqual({
      requestId: '9',
      tab: 'process',
    })
    expect(applyApiTestDeepLink({ requestId: '9', tab: 'process' }, { tab: 'form' })).toEqual({
      requestId: '9',
    })
  })

  it('lets an explicit pane pick win over the set-switch default', () => {
    const next = applyApiTestDeepLink(
      { collectionId: '1', tab: 'history' },
      { collectionId: 2, tab: 'process' },
    )
    expect(next).toEqual({ collectionId: '2', tab: 'process' })
  })

  it('round-trips through parse without drift', () => {
    const written = applyApiTestDeepLink({}, { collectionId: 4, requestId: 6, tab: 'history' })
    expect(parseApiTestDeepLink(written)).toEqual({ collectionId: 4, requestId: 6, tab: 'history' })
  })
})
