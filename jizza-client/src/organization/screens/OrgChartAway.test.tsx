import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, acmeTree, orgSnapshot, seat } from '@/organization/model/fixtures'
import type { AwayView, OrgTree } from '@/organization/types'
import { OrgChart } from './OrgChart'

const mineTree = (): OrgTree => {
  const t = acmeTree()
  t.seats = [...t.seats, seat('s-me', 'u-back', 'Business Analyst', { holderUserId: 'user-1', holderName: 'Me', holderEmail: 'me@example.com', vacant: false })]
  t.members = [...t.members, { userId: 'user-1', email: 'me@example.com', role: 'OWNER', displayName: 'Me', seats: 1 }]
  return t
}

const away = (userId: string, name: string): AwayView =>
  ({ userId, name, awayFrom: '2026-12-01', awayTo: '2026-12-12', standInUserId: 'u-asha', standInName: 'Asha Rao', moveUnstarted: false })
const noAway = (userId: string): AwayView => ({ userId, name: null, awayFrom: null, awayTo: null, standInUserId: null, standInName: null, moveUnstarted: false })

function open(opts: { permissions?: string[]; route?: string; awayOf?: Record<string, AwayView> } = {}) {
  vi.spyOn(organizationApi, 'tree').mockResolvedValue(mineTree())
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({
    userId: 'user-1', permissions: opts.permissions ?? ['org_tree_view', 'org_seats_manage'],
    seats: [{ id: 's-me', title: 'Business Analyst', unitId: 'u-back', unitName: 'Backend', positionName: 'Software Engineer' }],
  }))
  vi.spyOn(organizationApi, 'settings').mockResolvedValue({
    workspaceId: 'ws', enabledAt: null, jobPrefix: 'JOB', agentsMayRead: false, agentsMayRemember: false,
    calendar: { tz: 'UTC', days: [1, 2, 3, 4, 5], start: '09:00', end: '17:00' },
  })
  const memberAway = vi.spyOn(organizationApi, 'memberAway').mockImplementation(async id => opts.awayOf?.[id] ?? noAway(id))
  vi.spyOn(organizationApi, 'myAway').mockResolvedValue(noAway('user-1'))
  renderWithSnapshot(<OrgChart />, orgSnapshot('OWNER'), opts.route ?? '/people/chart?view=tree')
  return { memberAway }
}

beforeEach(() => vi.useFakeTimers({ toFake: ['Date'] }).setSystemTime(new Date('2026-12-05T10:00:00Z')))
afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks() })

describe('Org chart: out of office', () => {
  it('shows “out of office until …, <name> stands in” on a role whose holder is away', async () => {
    open({ awayOf: { 'u-ravi': away('u-ravi', 'Ravi Kumar') } })
    const backend = await screen.findByRole('region', { name: 'Backend' })
    const badge = await within(backend).findByText(/Out of office until .*12.*, Asha Rao stands in/)
    expect(badge).toBeInTheDocument()
    // A person who is not away shows nothing.
    expect(within(backend).getAllByText(/Out of office until/)).toHaveLength(1)
  })

  it('opens the person’s own leave from their own role and from the page header', async () => {
    open()
    const backend = await screen.findByRole('region', { name: 'Backend' })
    fireEvent.click(within(backend).getByRole('button', { name: 'Set my out of office for Business Analyst' }))
    expect(await screen.findByRole('dialog', { name: 'Out of office' })).toBeInTheDocument()
  })

  it('opens the leave from the page header', async () => {
    open()
    fireEvent.click(await screen.findByRole('button', { name: "I'm away…" }))
    expect(await screen.findByRole('dialog', { name: 'Out of office' })).toBeInTheDocument()
  })

  it('lets someone with the roles permission set another person’s leave', async () => {
    open()
    const backend = await screen.findByRole('region', { name: 'Backend' })
    fireEvent.click(within(backend).getByRole('button', { name: 'Set out of office for Ravi Kumar' }))
    expect(await screen.findByRole('dialog', { name: 'Out of office for Ravi Kumar' })).toBeInTheDocument()
  })

  it('offers only the person’s own leave, and asks nothing about others, without the roles permission', async () => {
    const { memberAway } = open({ permissions: ['org_tree_view'] })
    const backend = await screen.findByRole('region', { name: 'Backend' })
    await waitFor(() => expect(memberAway).toHaveBeenCalledWith('user-1'))
    expect(within(backend).getByRole('button', { name: 'Set my out of office for Business Analyst' })).toBeInTheDocument()
    expect(within(backend).queryByRole('button', { name: 'Set out of office for Ravi Kumar' })).toBeNull()
    expect(memberAway).not.toHaveBeenCalledWith('u-ravi')
  })

  it('opens the dialog when My work sends the person here', async () => {
    open({ route: '/people/chart?view=tree&away=me' })
    expect(await screen.findByRole('dialog', { name: 'Out of office' })).toBeInTheDocument()
  })
})
