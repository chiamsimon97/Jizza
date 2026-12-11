import { describe, expect, it, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'

vi.mock('@/api/proactive', () => ({
  proactiveApi: {
    get: vi.fn(async () => ({ briefEnabled: true, briefAt: '08:00:00', routineToBrief: false, checkInsEnabled: false, checkInEveryMinutes: 30, checkInFrom: '08:00', checkInUntil: '20:00', checkInMonthlyLimit: 1, timeZone: 'Asia/Kolkata', checkInSpentThisMonth: 0, heldForBrief: 2 })),
    update: vi.fn(async () => ({})),
    sendBrief: vi.fn(async () => ({ notificationId: null })),
    checkIn: vi.fn(),
  },
}))
vi.mock('@/api/days', () => ({
  daysApi: {
    list: vi.fn(async () => [{ id: 'd1', day: '2026-12-10', text: 'You planned the Goa trip.', edited: true, updatedAt: '' }]),
    edit: vi.fn(), remove: vi.fn(), writeToday: vi.fn(),
  },
}))
const send = vi.fn()
vi.mock('@/jizza/assistantStore', () => ({
  useAssistantStore: (pick: (s: unknown) => unknown) => pick({ send, setDockOpen: vi.fn() }),
}))
vi.mock('@/api/recipes', async (orig) => ({
  ...(await orig<typeof import('@/api/recipes')>()),
  recipesApi: {
    list: vi.fn(async () => [{ id: 'r1', agentId: 'a1', name: 'Meeting brief', whenToUse: 'I ask about a meeting', steps: 'Look up people', apps: ['Gmail'], enabled: true, uses: 3, updatedAt: '' }]),
    create: vi.fn(), update: vi.fn(), remove: vi.fn(),
  },
}))

import { ProactiveCards } from './ProactiveCards'
import { DaysPanel } from '@/components/cosmos/DaysPanel'
import { RecipesTab } from '@/components/agents/RecipesTab'
import { proactiveApi } from '@/api/proactive'
import type { AgentDto } from '@/types'

const wrap = (ui: ReactNode) => render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>{ui}</QueryClientProvider>)

describe('Phase 2 screens', () => {
  beforeEach(() => send.mockClear())

  it('shows the brief with what is waiting and says when there is nothing to send', async () => {
    wrap(<ProactiveCards />)
    expect(await screen.findByText('Morning brief')).toBeInTheDocument()
    expect(screen.getByText(/2 updates are waiting/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Send it now/ }))
    expect(await screen.findByText('Nothing to put in a brief right now.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('switch', { name: 'Turn check-ins on' }))
    await waitFor(() => expect(proactiveApi.update).toHaveBeenCalledWith({ checkInsEnabled: true }))
  })

  it('lists diary days and marks the ones the person edited', async () => {
    wrap(<DaysPanel open onClose={() => {}} />)
    expect(await screen.findByText('You planned the Goa trip.')).toBeInTheDocument()
    expect(screen.getByText('edited by you')).toBeInTheDocument()
  })

  it('shows a recipe and asks Jizza to draft a workflow from it', async () => {
    wrap(<RecipesTab agent={{ id: 'a1', name: 'Cato' } as AgentDto} />)
    expect(await screen.findByText('Meeting brief')).toBeInTheDocument()
    expect(screen.getByText(/Used 3 times · Apps: Gmail/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Turn into workflow/ }))
    expect(send).toHaveBeenCalledWith(expect.stringContaining('Turn my "Meeting brief" recipe (under Cato) into a workflow'))
  })
})
