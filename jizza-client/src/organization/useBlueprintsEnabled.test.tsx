import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { renderHook, waitFor } from '@testing-library/react'
import { QueryClientProvider } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { makeSnapshot, testQueryClient } from '@/test/utils'
import { blueprintsState, useBlueprintsEnabled } from './useBlueprintsEnabled'
import { canDo } from './useOrgAccess'
import { accessView } from './model/fixtures'

const notFound = () => new ApiError(404, { type: 'about:blank', title: 'Not Found', status: 404 })

function wrapperFor(type: 'PERSONAL' | 'ORGANIZATION') {
  const client = testQueryClient(makeSnapshot(type))
  return ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  )
}

afterEach(() => vi.restoreAllMocks())

describe('useBlueprintsEnabled', () => {
  it('hides everything when the server answers 404, and asks only once', async () => {
    const status = vi.spyOn(organizationApi, 'status').mockRejectedValue(notFound())
    const { result } = renderHook(() => useBlueprintsEnabled(), { wrapper: wrapperFor('ORGANIZATION') })
    await waitFor(() => expect(result.current.state).toBe('off'))
    expect(status).toHaveBeenCalledTimes(1)
    expect(result.current.on).toBe(false)
    expect(result.current.serverOn).toBe(false)
  })

  it('is on when the account has turned Blueprints on', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
    const { result } = renderHook(() => useBlueprintsEnabled(), { wrapper: wrapperFor('ORGANIZATION') })
    await waitFor(() => expect(result.current.on).toBe(true))
  })

  it('is "not turned on" when the server has it but the account has not', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    const { result } = renderHook(() => useBlueprintsEnabled(), { wrapper: wrapperFor('ORGANIZATION') })
    await waitFor(() => expect(result.current.state).toBe('notOn'))
    expect(result.current.on).toBe(false)
    expect(result.current.serverOn).toBe(true)
  })

  it('never asks from an Individual account', () => {
    const status = vi.spyOn(organizationApi, 'status')
    const { result } = renderHook(() => useBlueprintsEnabled(), { wrapper: wrapperFor('PERSONAL') })
    expect(result.current.state).toBe('off')
    expect(status).not.toHaveBeenCalled()
  })

  it('reads another failure as an error, not as "off"', async () => {
    vi.spyOn(organizationApi, 'status').mockRejectedValue(new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }))
    const { result } = renderHook(() => useBlueprintsEnabled(), { wrapper: wrapperFor('ORGANIZATION') })
    await waitFor(() => expect(result.current.state).toBe('error'), { timeout: 3000 })
    expect(result.current.on).toBe(false)
  })
})

describe('blueprintsState', () => {
  it('waits until the account is known', () => {
    expect(blueprintsState(false, false, { isPending: true, error: null })).toBe('loading')
    expect(blueprintsState(true, true, { isPending: true, error: null })).toBe('loading')
  })
})

describe('canDo', () => {
  it('reads the person\'s own grants from access/me', () => {
    const access = accessView({ permissions: ['org_tree_view'] })
    expect(canDo(access, 'org_tree_view')).toBe(true)
    expect(canDo(access, 'org_tree_manage')).toBe(false)
    expect(canDo(undefined, 'org_tree_view')).toBe(false)
  })
})
