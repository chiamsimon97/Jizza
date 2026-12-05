import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { catoApi, type CatoHome } from '@/api/cato'
import { introsApi } from '@/api/intros'
import type { AgentDto } from '@/types'
import { WorkTab } from '@/cato/WorkTab'

const wrap = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return ({ children }: { children: ReactNode }) => (
    <MemoryRouter initialEntries={['/career']}><QueryClientProvider client={client}>{children}</QueryClientProvider></MemoryRouter>
  )
}

const cato = { id: 'a1', key: 'professional', name: 'Cato' } as AgentDto
const EMPTY: CatoHome = {
  profile: {}, currentJobs: [], experienceMonths: 0, topSkills: [], expiringCertifications: [],
  counts: { positions: 0, education: 0, skills: 0, certifications: 0 },
  setup: { hidden: false, steps: [{ key: 'profile', done: false }, { key: 'experience', done: false }, { key: 'skills', done: false }, { key: 'certifications', done: false }] },
}

afterEach(() => { vi.restoreAllMocks() })

describe('Area intro slides', () => {
  it('opens by itself on an empty Work record and walks through with Next, Skip for now and Done', async () => {
    vi.spyOn(catoApi, 'home').mockResolvedValue(EMPTY)
    vi.spyOn(introsApi, 'marks').mockResolvedValue({})
    const mark = vi.spyOn(introsApi, 'mark').mockResolvedValue({ professional: 'done' })
    const create = vi.spyOn(catoApi, 'create').mockResolvedValue({ id: 'j1' })
    render(<WorkTab agent={cato} />, { wrapper: wrap() })

    expect(await screen.findByRole('heading', { name: 'Your work record' })).toBeInTheDocument()
    expect(screen.getByText('1 of 7')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Next/ }))

    // The profile slide names its parts and takes the current job, saved with Next.
    expect(screen.getByRole('heading', { name: 'Profile and experience' })).toBeInTheDocument()
    expect(screen.getByText('Education')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('Current job title'), { target: { value: 'Engineer' } })
    fireEvent.change(screen.getByLabelText('Employer'), { target: { value: 'Zoho' } })
    fireEvent.click(screen.getByRole('button', { name: /Next/ }))
    await waitFor(() => expect(create).toHaveBeenCalledWith('positions', { title: 'Engineer', employer: 'Zoho' }))

    expect(await screen.findByRole('heading', { name: 'Skills and certifications' })).toBeInTheDocument()
    for (let i = 0; i < 4; i++) fireEvent.click(screen.getByRole('button', { name: 'Skip for now' }))
    expect(screen.getByRole('heading', { name: 'Ready when you are' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Skip for now' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: /Done/ }))
    await waitFor(() => expect(mark).toHaveBeenCalledWith('professional', 'done'))
    expect(await screen.findByText('Set up your Work record')).toBeInTheDocument()
  })

  it('stays closed once finished, and opens again from What’s here', async () => {
    vi.spyOn(catoApi, 'home').mockResolvedValue(EMPTY)
    vi.spyOn(introsApi, 'marks').mockResolvedValue({ professional: 'skipped' })
    const mark = vi.spyOn(introsApi, 'mark').mockResolvedValue({ professional: 'skipped' })
    render(<WorkTab agent={cato} />, { wrapper: wrap() })
    expect(await screen.findByText('Set up your Work record')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Your work record' })).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: 'What’s here' }))
    expect(screen.getByRole('heading', { name: 'Your work record' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Close the intro' }))
    expect(await screen.findByText('Set up your Work record')).toBeInTheDocument()
    expect(mark).not.toHaveBeenCalled()
  })

  it('does not open on a record with entries', async () => {
    vi.spyOn(catoApi, 'home').mockResolvedValue({ ...EMPTY, counts: { ...EMPTY.counts, skills: 2 } })
    vi.spyOn(introsApi, 'marks').mockResolvedValue({})
    render(<WorkTab agent={cato} />, { wrapper: wrap() })
    expect(await screen.findByText('Set up your Work record')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Your work record' })).toBeNull()
  })
})
