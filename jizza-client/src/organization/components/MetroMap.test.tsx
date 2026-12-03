import { afterEach, describe, expect, it, vi } from 'vitest'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import type { DryRunResult } from '@/organization/blueprintTypes'
import type { PanelDot, PanelLine } from '@/organization/panelTypes'
import { MetroMap } from './MetroMap'

const dot = (n: string, extra: Partial<PanelDot> = {}): PanelDot => ({
  jobId: `j${n}`, number: `JOB-${n}`, title: `Job ${n}`, priority: 'normal', confidential: false, runId: `r${n}`, stationId: 'pm', status: 'waiting',
  holder: 'Priya Nair', queued: false, actingFor: false, sentBack: false, attempt: 1, enteredAt: '2026-12-01T00:00:00Z', dueAt: null, clock: 'on_track', ...extra,
})
const lines: PanelLine[] = [{
  blueprintId: 'bp1', name: 'Feature idea', kind: 'company', version: 4,
  stations: [{ id: 'pm', label: 'PM', kind: 'stage', next: ['ba', 'ui'], older: false }, { id: 'ba', label: 'BA', kind: 'stage', next: ['qa'], older: false },
    { id: 'ui', label: 'UI', kind: 'stage', next: ['qa'], older: false }, { id: 'qa', label: 'QA sign-off', kind: 'gate', next: [], older: false }],
  jobs: [dot('1'), dot('2', { clock: 'past_due', sentBack: true, attempt: 2 }), dot('3', { confidential: true, stationId: 'qa', clock: 'due_soon', holder: null, queued: true })],
}]

function show(props: Partial<Parameters<typeof MetroMap>[0]> = {}) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(<QueryClientProvider client={client}><MemoryRouter><MetroMap lines={lines} {...props} /></MemoryRouter></QueryClientProvider>)
}

afterEach(() => { vi.restoreAllMocks(); vi.useRealTimers() })

describe('MetroMap', () => {
  it('draws a station for each step and a dot for each job, each with words as well as colour', () => {
    show()
    const svg = screen.getByRole('group', { name: 'Metro map of live jobs' })
    expect(within(svg).getByRole('group', { name: 'Feature idea, 3 open jobs' })).toBeInTheDocument()
    expect(within(svg).getByRole('group', { name: 'PM, 2 jobs' })).toBeInTheDocument()
    expect(within(svg).getByRole('group', { name: 'QA sign-off, 1 job' })).toBeInTheDocument()
    const buttons = within(svg).getAllByRole('button')
    expect(buttons.map(b => b.getAttribute('aria-label'))).toEqual([
      'JOB-1, Job 1, On track, held by Priya Nair',
      'JOB-2, Job 2, Past due, sent back (attempt 2), held by Priya Nair',
      'JOB-3, confidential job, Due soon, waiting in the shared queue',
    ])
  })

  it('explains the dots in a legend with counts', () => {
    show()
    const legend = screen.getByRole('list', { name: 'What the dots mean' })
    expect(within(legend).getByText('On track').parentElement).toHaveTextContent('1')
    expect(within(legend).getByText('Past due').parentElement).toHaveTextContent('1')
    expect(within(legend).getByText('Sent back').parentElement).toHaveTextContent('1')
    expect(within(legend).getByText('No clock').parentElement).toHaveTextContent('0')
  })

  it('reads a dot out when it is pointed at or focused, and opens it with Enter or Space', () => {
    const onOpen = vi.fn()
    show({ onOpenJob: onOpen })
    const one = screen.getByRole('button', { name: /^JOB-1,/ })
    fireEvent.mouseEnter(one)
    expect(screen.getByText('JOB-1, Job 1, On track, held by Priya Nair', { selector: '[aria-live="polite"]' })).toBeInTheDocument()
    fireEvent.mouseLeave(one)
    expect(screen.getByText(/Point at a dot, or tab to one/)).toBeInTheDocument()
    fireEvent.keyDown(one, { key: 'Enter' })
    fireEvent.keyDown(screen.getByRole('button', { name: /^JOB-2,/ }), { key: ' ' })
    fireEvent.keyDown(one, { key: 'Tab' })
    expect(onOpen.mock.calls.map(c => c[0])).toEqual(['j1', 'j2'])
    // Every dot can be reached by keyboard.
    for (const b of screen.getAllByRole('button', { name: /^JOB-/ })) expect(b).toHaveAttribute('tabindex', '0')
  })

  it('gives the same jobs as lists of stations with counts, as links, for a phone', () => {
    show()
    const phone = screen.getByLabelText('Stations by blueprint')
    const pm = within(phone).getByText('PM').closest('li')!
    expect(pm).toHaveTextContent('2 jobs')
    expect(within(pm).getByRole('link', { name: /JOB-1/ })).toHaveAttribute('href', '/work/jobs/j1')
    expect(within(pm).getByRole('link', { name: /JOB-2/ })).toHaveTextContent('Past due, sent back')
    expect(within(phone).getByText('BA').closest('li')).toHaveTextContent('0 jobs')
    expect(within(phone).getByRole('link', { name: /JOB-3/ })).toHaveTextContent('Confidential, due soon')
    expect(phone.textContent).not.toContain('Job 3')
  })

  it('draws nothing for no lines', () => {
    const { container } = show({ lines: [] })
    expect(container).toBeEmptyDOMElement()
  })

  it('says how many more jobs a crowded station has', () => {
    const crowded: PanelLine[] = [{ ...lines[0], jobs: Array.from({ length: 10 }, (_, i) => dot(String(i + 10))) }]
    show({ lines: crowded })
    expect(screen.getByText('+2 more')).toBeInTheDocument()
  })

  describe('a pretend job', () => {
    const result = (steps: { nodeId: string; name: string; kind?: string }[]): DryRunResult => ({
      blueprint: 'Feature idea', version: 'v4', coverage: [], estimateWorkingDays: null, estimatePath: [], notes: [], complete: true,
      steps: steps.map(s => ({ nodeId: s.nodeId, name: s.name, kind: s.kind ?? 'stage', attempt: 1, assignee: 'Priya Nair', assigneeKind: 'person', unit: null, badge: null,
        why: 'Round robin: Priya Nair', needsMet: [], needsMissing: [], workingHours: 1, teamBlueprint: null, childSteps: null, returns: [], note: null })) as never,
    })

    it('runs the published route as a dry run and moves along the line, step by step', async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true })
      const dry = vi.spyOn(organizationApi, 'dryRun').mockResolvedValue(result([{ nodeId: 'pm', name: 'PM' }, { nodeId: 'ba', name: 'BA' }, { nodeId: 'qa', name: 'QA sign-off', kind: 'gate' }]))
      show()
      fireEvent.click(screen.getByRole('button', { name: 'Feature idea' }))
      await waitFor(() => expect(dry).toHaveBeenCalledWith('bp1', { version: 'published' }))
      expect(await screen.findByText(/Pretend job, step 1 of 3: PM → Priya Nair/)).toBeInTheDocument()
      await act(async () => { await vi.advanceTimersByTimeAsync(1000) })
      expect(screen.getByText(/step 2 of 3: BA/)).toBeInTheDocument()
      await act(async () => { await vi.advanceTimersByTimeAsync(1000) })
      expect(screen.getByText(/step 3 of 3: QA sign-off/)).toBeInTheDocument()
      await act(async () => { await vi.advanceTimersByTimeAsync(2000) })
      expect(screen.getByText(/step 3 of 3/)).toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: 'Stop' }))
      expect(screen.queryByText(/Pretend job, step/)).toBeNull()
    })

    it('shows the server’s refusal, and is not offered when the person may not run one', async () => {
      vi.spyOn(organizationApi, 'dryRun').mockRejectedValue(new Error('There is nothing to run yet.'))
      const { unmount } = show()
      fireEvent.click(screen.getByRole('button', { name: 'Feature idea' }))
      expect(await screen.findByRole('alert')).toHaveTextContent('There is nothing to run yet.')
      unmount()
      show({ canDryRun: false })
      expect(screen.queryByText(/Run a pretend job/)).toBeNull()
    })
  })
})
