import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { catoApi, type CatoFieldDef, type CatoFormCardData, type CatoFormDef, type CatoPath } from '@/api/cato'
import { CatoFormCard } from '@/jizza/CatoFormCard'
import { execute } from '@/jizza/assistantStore'
import { menuFor } from '@/components/layout/navigation'
import type { AgentDto } from '@/types'
import { WorkTab } from './WorkTab'
import { bodyOf, durationLabel, missing, spanLabel, startValues } from './form'

const wrap = (path = '/career') => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return ({ children }: { children: ReactNode }) => (
    <MemoryRouter initialEntries={[path]}><QueryClientProvider client={client}>{children}</QueryClientProvider></MemoryRouter>
  )
}

const POSITION_FIELDS: CatoFieldDef[] = [
  { name: 'employer', label: 'Employer', type: 'text', required: true, max: 160 },
  { name: 'title', label: 'Title', type: 'text', required: true, max: 160 },
  { name: 'startMonth', label: 'Started', type: 'month', required: false },
  { name: 'endMonth', label: 'Ended', type: 'month', required: false },
  { name: 'skills', label: 'Skills used', type: 'list', required: false, max: 40 },
]
const SKILL_FIELDS: CatoFieldDef[] = [
  { name: 'name', label: 'Skill', type: 'text', required: true, max: 80 },
  { name: 'level', label: 'Level', type: 'enum', required: false, values: ['learning', 'working', 'strong', 'expert'] },
  { name: 'top', label: 'Top skill', type: 'bool', required: false },
]
const def = (label: string, noun: string, fields: CatoFieldDef[], single = false): CatoFormDef => ({ label, noun, single, fields })
const FORMS = {
  profile: def('Profile', 'Profile', [{ name: 'headline', label: 'Headline', type: 'text', required: false, max: 160 }], true),
  positions: def('Experience', 'Job', POSITION_FIELDS),
  compensation: def('Pay', 'Pay', [{ name: 'amount', label: 'Amount', type: 'money', required: true }]),
  education: def('Education', 'Education', []),
  skills: def('Skills', 'Skill', SKILL_FIELDS),
  certifications: def('Certifications', 'Certification', []),
} as Record<CatoPath, CatoFormDef>
const cato = { id: 'a1', key: 'professional', name: 'Cato' } as AgentDto

afterEach(() => { vi.restoreAllMocks() })

describe('Work form values', () => {
  it('turns a stored row into form values and back, sending only what changed', () => {
    const row = { id: 'p1', employer: 'Zoho', title: 'Engineer', startMonth: '2022-06-01', endMonth: null, skills: ['Kotlin', 'SQL'] }
    const start = startValues(POSITION_FIELDS, row)
    expect(start).toMatchObject({ startMonth: '2022-06', endMonth: '', skills: 'Kotlin\nSQL' })
    expect(bodyOf(POSITION_FIELDS, { ...start, endMonth: '2024-03', skills: 'Kotlin\n\nGo ' }, start))
      .toEqual({ endMonth: '2024-03', skills: ['Kotlin', 'Go'] })
    expect(bodyOf(POSITION_FIELDS, { ...start, startMonth: '' }, start)).toEqual({ startMonth: null })
    expect(bodyOf(POSITION_FIELDS, { employer: 'Acme', title: '', startMonth: '', endMonth: '', skills: '' }))
      .toEqual({ employer: 'Acme' })
    expect(missing(POSITION_FIELDS, { employer: 'Acme', title: ' ' })).toEqual(['Title'])
  })

  it('counts a span in years and months', () => {
    expect(durationLabel(33)).toBe('2 yrs 9 mos')
    expect(durationLabel(1)).toBe('1 mo')
    expect(spanLabel({ id: 'x', startMonth: '2019-07-01', endMonth: '2022-03-01' })).toBe('Jul 2019 – Mar 2022 · 2 yrs 9 mos')
  })
})

describe('Work page', () => {
  it('lists jobs with a promotion under its job, and adds one', async () => {
    vi.spyOn(catoApi, 'forms').mockResolvedValue(FORMS)
    vi.spyOn(catoApi, 'list').mockResolvedValue([
      { id: 'j1', employer: 'Zoho', title: 'Senior Engineer', startMonth: '2023-01-01', endMonth: '2025-03-01', source: 'manual' },
      { id: 'j2', employer: 'Zoho', title: 'Lead Engineer', startMonth: '2025-04-01', endMonth: null, parentPositionId: 'j1', source: 'chat' },
    ])
    const create = vi.spyOn(catoApi, 'create').mockResolvedValue({ id: 'j3' })
    render(<WorkTab agent={cato} />, { wrapper: wrap('/career?view=experience') })
    expect(await screen.findByText('Lead Engineer · Zoho')).toBeInTheDocument()
    expect(screen.getByText('From chat')).toBeInTheDocument()
    expect(screen.getByText('Current')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Add/ }))
    const dialog = await screen.findByRole('dialog')
    fireEvent.change(within(dialog).getByLabelText('Employer'), { target: { value: 'Freshworks' } })
    fireEvent.change(within(dialog).getByLabelText('Title'), { target: { value: 'SDE-2' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith('positions', { employer: 'Freshworks', title: 'SDE-2' }))
  })

  it('pins a top skill with the star', async () => {
    vi.spyOn(catoApi, 'forms').mockResolvedValue(FORMS)
    vi.spyOn(catoApi, 'list').mockResolvedValue([{ id: 's1', name: 'Kotlin', level: 'strong', top: false }])
    const update = vi.spyOn(catoApi, 'update').mockResolvedValue({ id: 's1' })
    render(<WorkTab agent={cato} />, { wrapper: wrap('/career?view=skills') })
    fireEvent.click(await screen.findByRole('button', { name: 'Pin Kotlin as a top skill' }))
    await waitFor(() => expect(update).toHaveBeenCalledWith('skills', 's1', { top: true }))
  })

  it('shows the setup guide and snapshot on Home', async () => {
    vi.spyOn(catoApi, 'home').mockResolvedValue({
      profile: {}, currentJobs: [{ id: 'j1', employer: 'Zoho', title: 'Lead Engineer', startMonth: '2025-04-01' }],
      experienceMonths: 40, topSkills: [{ id: 's1', name: 'Kotlin' }],
      expiringCertifications: [{ id: 'c1', name: 'CKA', daysLeft: 20 }],
      counts: { positions: 2, education: 0, skills: 1, certifications: 1 },
      setup: { hidden: false, steps: [{ key: 'profile', done: false }, { key: 'experience', done: true }, { key: 'skills', done: true }, { key: 'certifications', done: true }] },
    })
    render(<WorkTab agent={cato} />, { wrapper: wrap() })
    expect(await screen.findByText('Set up your Work record')).toBeInTheDocument()
    expect(screen.getByText('3 yrs 4 mos')).toBeInTheDocument()
    expect(screen.getByText('expires in 20 days')).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: 'Tell Cato' })).toBeInTheDocument()
  })
})

describe('Cato form in chat', () => {
  const card: CatoFormCardData = {
    id: 'f1', path: 'compensation', noun: 'Pay', title: 'Add to Work: Pay',
    values: { kind: 'ctc', amount: 2400000, positionId: 'j1' },
    fields: [
      { name: 'positionId', label: 'Job', type: 'ref', required: false },
      { name: 'kind', label: 'Kind', type: 'enum', required: false, values: ['ctc', 'base'] },
      { name: 'amount', label: 'Amount', type: 'money', required: true },
    ],
  }

  it('reads the card from a reply and saves it only on Save', async () => {
    expect(execute([{ type: 'cato_form', payload: card }, { type: 'cato_form', payload: { id: 'x' } }] as never, false).catoForms).toEqual([card])
    vi.spyOn(catoApi, 'list').mockResolvedValue([{ id: 'j1', employer: 'Zoho', title: 'Engineer' }])
    const create = vi.spyOn(catoApi, 'create').mockResolvedValue({ id: 'c1' })
    render(<CatoFormCard card={{ ...card, id: `f-${Math.random()}` }} />, { wrapper: wrap('/chat') })
    expect(screen.getByText('Not saved yet. Check it, then press Save.')).toBeInTheDocument()
    expect(create).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith('compensation', { positionId: 'j1', kind: 'ctc', amount: 2400000 }))
    expect(await screen.findByText('Saved to Work.')).toBeInTheDocument()
  })
})

describe('Work in the menu', () => {
  it('joins the Individual menu only while the switch is on', () => {
    const labels = (work: boolean) => menuFor(undefined, { work }).main.map(h => h.label)
    expect(labels(true)).toContain('Work')
    expect(labels(false)).not.toContain('Work')
  })
})
