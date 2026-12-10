import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { Sidebar } from '@/components/layout/Sidebar'
import { HubLayout } from '@/components/layout/HubLayout'
import { SettingsLayout } from '@/pages/settings/SettingsLayout'
import { menuFor, settingsFor } from '@/components/layout/navigation'
import { ApiError } from '@/lib/api'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { BlueprintsGate } from './BlueprintsGate'
import { orgHubs } from './nav'
import { accessView, orgSnapshot } from './model/fixtures'

const notFound = () => new ApiError(404, { type: 'about:blank', title: 'Not Found', status: 404 })
const labels = (nav: { getAllByRole: (role: string) => HTMLElement[] }) => nav.getAllByRole('link').map(l => l.textContent)

afterEach(() => vi.restoreAllMocks())

describe('orgHubs', () => {
  it('lists Work, People and Blueprints', () => {
    expect(orgHubs().map(h => h.label)).toEqual(['Jobs', 'People', 'Blueprints'])
    expect(orgHubs()[0].tabs.map(t => [t.label, t.to])).toEqual([['Overview', '/work/panel'], ['Jobs', '/work/jobs']])
    expect(orgHubs()[1].tabs.map(t => [t.label, t.to])).toEqual([
      ['Org chart', '/people/chart'], ['Job titles and access', '/people/access'], ['Apps for job titles', '/people/apps'], ['Members', '/members'],
    ])
    expect(orgHubs()[2].tabs.map(t => [t.label, t.to])).toEqual([['Blueprints', '/blueprints'], ['Starter packs', '/blueprints/templates']])
  })
})

describe('menuFor', () => {
  it('shows Blueprints only to a person whose job titles give blueprint_view, from access/me', () => {
    const snapshot = orgSnapshot('OWNER')
    const labelsFor = (orgPermissions?: string[]) => menuFor(snapshot, { blueprints: true, orgPermissions }).main.map(h => h.label)
    expect(labelsFor(['org_tree_view'])).not.toContain('Blueprints')
    expect(labelsFor(['org_tree_view', 'blueprint_view'])).toEqual(['Home', 'Inbox', 'Jobs', 'People', 'Blueprints', 'Agents', 'Organization'])
    expect(menuFor(snapshot, { blueprints: true, orgPermissions: ['blueprint_view'] }).main.find(h => h.id === 'blueprints')?.tabs.map(t => t.to)).toEqual(['/blueprints'])
    // Apps for job titles shows only while Organization mode is on (access/me says so).
    const people = (perms: string[]) => menuFor(snapshot, { blueprints: true, orgPermissions: perms }).main.find(h => h.id === 'people')?.tabs.map(t => t.to)
    expect(people(['org_tree_view'])).not.toContain('/people/apps')
    expect(people(['org_tree_view', 'org_mode'])).toContain('/people/apps')
    expect(menuFor(snapshot, { blueprints: true, orgPermissions: ['blueprint_view', 'org_templates_install'] }).main.find(h => h.id === 'blueprints')?.tabs.map(t => t.to)).toEqual(['/blueprints', '/blueprints/templates'])
  })

  it('shows Work to anyone access/me has answered for, even with no permission, and to no one before it has', () => {
    const snapshot = orgSnapshot('USER')
    const work = (orgPermissions?: string[]) =>
      menuFor(snapshot, { blueprints: true, orgPermissions }).main.find(h => h.id === 'work')?.tabs.map(t => t.label)
    expect(work(undefined)).toBeUndefined()
    expect(work([])).toEqual(['Overview', 'Jobs'])
  })

  it('is the old menu while Blueprints is off, and an Individual account never gains entries', () => {
    const off = menuFor(orgSnapshot('OWNER')).main.map(h => h.label)
    expect(off).toEqual(['Home', 'Inbox', 'Agents', 'Organization'])
    expect(menuFor(makeSnapshot('PERSONAL'), { blueprints: true }).main.map(h => h.label)).not.toContain('People')
    expect(menuFor(makeSnapshot('FAMILY')).main.map(h => h.label)).toEqual(['Family', 'Members', 'Inbox'])
  })

  it('gives a Family account the same Blueprints entries, with Members under People (spec 2.12)', () => {
    const { main } = menuFor(makeSnapshot('FAMILY'), { blueprints: true, orgPermissions: ['org_tree_view', 'org_templates_install'] })
    expect(main.map(h => h.label)).toEqual(['Family', 'Jobs', 'People', 'Blueprints', 'Inbox'])
    expect(main[2].tabs.map(t => t.label)).toEqual(['Org chart', 'Job titles and access', 'Members'])
    expect(main[3].tabs.map(t => t.label)).toEqual(['Starter packs'])
  })

  it('adds People and moves Members under it while Blueprints is on', () => {
    const { main } = menuFor(orgSnapshot('OWNER'), { blueprints: true, orgPermissions: ['org_tree_view'] })
    expect(main.map(h => h.label)).toEqual(['Home', 'Inbox', 'Jobs', 'People', 'Agents', 'Organization'])
    expect(main[3].tabs.map(t => t.label)).toEqual(['Org chart', 'Job titles and access', 'Members'])
    expect(main[4].tabs.map(t => t.label)).toEqual(['Agents', 'Memory', 'Pages'])
    expect(main[5].tabs.map(t => t.label)).toEqual(['Public listing'])
  })

  it('draws the org tabs from access/me, not from the session permission list (E-3)', () => {
    // The session lists org_tree_view because the role may hold it; the person may hold no position that gives it.
    const snapshot = orgSnapshot('USER')
    expect(snapshot.permissions).toContain('org_tree_view')
    const people = (orgPermissions?: string[]) =>
      menuFor(snapshot, { blueprints: true, orgPermissions }).main.find(h => h.id === 'people')?.tabs.map(t => t.label)
    expect(people()).toEqual(['Members'])
    expect(people([])).toEqual(['Members'])
    expect(people(['org_tree_view'])).toEqual(['Org chart', 'Job titles and access', 'Members'])
  })

  it('still takes Members from the session, which is an account role power', () => {
    const snapshot = { ...orgSnapshot('USER'), permissions: [] }
    const people = menuFor(snapshot, { blueprints: true, orgPermissions: ['org_tree_view'] }).main.find(h => h.id === 'people')
    expect(people?.tabs.map(t => t.label)).toEqual(['Org chart', 'Job titles and access'])
  })

  it('offers Settings > Blueprints only to a role that may manage it, and only when the server has it', () => {
    const items = (snap: ReturnType<typeof orgSnapshot>, blueprints: boolean) =>
      settingsFor(snap, { blueprints }).flatMap(g => g.items.map(i => i.label))
    expect(items(orgSnapshot('OWNER'), true)).toContain('Blueprints')
    expect(items(orgSnapshot('OWNER'), false)).not.toContain('Blueprints')
    expect(items(orgSnapshot('USER'), true)).not.toContain('Blueprints')
    const familyOwner = makeSnapshot('FAMILY', 'OWNER', { permissions: ['members_view', 'org_settings_manage'] })
    expect(items(familyOwner, true)).toContain('Blueprints')
    expect(items(familyOwner, false)).not.toContain('Blueprints')
  })
})

describe('Sidebar', () => {
  function renderSidebar() {
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, orgSnapshot('OWNER'))
    return within(screen.getByRole('navigation'))
  }

  it('shows no Blueprints entry when the server switch is off (404)', async () => {
    const status = vi.spyOn(organizationApi, 'status').mockRejectedValue(notFound())
    const nav = renderSidebar()
    await waitFor(() => expect(status).toHaveBeenCalled())
    expect(labels(nav)).toEqual(['Home', 'Inbox', 'Agents', 'Organization'])
    expect(nav.queryByRole('link', { name: 'People' })).not.toBeInTheDocument()
    expect(nav.queryByRole('link', { name: 'Jobs' })).not.toBeInTheDocument()
    expect(nav.queryByRole('link', { name: 'Blueprints' })).not.toBeInTheDocument()
  })

  it('shows no entry while the account has not turned Blueprints on', async () => {
    const status = vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    const nav = renderSidebar()
    await waitFor(() => expect(status).toHaveBeenCalled())
    expect(labels(nav)).toEqual(['Home', 'Inbox', 'Agents', 'Organization'])
  })

  it('shows Work and People, linked to the panel and the org chart, once Blueprints is on; Blueprints stays hidden', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView())
    const nav = renderSidebar()
    await waitFor(() => expect(nav.getByRole('link', { name: 'People' })).toHaveAttribute('href', '/people/chart'))
    expect(labels(nav)).toEqual(['Home', 'Inbox', 'Jobs', 'People', 'Agents', 'Organization'])
    expect(nav.getByRole('link', { name: 'Jobs' })).toHaveAttribute('href', '/work/panel')
    expect(nav.getByRole('link', { name: 'Organization' })).toHaveAttribute('href', '/organization/listing')
  })

  it('leaves People to Members alone when access/me gives the person nothing in the organization', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
    const access = vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ role: 'USER', permissions: [] }))
    const nav = renderSidebar()
    await waitFor(() => expect(access).toHaveBeenCalled())
    expect(await nav.findByRole('link', { name: 'People' })).toHaveAttribute('href', '/members')
  })

  it('does not ask access/me while Blueprints is off', async () => {
    const status = vi.spyOn(organizationApi, 'status').mockRejectedValue(notFound())
    const access = vi.spyOn(organizationApi, 'access')
    renderSidebar()
    await waitFor(() => expect(status).toHaveBeenCalled())
    expect(access).not.toHaveBeenCalled()
  })

  it('never asks the server from an Individual account', () => {
    const status = vi.spyOn(organizationApi, 'status')
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, makeSnapshot('PERSONAL'))
    expect(status).not.toHaveBeenCalled()
  })
})

describe('the People tabs', () => {
  it('put Members under People while Blueprints is on', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView())
    renderWithSnapshot(
      <Routes>
        <Route element={<HubLayout hub="organization" />}>
          <Route path="/members" element={<p>members page</p>} />
        </Route>
      </Routes>, orgSnapshot('OWNER'), '/members')
    const tabs = within(await screen.findByRole('navigation', { name: 'People' }))
    expect(tabs.getAllByRole('link').map(l => l.textContent)).toEqual(['Org chart', 'Job titles and access', 'Members'])
    expect(tabs.getByRole('link', { name: 'Members' })).toHaveAttribute('aria-current', 'page')
  })

  it('stay the old Organization tabs while it is off', async () => {
    const status = vi.spyOn(organizationApi, 'status').mockRejectedValue(notFound())
    renderWithSnapshot(
      <Routes>
        <Route element={<HubLayout hub="organization" />}>
          <Route path="/members" element={<p>members page</p>} />
        </Route>
      </Routes>, orgSnapshot('OWNER'), '/members')
    await waitFor(() => expect(status).toHaveBeenCalled())
    const tabs = within(screen.getByRole('navigation', { name: 'Organization' }))
    expect(tabs.getAllByRole('link').map(l => l.textContent)).toEqual(['Members', 'Public listing'])
  })
})

describe('Settings list', () => {
  it('lists Blueprints for an Owner while the account has not turned it on, so it can be turned on', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    renderWithSnapshot(<Routes><Route element={<SettingsLayout />}><Route path="/settings/general" element={<p>general</p>} /></Route></Routes>,
      orgSnapshot('OWNER'), '/settings/general')
    expect(await screen.findByRole('link', { name: 'Blueprints' })).toHaveAttribute('href', '/settings/blueprints')
  })

  it('has no Blueprints entry when the server switch is off', async () => {
    const status = vi.spyOn(organizationApi, 'status').mockRejectedValue(notFound())
    renderWithSnapshot(<Routes><Route element={<SettingsLayout />}><Route path="/settings/general" element={<p>general</p>} /></Route></Routes>,
      orgSnapshot('OWNER'), '/settings/general')
    await waitFor(() => expect(status).toHaveBeenCalled())
    expect(screen.queryByRole('link', { name: 'Blueprints' })).not.toBeInTheDocument()
  })
})

describe('BlueprintsGate', () => {
  function renderAt(snapshot = orgSnapshot('OWNER')) {
    return renderWithSnapshot(
      <Routes>
        <Route element={<BlueprintsGate />}><Route path="/people/chart" element={<p>the chart</p>} /></Route>
        <Route path="/home" element={<p>home</p>} />
      </Routes>, snapshot, '/people/chart')
  }

  it('sends the person home when the switch is off', async () => {
    vi.spyOn(organizationApi, 'status').mockRejectedValue(notFound())
    renderAt()
    expect(await screen.findByText('home')).toBeInTheDocument()
    expect(screen.queryByText('the chart')).not.toBeInTheDocument()
  })

  it('sends an Individual account home without asking', () => {
    const status = vi.spyOn(organizationApi, 'status')
    renderAt(makeSnapshot('PERSONAL'))
    expect(screen.getByText('home')).toBeInTheDocument()
    expect(status).not.toHaveBeenCalled()
  })

  it('opens the page when Blueprints is on', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
    renderAt()
    expect(await screen.findByText('the chart')).toBeInTheDocument()
  })

  it('says Blueprints is not turned on, with the button for an Owner', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    renderAt()
    expect(await screen.findByText('Blueprints is not turned on for Acme')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Turn Blueprints on' })).toBeInTheDocument()
  })

  it('tells a member without the permission to ask an Admin, and offers no button', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    renderAt(orgSnapshot('USER'))
    expect(await screen.findByText(/Ask an Admin of Acme\./)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Turn Blueprints on' })).not.toBeInTheDocument()
  })

  it('offers a retry when the status cannot be read', async () => {
    vi.spyOn(organizationApi, 'status').mockRejectedValue(new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }))
    renderAt()
    expect(await screen.findByRole('alert', {}, { timeout: 3000 })).toHaveTextContent("Couldn't load Blueprints")
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
  })
})

describe('menuFor before Blueprints is turned on', () => {
  it('shows Jobs, People and Blueprints to an Organization so people know they exist', () => {
    const { main } = menuFor(makeSnapshot('ORGANIZATION', 'OWNER'), { blueprintsSetup: true })
    expect(main.map(h => h.label)).toEqual(['Home', 'Inbox', 'Jobs', 'People', 'Blueprints', 'Agents', 'Organization'])
    expect(main.find(h => h.label === 'Jobs')?.tabs[0].to).toBe('/work/panel')
  })

  it('shows Household jobs to a Family', () => {
    expect(menuFor(makeSnapshot('FAMILY', 'OWNER'), { blueprintsSetup: true }).main.map(h => h.label)).toEqual(['Family', 'Household jobs', 'Members', 'Inbox'])
  })

  it('never adds them to an Individual account', () => {
    expect(menuFor(makeSnapshot('PERSONAL'), { blueprintsSetup: true }).main.map(h => h.label)).not.toContain('Jobs')
  })
})
