import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { catoApi } from '@/api/cato'
import { AppraisalView, GoalDetail, SettingsView, SkillsMapPanel, defaultPeriod } from './GrowthViews'

const wrap = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return ({ children }: { children: ReactNode }) => (
    <MemoryRouter><QueryClientProvider client={client}>{children}</QueryClientProvider></MemoryRouter>
  )
}

afterEach(() => { vi.restoreAllMocks() })

describe('Cato growth views', () => {
  it('picks the April-to-March appraisal year', () => {
    expect(defaultPeriod(new Date(2026, 11, 4))).toEqual({ from: '2026-04-01', to: '2027-03-31' })
    expect(defaultPeriod(new Date(2026, 1, 10))).toEqual({ from: '2025-04-01', to: '2026-03-31' })
  })

  it('shows the skills map from the server, and a skill with no evidence', async () => {
    vi.spyOn(catoApi, 'skillsMap').mockResolvedValue({ skills: [
      { name: 'Kotlin', skillId: 's1', months: 83, years: 6.9, lastUsed: 'now', evidence: [{ kind: 'position', id: 'j1', label: 'Engineer at Acme' }], noEvidence: false },
      { name: 'Rust', skillId: 's2', months: 0, years: 0, evidence: [], noEvidence: true },
    ] })
    render(<SkillsMapPanel />, { wrapper: wrap() })
    expect(await screen.findByText('6 yrs 11 mos · using now')).toBeInTheDocument()
    expect(screen.getByText(/No evidence yet/)).toBeInTheDocument()
  })

  it('opens a goal with its gap and adds a check-in', async () => {
    vi.spyOn(catoApi, 'gap').mockResolvedValue({
      goal: { id: 'g1' }, needLevel: 'strong', have: 1, total: 2,
      skills: [
        { name: 'Kotlin', state: 'have', level: 'expert', months: 40, learning: [] },
        { name: 'Mentoring', state: 'missing', level: null, months: 0, learning: [] },
      ],
    })
    vi.spyOn(catoApi, 'list').mockResolvedValue([])
    const create = vi.spyOn(catoApi, 'create').mockResolvedValue({ id: 'c1' })
    render(<GoalDetail goal={{ id: 'g1', title: 'Staff engineer' }} />, { wrapper: wrap() })
    expect(await screen.findByText('Missing')).toBeInTheDocument()
    expect(screen.getByText(/1 of 2 at strong or above/)).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('How it is going'), { target: { value: 'Led my first design review' } })
    fireEvent.change(screen.getByLabelText('Progress percent'), { target: { value: '30' } })
    fireEvent.click(screen.getByRole('button', { name: 'Check in' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith('goal-checkins', { goalId: 'g1', note: 'Led my first design review', progressPct: 30 }))
  })

  it('builds the appraisal pack for the period', async () => {
    const appraisal = vi.spyOn(catoApi, 'appraisal').mockResolvedValue({
      from: '2026-04-01', to: '2027-03-31', achievements: [{ id: 'a1', onDate: '2026-06-10', title: 'Cut build time', metricText: '60% faster' }],
      projects: [], certifications: [], learning: [], feedback: [], goalsMet: [], text: 'Work summary',
    })
    render(<AppraisalView />, { wrapper: wrap() })
    expect(await screen.findByText('2026-06-10: Cut build time (60% faster)')).toBeInTheDocument()
    expect(appraisal).toHaveBeenCalled()
    expect(screen.getByRole('button', { name: /Copy/ })).toBeInTheDocument()
  })

  it('changes a reminder setting', async () => {
    vi.spyOn(catoApi, 'config').mockResolvedValue([
      { key: 'reminders.cert_expiry_days', label: 'Remind me this many days before a certificate expires', value: 60, defaultValue: 60, changed: false },
    ])
    const put = vi.spyOn(catoApi, 'putConfig').mockResolvedValue({ key: 'reminders.cert_expiry_days', label: '', value: 30, defaultValue: 60, changed: true })
    render(<SettingsView />, { wrapper: wrap() })
    const box = await screen.findByLabelText('Remind me this many days before a certificate expires')
    fireEvent.change(box, { target: { value: '30' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(put).toHaveBeenCalledWith('reminders.cert_expiry_days', 30))
  })

  it('lets the user choose to be asked first for a kind of fact said in chat', async () => {
    vi.spyOn(catoApi, 'config').mockResolvedValue([
      { key: 'reminders.cert_expiry_days', label: 'Remind me this many days before a certificate expires', value: 60, defaultValue: 60, changed: false },
      { key: 'structures.confirm.professional.skill', label: 'Skills said in chat', value: 'auto', defaultValue: 'auto', changed: false },
    ])
    const put = vi.spyOn(catoApi, 'putConfig').mockResolvedValue({ key: 'structures.confirm.professional.skill', label: '', value: 'ask', defaultValue: 'auto', changed: true })
    render(<SettingsView />, { wrapper: wrap() })
    expect(await screen.findByText('Facts you mention in chat')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Skills said in chat'), { target: { value: 'ask' } })
    await waitFor(() => expect(put).toHaveBeenCalledWith('structures.confirm.professional.skill', 'ask'))
  })
})
