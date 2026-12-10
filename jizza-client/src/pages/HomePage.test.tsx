import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { renderWithSnapshot, makeSnapshot } from '@/test/utils'
import { HomePage } from './HomePage'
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
    expect(await screen.findByText('Book tickets')).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: 'Jizza' })).toHaveAttribute('href', '/agents/j')
    expect(await screen.findByText('Zoho CRM: not working right now')).toBeInTheDocument()
  })

  it('shows an organization its open Jobs and the ones nobody has picked up', async () => {
    vi.spyOn(notificationsApi, 'list').mockResolvedValue([])
    vi.spyOn(organizationApi, 'jobs').mockResolvedValue({ limit: 8, offset: 0, items: [
      { id: 'j1', number: 'JOB-1', title: 'Saved carts', status: 'open', priority: 'normal', stations: ['Review · queue'] },
      { id: 'j2', number: 'JOB-2', title: 'Dark mode', status: 'open', priority: 'urgent', stations: ['Build · Priya'] },
    ] } as never)
    renderWithSnapshot(<HomePage />, makeSnapshot('ORGANIZATION', 'OWNER'))
    expect(await screen.findByText('Nothing is waiting for you.')).toBeInTheDocument()
    expect(await screen.findByText('Dark mode')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Waiting for someone to pick up' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'JOB-1 · Saved carts' })).toHaveAttribute('href', '/work/jobs/j1')
  })
})
