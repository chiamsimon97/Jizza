import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import type { ReplayResult } from '@/organization/panelTypes'
import { ReplaySection } from './ReplaySection'

const result: ReplayResult = {
  blueprint: 'Contract review', jobs: 2, differing: 1, notes: ['The replay uses today’s seats. It writes nothing and sends nothing.', '1 confidential job was left out.'],
  items: [
    { jobId: 'a', number: 'CON-1', title: 'Licence terms', priority: 'normal', differs: true, differences: ['Review: Ravi Kumar then, Neha Gupta now.'],
      actual: [{ stage: 'Review', who: 'Ravi Kumar', hours: 1 }], replayed: [{ stage: 'Review', who: 'Neha Gupta', hours: 2 }] },
    { jobId: 'b', number: 'CON-2', title: 'Hosting', priority: 'normal', differs: false, differences: [],
      actual: [{ stage: 'Review', who: 'Ravi Kumar', hours: 0.5 }], replayed: [{ stage: 'Review', who: 'Ravi Kumar', hours: 2 }] },
  ],
}

function show(props: Partial<Parameters<typeof ReplaySection>[0]> = {}) {
  const client = new QueryClient({ defaultOptions: { mutations: { retry: false } } })
  return render(<QueryClientProvider client={client}><ReplaySection blueprintId="bp1" version={1} {...props} /></QueryClientProvider>)
}

afterEach(() => vi.restoreAllMocks())

describe('ReplaySection', () => {
  it('saves the draft, replays it, and sets who would have got each stage beside what happened', async () => {
    const replay = vi.spyOn(organizationApi, 'replay').mockResolvedValue(result)
    const beforeRun = vi.fn().mockResolvedValue(true)
    show({ beforeRun })
    fireEvent.click(screen.getByRole('button', { name: 'Replay the last 30 jobs' }))
    expect(await screen.findByText('1 of 2 recent jobs would have gone differently.')).toBeInTheDocument()
    expect(beforeRun).toHaveBeenCalledTimes(1)
    expect(replay).toHaveBeenCalledWith('bp1')
    expect(screen.getByText(/1 confidential job was left out/)).toBeInTheDocument()
    expect(screen.getByText('Would go differently')).toBeInTheDocument()
    expect(screen.getByText('Same route and holders')).toBeInTheDocument()
    const first = screen.getByText('CON-1').closest('details')!
    fireEvent.click(within(first).getByText('Licence terms'))
    const row = within(first).getByRole('row', { name: /Review/ })
    expect(row).toHaveTextContent('Ravi Kumar took 1 h')
    expect(row).toHaveTextContent('Neha Gupta clock allows 2 h')
    expect(first).toHaveTextContent('Review: Ravi Kumar then, Neha Gupta now.')
  })

  it('does not replay when the draft could not be saved', async () => {
    const replay = vi.spyOn(organizationApi, 'replay').mockResolvedValue(result)
    show({ beforeRun: () => Promise.resolve(false) })
    fireEvent.click(screen.getByRole('button', { name: 'Replay the last 30 jobs' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The draft could not be saved')
    expect(replay).not.toHaveBeenCalled()
  })

  it('shows what the server says when there is nothing to replay', async () => {
    vi.spyOn(organizationApi, 'replay').mockRejectedValue(new Error('There is no draft to replay. Change the blueprint first.'))
    show()
    fireEvent.click(screen.getByRole('button', { name: 'Replay the last 30 jobs' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('There is no draft to replay')
  })

  it('says when there are no finished jobs, and when the route changed after the replay', async () => {
    vi.spyOn(organizationApi, 'replay').mockResolvedValue({ ...result, jobs: 0, differing: 0, items: [], notes: [] })
    const { rerender } = show()
    fireEvent.click(screen.getByRole('button', { name: 'Replay the last 30 jobs' }))
    expect(await screen.findByText('There are no finished jobs to replay yet.')).toBeInTheDocument()
    const client = new QueryClient()
    rerender(<QueryClientProvider client={client}><ReplaySection blueprintId="bp1" version={2} /></QueryClientProvider>)
    await waitFor(() => expect(screen.getByRole('note')).toHaveTextContent('The route has changed since this replay'))
  })
})
