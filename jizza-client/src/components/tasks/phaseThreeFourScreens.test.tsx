import { describe, expect, it, vi } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import type { ReactNode } from 'react'

vi.mock('@/api/backgroundTasks', () => ({
  backgroundTasksApi: {
    list: vi.fn(async () => [{
      id: 't1', title: 'Research CRM vendors', ask: 'Compare', status: 'stuck', maxMinutes: 120, spendLimit: 2, spent: 0.4, workedMinutes: 12,
      lastError: 'Part 2 needs you: sign in to Zoho', createdAt: '',
      steps: [{ title: 'HubSpot', state: 'done', result: '50 dollars a seat' }, { title: 'Zoho', state: 'failed' }, { title: 'Freshsales', state: 'pending' }],
    }]),
    create: vi.fn(), pause: vi.fn(), stop: vi.fn(),
    resume: vi.fn(async () => ({ id: 't1', title: 'Research CRM vendors', ask: 'Compare', status: 'running', maxMinutes: 120, spendLimit: 2, spent: 0, workedMinutes: 0, createdAt: '', steps: [] })),
  },
}))
vi.mock('@/api/channels', async orig => ({
  ...(await orig<typeof import('@/api/channels')>()),
  channelsApi: {
    status: vi.fn(async () => [{ kind: 'telegram', configured: true, botName: 'JizzaBot', receiving: 'polling' }]),
    list: vi.fn(async () => [{ id: 'l1', kind: 'telegram', displayName: 'Chiam', verified: true, choice: 'questions', createdAt: '' }]),
    start: vi.fn(async () => ({ linkId: 'l2', code: 'ABCD2345', openLink: 'https://t.me/JizzaBot?start=ABCD2345', expiresAt: '' })),
    choose: vi.fn(async () => ({})), unlink: vi.fn(),
    away: vi.fn(async () => ({ on: false })), setAway: vi.fn(async () => ({ on: true })),
  },
}))
vi.mock('@/api/watches', async orig => ({
  ...(await orig<typeof import('@/api/watches')>()),
  watchesApi: {
    list: vi.fn(async () => [{ id: 'w1', agentId: null, agentName: 'Jizza', name: 'Important clients', triggerId: 'c1', triggerLabel: 'New mail', app: 'Gmail', rules: [], instructions: '', actions: ['tell', 'draft'], workflowIds: [], monthlyLimit: 1, spentThisMonth: 0.1, enabled: true }]),
    decisions: vi.fn(async () => [{ id: 'd1', watchId: 'w1', watchName: 'Important clients', summary: 'priya@acme.com: Review on Friday?', action: 'draft', why: 'Acme asks to move the review', status: 'waiting', at: '' }]),
    update: vi.fn(), remove: vi.fn(), create: vi.fn(),
  },
}))
vi.mock('@/api/mcp', async orig => ({ ...(await orig<typeof import('@/api/mcp')>()), mcpTriggersApi: { list: vi.fn(async () => []) } }))
vi.mock('@/api/workflows', () => ({ workflowsApi: { list: vi.fn(async () => []) } }))

import { BackgroundTasks } from './BackgroundTasks'
import { ChannelsPage } from '@/pages/settings/ChannelsPage'
import { WatchesTab } from '@/components/agents/WatchesTab'
import { backgroundTasksApi } from '@/api/backgroundTasks'
import { channelsApi } from '@/api/channels'
import type { AgentDto } from '@/types'

const wrap = (ui: ReactNode) => render(
  <MemoryRouter><QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>{ui}</QueryClientProvider></MemoryRouter>)

describe('Phase 3 and 4 screens', () => {
  it('shows a background task as a checklist and lets a stuck one go on', async () => {
    wrap(<BackgroundTasks />)
    expect(await screen.findByText('Research CRM vendors')).toBeInTheDocument()
    expect(screen.getByText('Needs you')).toBeInTheDocument()
    expect(screen.getByText('50 dollars a seat')).toBeInTheDocument()
    expect(screen.getByText(/1 of 3 parts done/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Go on' }))
    await waitFor(() => expect(backgroundTasksApi.resume).toHaveBeenCalledWith('t1'))
  })

  it('links Telegram with a code and sets what a chat gets', async () => {
    wrap(<ChannelsPage />)
    fireEvent.click(await screen.findByRole('button', { name: 'Link a Telegram chat' }))
    expect(await screen.findByLabelText('Link code')).toHaveTextContent('/start ABCD2345')
    fireEvent.change(screen.getByLabelText('What Chiam gets'), { target: { value: 'urgent' } })
    await waitFor(() => expect(channelsApi.choose).toHaveBeenCalledWith('l1', 'urgent'))
    fireEvent.click(screen.getByRole('button', { name: "I'm away now" }))
    await waitFor(() => expect(channelsApi.setAway).toHaveBeenCalled())
  })

  it("lists an agent's watches with each decision's reason", async () => {
    wrap(<WatchesTab agent={{ id: 'a1', name: 'Jizza', orchestrator: true } as AgentDto} />)
    expect(await screen.findByText('Important clients')).toBeInTheDocument()
    expect(await screen.findByText('Why: Acme asks to move the review')).toBeInTheDocument()
    expect(screen.getByText('(waiting for your approval)')).toBeInTheDocument()
  })
})
