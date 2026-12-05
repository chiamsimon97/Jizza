import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { structuresApi, type StructureChip } from '@/api/structures'
import { StructureChips } from './StructureChips'
import { execute } from './assistantStore'

const wrap = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return ({ children }: { children: ReactNode }) => (
    <MemoryRouter><QueryClientProvider client={client}>{children}</QueryClientProvider></MemoryRouter>
  )
}
const chip: StructureChip = {
  agentKey: 'professional', agentName: 'Cato', slot: 'professional.certification', label: 'Certifications',
  summary: 'Certifications: AWS Solutions Architect Associate', status: 'saved', token: 'tok-1', screen: '/career?view=certifications',
}

afterEach(() => { vi.restoreAllMocks() })

describe('StructureChips', () => {
  it('says where the fact went, links there, and undoes it', async () => {
    const undo = vi.spyOn(structuresApi, 'undo').mockResolvedValue({ undone: true })
    render(<StructureChips chips={[chip]} />, { wrapper: wrap() })
    expect(screen.getByText('Saved to Cato · Certifications: AWS Solutions Architect Associate')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Open' })).toHaveAttribute('href', '/career?view=certifications')
    fireEvent.click(screen.getByRole('button', { name: /Undo/ }))
    await waitFor(() => expect(undo).toHaveBeenCalledWith('tok-1'))
    expect(await screen.findByText('Undone')).toBeInTheDocument()
  })

  it('shows why an undo failed', async () => {
    vi.spyOn(structuresApi, 'undo').mockRejectedValue(new Error('This was saved more than 7 days ago.'))
    render(<StructureChips chips={[chip]} />, { wrapper: wrap() })
    fireEvent.click(screen.getByRole('button', { name: /Undo/ }))
    expect(await screen.findByText('This was saved more than 7 days ago.')).toBeInTheDocument()
  })

  it('reads chips from a reply and ignores a malformed one', () => {
    const out = execute([
      { type: 'structure_saved', payload: chip },
      { type: 'structure_saved', payload: { agentName: 'Cato' } as unknown as StructureChip },
    ], false)
    expect(out.structureChips).toEqual([chip])
    expect(out.steps).toEqual([])
  })
})
