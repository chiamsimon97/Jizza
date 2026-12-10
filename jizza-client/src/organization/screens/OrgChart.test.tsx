import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import { acmeTree, accessView, orgSnapshot, seat } from '@/organization/model/fixtures'
import type { OrgAccessView, OrgSeat, OrgTree, OrgUnit } from '@/organization/types'
import { OrgChart } from './OrgChart'

const unitRow = (extra: Partial<OrgUnit>): OrgUnit => ({
  id: 'u-root', workspaceId: 'ws', parentId: null, kind: 'COMPANY', name: 'Acme Soft', headSeatId: null, sort: 0, path: 'u-root', status: 'active', version: 0, ...extra,
})

function open(opts: { tree?: OrgTree; access?: OrgAccessView; role?: 'OWNER' | 'USER'; view?: string } = {}) {
  const tree = vi.spyOn(organizationApi, 'tree').mockResolvedValue(opts.tree ?? acmeTree())
  vi.spyOn(organizationApi, 'access').mockResolvedValue(opts.access ?? accessView())
  renderWithSnapshot(<OrgChart />, orgSnapshot(opts.role ?? 'OWNER'), `/people/chart?view=${opts.view ?? 'tree'}`)
  return { tree }
}

const memberOnly = (over: Partial<OrgAccessView> = {}) =>
  accessView({ role: 'USER', permissions: ['org_tree_view'], ...over })

afterEach(() => vi.restoreAllMocks())

describe('OrgChart states', () => {
  it('shows a loading state, then the chart', async () => {
    open()
    expect(screen.getByRole('status')).toHaveTextContent('Loading the org chart')
    expect(await screen.findByRole('region', { name: 'Backend' })).toBeInTheDocument()
  })

  it('shows an error with a retry that loads the chart', async () => {
    const tree = vi.spyOn(organizationApi, 'tree').mockRejectedValueOnce(new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }))
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView())
    renderWithSnapshot(<OrgChart />, orgSnapshot('OWNER'), '/people/chart?view=tree')
    expect(await screen.findByRole('alert')).toHaveTextContent("Couldn't load the org chart")
    tree.mockResolvedValue(acmeTree())
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('region', { name: 'Backend' })).toBeInTheDocument()
  })

  it('invites a first team when the chart is empty', async () => {
    open({ tree: { ...acmeTree(), units: [unitRow({})], seats: [] } })
    expect(await screen.findByText('Start from a template or add your first team.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add a team' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add a seat' })).toBeInTheDocument()
  })

  it('offers no add button on an empty chart to someone who may only look', async () => {
    open({ tree: { ...acmeTree(), units: [unitRow({})], seats: [] }, access: memberOnly(), role: 'USER' })
    expect(await screen.findByText('Start from a template or add your first team.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Add a/ })).not.toBeInTheDocument()
  })

  it('tells someone who may only look to ask an Admin of the account', async () => {
    open({ access: memberOnly(), role: 'USER' })
    expect(await screen.findByText('View only')).toHaveAttribute('title', 'You can look but not change. Ask an Admin of Acme.')
    expect(screen.queryByRole('button', { name: /Add|Rename|Move|Archive|Hand over|Seat a person|Make/ })).not.toBeInTheDocument()
  })

  it('says a member has no seat yet, and tells them who to ask', async () => {
    open({ access: memberOnly({ seats: [] }), role: 'USER' })
    expect(await screen.findByText(/You don't have a role here yet/)).toHaveTextContent('Ask an Admin of Acme to give you one.')
    expect(screen.getByText('You: no role yet')).toBeInTheDocument()
  })

  it('tells an Admin with no seat how to take one', async () => {
    open({ access: accessView({ seats: [] }) })
    expect(await screen.findByText(/You don't have a role here yet/)).toHaveTextContent('Use "Assign" on an open role to take it.')
  })

  it('shows whose seats the page is drawn for, and the notice about names to a seated person', async () => {
    open({ access: memberOnly({ seats: [{ id: 's-lead', title: 'Team Head', unitId: 'u-back', unitName: 'Backend', positionName: 'Team Head' }] }), role: 'USER' })
    expect(await screen.findByText('You: Team Head')).toHaveAttribute('title', 'Drawn for your roles: Team Head in Backend')
    expect(screen.getByText('Acme will keep your name on the work you do here, also after you leave.')).toBeInTheDocument()
  })
})

describe('OrgChart views', () => {
  it('opens on the chart, and switches to the list, the map and everyone A–Z', async () => {
    vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView())
    renderWithSnapshot(<OrgChart />, orgSnapshot('OWNER'), '/people/chart')
    expect(await screen.findByRole('region', { name: 'Org chart' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Chart' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(screen.getByRole('button', { name: 'List' }))
    expect(screen.getByRole('region', { name: 'Backend' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Map' }))
    expect(screen.getByRole('group', { name: 'Org diagram of teams and their heads' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Everyone A–Z' }))
    expect(screen.getByRole('searchbox')).toBeInTheDocument()
    expect(screen.getByText('Showing 1–8 of 8')).toBeInTheDocument()
  })

  it('can be opened on a view from the address', async () => {
    open({ view: 'directory' })
    expect(await screen.findByRole('searchbox')).toBeInTheDocument()
  })

  it('collapses and expands every team at once', async () => {
    open()
    await screen.findByRole('region', { name: 'Backend' })
    fireEvent.click(screen.getByRole('button', { name: 'Collapse all' }))
    expect(screen.queryByText('Ravi Kumar')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Expand all' }))
    expect(screen.getAllByText('Ravi Kumar').length).toBeGreaterThan(0)
  })

  it('opens a team from the diagram in the tree', async () => {
    open({ view: 'diagram' })
    fireEvent.click(await screen.findByRole('button', { name: 'Backend, open in the tree' }))
    expect(screen.getByRole('button', { name: 'List' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByRole('region', { name: 'Backend' })).toBeInTheDocument()
  })
})

describe('OrgChart teams', () => {
  it('adds a team under the top team', async () => {
    open()
    const create = vi.spyOn(organizationApi, 'createUnit').mockResolvedValue(unitRow({ id: 'new', name: 'Design' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Add team' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Add a team under Acme Soft' }))
    fireEvent.change(dialog.getByLabelText('Name'), { target: { value: 'Design' } })
    fireEvent.change(dialog.getByLabelText(/^Kind/), { target: { value: 'DEPARTMENT' } })
    fireEvent.click(dialog.getByRole('button', { name: 'Add team' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith({ parentId: 'u-root', kind: 'DEPARTMENT', name: 'Design' }))
    expect(await screen.findByText('Added Design under Acme Soft.')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('shows the server\'s reason when a change is refused', async () => {
    open()
    vi.spyOn(organizationApi, 'createUnit').mockRejectedValue(new ApiError(422, { type: 'about:blank', title: 'Invalid', detail: 'A team with that name already exists here.', status: 422 }))
    fireEvent.click(await screen.findByRole('button', { name: 'Add a team under Backend' }))
    const dialog = within(screen.getByRole('dialog'))
    fireEvent.change(dialog.getByLabelText('Name'), { target: { value: 'Platform' } })
    fireEvent.click(dialog.getByRole('button', { name: 'Add team' }))
    expect(await dialog.findByRole('alert')).toHaveTextContent('A team with that name already exists here.')
    expect(screen.getByRole('dialog')).toBeInTheDocument()
  })

  it('renames a team', async () => {
    open()
    const update = vi.spyOn(organizationApi, 'updateUnit').mockResolvedValue(unitRow({}))
    fireEvent.click(await screen.findByRole('button', { name: 'Rename Backend' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Rename Backend' }))
    expect(dialog.getByRole('button', { name: 'Rename' })).toBeDisabled()
    fireEvent.change(dialog.getByLabelText('Name'), { target: { value: 'Platform' } })
    fireEvent.click(dialog.getByRole('button', { name: 'Rename' }))
    await waitFor(() => expect(update).toHaveBeenCalledWith('u-back', { name: 'Platform' }))
    expect(await screen.findByText('Renamed Backend to Platform.')).toBeInTheDocument()
  })

  it('moves a team, never offering itself or anything below it', async () => {
    open()
    const update = vi.spyOn(organizationApi, 'updateUnit').mockResolvedValue(unitRow({}))
    fireEvent.click(await screen.findByRole('button', { name: 'Move Engineering' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Move Engineering' }))
    const options = dialog.getAllByRole('option').map(o => o.textContent)
    expect(options).toEqual(['– Architecture guild'])
    fireEvent.click(dialog.getByRole('button', { name: 'Move' }))
    await waitFor(() => expect(update).toHaveBeenCalledWith('u-eng', { parentId: 'u-guild' }))
    expect(await screen.findByText('Moved Engineering under Architecture guild.')).toBeInTheDocument()
  })

  it('refuses to archive a team that still has seats, and archives an empty one', async () => {
    const tree = acmeTree()
    tree.units.push(unitRow({ id: 'u-empty', parentId: 'u-root', kind: 'TEAM', name: 'Interns', sort: 3, path: 'u-empty' }))
    open({ tree })
    const archive = vi.spyOn(organizationApi, 'archiveUnit').mockResolvedValue(undefined)
    fireEvent.click(await screen.findByRole('button', { name: 'Archive Backend' }))
    let dialog = within(screen.getByRole('dialog', { name: 'Archive Backend' }))
    expect(dialog.getByText(/still has 5 seats and 0 teams/)).toBeInTheDocument()
    expect(dialog.getByRole('button', { name: 'Archive team' })).toBeDisabled()
    fireEvent.click(dialog.getByRole('button', { name: 'Cancel' }))
    fireEvent.click(screen.getByRole('button', { name: 'Archive Interns' }))
    dialog = within(screen.getByRole('dialog', { name: 'Archive Interns' }))
    fireEvent.click(dialog.getByRole('button', { name: 'Archive team' }))
    await waitFor(() => expect(archive).toHaveBeenCalledWith('u-empty'))
    expect(await screen.findByText('Archived Interns.')).toBeInTheDocument()
  })

  it('makes a seat the head of its team', async () => {
    open()
    const update = vi.spyOn(organizationApi, 'updateUnit').mockResolvedValue(unitRow({}))
    fireEvent.click(await screen.findByRole('button', { name: 'Make Team Head the head of Backend' }))
    await waitFor(() => expect(update).toHaveBeenCalledWith('u-back', { headSeatId: 's-lead' }))
    expect(await screen.findByText('Team Head is now the head seat of Backend.')).toBeInTheDocument()
  })

  it('shows why a head seat could not be set', async () => {
    open()
    vi.spyOn(organizationApi, 'updateUnit').mockRejectedValue(new ApiError(422, { type: 'about:blank', title: 'Invalid', detail: 'The head seat must be in this team or below it.', status: 422 }))
    fireEvent.click(await screen.findByRole('button', { name: 'Make Team Head the head of Backend' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The head seat must be in this team or below it.')
  })
})

describe('OrgChart seats', () => {
  const made: OrgSeat = seat('new', 'u-back', 'Tester')

  it('adds a seat to a team', async () => {
    open()
    const create = vi.spyOn(organizationApi, 'createSeat').mockResolvedValue({ ...made } as never)
    fireEvent.click(await screen.findByRole('button', { name: 'Add a seat to Backend' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Add a seat to Backend' }))
    fireEvent.change(dialog.getByLabelText('Seat title'), { target: { value: 'Data Engineer' } })
    fireEvent.change(dialog.getByLabelText(/^Job title/), { target: { value: 'p-eng' } })
    fireEvent.click(dialog.getByRole('button', { name: 'Add seat' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith({
      unitId: 'u-back', positionId: 'p-eng', title: 'Data Engineer', reportsToSeatId: null, plannedHolderName: null, plannedHolderEmail: null,
    }))
    expect(await screen.findByText('Added the Data Engineer seat to Backend.')).toBeInTheDocument()
  })

  it('seats a member, with their name filled in and the notice about names', async () => {
    open()
    const assign = vi.spyOn(organizationApi, 'assignSeat').mockResolvedValue(made as never)
    fireEvent.click(await screen.findByRole('button', { name: 'Seat a person in Backend Engineer' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Seat a person in Backend Engineer' }))
    expect(dialog.getByRole('note')).toHaveTextContent('They will see this: “Acme will keep your name on the work you do here, also after you leave.”')
    expect(dialog.getByRole('button', { name: 'Seat them' })).toBeDisabled()
    fireEvent.change(dialog.getByLabelText('Search members'), { target: { value: 'ravi' } })
    expect(dialog.queryByText('Asha Rao')).not.toBeInTheDocument()
    fireEvent.click(dialog.getByRole('radio'))
    expect(dialog.getByLabelText(/^Name in the organization/)).toHaveValue('Ravi Kumar')
    fireEvent.click(dialog.getByRole('button', { name: 'Seat them' }))
    await waitFor(() => expect(assign).toHaveBeenCalledWith('s-vac', { userId: 'u-ravi', displayName: 'Ravi Kumar' }))
    expect(await screen.findByText('Ravi Kumar now holds Backend Engineer.')).toBeInTheDocument()
  })

  it('invites someone by email for a seat, starting from the planned holder', async () => {
    open()
    const invite = vi.spyOn(organizationApi, 'inviteForSeat').mockResolvedValue({ message: 'Request sent.' })
    fireEvent.click(await screen.findByRole('button', { name: 'Seat a person in Tester' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Seat a person in Tester' }))
    fireEvent.click(dialog.getByRole('button', { name: 'Invite by email' }))
    expect(dialog.getByLabelText('Email')).toHaveValue('sunita@acme.test')
    expect(dialog.getByLabelText(/^Name in the organization/)).toHaveValue('Sunita')
    expect(dialog.getByText(/An invitation is sent only when you press the button/)).toBeInTheDocument()
    fireEvent.click(dialog.getByRole('button', { name: 'Send invitation' }))
    await waitFor(() => expect(invite).toHaveBeenCalledWith('s-old', { email: 'sunita@acme.test', displayName: 'Sunita', role: 'USER' }))
    expect(await screen.findByText(/Request sent to sunita@acme\.test\./)).toBeInTheDocument()
  })

  it('hands a seat over, and will not without a note', async () => {
    open()
    const handOver = vi.spyOn(organizationApi, 'handOverSeat').mockResolvedValue(made as never)
    fireEvent.click(await screen.findByRole('button', { name: 'Hand over Team Head' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Hand over Team Head' }))
    expect(dialog.queryByLabelText(/Ravi Kumar/)).not.toBeInTheDocument()
    fireEvent.click(dialog.getByLabelText(/Asha Rao/))
    const go = dialog.getByRole('button', { name: 'Hand over' })
    expect(go).toBeDisabled()
    fireEvent.change(dialog.getByLabelText(/^Hand-over note/), { target: { value: 'The release is on Friday.' } })
    expect(go).toBeEnabled()
    fireEvent.click(go)
    await waitFor(() => expect(handOver).toHaveBeenCalledWith('s-lead', { userId: 'u-asha', displayName: 'Asha Rao', note: 'The release is on Friday.' }))
    expect(await screen.findByText('Team Head now belongs to Asha Rao.')).toBeInTheDocument()
  })
})
