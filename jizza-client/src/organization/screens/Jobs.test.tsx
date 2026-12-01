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
import { Jobs } from './Jobs'

const page = (items: ReturnType<typeof summary>[]): JobPage => ({ items, limit: 50, offset: 0 })

function open(opts: { jobs?: JobPage | Error; permissions?: string[]; seats?: ReturnType<typeof accessView>['seats']; panel?: boolean; blueprints?: ReturnType<typeof blueprint>[]; role?: 'OWNER' | 'USER' } = {}) {
  const jobs = vi.spyOn(organizationApi, 'jobs')
  const result = opts.jobs ?? page([summary()])
  if (result instanceof Error) jobs.mockRejectedValue(result)
  else jobs.mockResolvedValue(result)
  vi.spyOn(organizationApi, 'blueprints').mockResolvedValue(opts.blueprints ?? [blueprint({ id: 'bp-feature', name: 'Feature idea' }), blueprint({ id: 'bp-hr', name: 'New hire' })])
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
  it('lists open jobs with their number, priority, blueprint, poster and where each stage is', async () => {
    open({ jobs: page([
      summary({ priority: 'urgent', reworkCount: 2 }),
      summary({ id: 'job-2', number: 'JOB-1043', title: 'A secret', confidential: true, stations: [] }),
    ]) })
    const list = await screen.findByRole('list', { name: 'Jobs' })
    const first = within(list).getByRole('link', { name: /JOB-1042/ })
    expect(first).toHaveAttribute('href', '/work/jobs/job-1')
    expect(first).toHaveTextContent('Priority urgent')
    expect(first).toHaveTextContent('Sent back 2 times')
    expect(first).toHaveTextContent('Feature idea · posted by Sanjay Iyer')
    expect(first).toHaveTextContent('BA · Rohit Bansal')
    expect(first).toHaveTextContent('UI · in the team queue')
    expect(within(list).getByRole('link', { name: /JOB-1043/ })).toHaveTextContent('Confidential')
  })

  it('filters by blueprint, mine and status through the server', async () => {
    const jobs = open()
    await screen.findByRole('list', { name: 'Jobs' })
    expect(jobs).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'open', mine: false }))
    fireEvent.change(screen.getByLabelText('Blueprint'), { target: { value: 'bp-hr' } })
    await waitFor(() => expect(jobs).toHaveBeenLastCalledWith(expect.objectContaining({ blueprintId: 'bp-hr', status: 'open' })))
    fireEvent.click(screen.getByLabelText('Mine'))
    await waitFor(() => expect(jobs).toHaveBeenLastCalledWith(expect.objectContaining({ mine: true, blueprintId: 'bp-hr' })))
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'cancelled' } })
    await waitFor(() => expect(jobs).toHaveBeenLastCalledWith(expect.objectContaining({ status: 'cancelled' })))
  })

  it('says so when no job matches the filters', async () => {
    const jobs = open()
    await screen.findByRole('list', { name: 'Jobs' })
    jobs.mockResolvedValue(page([]))
    fireEvent.click(screen.getByLabelText('Mine'))
    expect(await screen.findByText('No job matches these filters')).toBeInTheDocument()
  })

  it('invites the first job when there are none, and opens the post page', async () => {
    open({ jobs: page([]) })
    expect(await screen.findByText('No jobs yet')).toBeInTheDocument()
    expect(screen.getByText('Post the first job.')).toBeInTheDocument()
    fireEvent.click(screen.getAllByRole('button', { name: 'Post a job' })[0])
    expect(await screen.findByText('the post page')).toBeInTheDocument()
  })

  it('says there are no blueprints when there are none, and offers no Post a job', async () => {
    open({ jobs: page([]), blueprints: [], permissions: ['org_tree_view'] })
    expect(await screen.findByText('No blueprints yet')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Post a job' })).toBeNull()
  })

  it('says a member with no seat has no jobs yet, and why', async () => {
    open({ jobs: page([]), seats: [], role: 'USER', permissions: [] })
    expect(await screen.findByText('A member with no seat yet')).toBeInTheDocument()
    expect(screen.getByText(/ask an Admin of Acme to seat you\./)).toBeInTheDocument()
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

describe('Blueprint panel: where work waits', () => {
  it('counts the open stages per stage from the open jobs, for a person who may see insights', async () => {
    open({
      permissions: ['org_tree_view', 'job_post', 'org_insights_view'],
      jobs: page([summary(), summary({ id: 'job-2', stations: ['BA · Farah Khan'], reworkCount: 1 })]),
    })
    const table = await screen.findByRole('table', { name: 'Open stages by stage and blueprint' })
    const ba = within(table).getByRole('row', { name: /BA/ })
    expect(ba).toHaveTextContent('Feature idea')
    expect(within(ba).getAllByRole('cell').map(c => c.textContent)).toEqual(['Feature idea', '2', '0', '1'])
    expect(within(table).getByRole('row', { name: /UI/ })).toHaveTextContent('1')
    expect(screen.getByText(/Median times and past-due counts come with the clocks/)).toBeInTheDocument()
  })

  it('says who to ask when the person may not see where work waits, and does not ask the server for it', async () => {
    const jobs = open()
    expect(await screen.findByText(/You can’t see where work waits\. Ask an Admin of Acme\./)).toBeInTheDocument()
    expect(jobs).toHaveBeenCalledTimes(1)
  })

  it('is only on the panel, not on the Jobs list', async () => {
    open({ panel: false, permissions: ['org_insights_view', 'job_post'] })
    await screen.findByRole('list', { name: 'Jobs' })
    expect(screen.queryByRole('region', { name: 'Where work waits' })).toBeNull()
  })
})
