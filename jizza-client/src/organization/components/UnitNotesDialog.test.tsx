import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { renderWithSnapshot } from '@/test/utils'
import { orgSnapshot } from '@/organization/model/fixtures'
import { UnitNotesDialog } from './UnitNotesDialog'

const page = (canWrite: boolean) => ({
  unitId: 'u1', unitName: 'Product management', canWrite,
  notes: [{ id: 'n1', unitId: 'u1', body: 'Releases freeze on the 25th', authorName: 'Anita', createdAt: '2026-12-01T00:00:00Z', canDelete: canWrite }],
})
const open = () => renderWithSnapshot(<UnitNotesDialog unitId="u1" unitName="Product management" onClose={() => {}} />, orgSnapshot('OWNER'), '/')

afterEach(() => vi.restoreAllMocks())

describe('UnitNotesDialog', () => {
  it('shows the notes and, for a head, adds and removes', async () => {
    vi.spyOn(organizationApi, 'unitNotes').mockResolvedValue(page(true))
    const add = vi.spyOn(organizationApi, 'addUnitNote').mockResolvedValue(page(true).notes[0])
    const del = vi.spyOn(organizationApi, 'deleteUnitNote').mockResolvedValue(undefined)
    open()
    expect(await screen.findByText('Releases freeze on the 25th')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add note' })).toBeDisabled()
    fireEvent.change(screen.getByLabelText('Add a note'), { target: { value: 'Standup at 10' } })
    fireEvent.click(screen.getByRole('button', { name: 'Add note' }))
    await waitFor(() => expect(add).toHaveBeenCalledWith('u1', 'Standup at 10'))
    fireEvent.click(screen.getByRole('button', { name: 'Remove this note' }))
    await waitFor(() => expect(del).toHaveBeenCalledWith('u1', 'n1'))
  })

  it('is read-only without write rights', async () => {
    vi.spyOn(organizationApi, 'unitNotes').mockResolvedValue(page(false))
    open()
    expect(await screen.findByText('Releases freeze on the 25th')).toBeInTheDocument()
    expect(screen.queryByLabelText('Add a note')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Remove this note' })).toBeNull()
  })

  it('says so when the team is out of reach', async () => {
    vi.spyOn(organizationApi, 'unitNotes').mockRejectedValue(new Error('404'))
    open()
    expect(await screen.findByRole('alert')).toHaveTextContent(/sit in or oversee/)
  })
})
