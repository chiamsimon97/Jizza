import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { accessView, acmeTree, orgSnapshot } from '@/organization/model/fixtures'
import { detail, summary } from '@/organization/model/blueprintFixtures'
import { Blueprints } from './Blueprints'

const DESIGNER = ['blueprint_view', 'blueprint_design', 'blueprint_company_design', 'blueprint_publish']
const READER = ['blueprint_view']

const list = [
  summary({ id: 'bp-feature', name: 'Feature idea', currentVersion: 4, hasDraft: true }),
  summary({ id: 'bp-eng', name: 'Engineering delivery', kind: 'team', ownerUnitId: 'u-eng', ownerUnitName: 'Engineering', numberPrefix: 'ENG', currentVersion: 3 }),
  summary({ id: 'bp-new', name: 'Onboarding', currentVersion: null, status: 'draft', description: 'Welcome a new joiner.' }),
]

function open(permissions = DESIGNER, blueprints = list, snapshot = orgSnapshot('OWNER')) {
  const spy = vi.spyOn(organizationApi, 'blueprints').mockResolvedValue(blueprints)
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions }))
  vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
  vi.spyOn(organizationApi, 'panel').mockResolvedValue({ openJobs: 0, truncated: false, at: '2026-12-01T00:00:00Z', lines: [] })
  vi.spyOn(organizationApi, 'blueprint').mockImplementation(async id => detail({ summary: blueprints.find(b => b.id === id) ?? summary() }))
  vi.spyOn(organizationApi, 'settings').mockResolvedValue({ workspaceId: 'ws', enabledAt: 'x', jobPrefix: 'JOB', agentsMayRead: false, agentsMayRemember: false })
  renderWithSnapshot(
    <Routes>
      <Route path="/blueprints" element={<Blueprints />} />
      <Route path="/blueprints/:id" element={<p>designer of the new one</p>} />
    </Routes>, snapshot, '/blueprints')
  return spy
}

afterEach(() => vi.restoreAllMocks())

describe('Blueprints list', () => {
  it('shows a loading line, then blueprints in use, drafts and team ones on a switch, with the chosen one explained beside them', async () => {
    open()
    expect(screen.getByRole('status')).toHaveTextContent('Loading blueprints')
    const live = await screen.findByRole('region', { name: 'In use' })
    const feature = within(live).getByRole('button', { name: 'Feature idea' })
    expect(feature).toHaveAttribute('aria-pressed', 'true')
    expect(feature).toHaveTextContent('Changes not published')
    const panel = screen.getByRole('complementary', { name: 'Feature idea details' })
    expect(panel).toHaveTextContent('in use, changes not published')
    expect(panel).toHaveTextContent('JOB-1, JOB-2')
    expect(within(panel).getByRole('link', { name: /Open and edit/ })).toHaveAttribute('href', '/blueprints/bp-feature')
    fireEvent.click(screen.getByRole('button', { name: /^Drafts/ }))
    const drafts = screen.getByRole('region', { name: 'Drafts' })
    expect(drafts).toHaveTextContent('Draft')
    expect(drafts).toHaveTextContent('Welcome a new joiner.')
    fireEvent.click(screen.getByRole('button', { name: /^One team’s own|^One team's own/ }))
    const team = screen.getByRole('region', { name: /One team.s own/ })
    expect(within(team).getByRole('button', { name: 'Engineering delivery' })).toHaveTextContent('Run by Engineering')
  })

  it('says there are no blueprints yet, and offers to make the first to someone who may', async () => {
    open(DESIGNER, [])
    expect(await screen.findByText('No blueprints yet')).toBeInTheDocument()
    expect(screen.getByText(/A blueprint is the route one kind of work follows/)).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'New blueprint' }).length).toBeGreaterThan(0)
  })

  it('offers no way to make one to a person who may only look, and says who to ask', async () => {
    open(READER)
    await screen.findByRole('region', { name: 'In use' })
    expect(screen.queryByRole('button', { name: 'New blueprint' })).toBeNull()
    expect(await screen.findByText('View only')).toHaveAttribute('title', 'You can look at blueprints but not make them. Ask an Admin of Acme.')
  })

  it('shows an error with a retry that loads the list', async () => {
    const spy = vi.spyOn(organizationApi, 'blueprints').mockRejectedValueOnce(new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }))
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: DESIGNER }))
    vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
    vi.spyOn(organizationApi, 'panel').mockResolvedValue({ openJobs: 0, truncated: false, at: '2026-12-01T00:00:00Z', lines: [] })
    vi.spyOn(organizationApi, 'blueprint').mockResolvedValue(detail())
    renderWithSnapshot(<Blueprints />, orgSnapshot('OWNER'), '/blueprints')
    expect(await screen.findByRole('alert')).toHaveTextContent('Couldn\'t load blueprints')
    spy.mockResolvedValue(list)
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('region', { name: 'In use' })).toBeInTheDocument()
  })

  it('asks for archived blueprints too when Archived is chosen', async () => {
    const spy = open()
    await screen.findByRole('region', { name: 'In use' })
    fireEvent.click(screen.getByRole('button', { name: 'Archived' }))
    await waitFor(() => expect(spy).toHaveBeenCalledWith(true))
  })
})

describe('Create a blueprint', () => {
  it('makes a team blueprint: name, kind, owner team, prefix and who can start; then opens it', async () => {
    open()
    const create = vi.spyOn(organizationApi, 'createBlueprint').mockResolvedValue(detail({ summary: summary({ id: 'bp-made', name: 'Backend flow', kind: 'team' }) }))
    await screen.findByRole('region', { name: 'In use' })
    fireEvent.click(screen.getAllByRole('button', { name: 'New blueprint' })[0])
    const dialog = screen.getByRole('dialog', { name: 'New blueprint' })
    expect(within(dialog).getByRole('button', { name: 'Create blueprint' })).toBeDisabled()
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Backend flow' } })
    expect(within(dialog).getByRole('button', { name: 'Create blueprint' })).toBeEnabled()
    fireEvent.click(within(dialog).getByLabelText(/^One team/))
    // A team blueprint needs the unit that owns it.
    expect(within(dialog).getByRole('button', { name: 'Create blueprint' })).toBeDisabled()
    fireEvent.change(within(dialog).getByLabelText('Which team'), { target: { value: 'u-back' } })
    fireEvent.change(within(dialog).getByLabelText(/^Job number prefix/), { target: { value: 'be' } })
    expect(within(dialog).getByLabelText(/^Job number prefix/)).toHaveValue('BE')
    fireEvent.change(within(dialog).getByLabelText(/^Job number prefix/), { target: { value: 'B' } })
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Two to eight capital letters')
    expect(within(dialog).getByRole('button', { name: 'Create blueprint' })).toBeDisabled()
    fireEvent.change(within(dialog).getByLabelText(/^Job number prefix/), { target: { value: 'BACK' } })
    fireEvent.click(within(dialog).getByLabelText('Only some job titles or teams'))
    fireEvent.click(within(within(dialog).getByRole('group', { name: 'Start job titles' })).getByLabelText('CEO'))
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create blueprint' }))
    await waitFor(() => expect(create).toHaveBeenCalledTimes(1))
    expect(create.mock.calls[0][0]).toMatchObject({
      name: 'Backend flow', kind: 'team', ownerUnitId: 'u-back', numberPrefix: 'BACK',
      startRule: { positions: ['p-ceo'], units: [], everyoneInScope: false },
    })
    expect(await screen.findByText('designer of the new one')).toBeInTheDocument()
  })

  it('makes a company blueprint without asking for a team, and shows the server’s reason when it is refused', async () => {
    open()
    const create = vi.spyOn(organizationApi, 'createBlueprint').mockRejectedValue(new ApiError(409, { type: 'about:blank', title: 'Conflict', status: 409, detail: 'A blueprint called Feature idea already exists.' }))
    await screen.findByRole('region', { name: 'In use' })
    fireEvent.click(screen.getAllByRole('button', { name: 'New blueprint' })[0])
    const dialog = screen.getByRole('dialog', { name: 'New blueprint' })
    expect(within(dialog).queryByLabelText('Which team')).toBeNull()
    fireEvent.change(within(dialog).getByLabelText('Name'), { target: { value: 'Feature idea' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Create blueprint' }))
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('A blueprint called Feature idea already exists.')
    expect(create.mock.calls[0][0]).toMatchObject({ kind: 'company', ownerUnitId: undefined, numberPrefix: undefined })
  })

  it('only offers the kinds the person may design', async () => {
    open(['blueprint_view', 'blueprint_design'])
    await screen.findByRole('region', { name: 'In use' })
    fireEvent.click(screen.getAllByRole('button', { name: 'New blueprint' })[0])
    const dialog = screen.getByRole('dialog', { name: 'New blueprint' })
    expect(within(dialog).getByLabelText(/^The whole company/)).toBeDisabled()
    expect(within(dialog).getByLabelText(/^One team/)).toBeChecked()
    expect(within(dialog).getByText(/You can’t make these/)).toBeInTheDocument()
  })
})

describe('Blueprints in a Family', () => {
  it('speaks of the household, not the company', async () => {
    open(DESIGNER, list, makeSnapshot('FAMILY', 'OWNER'))
    expect(await screen.findByText(/each kind of household job gets done/)).toBeInTheDocument()
    fireEvent.click(screen.getAllByRole('button', { name: 'New blueprint' })[0])
    const dialog = screen.getByRole('dialog', { name: 'New blueprint' })
    expect(within(dialog).getByLabelText(/^The whole household/)).toBeChecked()
    expect(within(dialog).queryByText(/company/i)).toBeNull()
  })
})
