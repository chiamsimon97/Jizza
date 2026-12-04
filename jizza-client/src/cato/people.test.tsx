import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { catoApi, type CatoPath } from '@/api/cato'
import { indiaLocal, whenLabel } from './form'
import { MeetingPrepView, MeetingsView } from './PeopleViews'
import { findWorkView } from './nav'

const wrap = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return ({ children }: { children: ReactNode }) => (
    <MemoryRouter><QueryClientProvider client={client}>{children}</QueryClientProvider></MemoryRouter>
  )
}

afterEach(() => { vi.restoreAllMocks() })

const forms = {
  meetings: { label: 'Meetings', noun: 'Meeting', single: false, fields: [
    { name: 'title', label: 'Meeting', type: 'text', required: true },
    { name: 'startsAt', label: 'Starts', type: 'datetime', required: true },
  ] },
}

describe('Cato people and meetings', () => {
  it('shows stored times in India time', () => {
    expect(indiaLocal('2026-12-05T05:00:00+00:00')).toBe('2026-12-05T10:30')
    expect(whenLabel('2026-12-05T05:00:00+00:00')).toContain('10:30')
  })

  it('reads the calendar, lists a meeting and makes an action item a task', async () => {
    vi.spyOn(catoApi, 'forms').mockResolvedValue(forms as never)
    const meeting = { id: 'm1', title: '1:1 with Priya', startsAt: '2026-12-05T05:00:00+00:00', attendees: [{ name: 'Priya' }],
      calendarSource: 's1', actionItems: [{ id: 'i1', text: 'Send the RFC', done: false }] }
    vi.spyOn(catoApi, 'list').mockImplementation(async (p: CatoPath) => (p === 'meetings' ? [meeting] : []))
    const sync = vi.spyOn(catoApi, 'syncMeetings').mockResolvedValue({ calendars: 1, added: 1, updated: 0, problems: [] })
    const task = vi.spyOn(catoApi, 'actionItemTask').mockResolvedValue(meeting)
    render(<MeetingsView view={findWorkView('meetings')} />, { wrapper: wrap() })
    fireEvent.click(screen.getByRole('button', { name: /Read my calendar/ }))
    expect(await screen.findByText('1 new, 0 changed.')).toBeInTheDocument()
    expect(sync).toHaveBeenCalled()
    expect(screen.getByText(/with Priya · From your calendar/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Open 1:1 with Priya' }))
    fireEvent.click(screen.getByRole('button', { name: /Make a task/ }))
    await waitFor(() => expect(task).toHaveBeenCalledWith('m1', 'i1'))
  })

  it('shows who is coming with their last note', () => {
    render(<MeetingPrepView prep={{ meeting: { id: 'm1', title: '1:1', startsAt: '' },
      people: [{ name: 'Priya Raman', known: true, relation: 'manager', lastNote: { on: '2026-11-25', note: 'Wants the RFC' } }, { name: 'x@y.example', known: false }],
      openActionItems: [{ text: 'Book the review', from: 'Planning' }] }} />, { wrapper: wrap() })
    expect(screen.getByText(/Last note \(2026-11-25\): Wants the RFC/)).toBeInTheDocument()
    expect(screen.getByText(/not in your People/)).toBeInTheDocument()
    expect(screen.getByText('Book the review')).toBeInTheDocument()
  })
})
