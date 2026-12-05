import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import { acmeTree, accessView, LEVELS, orgSnapshot, POSITIONS } from '@/organization/model/fixtures'
import { RequireOrgPermission } from '@/organization/RequireOrgPermission'
import type { AccessBlocked, AccessGrant, OrgAccessView, OrgTree } from '@/organization/types'
import { Positions } from './Positions'

const MANAGER = ['org_tree_view', 'org_positions_manage']
const problem = (status: number, detail: string) => new ApiError(status, { type: 'about:blank', title: 'Problem', status, detail })

function open(opts: { tree?: OrgTree; access?: OrgAccessView; role?: 'OWNER' | 'USER' } = {}) {
  const tree = vi.spyOn(organizationApi, 'tree').mockResolvedValue(opts.tree ?? acmeTree())
  vi.spyOn(organizationApi, 'access').mockResolvedValue(opts.access ?? accessView({ permissions: MANAGER }))
  renderWithSnapshot(<Positions />, orgSnapshot(opts.role ?? 'OWNER'), '/people/access')
  return { tree }
}

const memberOnly = () => accessView({ role: 'USER', permissions: ['org_tree_view'] })
const row = (name: string) => screen.getByRole('row', { name: new RegExp(`^${name}`) })
/** The full grid is the "Compare all" view; the page opens on job titles by level. */
async function compare() {
  fireEvent.click(await screen.findByRole('button', { name: 'Compare all' }))
  return screen.getByRole('table', { name: 'Compare job titles' })
}

afterEach(() => vi.restoreAllMocks())

describe('Job titles and access: by level', () => {
  it('opens on job titles grouped by level, each saying in words what it allows and how far it reaches', async () => {
    open()
    expect(screen.getByRole('status')).toHaveTextContent('Loading job titles and access')
    const exec = await screen.findByRole('region', { name: 'Level 1: Executive' })
    expect(exec).toHaveTextContent('CEO')
    expect(exec).toHaveTextContent('Reaches: Whole organization')
    expect(exec).toHaveTextContent('See the org chart')
    expect(exec).toHaveTextContent('Manage jobs in scope')
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
  })
})

describe('Job titles and access: compare all', () => {
  it('shows job titles against permissions with level and how far each grant reaches', async () => {
    open()
    const table = await compare()
    const ceo = within(table).getByRole('row', { name: /^CEO/ })
    expect(ceo).toHaveTextContent('L1 Executive')
    expect(ceo).toHaveTextContent('Whole organization')
    // No server names on screen; they are the column's tooltip.
    expect(table).not.toHaveTextContent('org_tree_view')
    // The CEO's grants take the job title's reach; the Team Head's seat management names its own and is starred.
    expect(within(row('CEO')).getAllByText('Everywhere').length).toBeGreaterThan(0)
    expect(within(row('Team Head')).getByText('Everywhere*')).toBeInTheDocument()
    expect(within(row('Team Head')).getAllByText('Team and below').length).toBeGreaterThan(0)
  })

  it('orders job titles by level and has no Confidential jobs column and no Guest row', async () => {
    open()
    const table = await compare()
    const names = within(table).getAllByRole('row').slice(2).map(r => within(r).getAllByRole('rowheader')[0].textContent ?? '')
    expect(names.map(n => ['CEO', 'Team Head', 'Software Engineer'].find(p => n.startsWith(p)))).toEqual(['CEO', 'Team Head', 'Software Engineer'])
    expect(table).not.toHaveTextContent(/confidential/i)
    expect(table).not.toHaveTextContent(/guest/i)
    expect(screen.getByText('How access works')).toBeInTheDocument()
  })

  it('reads a job title with no grant of a permission as "Not granted", in words', async () => {
    open()
    await compare()
    expect(within(row('Software Engineer')).getAllByText('Not granted')).toHaveLength(13)
  })

  it('shows an error with a retry that loads the screen', async () => {
    const tree = vi.spyOn(organizationApi, 'tree').mockRejectedValueOnce(problem(500, 'Oops'))
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: MANAGER }))
    renderWithSnapshot(<Positions />, orgSnapshot('OWNER'), '/people/access')
    expect(await screen.findByRole('alert')).toHaveTextContent("Couldn't load job titles and access")
    tree.mockResolvedValue(acmeTree())
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('region', { name: 'Level 1: Executive' })).toBeInTheDocument()
  })

  it('invites a first job title when there are none', async () => {
    open({ tree: { ...acmeTree(), positions: [] } })
    expect(await screen.findByText('No job titles yet')).toBeInTheDocument()
    expect(screen.getByText(/Start from a template or add your first job title/)).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Add a job title' })[0]).toBeEnabled()
  })

  it('offers no change buttons to someone who may only look, and says who to ask', async () => {
    open({ access: memberOnly(), role: 'USER' })
    await screen.findByRole('region', { name: 'Level 1: Executive' })
    expect(await screen.findByText(/You can look at job titles and levels but not change them\. Ask an Admin of Acme\./)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Edit|Remove|Rename|Add a/ })).not.toBeInTheDocument()
    expect(screen.getByText(/Checking needs the Job titles and access permission\. Ask an Admin of Acme\./)).toBeInTheDocument()
    expect(screen.queryByLabelText('Person')).not.toBeInTheDocument()
  })

  it('draws its buttons from access/me even when the session lists the permission', async () => {
    // The Owner's session lists every org permission it may hold; access/me gives only the view.
    open({ access: memberOnly(), role: 'OWNER' })
    await screen.findByText(/You can look at job titles/)
    expect(screen.queryByRole('button', { name: /Edit/ })).not.toBeInTheDocument()
  })

  it('says so when it could not read what the person may do, and offers a retry', async () => {
    vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
    const access = vi.spyOn(organizationApi, 'access').mockRejectedValueOnce(problem(500, 'Oops'))
    renderWithSnapshot(<Positions />, orgSnapshot('OWNER'), '/people/access')
    expect(await screen.findByText(/Couldn't read what you may do here/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Edit/ })).not.toBeInTheDocument()
    access.mockResolvedValue(accessView({ permissions: MANAGER }))
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('button', { name: 'Edit CEO' })).toBeInTheDocument()
  })
})

describe('Job titles and access: editing a job title', () => {
  async function edit(name: string) {
    fireEvent.click(await screen.findByRole('button', { name: `Edit ${name}` }))
    return within(screen.getByRole('dialog', { name: `Edit ${name}` }))
  }

  it('shows the job title\'s grants and scope, and saves a changed scope and grant in the form the server takes', async () => {
    open()
    const update = vi.spyOn(organizationApi, 'updatePosition').mockResolvedValue(POSITIONS[1])
    const dialog = await edit('Team Head')
    expect(dialog.getByRole('checkbox', { name: /^See the org chart/ })).toBeChecked()
    expect(dialog.getByRole('checkbox', { name: /^Post jobs/ })).not.toBeChecked()
    expect(dialog.getByLabelText('How far Manage seats reaches')).toHaveValue('ORG')
    fireEvent.change(dialog.getByLabelText(/^How far it reaches/), { target: { value: 'UNIT' } })
    fireEvent.click(dialog.getByRole('checkbox', { name: /^See blueprints/ }))
    fireEvent.change(dialog.getByLabelText('How far See blueprints reaches'), { target: { value: 'SUBTREE' } })
    fireEvent.click(dialog.getByRole('button', { name: 'Save job title' }))
    await waitFor(() => expect(update).toHaveBeenCalled())
    expect(update.mock.calls[0][0]).toBe('p-lead')
    expect(update.mock.calls[0][1]).toEqual({
      name: 'Team Head', levelId: 'l3', scope: 'UNIT',
      grants: [
        { permission: 'org_tree_view' },
        { permission: 'org_seats_manage', scope: 'org' },
        { permission: 'blueprint_view', scope: 'subtree' },
        { permission: 'job_view_scope' },
      ],
    })
    expect(await screen.findByText('Saved Team Head.')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('brings in what a grant needs and says so, and takes away what depends on a grant', async () => {
    open()
    const dialog = await edit('Software Engineer')
    fireEvent.click(dialog.getByRole('checkbox', { name: /^Manage jobs in scope/ }))
    expect(dialog.getByRole('checkbox', { name: /^See jobs in scope/ })).toBeChecked()
    expect(dialog.getByRole('status')).toHaveTextContent('Also added: See jobs in scope.')
    fireEvent.click(dialog.getByRole('checkbox', { name: /^See jobs in scope/ }))
    expect(dialog.getByRole('checkbox', { name: /^Manage jobs in scope/ })).not.toBeChecked()
    expect(dialog.getByRole('status')).toHaveTextContent('Also taken away: Manage jobs in scope.')
  })

  it('shows the server\'s refusal plainly and keeps the dialog open', async () => {
    open()
    vi.spyOn(organizationApi, 'updatePosition').mockRejectedValue(problem(400, "'job_manage_scope' needs 'job_view_scope' as well."))
    const dialog = await edit('Team Head')
    fireEvent.click(dialog.getByRole('button', { name: 'Save job title' }))
    expect(await dialog.findByRole('alert')).toHaveTextContent("'job_manage_scope' needs 'job_view_scope' as well.")
    expect(screen.getByRole('dialog', { name: 'Edit Team Head' })).toBeInTheDocument()
  })

  it('adds a job title that starts at its level\'s scope', async () => {
    open()
    const create = vi.spyOn(organizationApi, 'createPosition').mockResolvedValue(POSITIONS[0])
    fireEvent.click(await screen.findByRole('button', { name: 'Add a job title' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Add a job title' }))
    expect(dialog.getByRole('button', { name: 'Add job title' })).toBeDisabled()
    fireEvent.change(dialog.getByLabelText('Name'), { target: { value: 'QA Lead' } })
    fireEvent.change(dialog.getByLabelText('Level'), { target: { value: 'l3' } })
    expect(dialog.getByLabelText(/^How far it reaches/)).toHaveValue('SUBTREE')
    fireEvent.click(dialog.getByRole('checkbox', { name: /^See the org chart/ }))
    fireEvent.click(dialog.getByRole('button', { name: 'Add job title' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith({ name: 'QA Lead', levelId: 'l3', scope: 'SUBTREE', grants: [{ permission: 'org_tree_view' }] }))
    expect(await screen.findByText('Added the QA Lead job title.')).toBeInTheDocument()
  })

  it('removes a job title, and shows why when the server refuses', async () => {
    open()
    const del = vi.spyOn(organizationApi, 'deletePosition').mockRejectedValueOnce(problem(409, 'This job title is used by 2 seats. Give those seats another job title first.'))
    fireEvent.click(await screen.findByRole('button', { name: 'Remove Software Engineer' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Remove Software Engineer' }))
    fireEvent.click(dialog.getByRole('button', { name: 'Remove job title' }))
    expect(await dialog.findByRole('alert')).toHaveTextContent('This job title is used by 2 seats. Give those seats another job title first.')
    del.mockResolvedValue(undefined)
    fireEvent.click(dialog.getByRole('button', { name: 'Remove job title' }))
    expect(await screen.findByText('Removed the Software Engineer job title.')).toBeInTheDocument()
    expect(del).toHaveBeenCalledWith('p-eng')
  })
})

describe('Job titles and access: levels', () => {
  it('lists the ladder with its job titles and starting scope', async () => {
    open()
    expect(await screen.findByRole('region', { name: 'Level 1: Executive' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Level 3: Lead' })).toHaveTextContent(/Starts at: Own team and below · 1 job title/)
    expect(screen.getByRole('region', { name: 'Level 5: Member' })).toBeInTheDocument()
  })

  it('renames a level', async () => {
    open()
    const update = vi.spyOn(organizationApi, 'updateLevel').mockResolvedValue(LEVELS[1])
    fireEvent.click(await screen.findByRole('button', { name: 'Rename Lead' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Rename Lead' }))
    fireEvent.change(dialog.getByLabelText('Name'), { target: { value: 'Manager' } })
    fireEvent.click(dialog.getByRole('button', { name: 'Save level' }))
    await waitFor(() => expect(update).toHaveBeenCalledWith('l3', { name: 'Manager', rank: 3, startingScope: 'SUBTREE' }))
    expect(await screen.findByText('Saved the Manager level.')).toBeInTheDocument()
  })

  it('adds a level with the next free rank', async () => {
    open()
    const create = vi.spyOn(organizationApi, 'createLevel').mockResolvedValue(LEVELS[0])
    fireEvent.click(await screen.findByRole('button', { name: 'Add a level' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Add a level' }))
    expect(dialog.getByLabelText(/^Rank/)).toHaveValue(6)
    fireEvent.change(dialog.getByLabelText('Name'), { target: { value: 'Intern' } })
    fireEvent.click(dialog.getByRole('button', { name: 'Add level' }))
    await waitFor(() => expect(create).toHaveBeenCalledWith({ name: 'Intern', rank: 6, startingScope: 'SEAT' }))
    expect(await screen.findByText('Added the Intern level.')).toBeInTheDocument()
  })

  it('shows a taken rank as the server says it', async () => {
    open()
    vi.spyOn(organizationApi, 'createLevel').mockRejectedValue(problem(409, 'Another level already has rank 1.'))
    fireEvent.click(await screen.findByRole('button', { name: 'Add a level' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Add a level' }))
    fireEvent.change(dialog.getByLabelText('Name'), { target: { value: 'Intern' } })
    fireEvent.click(dialog.getByRole('button', { name: 'Add level' }))
    expect(await dialog.findByRole('alert')).toHaveTextContent('Another level already has rank 1.')
  })

  it('refuses to remove a level in use with the server\'s reason, and removes one nothing uses', async () => {
    open()
    const del = vi.spyOn(organizationApi, 'deleteLevel').mockRejectedValueOnce(problem(409, 'This level is used by 1 job title. Move them to another level first.'))
    fireEvent.click(await screen.findByRole('button', { name: 'Remove Member' }))
    const dialog = within(screen.getByRole('dialog', { name: 'Remove Member' }))
    fireEvent.click(dialog.getByRole('button', { name: 'Remove level' }))
    expect(await dialog.findByRole('alert')).toHaveTextContent('This level is used by 1 job title. Move them to another level first.')
    expect(screen.queryByText('Removed the Member level.')).not.toBeInTheDocument()
    del.mockResolvedValue(undefined)
    fireEvent.click(dialog.getByRole('button', { name: 'Remove level' }))
    expect(await screen.findByText('Removed the Member level.')).toBeInTheDocument()
    expect(del).toHaveBeenCalledWith('l5')
  })
})

describe('Job titles and access: Check a person', () => {
  const grant = (over: Partial<AccessGrant>): AccessGrant => ({
    permission: 'org_tree_view', label: 'See the org chart', scope: 'SUBTREE', source: 'POSITION', positionName: 'Team Head',
    seatId: 's-lead', seatTitle: 'Team Head', unitId: 'u-back', unitName: 'Backend', ...over,
  })
  const blocked: AccessBlocked = {
    permission: 'org_seats_manage', label: 'Manage seats', scope: 'ORG', positionName: 'Team Head', seatTitle: 'Team Head', role: 'DEVELOPER',
    reason: 'The account role developer does not allow this permission, so the job title cannot give it.',
  }
  const ravi = accessView({
    userId: 'u-ravi', email: 'ravi@acme.test', displayName: 'Ravi Kumar', role: 'DEVELOPER',
    permissions: ['org_tree_view', 'job_view_scope'],
    grants: [grant({}), grant({ permission: 'job_view_scope', label: 'See jobs in scope' })],
    blocked: [blocked],
    seats: [{ id: 's-lead', title: 'Team Head', unitId: 'u-back', unitName: 'Backend', positionName: 'Team Head' }],
  })

  async function check(person: OrgAccessView) {
    const spy = vi.spyOn(organizationApi, 'accessOf').mockResolvedValue(person)
    fireEvent.change(await screen.findByLabelText('Person'), { target: { value: person.userId } })
    return spy
  }

  it('asks for nobody until a member is chosen', async () => {
    open()
    const spy = vi.spyOn(organizationApi, 'accessOf')
    await screen.findByLabelText('Person')
    expect(spy).not.toHaveBeenCalled()
    expect(screen.getByRole('option', { name: 'Ravi Kumar (ravi@acme.test)' })).toBeInTheDocument()
  })

  it('shows each grant, the job title that gave it, what the role blocks with the reason, and the role\'s own powers apart', async () => {
    open()
    const spy = await check(ravi)
    await waitFor(() => expect(spy).toHaveBeenCalledWith('u-ravi'))
    const view = within(await screen.findByRole('table', { name: 'Access of Ravi Kumar' }))
    const seeChart = view.getByRole('row', { name: /See the org chart/ })
    expect(seeChart).toHaveTextContent('Granted, own team and below (Backend)')
    expect(seeChart).toHaveTextContent('Team Head (seat Team Head)')
    const seats = view.getByRole('row', { name: /Manage seats/ })
    expect(seats).toHaveTextContent('Blocked')
    expect(seats).toHaveTextContent('The account role developer does not allow this permission, so the job title cannot give it.')
    expect(view.getByRole('row', { name: /Post jobs/ })).toHaveTextContent('Not given')
    const role = within(screen.getByRole('region', { name: 'From account role' }))
    expect(role.getByText('Read-only')).toBeInTheDocument()
    expect(role.getByText('See connectors, and add, edit and remove them')).toBeInTheDocument()
    expect(role.queryByText('Add members, change roles and remove members')).not.toBeInTheDocument()
    expect(screen.getByText('Account role: Developer')).toBeInTheDocument()
  })

  it('explains an Admin with no seat', async () => {
    open()
    await check(accessView({
      userId: 'u-nikhil', email: 'nikhil@acme.test', displayName: 'Nikhil Verma', role: 'ADMIN', seats: [], permissions: ['org_tree_view'],
      grants: [grant({ scope: 'ORG', source: 'ADMIN', positionName: 'Admin', seatId: null, seatTitle: null, unitId: null, unitName: null })],
    }))
    expect(await screen.findByText('No seat yet')).toBeInTheDocument()
    expect(screen.getByText(/An Admin with no seat sees the structure and no job/)).toBeInTheDocument()
    const view = within(screen.getByRole('table', { name: 'Access of Nikhil Verma' }))
    expect(view.getByRole('row', { name: /See the org chart/ })).toHaveTextContent('Admin, without a job title')
  })

  it('shows an error with a retry', async () => {
    open()
    const spy = vi.spyOn(organizationApi, 'accessOf').mockRejectedValueOnce(problem(500, 'Oops'))
    fireEvent.change(await screen.findByLabelText('Person'), { target: { value: 'u-ravi' } })
    expect(await screen.findByText("Couldn't load this person's access")).toBeInTheDocument()
    spy.mockResolvedValue(ravi)
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('table', { name: 'Access of Ravi Kumar' })).toBeInTheDocument()
  })
})

describe('RequireOrgPermission', () => {
  function renderGuard(access: OrgAccessView | Error) {
    const spy = vi.spyOn(organizationApi, 'access')
    if (access instanceof Error) spy.mockRejectedValue(access); else spy.mockResolvedValue(access)
    renderWithSnapshot(
      <Routes><Route element={<RequireOrgPermission permission="org_tree_view" what="see job titles and access" />}>
        <Route path="/people/access" element={<p>the screen</p>} />
      </Route></Routes>, orgSnapshot('USER'), '/people/access')
    return spy
  }

  it('waits for access/me, then opens the screen', async () => {
    renderGuard(accessView({ permissions: ['org_tree_view'] }))
    expect(screen.getByRole('status')).toHaveTextContent('Loading your access')
    expect(await screen.findByText('the screen')).toBeInTheDocument()
  })

  it('says to ask an Admin when access/me does not give the permission, though the session lists it', async () => {
    renderGuard(accessView({ role: 'USER', permissions: [] }))
    expect(await screen.findByText("You can't see job titles and access")).toBeInTheDocument()
    expect(screen.getByText(/Ask an Admin of Acme\./)).toBeInTheDocument()
    expect(screen.queryByText('the screen')).not.toBeInTheDocument()
  })

  it('offers a retry when access/me cannot be read', async () => {
    const spy = renderGuard(problem(500, 'Oops'))
    expect(await screen.findByRole('alert')).toHaveTextContent("Couldn't load your access")
    spy.mockResolvedValue(accessView({ permissions: ['org_tree_view'] }))
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('the screen')).toBeInTheDocument()
  })
})
