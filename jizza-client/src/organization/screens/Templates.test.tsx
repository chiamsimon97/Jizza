import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, orgSnapshot } from '@/organization/model/fixtures'
import type { InstallReport, TemplateListing } from '@/organization/templateTypes'
import { Templates } from './Templates'

const pack = (key: string, name: string, plan: 'organization' | 'family', fits: boolean) =>
  ({ key, version: 1, plan, name, description: `${name} pack`, units: 15, levels: 6, positions: 12, seats: 20, blueprints: 9, fitsThisAccount: fits, installedBefore: false })

const listing = (over: Partial<TemplateListing> = {}): TemplateListing => ({
  packs: [pack('it-firm', 'IT firm', 'organization', true), pack('family', 'Family', 'family', false)],
  accountIsEmpty: true, accountPlan: 'organization', ...over,
})

const report: InstallReport = {
  pack: 'it-firm', version: 1, mode: 'empty', at: '2026-01-01T00:00:00Z',
  created: { units: 15, levels: 6, positions: 12, seats: 20, blueprints: 9, companyBlueprints: 5, teamBlueprints: 4, published: 9, drafts: 0, repeats: 0 },
  skipped: [], chooseUnit: [], notPublished: [], invitationsSent: 0, holidaysAdded: 0,
}

function open(l: TemplateListing = listing()) {
  vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: ['org_templates_install', 'org_seats_manage'] }))
  vi.spyOn(organizationApi, 'templates').mockResolvedValue(l)
  vi.spyOn(organizationApi, 'invitePlannedProgress').mockResolvedValue({ state: 'none', total: 0, sent: 0, skipped: 0 })
  renderWithSnapshot(<Routes><Route path="/blueprints/templates" element={<Templates />} /></Routes>, orgSnapshot('OWNER'), '/blueprints/templates')
}

afterEach(() => vi.restoreAllMocks())

describe('Templates', () => {
  it('lists both packs with their plan, and refuses the one for the other plan', async () => {
    open()
    expect(await screen.findByText('IT firm')).toBeInTheDocument()
    expect(screen.getByText('Organization plan')).toBeInTheDocument()
    expect(screen.getByText('Family plan')).toBeInTheDocument()
    expect(screen.getByText(/Family installs into a Family-plan account/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Install Family' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Install IT firm' })).toBeEnabled()
  })

  it('previews, installs, and then shows the checklist', async () => {
    open()
    const install = vi.spyOn(organizationApi, 'installTemplate').mockResolvedValue(report)
    fireEvent.click(await screen.findByRole('button', { name: 'Install IT firm' }))
    await waitFor(() => expect(install).toHaveBeenCalledWith('it-firm', 'empty'))
    expect(await screen.findByText('IT firm is installed.')).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'Next steps' })).toHaveTextContent('Make your HR head an Admin')
    expect(screen.getByRole('link', { name: 'Open the blueprints' })).toBeInTheDocument()
  })

  it('on an account that has things, only merge can be installed', async () => {
    open(listing({ accountIsEmpty: false }))
    const install = vi.spyOn(organizationApi, 'installTemplate').mockResolvedValue({ ...report, mode: 'merge' })
    await screen.findByText('IT firm')
    expect(screen.getAllByRole('radio', { name: 'Merge into what I have' })[0]).toBeChecked()
    fireEvent.click(screen.getAllByRole('radio', { name: 'Into an empty account' })[0])
    expect(screen.getByText(/already has people/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Install IT firm' })).toBeDisabled()
    fireEvent.click(screen.getAllByRole('radio', { name: 'Merge into what I have' })[0])
    fireEvent.click(screen.getByRole('button', { name: 'Install IT firm' }))
    await waitFor(() => expect(install).toHaveBeenCalledWith('it-firm', 'merge'))
  })

  it("shows the server's reason when an install is refused", async () => {
    open()
    vi.spyOn(organizationApi, 'installTemplate').mockRejectedValue(new ApiError(409, { type: 'about:blank', title: 'Conflict', detail: 'The account changed.', status: 409 }))
    fireEvent.click(await screen.findByRole('button', { name: 'Install IT firm' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The account changed.')
  })

  it('offers the people import only on an Organization account', async () => {
    open()
    expect(await screen.findByText('Bring your people from a file')).toBeInTheDocument()
  })

  it('tells a family to assign people one at a time instead of offering the import', async () => {
    open(listing({ accountPlan: 'family' }))
    expect(await screen.findByText(/assigns people one at a time/)).toBeInTheDocument()
    expect(screen.queryByText('Bring your people from a file')).not.toBeInTheDocument()
  })

  it('previews a file, applies it, and shows the progress of the invitations', async () => {
    open()
    const run = vi.spyOn(organizationApi, 'importPeople').mockImplementation(async (_c, apply) => ({
      applied: apply, unitsToCreate: 1, seatsToCreate: 2, seatsToFill: 0, unchanged: 0, notes: [],
      errors: [{ line: 4, column: 'holder_email', message: 'Not an email address.' }],
    }))
    vi.spyOn(organizationApi, 'invitePlanned').mockResolvedValue({ state: 'running', total: 200, sent: 120, skipped: 0 })
    await screen.findByText('Bring your people from a file')
    const file = new File(['unit_path\nEngineering'], 'people.csv', { type: 'text/csv' })
    fireEvent.change(screen.getByLabelText('People file'), { target: { files: [file] } })
    fireEvent.click(await screen.findByRole('button', { name: 'Preview' }))
    expect(await screen.findByText('2 roles to add, 0 planned names to fill, 1 team to create, 0 unchanged.')).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'Rows left out' })).toHaveTextContent('Line 4, holder_email: Not an email address.')
    fireEvent.click(screen.getByRole('button', { name: 'Apply this file' }))
    await waitFor(() => expect(run).toHaveBeenLastCalledWith(expect.any(String), true))
    expect(await screen.findByText(/Nobody was invited/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Invite everyone planned' }))
    expect(await screen.findByText('120 of 200 sent')).toBeInTheDocument()
    expect(screen.getByRole('progressbar', { name: 'Invitations sent' })).toHaveAttribute('aria-valuenow', '60')
  })
})
