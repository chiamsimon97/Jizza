import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import type { BlueprintDetail, HealthWarning } from '@/organization/blueprintTypes'
import { accessView, acmeTree, orgSnapshot } from '@/organization/model/fixtures'
import { detail, summary, version } from '@/organization/model/blueprintFixtures'
import { dryResult, dryStep } from '@/organization/model/dryrunFixtures'
import { Designer } from './Designer'

const ALL = ['blueprint_view', 'blueprint_design', 'blueprint_publish', 'blueprint_company_design']

function open(d: BlueprintDetail = detail(), health: HealthWarning[] = []) {
  vi.spyOn(organizationApi, 'blueprint').mockResolvedValue(d)
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: ALL }))
  vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
  vi.spyOn(organizationApi, 'blueprints').mockResolvedValue([])
  vi.spyOn(organizationApi, 'blueprintVersions').mockResolvedValue([version(4)])
  vi.spyOn(organizationApi, 'repeats').mockResolvedValue([])
  vi.spyOn(organizationApi, 'blueprintUsedBy').mockResolvedValue([])
  const healthCall = vi.spyOn(organizationApi, 'blueprintHealth').mockResolvedValue(health)
  renderWithSnapshot(<Routes><Route path="/blueprints/:id" element={<Designer />} /></Routes>, orgSnapshot('OWNER'), `/blueprints/${d.summary.id}`)
  return { healthCall }
}

beforeEach(() => vi.stubGlobal('matchMedia', undefined))
afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })

const pretend = () => dryResult({
  steps: [
    dryStep('pm', 'PM', { assignee: 'Priya Nair', unit: 'Engineering' }),
    dryStep('ba', 'BA', { assignee: 'Rohit Bansal', unit: 'Backend', badge: 'acting for Ravi Kumar' }),
    dryStep('eng', 'Engineering', { assignee: 'the queue', assigneeKind: 'queue', unit: 'Engineering', teamBlueprint: 'Engineering delivery', childSteps: [dryStep('c1', 'Plan', { assignee: 'Meera Joshi' })] }),
  ],
  coverage: [{ key: 'priority', label: 'priority', required: true, covered: true, by: 'PM' }],
})

describe('Designer: health check', () => {
  it('shows the warnings under the check strip, with icon and words', async () => {
    open(detail(), [{ code: 'single_seat', stage: 'BA', message: 'Backend has one seat and nobody stands in for it.' }])
    const card = await screen.findByRole('region', { name: 'Health check' })
    expect(await within(card).findByText('A unit with one seat and no stand-in.')).toBeInTheDocument()
    expect(card).toHaveTextContent('Warning.')
  })

  it('asks for the health check again after the draft is saved', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null }), summary: summary({ hasDraft: true }) })
    const { healthCall } = open(d)
    vi.spyOn(organizationApi, 'saveBlueprintDraft').mockResolvedValue({ draft: version(5), report: { problems: [] } })
    fireEvent.click(await screen.findByRole('button', { name: 'Stage: BA' }))
    await waitFor(() => expect(healthCall).toHaveBeenCalledTimes(1))
    fireEvent.change(screen.getByLabelText('Name of this step'), { target: { value: 'Analysis' } })
    await waitFor(() => expect(healthCall.mock.calls.length).toBeGreaterThan(1), { timeout: 4000 })
  })

  it('after a publish shows the health the publish answered with, and it is not an error', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null }), summary: summary({ hasDraft: true }) })
    open(d)
    vi.spyOn(organizationApi, 'saveBlueprintDraft').mockResolvedValue({ draft: version(5), report: { problems: [] } })
    vi.spyOn(organizationApi, 'publishBlueprint').mockResolvedValue({
      ...detail({ summary: summary({ currentVersion: 5 }), published: version(5) }),
      health: [{ code: 'vacant_seat', stage: 'BA', message: '\'BA\' goes to Business Analyst, which has no one in it yet.' }],
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Stage: BA' }))
    fireEvent.change(screen.getByLabelText('Name of this step'), { target: { value: 'Analysis' } })
    fireEvent.click(screen.getByRole('button', { name: 'Publish v5' }))
    expect(await screen.findByText(/Published v5\./)).toBeInTheDocument()
    const card = await screen.findByRole('region', { name: 'Health check' })
    expect(await within(card).findByText('A seat on the route is vacant.')).toBeInTheDocument()
    expect(card).toHaveTextContent('did not stop the publish')
    expect(screen.queryByRole('alert')).toBeNull()
  })
})

describe('Designer: dry run', () => {
  it('runs the draft at the chosen priority, saving it first, and lists who gets each stage', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null }), summary: summary({ hasDraft: true }) })
    open(d)
    const dry = vi.spyOn(organizationApi, 'dryRun').mockResolvedValue(pretend())
    await screen.findByRole('heading', { level: 1 })
    fireEvent.change(screen.getByLabelText('Priority of the pretend job'), { target: { value: 'urgent' } })
    fireEvent.click(screen.getByRole('button', { name: 'Dry run' }))
    await waitFor(() => expect(dry).toHaveBeenCalledWith('bp-feature', { version: 'draft', priority: 'urgent' }))
    const list = await screen.findByRole('list', { name: 'Who gets each stage' })
    expect(within(list).getByText('Priya Nair')).toBeInTheDocument()
    expect(within(list).getByText('Acting for Ravi Kumar')).toBeInTheDocument()
    expect(within(list).getByText('The team queue of Engineering')).toBeInTheDocument()
    expect(within(list).getByRole('listitem', { name: '3.1 Plan' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Route estimate' })).toHaveTextContent('About 3 working days')
  })

  it('lights the steps on the board in order, and moves the pretend job with Next and Back', async () => {
    open()
    vi.spyOn(organizationApi, 'dryRun').mockResolvedValue(pretend())
    fireEvent.click(await screen.findByRole('button', { name: 'Dry run' }))
    await screen.findByRole('list', { name: 'Who gets each stage' })
    // The first step is where the pretend job starts; stop it playing on.
    fireEvent.click(screen.getByRole('button', { name: 'Pause' }))
    expect(await screen.findByLabelText('Dry run: the pretend job is here, step 1')).toBeInTheDocument()
    expect(screen.getByLabelText('Dry run: step 2')).toBeInTheDocument()
    expect(screen.getByLabelText('Dry run: step 3')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Next/ }))
    expect(screen.getByLabelText('Dry run: the pretend job is here, step 2')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Back/ }))
    expect(screen.getByLabelText('Dry run: the pretend job is here, step 1')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show all' }))
    expect(screen.queryByLabelText(/the pretend job is here/)).toBeNull()
  })

  it('shows the reason when the dry run cannot finish', async () => {
    open()
    vi.spyOn(organizationApi, 'dryRun').mockRejectedValue(new ApiError(409, { type: 'about:blank', title: 'Conflict', status: 409, detail: 'There is nothing to run yet: draw the route first.' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Dry run' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('There is nothing to run yet: draw the route first.')
  })

  it('does not run when the draft could not be saved first', async () => {
    const d = detail({ draft: version(5, { publishedAt: null, publishedByName: null }), summary: summary({ hasDraft: true }) })
    open(d)
    vi.spyOn(organizationApi, 'saveBlueprintDraft').mockRejectedValue(new Error('offline'))
    const dry = vi.spyOn(organizationApi, 'dryRun').mockResolvedValue(pretend())
    fireEvent.click(await screen.findByRole('button', { name: 'Stage: BA' }))
    fireEvent.change(screen.getByLabelText('Name of this step'), { target: { value: 'Analysis' } })
    fireEvent.click(screen.getByRole('button', { name: 'Dry run' }))
    expect(await screen.findByText(/The draft could not be saved, so it was not run/)).toBeInTheDocument()
    expect(dry).not.toHaveBeenCalled()
  })
})
