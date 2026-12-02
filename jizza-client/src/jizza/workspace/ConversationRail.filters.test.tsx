import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import type { ConversationSummary } from '@/types'

vi.mock('@/api/conversations', () => ({
  conversationsApi: { list: vi.fn(), update: vi.fn(), remove: vi.fn(), download: vi.fn() },
}))
vi.mock('@/api/agents', () => ({
  agentsApi: { list: vi.fn(async () => [
    { id: 'j', key: 'jizza', name: 'Jizza', orchestrator: true, enabled: true },
    { id: 'k', key: 'finance', name: 'Kai', orchestrator: false, enabled: true },
  ]) },
}))

import { conversationsApi } from '@/api/conversations'
import { ConversationRail } from './ConversationRail'

const at = new Date().toISOString()
const row = (id: string, title: string, over: Partial<ConversationSummary> = {}): ConversationSummary => ({
  id, title, createdAt: at, lastMessageAt: at, pinned: false, archived: false, messageCount: 2, kind: 'main', stage: 'idle', ...over,
})

function wrap(children: ReactNode) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(<QueryClientProvider client={client}>{children}</QueryClientProvider>)
}

afterEach(() => { localStorage.clear(); vi.clearAllMocks() })

describe('Conversation list filter menu', () => {
  it('filters by state, then saves the filter as a section', async () => {
    vi.mocked(conversationsApi.list).mockResolvedValue([
      row('a', 'Saturday plans'),
      row('b', 'Tax questions', { stage: 'waiting' }),
      row('c', 'Weekly report', { stage: 'working' }),
    ])
    wrap(<ConversationRail />)
    await screen.findByRole('button', { name: 'Saturday plans' })

    fireEvent.click(screen.getByRole('button', { name: 'Filter conversations' }))
    const menu = screen.getByRole('menu', { name: 'Filter conversations' })
    for (const name of ['Status', 'State', 'Last activity', 'Led by', 'Scheduled', 'Group by', 'Sort by', 'New section']) {
      expect(within(menu).getByRole('menuitem', { name: new RegExp(`^${name}`) })).toBeInTheDocument()
    }

    fireEvent.click(within(menu).getByRole('menuitem', { name: /^State/ }))
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Waiting on you' }))
    expect(screen.queryByRole('button', { name: 'Saturday plans' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Tax questions' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Filter conversations (1 on)' })).toBeInTheDocument()

    fireEvent.click(within(screen.getByRole('menu', { name: 'Filter conversations' })).getByRole('menuitem', { name: 'New section' }))
    fireEvent.change(screen.getByLabelText('Section name'), { target: { value: 'Needs me' } })
    fireEvent.submit(screen.getByLabelText('Section name'))
    expect(screen.getByRole('button', { name: 'Section: Needs me' })).toBeInTheDocument()

    // Each section keeps its own filters: reset Recents, and the new section is unchanged.
    fireEvent.click(screen.getByRole('button', { name: 'Section: Needs me' }))
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Recents' }))
    fireEvent.click(screen.getByRole('button', { name: 'Filter conversations (1 on)' }))
    fireEvent.click(screen.getByRole('menuitem', { name: 'Reset filters' }))
    expect(await screen.findByRole('button', { name: 'Saturday plans' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Section: Recents' }))
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Needs me' }))
    expect(screen.queryByRole('button', { name: 'Saturday plans' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Tax questions' })).toBeInTheDocument()
  })

  it('asks the server for archived rows and for threads when they are wanted', async () => {
    vi.mocked(conversationsApi.list).mockResolvedValue([])
    wrap(<ConversationRail />)
    await waitFor(() => expect(conversationsApi.list).toHaveBeenCalledWith({ q: undefined, archived: false, threads: false }))

    fireEvent.click(screen.getByRole('button', { name: 'Filter conversations' }))
    fireEvent.click(screen.getByRole('menuitem', { name: /^Status/ }))
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'All' }))
    await waitFor(() => expect(conversationsApi.list).toHaveBeenCalledWith({ q: undefined, archived: true, threads: false }))

    fireEvent.click(screen.getByRole('menuitem', { name: /^Led by/ }))
    fireEvent.click(await screen.findByRole('menuitemradio', { name: 'Kai' }))
    await waitFor(() => expect(conversationsApi.list).toHaveBeenCalledWith({ q: undefined, threads: true }))
  })
})
