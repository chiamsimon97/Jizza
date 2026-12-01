import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { renderHook, waitFor } from '@testing-library/react'
import { QueryClientProvider } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { testQueryClient } from '@/test/utils'
import { accessView, orgSnapshot } from './model/fixtures'
import { canDo, useOrgAccess } from './useOrgAccess'

function wrapper(role: 'OWNER' | 'USER' = 'OWNER') {
  const client = testQueryClient(orgSnapshot(role))
  return ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>
}

afterEach(() => vi.restoreAllMocks())

describe('useOrgAccess', () => {
  it('answers from access/me, not from the session permission list', async () => {
    // The session lists every org permission the Admin role may hold; access/me lists what the person was given.
    const spy = vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ role: 'ADMIN', permissions: ['org_tree_view'] }))
    const { result } = renderHook(() => useOrgAccess(), { wrapper: wrapper('OWNER') })
    await waitFor(() => expect(result.current.data).toBeDefined())
    expect(spy).toHaveBeenCalledTimes(1)
    expect(result.current.can('org_tree_view')).toBe(true)
    expect(result.current.can('org_tree_manage')).toBe(false)
    expect(result.current.can('org_positions_manage')).toBe(false)
  })

  it('grants nothing while loading, and when the read fails', async () => {
    vi.spyOn(organizationApi, 'access').mockRejectedValue(new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }))
    const { result } = renderHook(() => useOrgAccess(), { wrapper: wrapper() })
    expect(result.current.can('org_tree_view')).toBe(false)
    await waitFor(() => expect(result.current.isError).toBe(true))
    expect(result.current.can('org_tree_view')).toBe(false)
  })

  it('does not ask while disabled', () => {
    const spy = vi.spyOn(organizationApi, 'access')
    renderHook(() => useOrgAccess(false), { wrapper: wrapper() })
    expect(spy).not.toHaveBeenCalled()
  })

  it('reads once and shares the answer', async () => {
    const spy = vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView())
    const { result, rerender } = renderHook(() => useOrgAccess(), { wrapper: wrapper() })
    await waitFor(() => expect(result.current.data).toBeDefined())
    rerender()
    expect(spy).toHaveBeenCalledTimes(1)
  })
})

describe('canDo', () => {
  it('is false for nothing loaded and true only for a listed permission', () => {
    expect(canDo(undefined, 'org_tree_view')).toBe(false)
    expect(canDo(accessView({ permissions: ['org_tree_view'] }), 'org_tree_view')).toBe(true)
    expect(canDo(accessView({ permissions: ['org_tree_view'] }), 'job_post')).toBe(false)
  })
})
