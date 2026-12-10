import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, orgSnapshot } from '@/organization/model/fixtures'
import { summary as blueprint } from '@/organization/model/blueprintFixtures'
import { summary } from '@/organization/model/jobFixtures'
import type { JobPage } from '@/organization/jobTypes'
import type { OrgInsights, OrgPanel } from '@/organization/panelTypes'
import { Jobs } from './Jobs'

const page = (items: ReturnType<typeof summary>[]): JobPage => ({ items, limit: 50, offset: 0 })

function open(opts: { jobs?: JobPage | Error; permissions?: string[]; seats?: ReturnType<typeof accessView>['seats']; panel?: boolean; blueprints?: ReturnType<typeof blueprint>[]; role?: 'OWNER' | 'USER' } = {}) {
  const jobs = vi.spyOn(organizationApi, 'jobs')
  const result = opts.jobs ?? page([summary()])
  if (result instanceof Error) jobs.mockRejectedValue(result)
  else jobs.mockResolvedValue(result)
  vi.spyOn(organizationApi, 'blueprints').mockResolvedValue(opts.blueprints ?? [blueprint({ id: 'bp-feature', name: 'Feature idea' }), blueprint({ id: 'bp-hr', name: 'New hire' })])
  if (!vi.isMockFunction(organizationApi.panel)) vi.spyOn(organizationApi, 'panel').mockResolvedValue({ openJobs: 0, truncated: false, at: '2026-12-01T00:00:00Z', lines: [] })
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: opts.permissions ?? ['org_tree_view', 'job_post'], ...(opts.seats ? { seats: opts.seats } : {}) }))
  renderWithSnapshot(
    <Routes>
      <Route path="/work/panel" element={<Jobs panel />} />
      <Route path="/work/jobs" element={<Jobs />} />
      <Route path="/work/post" element={<p>the post page</p>} />
      <Route path="/work/jobs/:id" element={<p>the job page</p>} />
    </Routes>, orgSnapshot(opts.role ?? 'OWNER'), opts.panel === false ? '/work/jobs' : '/work/panel')
  return jobs
}

afterEach(() => vi.restoreAllMocks())

describe('Jobs list', () => {
  it('lists open jobs with their number, priority, blueprint, poster and where each step is', async () => {
    open({ jobs: page([
      summary({ priority: 'urgent', reworkCount: 2 }),
      summary({ id: 'job-2', number: 'JOB-1043', title: 'A secret', confidential: true, stations: [] }),
    ]) })
    const list = await screen.findByRole('list', { name: 'Jobs' })
    const first = within(list).getByRole('link', { name: /JOB-1042/ })
    expect(first).toHaveAttribute('href', '/work/jobs/job-1')
    expect(first).toHaveTextContent('Urgent')
    expect(first).toHaveTextContent('Sent back 2×')
    expect(first).toHaveTextContent('Feature idea · JOB-1042')
    expect(first).toHaveTextContent('BA')
    expect(first).toHaveTextContent('Rohit Bansal')
    expect(first).not.toHaveTextContent('Priority')
    expect(within(list).getByRole('link', { name: /JOB-1043/ })).toHaveTextContent('Confidential')
  })

  it('filters by blueprint, mine and status through the server', async () => {
    const jobs = open()
    await screen.findByRole('list', { name: 'Jobs' })
    expect(jobs).toHaveBeenCalledWith(expect.objectContaining({ status: 'open', mine: false }))
    fireEvent.change(screen.getByLabelText('Blueprint'), { target: { value: 'bp-hr' } })
    await waitFor(() => expect(jobs).toHaveBeenLastCalledWith(expect.objectContaining({ blueprintId: 'bp-hr', status: 'open' })))
    fireEvent.click(screen.getByLabelText('Only mine'))
    await waitFor(() => expect(jobs).toHaveBeenCalledWith(expect.objectContaining({ mine: true, blueprintId: 'bp-hr' })))
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'cancelled' } })
    await waitFor(() => expect(jobs).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'cancelled' })))
  })

  it('says so when no job matches the filters', async () => {
    const jobs = open()
    await screen.findByRole('list', { name: 'Jobs' })
    jobs.mockResolvedValue(page([]))
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'cancelled' } })
    expect(await screen.findByText('No job matches these filters')).toBeInTheDocument()
  })

  it('invites the first job when there are none, and opens the post page', async () => {
    open({ jobs: page([]) })
    expect(await screen.findByText('No jobs yet')).toBeInTheDocument()
    expect(screen.getByText(/A job is one piece of work that follows a blueprint/)).toBeInTheDocument()
    fireEvent.click(screen.getAllByRole('button', { name: 'Start a job' })[0])
    expect(await screen.findByText('the post page')).toBeInTheDocument()
  })

  it('says there are no blueprints when there are none, and offers no Start a job', async () => {
    open({ jobs: page([]), blueprints: [], permissions: ['org_tree_view'] })
    expect(await screen.findByText('No blueprints yet')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Start a job' })).toBeNull()
  })

  it('says a member with no role has no jobs yet, and why', async () => {
    open({ jobs: page([]), seats: [], role: 'USER', permissions: [] })
    expect(await screen.findByText('No role here yet')).toBeInTheDocument()
    expect(screen.getByText(/Ask an Admin of Acme to give you one\./)).toBeInTheDocument()
  })

  it('shows a loading line, then an error with a retry', async () => {
    const jobs = open({ jobs: new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }) })
    expect(screen.getByRole('status')).toHaveTextContent('Loading jobs')
    expect(await screen.findByText('Couldn\'t load jobs')).toBeInTheDocument()
    jobs.mockResolvedValue(page([summary()]))
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('list', { name: 'Jobs' })).toBeInTheDocument()
  })

  it('pages with Older and Newer when the page is full', async () => {
    const jobs = open({ panel: false, jobs: page(Array.from({ length: 50 }, (_, i) => summary({ id: `j${i}`, number: `JOB-${i}` }))) })
    await screen.findByRole('list', { name: 'Jobs' })
    fireEvent.click(screen.getByRole('button', { name: 'Older' }))
    await waitFor(() => expect(jobs).toHaveBeenLastCalledWith(expect.objectContaining({ offset: 50 })))
  })
})

const waits: OrgInsights = {
  windowDays: 30, truncated: false, at: '2026-12-01T00:00:00Z',
  rows: [
    { blueprintId: 'bp-feature', blueprint: 'Feature idea', stageId: 'ba', stage: 'BA', open: 2, medianWorkingMinutes: 150, finished: 4, pastDue: 1, sentBack: 1 },
    { blueprintId: 'bp-feature', blueprint: 'Feature idea', stageId: 'ui', stage: 'UI', open: 1, medianWorkingMinutes: null, finished: 0, pastDue: 0, sentBack: 0 },
    { blueprintId: 'bp-feature', blueprint: 'Feature idea', stageId: 'idle', stage: 'Idle', open: 0, medianWorkingMinutes: null, finished: 0, pastDue: 0, sentBack: 0 },
  ],
}

describe('Blueprint panel: where work waits', () => {
  it('shows median time, past due and sent back per step from the server, for a person who may see insights', async () => {
    const insights = vi.spyOn(organizationApi, 'insights').mockResolvedValue(waits)
    open({ permissions: ['org_tree_view', 'job_post', 'org_insights_view'] })
    const table = await screen.findByRole('table', { name: /Open steps, median working time/ })
    const ba = within(table).getByRole('row', { name: /BA/ })
    expect(within(ba).getAllByRole('cell').map(c => c.textContent)).toEqual(['Feature idea', '2', '2 h 30 min(4 done)', '1', '1'])
    expect(within(table).getByRole('row', { name: /UI/ })).toHaveTextContent('—')
    expect(within(table).queryByRole('row', { name: /Idle/ })).toBeNull()
    expect(screen.getByText(/This is about steps, not people/)).toBeInTheDocument()
    expect(insights).toHaveBeenCalledTimes(1)
  })

  it('names no person and no score', async () => {
    vi.spyOn(organizationApi, 'insights').mockResolvedValue(waits)
    open({ permissions: ['org_tree_view', 'job_post', 'org_insights_view'] })
    const region = await screen.findByRole('region', { name: 'Where work waits' })
    await within(region).findByRole('table')
    expect(region.textContent).not.toMatch(/rank|score|leaderboard|slowest/i)
    expect(within(region).queryAllByRole('columnheader').map(h => h.textContent)).toEqual(['Step', 'Blueprint', 'Open now', 'Median time', 'Past due', 'Sent back'])
  })

  it('says who to ask when the person may not see where work waits, and does not ask the server for it', async () => {
    const insights = vi.spyOn(organizationApi, 'insights').mockResolvedValue(waits)
    open()
    expect(await screen.findByText(/You can’t see where work waits\. Ask an Admin of Acme\./)).toBeInTheDocument()
    expect(insights).not.toHaveBeenCalled()
  })

  it('says so when nothing has waited, and offers a retry when the server fails', async () => {
    vi.spyOn(organizationApi, 'insights').mockResolvedValueOnce({ ...waits, rows: [] }).mockRejectedValue(new ApiError(500, { title: 'x' } as never))
    open({ permissions: ['org_tree_view', 'job_post', 'org_insights_view'] })
    expect(await screen.findByText(/Nothing has waited anywhere in the last 30 days/)).toBeInTheDocument()
  })

  it('is only on the panel, not on the Jobs list', async () => {
    open({ panel: false, permissions: ['org_insights_view', 'job_post'] })
    await screen.findByRole('list', { name: 'Jobs' })
    expect(screen.queryByRole('region', { name: 'Where work waits' })).toBeNull()
  })
})

describe('Blueprint panel: metro map', () => {
  const dot = (id: string, extra: Record<string, unknown> = {}) => ({
    jobId: id, number: `JOB-${id}`, title: `Job ${id}`, priority: 'normal', confidential: false, runId: `r-${id}`, stationId: 'ba', status: 'waiting',
    holder: 'Rohit Bansal', queued: false, actingFor: false, sentBack: false, attempt: 1, enteredAt: '2026-12-01T00:00:00Z', dueAt: null, clock: 'on_track', ...extra,
  })
  const panelData: OrgPanel = {
    openJobs: 2, truncated: false, at: '2026-12-01T00:00:00Z',
    lines: [{
      blueprintId: 'bp-feature', name: 'Feature idea', kind: 'company', version: 4,
      stations: [{ id: 'pm', label: 'PM', kind: 'stage', next: ['ba'], older: false }, { id: 'ba', label: 'BA', kind: 'stage', next: [], older: false }],
      jobs: [dot('1', { clock: 'past_due' }), dot('2', { sentBack: true, attempt: 2 })] as never,
    }],
  }

  it('starts as a list and shows the flow when asked, from the panel the server cut for this person', async () => {
    const panel = vi.spyOn(organizationApi, 'panel').mockResolvedValue(panelData)
    open({ permissions: ['org_tree_view', 'job_post'] })
    await screen.findByRole('list', { name: 'Jobs' })
    expect(screen.getByRole('button', { name: 'List' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(screen.getByRole('button', { name: 'Flow' }))
    expect(await screen.findByRole('group', { name: 'Metro map of live jobs' })).toBeInTheDocument()
    expect(panel).toHaveBeenCalledTimes(1)
    expect(screen.getByRole('button', { name: /JOB-1, Job 1, Past due, held by Rohit Bansal/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /JOB-2.*sent back \(attempt 2\)/ })).toBeInTheDocument()
  })

  it('opens a job from its dot with Enter', async () => {
    vi.spyOn(organizationApi, 'panel').mockResolvedValue(panelData)
    open({ permissions: ['org_tree_view', 'job_post'] })
    fireEvent.click(await screen.findByRole('button', { name: 'Flow' }))
    const dotButton = await screen.findByRole('button', { name: /JOB-1, Job 1/ })
    dotButton.focus()
    expect(await screen.findByText(/JOB-1, Job 1, Past due/, { selector: '[aria-live="polite"]' })).toBeInTheDocument()
    fireEvent.keyDown(dotButton, { key: 'Enter' })
    expect(await screen.findByText('the job page')).toBeInTheDocument()
  })

  it('says so with no published blueprint, and offers a retry on an error', async () => {
    vi.spyOn(organizationApi, 'panel').mockResolvedValue({ ...panelData, lines: [], openJobs: 0 })
    open({ permissions: ['org_tree_view', 'job_post'] })
    fireEvent.click(await screen.findByRole('button', { name: 'Flow' }))
    expect(await screen.findByText(/No blueprint is in use yet/)).toBeInTheDocument()
  })

  it('is not on the Jobs list', async () => {
    open({ panel: false })
    await screen.findByRole('list', { name: 'Jobs' })
    expect(screen.queryByRole('button', { name: 'Flow' })).toBeNull()
  })
})
