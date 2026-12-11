import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, within } from '@testing-library/react'
import { renderWithSnapshot, makeSnapshot } from '@/test/utils'
import { HomePage } from './HomePage'
import { lastSevenDays } from '@/components/home/homeParts'
import { useAssistantStore } from '@/jizza/assistantStore'
import { notificationsApi } from '@/api/notifications'
import { agentsApi } from '@/api/agents'
import { runsApi } from '@/api/runs'
import { appReachApi } from '@/api/appReach'
import { organizationApi } from '@/api/organization'
import type { AgentDto, NotificationDto, RunHistoryPage } from '@/types'

afterEach(() => vi.restoreAllMocks())

const runs = (items: unknown[]) => ({ items, total: items.length, stats: {} }) as unknown as RunHistoryPage

describe('Home', () => {
  it('shows a person what waits on them, what runs, their team and what needs fixing', async () => {
    vi.spyOn(notificationsApi, 'list').mockResolvedValue([{
      id: 'a', kind: 'PERMISSION_REQUEST', status: 'UNREAD', createdAt: new Date().toISOString(), body: 'Kai needs approval to pay', sourceAgentName: 'Kai',
    } as NotificationDto])
    vi.spyOn(agentsApi, 'list').mockResolvedValue([{ id: 'j', name: 'Jizza', orchestrator: true, enabled: true, status: 'active' }] as unknown as AgentDto[])
    vi.spyOn(runsApi, 'search').mockImplementation(async q => q.statuses?.includes('RUNNING')
      ? runs([{ id: 'r1', workflowName: 'Book tickets', status: 'RUNNING' }]) : runs([]))
    vi.spyOn(appReachApi, 'list').mockResolvedValue({ apps: [{ key: 'zoho.com', name: 'Zoho CRM', ways: [], order: [], chosen: null, pin: null }], rpaAgents: [] })
    renderWithSnapshot(<HomePage />, makeSnapshot('PERSONAL'))
    expect(await screen.findByText('Kai needs approval to pay')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Open chat/ })).toHaveAttribute('href', '/chat')
    expect(screen.getByRole('textbox', { name: 'Ask Jizza' })).toBeInTheDocument()
    expect(await screen.findByText('Book tickets')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /^1\s*Waiting for you/ })).toHaveAttribute('href', '/tasks/waiting')
    expect(screen.getByText(/1 thing needs you/)).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: 'Jizza' })).toHaveAttribute('href', '/agents/j')
    expect(await screen.findByText('Zoho CRM not working')).toBeInTheDocument()
  })

  it('shows an organization where work is on each blueprint, what is late and what is coming up', async () => {
    vi.spyOn(notificationsApi, 'list').mockResolvedValue([])
    vi.spyOn(agentsApi, 'list').mockResolvedValue([])
    const soon = new Date(Date.now() + 3 * 86_400_000).toISOString()
    const past = new Date(Date.now() - 2 * 86_400_000).toISOString()
    vi.spyOn(organizationApi, 'jobs').mockResolvedValue({ limit: 50, offset: 0, items: [
      { id: 'j1', number: 'JOB-1', title: 'Saved carts', status: 'open', priority: 'normal', stations: ['Review · queue'], wantedBy: soon },
      { id: 'j2', number: 'JOB-2', title: 'Dark mode', status: 'open', priority: 'urgent', stations: ['Build · Priya'], wantedBy: past },
    ] } as never)
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ organization: true } as never)
    vi.spyOn(organizationApi, 'access').mockResolvedValue({ seats: [{ id: 's1' }], permissions: [] } as never)
    vi.spyOn(organizationApi, 'panel').mockResolvedValue({ openJobs: 2, truncated: false, at: new Date().toISOString(), lines: [{
      blueprintId: 'bp', name: 'Feature idea', kind: 'company', version: 1,
      stations: [{ id: 'rev', label: 'Review', kind: 'stage', next: ['build'], older: false }, { id: 'build', label: 'Build', kind: 'stage', next: [], older: false }],
      jobs: [{ jobId: 'j1', stationId: 'rev', clock: 'on_track', title: 'Saved carts' }, { jobId: 'j2', stationId: 'build', clock: 'on_track', title: 'Dark mode' }] as never,
    }] })
    renderWithSnapshot(<HomePage />, makeSnapshot('ORGANIZATION', 'OWNER'))
    expect(await screen.findByText('Nothing is waiting for you.')).toBeInTheDocument()
    const flow = await screen.findByRole('region', { name: 'Where work is right now' })
    expect(await within(flow).findByText('Feature idea')).toBeInTheDocument()
    expect(within(flow).getByText('Review · 1')).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: /^2\s*Jobs moving\s*1 urgent/ })).toHaveAttribute('href', '/work/jobs')
    expect(screen.getByRole('link', { name: /^1\s*Late\s*Dark mode/ })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Saved carts/ })).toHaveAttribute('href', '/work/jobs/j1')
  })

  it('gives a new organization its first step instead of an error, and does not say work is moving', async () => {
    vi.spyOn(notificationsApi, 'list').mockResolvedValue([])
    vi.spyOn(agentsApi, 'list').mockResolvedValue([])
    vi.spyOn(organizationApi, 'jobs').mockResolvedValue({ limit: 50, offset: 0, items: [] } as never)
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ organization: false } as never)
    const panel = vi.spyOn(organizationApi, 'panel')
    renderWithSnapshot(<HomePage />, makeSnapshot('ORGANIZATION', 'OWNER'))
    expect(await screen.findByRole('link', { name: 'Turn it on' })).toHaveAttribute('href', '/blueprints')
    expect(screen.queryByText(/Couldn’t load/)).toBeNull()
    expect(screen.getByText(/Nothing is moving yet/)).toBeInTheDocument()
    expect(panel).not.toHaveBeenCalled()
  })

  it('tells an owner with no role how jobs will reach them', async () => {
    vi.spyOn(notificationsApi, 'list').mockResolvedValue([])
    vi.spyOn(agentsApi, 'list').mockResolvedValue([])
    vi.spyOn(organizationApi, 'jobs').mockResolvedValue({ limit: 50, offset: 0, items: [] } as never)
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ organization: true } as never)
    vi.spyOn(organizationApi, 'access').mockResolvedValue({ seats: [], permissions: [] } as never)
    vi.spyOn(organizationApi, 'panel').mockResolvedValue({ openJobs: 0, truncated: false, at: new Date().toISOString(), lines: [] })
    renderWithSnapshot(<HomePage />, makeSnapshot('ORGANIZATION', 'OWNER'))
    expect(await screen.findByText("You don't have a role yet")).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: /^0\s*Jobs moving\s*Start one from Blueprints/ })).toBeInTheDocument()
  })

  it('fills the ask box from a suggestion and sends it to a new chat', async () => {
    vi.spyOn(notificationsApi, 'list').mockResolvedValue([])
    vi.spyOn(agentsApi, 'list').mockResolvedValue([])
    vi.spyOn(runsApi, 'search').mockResolvedValue(runs([]))
    const send = vi.fn().mockResolvedValue(undefined)
    useAssistantStore.setState({ send })
    renderWithSnapshot(<HomePage />, makeSnapshot('PERSONAL'))
    fireEvent.click(screen.getByRole('button', { name: 'Plan my week' }))
    expect(screen.getByRole('textbox', { name: 'Ask Jizza' })).toHaveValue('Plan my week')
    fireEvent.click(screen.getByRole('button', { name: /Ask/ }))
    expect(send).toHaveBeenCalledWith('Plan my week')
  })

  it('counts runs per day for the last 7 days, empty days included', () => {
    const now = new Date(2026, 11, 10, 21, 0)
    const page = { buckets: [
      { start: new Date(2026, 11, 10, 0, 0).toISOString(), done: 3, failed: 1, other: 0 },
      { start: new Date(2026, 11, 8, 0, 0).toISOString(), done: 2, failed: 0, other: 0 },
      { start: new Date(2026, 11, 1, 0, 0).toISOString(), done: 9, failed: 0, other: 0 },
    ] } as unknown as RunHistoryPage
    const days = lastSevenDays(page, now)
    expect(days).toHaveLength(7)
    expect(days[6]).toMatchObject({ done: 3, failed: 1 })
    expect(days[4]).toMatchObject({ done: 2, failed: 0 })
    expect(days.reduce((n, d) => n + d.done, 0)).toBe(5)
  })
})
