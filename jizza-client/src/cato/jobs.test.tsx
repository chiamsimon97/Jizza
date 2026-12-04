import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { catoApi, type CatoPath, type InterviewPrep } from '@/api/cato'
import { CvView, DocumentsView, PrepView } from './JobViews'
import { findWorkView } from './nav'

const wrap = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return ({ children }: { children: ReactNode }) => (
    <MemoryRouter><QueryClientProvider client={client}>{children}</QueryClientProvider></MemoryRouter>
  )
}

afterEach(() => { vi.restoreAllMocks() })

const forms = {
  'cv-versions': { label: 'CVs', noun: 'CV', single: false, fields: [{ name: 'name', label: 'Name', type: 'text', required: true }] },
}

describe('Cato job search views', () => {
  it('shows STAR outlines and marks the parts the record lacks', () => {
    const prep: InterviewPrep = {
      application: { id: 'a1', company: 'Freshworks', role: 'SDE-3', stage: 'interviewing' },
      match: { backed: [{ item: 'Strong PostgreSQL skills', by: ['PostgreSQL'] }], notBacked: ['Kubernetes in production'], rule: 'rule' },
      stories: [{ from: 'project', id: 'p1', title: 'Ledger service', situation: 'Add: where this was and what the problem was.', task: 'Lead', action: 'Add: the steps you took.', result: 'Cut close to a day' }],
      rounds: [], people: [{ id: 'c1', name: 'Arun', relation: 'referrer' }], rule: 'Stories use only your own projects and wins.',
    }
    render(<PrepView prep={prep} />, { wrapper: wrap() })
    expect(screen.getByText('Not backed by your record (1)')).toBeInTheDocument()
    expect(screen.getByText('Kubernetes in production')).toBeInTheDocument()
    expect(screen.getByText('Add: the steps you took.')).toHaveClass('italic')
    expect(screen.getByText(/People you know there: Arun/)).toBeInTheDocument()
  })

  it('builds a CV from a pasted job description and edits its bullets', async () => {
    vi.spyOn(catoApi, 'forms').mockResolvedValue(forms as never)
    const row = { id: 'v1', name: 'CV for Freshworks', content: { summary: 'Builds payments.', experience: [{ employer: 'Acme', title: 'Engineer', from: '2021-04', bullets: ['Led the billing rewrite'] }], skills: ['Kotlin'] } }
    vi.spyOn(catoApi, 'list').mockImplementation(async (p: CatoPath) => (p === 'cv-versions' ? [row] : []))
    const build = vi.spyOn(catoApi, 'buildCv').mockResolvedValue(row)
    const save = vi.spyOn(catoApi, 'saveCv').mockResolvedValue(row)
    render(<CvView view={findWorkView('cv')} />, { wrapper: wrap() })
    fireEvent.change(screen.getByLabelText('For (optional)'), { target: { value: 'Freshworks' } })
    fireEvent.change(screen.getByLabelText('Job description (optional)'), { target: { value: '- Kotlin' } })
    fireEvent.click(screen.getByRole('button', { name: 'Build CV' }))
    await waitFor(() => expect(build).toHaveBeenCalledWith({ target: 'Freshworks', description: '- Kotlin' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Open CV for Freshworks' }))
    fireEvent.change(screen.getByLabelText('Bullets for Engineer at Acme'), { target: { value: 'Led the billing rewrite\nMy own line' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save changes' }))
    await waitFor(() => expect(save).toHaveBeenCalled())
    expect(save.mock.calls[0][1].experience![0].bullets).toEqual(['Led the billing rewrite', 'My own line'])
  })

  it('uploads a document with its kind', async () => {
    vi.spyOn(catoApi, 'list').mockResolvedValue([])
    const upload = vi.spyOn(catoApi, 'uploadDocument').mockResolvedValue({ id: 'd1' })
    render(<DocumentsView />, { wrapper: wrap() })
    const file = new File(['%PDF'], 'offer.pdf', { type: 'application/pdf' })
    fireEvent.change(await screen.findByLabelText(/File \(PDF/), { target: { files: [file] } })
    fireEvent.change(screen.getByLabelText('Kind'), { target: { value: 'offer_letter' } })
    fireEvent.click(screen.getByRole('button', { name: /Upload/ }))
    await waitFor(() => expect(upload).toHaveBeenCalledWith(file, { title: 'offer.pdf', kind: 'offer_letter' }))
  })
})
