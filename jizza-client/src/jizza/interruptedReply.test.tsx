import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'

vi.mock('@/api/conversations', () => ({
  conversationsApi: {
    list: vi.fn(), messages: vi.fn(async () => []), jobs: vi.fn(async () => []), threads: vi.fn(async () => []),
    learned: vi.fn(async () => []), rewind: vi.fn(async () => undefined), earlier: vi.fn(async () => null),
  },
}))
vi.mock('@/api/chat', () => ({
  chatApi: { send: vi.fn(), cancel: vi.fn(), job: vi.fn(), resume: vi.fn(async () => ({ jobId: 'job-2', conversationId: 'c1' })) },
}))

import { chatApi } from '@/api/chat'
import { useAssistantStore } from './assistantStore'
import { Conversation } from './Conversation'

Element.prototype.scrollIntoView = vi.fn()

afterEach(() => {
  useAssistantStore.setState({ messages: [], jobs: {}, jobOrder: [], conversationId: undefined, activeJobId: undefined, thinking: false })
  vi.clearAllMocks()
})

function show(interrupted: true | 'continued') {
  useAssistantStore.setState({
    conversationId: 'c1',
    messages: [
      { id: 1, role: 'user', text: 'Book the Goa trip', serverId: 'm1', jobId: 'job-1' },
      { id: 2, role: 'assistant', text: 'Looking at hotels', jobId: 'job-1', error: true, interrupted },
    ],
  })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><MemoryRouter><Conversation onOpenJob={() => {}} /></MemoryRouter></QueryClientProvider>)
}

describe('A reply cut off by a restart', () => {
  it('offers Continue, which picks the reply up', async () => {
    show(true)
    expect(screen.getByText('Jizza was interrupted by a restart.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByText('Continued below.')).toBeInTheDocument()
    expect(chatApi.resume).toHaveBeenCalledWith('job-1')
  })

  it('does not offer Continue twice', () => {
    show('continued')
    expect(screen.queryByRole('button', { name: 'Continue' })).not.toBeInTheDocument()
    expect(screen.getByText('Continued below.')).toBeInTheDocument()
  })
})
