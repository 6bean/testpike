import { describe, expect, it } from 'vitest'

import { detailRouteKey } from '@/router/detailRouteKey'

function routeOf(name: unknown, params: Record<string, unknown>) {
  return { name, params } as never
}

describe('detailRouteKey', () => {
  it('leaves routes without an id param on the current reuse behaviour', () => {
    expect(detailRouteKey(routeOf('CaseList', {}))).toBeUndefined()
    expect(detailRouteKey(routeOf('CaseList', { projectId: '7' }))).toBeUndefined()
  })

  it('gives each record of a detail route its own key', () => {
    const first = detailRouteKey(routeOf('CaseDetail', { id: '41' }))
    const second = detailRouteKey(routeOf('CaseDetail', { id: '42' }))
    expect(first).toBe('CaseDetail-41')
    expect(second).toBe('CaseDetail-42')
    expect(first).not.toBe(second)
  })

  it('keeps the same key for the same record so query changes do not remount', () => {
    const plain = detailRouteKey(routeOf('CaseDetail', { id: '41' }))
    const withQuery = detailRouteKey(routeOf('CaseDetail', { id: '41' }))
    expect(plain).toBe(withQuery)
  })

  it('treats numeric and string ids of the same record as one key', () => {
    expect(detailRouteKey(routeOf('CaseDetail', { id: 41 }))).toBe(
      detailRouteKey(routeOf('CaseDetail', { id: '41' }))
    )
  })

  it('covers detail routes beyond the case screen', () => {
    expect(detailRouteKey(routeOf('PlanDetail', { id: '9' }))).toBe('PlanDetail-9')
    expect(detailRouteKey(routeOf('BatchDetail', { id: '9' }))).not.toBe(
      detailRouteKey(routeOf('PlanDetail', { id: '9' }))
    )
  })
})
