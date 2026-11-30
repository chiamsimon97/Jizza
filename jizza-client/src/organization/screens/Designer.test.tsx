import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import type { BlueprintDetail, BlueprintVersion } from '@/organization/blueprintTypes'
import { accessView, acmeTree, orgSnapshot } from '@/organization/model/fixtures'
import { FEATURE_HAND_BACK, detail, edge, field, node, problem, stage, summary, version } from '@/organization/model/blueprintFixtures'
import { Designer, draftPayload } from './Designer'

const ALL = ['blueprint_view', 'blueprint_design', 'blueprint_publish', 'blueprint_company_design']
const problemBody = (status: number, extra: object) => new ApiError(status, { type: 'about:blank', title: 'Problem', status, ...extra })

interface Opts { permissions?: string[]; detail?: BlueprintDetail; id?: string; versions?: BlueprintVersion[] }

function open({ permissions = ALL, detail: d = detail(), id = d.summary.id, versions }: Opts = {}) {
  const get = vi.spyOn(organizationApi, 'blueprint').mockImplementation(async bid => (bid === id ? d : detail({ summary: summary({ id: bid, name: 'Feature idea' }) })))
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions }))
  vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
  vi.spyOn(organizationApi, 'blueprints').mockResolvedValue([])
  vi.spyOn(organizationApi, 'blueprintVersions').mockResolvedValue(versions ?? [version(4)])
  vi.spyOn(organizationApi, 'repeats').mockResolvedValue([])
  vi.spyOn(organizationApi, 'blueprintUsedBy').mockResolvedValue([])
  vi.spyOn(organizationApi, 'blueprintHealth').mockResolvedValue([])
  renderWithSnapshot(
    <Routes>
      <Route path="/blueprints" element={<p>the blueprints list</p>} />
      <Route path="/blueprints/:id" element={<Designer />} />
    </Routes>, orgSnapshot('OWNER'), `/blueprints/${id}`)
  return { get }
}

const narrow = (matches: boolean) => vi.stubGlobal('matchMedia', (query: string) => ({
  matches, media: query, addEventListener: () => {}, removeEventListener: () => {}, addListener: () => {}, removeListener: () => {},
}))

beforeEach(() => vi.stubGlobal('matchMedia', undefined))
afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })

const save = (report: { problems: ReturnType<typeof problem>[] } = { problems: [] }) =>
  vi.spyOn(organizationApi, 'saveBlueprintDraft').mockImplementation(async (_id, body) => ({
    draft: version(5, { graph: body.graph as never, publishedAt: null, publishedByName: null, checkReport: report }), report,
  }))

describe('Designer: the screen', () => {
  it('shows a loading line, then the blueprint with its state, the check, the route on a board and the versions', async () => {
    open()
    expect(screen.getByRole('status')).toHaveTextContent('Loading the blueprint')
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('Feature idea')
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Company blueprint')
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('v4 published')
    expect(screen.getByRole('button', { name: 'Stage: Engineering' })).toBeInTheDocument()
    expect(screen.getByText(/No publish errors/)).toBeInTheDocument()
    expect(await screen.findByRole('table', { name: 'Versions of this blueprint' })).toBeInTheDocument()
  })

  it('selects a step to show its settings, and Go to step on a problem does the same', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null, checkReport: { problems: [problem()] } }), summary: summary({ hasDraft: true }) })
    open({ detail: d })
    await screen.findByRole('heading', { level: 1 })
    expect(screen.getByText(/Click a step on the board to see its settings/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Go to step Hand back' }))
    expect(screen.getByRole('complementary', { name: 'Settings of Hand back' })).toBeInTheDocument()
    expect(screen.getByRole('group', { name: 'Hand-back contract' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Stage: Engineering' }))
    expect(screen.getByRole('complementary', { name: 'Settings of Engineering' })).toBeInTheDocument()
  })

  it('blocks Publish while the check has an error, and says so in words', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null, checkReport: { problems: [problem()] } }), summary: summary({ hasDraft: true }) })
    open({ detail: d })
    expect(await screen.findByRole('button', { name: 'Publish v5' })).toBeDisabled()
    expect(screen.getByText('Publish blocked by contract errors')).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'Check results' })).toHaveTextContent('Field: release_version.')
    expect(screen.getByRole('list', { name: 'Check results' })).toHaveTextContent('Path: Start, PM, Side by side, Wait for all, Engineering, Hand back.')
  })

  it('saves the draft a moment after an edit and shows the live check that comes back', async () => {
    open()
    const put = save({ problems: [problem({ severity: 'WARNING', code: 'wait_single', node: 'w1', field: null, path: null, message: 'A warning from the server.' })] })
    await screen.findByRole('heading', { level: 1 })
    fireEvent.click(screen.getByRole('button', { name: 'Stage: BA' }))
    fireEvent.change(screen.getByLabelText('Name of this step'), { target: { value: 'Business analysis' } })
    expect(screen.getByRole('button', { name: 'Stage: Business analysis' })).toBeInTheDocument()
    expect(await screen.findByText('Changes not saved yet')).toBeInTheDocument()
    await waitFor(() => expect(put).toHaveBeenCalledTimes(1), { timeout: 3000 })
    const [id, body] = put.mock.calls[0]
    expect(id).toBe('bp-feature')
    expect(body.graph!.nodes.find(n => n.id === 'ba')!.label).toBe('Business analysis')
    expect(body.name).toBe('Feature idea')
    expect(await screen.findByText('A warning from the server.')).toBeInTheDocument()
    expect(await screen.findByText('Saved as a draft')).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Draft')
  })

  it('undoes an edit made in the panel from the board’s Undo button', async () => {
    open()
    await screen.findByRole('heading', { level: 1 })
    fireEvent.click(screen.getByRole('button', { name: 'Stage: BA' }))
    fireEvent.change(screen.getByLabelText('Name of this step'), { target: { value: 'Analysis' } })
    expect(screen.getByRole('button', { name: 'Stage: Analysis' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Undo' }))
    expect(screen.getByRole('button', { name: 'Stage: BA' })).toBeInTheDocument()
  })

  it('publishes: saves first, then publishes, and says which version jobs now run on', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null }), summary: summary({ hasDraft: true }) })
    open({ detail: d })
    const put = save()
    const publish = vi.spyOn(organizationApi, 'publishBlueprint').mockResolvedValue(detail({ summary: summary({ currentVersion: 5 }), published: version(5) }))
    fireEvent.click(await screen.findByRole('button', { name: 'Stage: BA' }))
    fireEvent.change(screen.getByLabelText('Name of this step'), { target: { value: 'Analysis' } })
    fireEvent.click(screen.getByRole('button', { name: 'Publish v5' }))
    await waitFor(() => expect(publish).toHaveBeenCalledWith('bp-feature'))
    expect(put).toHaveBeenCalledTimes(1)
    expect(put.mock.invocationCallOrder[0]).toBeLessThan(publish.mock.invocationCallOrder[0])
    expect(await screen.findByText(/Published v5\. Jobs posted from now on run on it/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('v5 published')
  })

  it('shows every problem a refused publish names, with its field and path, and keeps Publish blocked', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null }), summary: summary({ hasDraft: true }) })
    open({ detail: d })
    vi.spyOn(organizationApi, 'saveBlueprintDraft').mockResolvedValue({ draft: version(5), report: { problems: [] } })
    vi.spyOn(organizationApi, 'publishBlueprint').mockRejectedValue(problemBody(422, { type: 'blueprint-check-failed', detail: '1 problem must be fixed first', problems: [problem()] }))
    fireEvent.click(await screen.findByRole('button', { name: 'Stage: BA' }))
    fireEvent.change(screen.getByLabelText('Name of this step'), { target: { value: 'Analysis' } })
    fireEvent.click(screen.getByRole('button', { name: 'Publish v5' }))
    const list = await screen.findByRole('list', { name: 'Check results' })
    await waitFor(() => expect(list).toHaveTextContent('Field: release_version.'))
    expect(screen.getByText('Publish blocked by contract errors')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Publish v5' })).toBeDisabled()
  })

  it('shows the reason when something else refuses a publish', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null }), summary: summary({ hasDraft: true }) })
    open({ detail: d })
    vi.spyOn(organizationApi, 'publishBlueprint').mockRejectedValue(problemBody(409, { detail: 'This blueprint is archived.' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Publish v5' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('This blueprint is archived.')
  })

  it('archives after a confirmation and goes back to the list', async () => {
    open()
    const archive = vi.spyOn(organizationApi, 'archiveBlueprint').mockResolvedValue(undefined)
    fireEvent.click(await screen.findByRole('button', { name: 'Archive' }))
    const dialog = screen.getByRole('dialog', { name: 'Archive Feature idea?' })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Archive' }))
    await waitFor(() => expect(archive).toHaveBeenCalledWith('bp-feature'))
    expect(await screen.findByText('the blueprints list')).toBeInTheDocument()
  })

  it('shows why an archive was refused: a published blueprint still uses this one', async () => {
    open({ detail: detail({ summary: summary({ id: 'bp-eng', name: 'Engineering delivery', kind: 'team', ownerUnitId: 'u-eng', ownerUnitName: 'Engineering' }) }) })
    vi.spyOn(organizationApi, 'blueprintUsedBy').mockResolvedValue([{ blueprintId: 'bp-feature', blueprintName: 'Feature idea', version: 4, stage: 'Engineering' }])
    vi.spyOn(organizationApi, 'archiveBlueprint').mockRejectedValue(problemBody(409, { detail: '\'Engineering delivery\' is used by Feature idea v4 (stage Engineering). Remove it from there first.' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Archive' }))
    const dialog = await screen.findByRole('dialog', { name: 'Archive Engineering delivery?' })
    await within(dialog).findByText(/Used by Feature idea v4 \(stage Engineering\)/)
    fireEvent.click(within(dialog).getByRole('button', { name: 'Archive' }))
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Archive refused. \'Engineering delivery\' is used by Feature idea v4 (stage Engineering). Remove it from there first.')
    expect(screen.queryByText('the blueprints list')).toBeNull()
  })

  it('discards a draft of a published blueprint after asking, and goes back to the published version', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null }), summary: summary({ hasDraft: true }) })
    const { get } = open({ detail: d })
    const discard = vi.spyOn(organizationApi, 'discardBlueprintDraft').mockResolvedValue(undefined)
    fireEvent.click(await screen.findByRole('button', { name: 'Discard draft' }))
    get.mockResolvedValue(detail())
    fireEvent.click(within(screen.getByRole('dialog', { name: 'Discard the draft?' })).getByRole('button', { name: 'Discard draft' }))
    await waitFor(() => expect(discard).toHaveBeenCalledWith('bp-feature'))
    expect(await screen.findByText(/Draft discarded/)).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Discard draft' })).toBeNull())
  })

  it('shows a stage whose unit no longer exists as "Choose a unit", in the card and in the panel', async () => {
    const g = { nodes: [node('start', 'start', 'Start'), stage('a', 'Review', 'u-gone', 'head_of_unit'), node('done', 'hand_back', 'Hand back')], edges: [edge('start', 'a'), edge('a', 'done')] }
    open({ detail: detail({ published: version(4, { graph: g as never }) }) })
    const card = await screen.findByRole('button', { name: 'Stage: Review' })
    await waitFor(() => expect(card).toHaveTextContent('Choose a unit'))
    fireEvent.click(card)
    expect(screen.getByRole('alert', { name: undefined })).toBeDefined()
    expect(screen.getByLabelText('Target: unit')).toHaveValue('')
    expect(screen.getByText('This unit no longer exists. Choose a unit.')).toBeInTheDocument()
  })
})

describe('Designer: who may do what', () => {
  it('lets a reader look but not change, and says who to ask', async () => {
    open({ permissions: ['blueprint_view'], detail: detail({ summary: summary({ canEdit: false, canPublish: false }) }) })
    await screen.findByRole('heading', { level: 1 })
    expect(await screen.findByRole('note')).toHaveTextContent('You can look at this blueprint but not change it. Ask an Admin of Acme.')
    expect(screen.queryByRole('button', { name: /^Publish/ })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Archive' })).toBeNull()
    expect(screen.queryByRole('complementary', { name: 'Add a step' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Stage: BA' }))
    expect(screen.getByLabelText('Assignment rule')).toBeDisabled()
  })

  it('takes the action buttons from access/me, not from the server’s flag alone', async () => {
    open({ permissions: ['blueprint_view'] })
    await screen.findByRole('heading', { level: 1 })
    await waitFor(() => expect(screen.getByRole('note')).toBeInTheDocument())
    expect(screen.queryByRole('button', { name: 'Archive' })).toBeNull()
  })

  it('shows an archived blueprint read-only', async () => {
    open({ detail: detail({ summary: summary({ status: 'archived' }) }) })
    await screen.findByRole('heading', { level: 1 })
    expect(screen.getByRole('note')).toHaveTextContent('This blueprint is archived')
    expect(screen.queryByRole('button', { name: 'Archive' })).toBeNull()
  })

  it('says a blueprint is not published when the person may not see its draft and there is no published version', async () => {
    open({ detail: detail({ published: null, summary: summary({ status: 'draft', currentVersion: null, canEdit: false, canPublish: false }) }) })
    expect(await screen.findByText('Not published yet')).toBeInTheDocument()
  })

  it('says a blueprint is not here when the server answers 404', async () => {
    vi.spyOn(organizationApi, 'blueprint').mockRejectedValue(problemBody(404, {}))
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: ALL }))
    renderWithSnapshot(<Routes><Route path="/blueprints/:id" element={<Designer />} /></Routes>, orgSnapshot('OWNER'), '/blueprints/nope')
    expect(await screen.findByText('This blueprint isn’t here')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Back to blueprints' })).toHaveAttribute('href', '/blueprints')
  })

  it('shows an error with a retry for any other failure', async () => {
    const get = vi.spyOn(organizationApi, 'blueprint').mockRejectedValueOnce(problemBody(500, {}))
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: ALL }))
    vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
    vi.spyOn(organizationApi, 'blueprintVersions').mockResolvedValue([version(4)])
    renderWithSnapshot(<Routes><Route path="/blueprints/:id" element={<Designer />} /></Routes>, orgSnapshot('OWNER'), '/blueprints/bp-feature')
    expect(await screen.findByRole('alert')).toHaveTextContent('Couldn\'t load this blueprint')
    get.mockResolvedValue(detail())
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('Feature idea')
  })
})

describe('Designer: phone width', () => {
  it('draws the route as a list with the checks and versions, and no board and no buttons that change anything', async () => {
    narrow(false)
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null, checkReport: { problems: [problem()] } }), summary: summary({ hasDraft: true }) })
    open({ detail: d })
    expect(await screen.findByRole('region', { name: 'Route as a list' })).toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Blueprint board' })).toBeNull()
    expect(screen.getByRole('list', { name: 'Check results' })).toHaveTextContent('Error.')
    expect(await screen.findByRole('table', { name: 'Versions of this blueprint' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Publish|Archive|Discard/ })).toBeNull()
    expect(screen.queryByRole('button', { name: /Go to step/ })).toBeNull()
  })
})

describe('Designer: a team blueprint', () => {
  const team = detail({
    summary: summary({ id: 'bp-eng', name: 'Engineering delivery', kind: 'team', ownerUnitId: 'u-eng', ownerUnitName: 'Engineering', numberPrefix: 'ENG', currentVersion: 3 }),
    published: version(3, { handBack: [field('build_link', 'link'), field('effort_days', 'number')] }),
  })

  it('shows Used by and Must hand back, with a red line on a promised field the draft no longer returns', async () => {
    open({ detail: team, id: 'bp-eng' })
    vi.spyOn(organizationApi, 'blueprintUsedBy').mockResolvedValue([{ blueprintId: 'bp-feature', blueprintName: 'Feature idea', version: 4, stage: 'Engineering' }])
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('Team blueprint')
    const usedBy = await screen.findByRole('region', { name: 'Used by' })
    expect(await within(usedBy).findByRole('table')).toHaveTextContent('Feature idea v4Engineeringbuild_link, release_version')
    const must = screen.getByRole('region', { name: 'Must hand back' })
    await waitFor(() => expect(within(must).getByRole('alert')).toHaveTextContent('This draft no longer hands back a promised field.'))
    const broken = within(must).getByText('release version').closest('li')!
    expect(broken).toHaveAttribute('data-state', 'broken')
    expect(within(must).getByText('build link').closest('li')).toHaveAttribute('data-state', 'met')
  })

  it('shows no red line once the contract returns every promised field', async () => {
    open({ detail: { ...team, published: version(3, { handBack: FEATURE_HAND_BACK }) }, id: 'bp-eng' })
    vi.spyOn(organizationApi, 'blueprintUsedBy').mockResolvedValue([{ blueprintId: 'bp-feature', blueprintName: 'Feature idea', version: 4, stage: 'Engineering' }])
    const must = await screen.findByRole('region', { name: 'Must hand back' })
    await within(must).findByText('release version')
    expect(within(must).queryByRole('alert')).toBeNull()
  })
})

describe('draftPayload', () => {
  const w = {
    graph: { nodes: [], edges: [] }, startForm: [], handBack: [],
    details: { name: ' Feature idea ', description: 'x', numberPrefix: 'JOB', startRule: { positions: [], units: [], everyoneInScope: true }, allowConfidential: false },
  }
  it('sends the route, the two forms and the details as they stand', () => {
    expect(draftPayload(w)).toMatchObject({ name: 'Feature idea', numberPrefix: 'JOB', description: 'x', allowConfidential: false, graph: w.graph })
  })
  it('keeps the old name and prefix while the new ones are not valid yet', () => {
    const p = draftPayload({ ...w, details: { ...w.details, name: '  ', numberPrefix: 'a' } })
    expect(p.name).toBeUndefined()
    expect(p.numberPrefix).toBeUndefined()
  })
  it('sends the start rule only when it was changed, so a stale position in an old rule never blocks saving the route', () => {
    expect(draftPayload(w, w).startRule).toBeUndefined()
    const changed = { ...w, details: { ...w.details, startRule: { positions: ['p-ceo'], units: [], everyoneInScope: false } } }
    expect(draftPayload(changed, w).startRule).toEqual({ positions: ['p-ceo'], units: [], everyoneInScope: false })
  })
})
