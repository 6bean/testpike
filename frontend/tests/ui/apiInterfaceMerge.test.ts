import { describe, expect, it } from 'vitest'

import {
  collectionRowOf,
  filterInterfaceRows,
  mergeInterfaceRows,
  type InterfaceEndpointRow,
  type InterfaceRequestRow,
} from '@/utils/apiInterfaceMerge'

const endpoints: InterfaceEndpointRow[] = [
  {
    endpointKey: 'GET /orders',
    method: 'GET',
    path: '/orders',
    title: 'Order list',
    deprecated: false,
    requestsCreated: 1,
  },
  {
    endpointKey: 'POST /orders',
    method: 'POST',
    path: '/orders',
    title: 'Create order',
    deprecated: false,
    requestsCreated: 0,
  },
  {
    endpointKey: 'DELETE /orders/{var}',
    method: 'DELETE',
    path: '/orders/{id}',
    title: null,
    deprecated: true,
    requestsCreated: 2,
  },
]

const requests: InterfaceRequestRow[] = [
  {
    id: 11,
    name: 'List orders',
    method: 'GET',
    urlPath: '/orders',
    contractEndpointKey: 'GET /orders',
  },
  {
    id: 12,
    name: 'Hand written',
    method: 'GET',
    urlPath: '/health',
    contractEndpointKey: null,
  },
]

describe('API-test interface table dual source', () => {
  it('keeps stored requests in their order and folds endpoint metadata in', () => {
    const rows = mergeInterfaceRows(requests, endpoints)
    expect(rows[0]).toMatchObject({
      rowKey: 'req:11',
      requestId: 11,
      endpointKey: 'GET /orders',
      title: 'Order list',
      needsRequest: false,
    })
    expect(rows[1]).toMatchObject({
      rowKey: 'req:12',
      requestId: 12,
      endpointKey: null,
      title: null,
    })
  })

  it('appends unmatched endpoints in key order and marks the void ones', () => {
    const rows = mergeInterfaceRows(requests, endpoints)
    const orphans = rows.slice(2)
    expect(orphans.map((row) => row.rowKey)).toEqual([
      'ep:DELETE /orders/{var}',
      'ep:POST /orders',
    ])
    expect(orphans[0].needsRequest).toBe(false) // two requests exist elsewhere
    expect(orphans[0].deprecated).toBe(true)
    expect(orphans[1].needsRequest).toBe(true) // nobody built a request yet
  })

  it('never emits duplicate endpoint rows when two requests share a key', () => {
    const twin: InterfaceRequestRow[] = [
      ...requests,
      { ...requests[0], id: 13, name: 'Second list orders' },
    ]
    const rows = mergeInterfaceRows(twin, endpoints)
    expect(rows.filter((row) => row.rowKey === 'ep:GET /orders')).toHaveLength(0)
    expect(rows.filter((row) => row.endpointKey === 'GET /orders')).toHaveLength(2)
  })

  it('works with an empty endpoint list (contract not imported yet)', () => {
    const rows = mergeInterfaceRows(requests, [])
    expect(rows).toHaveLength(2)
    expect(rows.every((row) => row.needsRequest === false)).toBe(true)
  })

  it('renders a stored request row identically in the plain collection lens', () => {
    const row = collectionRowOf(requests[0])
    expect(row).toMatchObject({
      rowKey: 'req:11',
      method: 'GET',
      urlPath: '/orders',
      requestId: 11,
      requestName: 'List orders',
      endpointKey: 'GET /orders',
      deprecated: false,
      needsRequest: false,
    })
  })

  it('filters both sources by method, path and title', () => {
    const rows = mergeInterfaceRows(requests, endpoints)
    expect(filterInterfaceRows(rows, 'post').map((row) => row.rowKey)).toEqual([
      'ep:POST /orders',
    ])
    expect(filterInterfaceRows(rows, 'orders')).toHaveLength(3)
    expect(filterInterfaceRows(rows, 'hand')).toHaveLength(1)
    expect(filterInterfaceRows(rows, '   ')).toHaveLength(4)
  })
})
