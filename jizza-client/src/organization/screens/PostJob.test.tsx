import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError, api } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, acmeTree, orgSnapshot } from '@/organization/model/fixtures'
import { detail, field, summary, version } from '@/organization/model/blueprintFixtures'
import { jobView } from '@/organization/model/jobFixtures'
import { PostJob } from './PostJob'

const SEATS = [
  { id: 's-dm', title: 'Delivery Manager', unitId: 'u-eng', unitName: 'Engineering', positionName: 'Manager' },
  { id: 's-pm', title: 'Product Manager', unitId: 'u-root', unitName: 'Acme Soft', positionName: 'PM' },
]
const FORM = [field('what'), field('why', 'long_text'), field('target_date', 'date', false), field('area', 'choice', true, { choices: ['Web', 'App'] })]

function open(opts: { list?: ReturnType<typeof summary>[] | Error; seats?: typeof SEATS; permissions?: string[]; at?: string } = {}) {
  const list = opts.list ?? [
    summary({ id: 'bp-feature', name: 'Feature idea', currentVersion: 4, allowConfidential: true, canStart: true }),
    summary({ id: 'bp-hr', name: 'New hire', currentVersion: 1, canStart: false }),
    summary({ id: 'bp-quick', name: 'Quick job', currentVersion: 2, canStart: true, allowConfidential: false }),
  ]
  const blueprints = vi.spyOn(organizationApi, 'blueprints')
  if (list instanceof Error) blueprints.mockRejectedValue(list)
  else blueprints.mockResolvedValue(list)
  vi.spyOn(organizationApi, 'blueprint').mockImplementation(async id => {
    const s = (list as ReturnType<typeof summary>[]).find(b => b.id === id)!
    return detail({ summary: s, published: version(s.currentVersion ?? 1, { startForm: FORM }) })
  })
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: opts.permissions ?? ['org_tree_view', 'job_post', 'blueprint_view'], seats: opts.seats ?? SEATS }))
  vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
  renderWithSnapshot(
    <Routes>
      <Route path="/work/post" element={<PostJob />} />
      <Route path="/work/jobs/:id" element={<p>the job page of the new job</p>} />
    </Routes>, orgSnapshot('OWNER'), opts.at ?? '/work/post')
}

afterEach(() => vi.restoreAllMocks())

describe('Post a job', () => {
  it('offers only the blueprints the person may start, the roles they hold, and the start form', async () => {
    open()
    const picker = await screen.findByLabelText('Blueprint')
    expect(within(picker).getAllByRole('option').map(o => o.textContent)).toEqual(['Feature idea v4', 'Quick job v2'])
    expect(screen.getByLabelText('Post from role')).toBeInTheDocument()
    expect(await screen.findByLabelText('what')).toBeInTheDocument()
    expect(screen.getByLabelText('why')).toBeInTheDocument()
    expect(screen.getByLabelText(/target date/)).toBeInTheDocument()
    expect(screen.getByLabelText('Priority')).toHaveValue('normal')
    expect(screen.getByLabelText(/Wanted by/)).toBeInTheDocument()
    expect(screen.getByLabelText(/Confidential/)).toBeInTheDocument()
  })

  it('starts with the blueprint it was opened for, and ignores one the person may not start', async () => {
    open({ at: '/work/post?blueprint=bp-quick' })
    await waitFor(() => expect(screen.getByLabelText('Blueprint')).toHaveValue('bp-quick'))
    expect(screen.getByRole('heading', { name: 'Start a job' })).toBeInTheDocument()
  })

  it('falls back to the first blueprint when the one asked for may not be started', async () => {
    open({ at: '/work/post?blueprint=bp-hr' })
    await waitFor(() => expect(screen.getByLabelText('Blueprint')).toHaveValue('bp-feature'))
  })

  it('shows the route and who gets the first step', async () => {
    open()
    const preview = await screen.findByRole('region', { name: 'Route preview' })
    expect(await within(preview).findByText(/First step: PM/)).toBeInTheDocument()
    expect(within(preview).getAllByRole('listitem').length).toBeGreaterThan(3)
  })

  it('asks for what is missing before it posts anything', async () => {
    open()
    const post = vi.spyOn(api, 'post')
    fireEvent.click(await screen.findByRole('button', { name: 'Post job' }))
    expect(await screen.findByText('Give the job a title.')).toBeInTheDocument()
    expect(screen.getByText('Fill in what.')).toBeInTheDocument()
    expect(screen.getByText('Choose which role you post from.')).toBeInTheDocument()
    expect(post).not.toHaveBeenCalled()
  })

  it('posts with the typed start values, role, priority, wanted-by and confidential, then opens the job page', async () => {
    open()
    const post = vi.spyOn(api, 'post').mockResolvedValue(jobView({ id: 'job-new' }))
    fireEvent.change(await screen.findByLabelText('Title'), { target: { value: 'UPI autopay' } })
    fireEvent.change(screen.getByLabelText(/Brief/), { target: { value: 'Pay with UPI' } })
    fireEvent.change(await screen.findByLabelText('what'), { target: { value: 'UPI autopay' } })
    fireEvent.change(screen.getByLabelText('why'), { target: { value: 'Fewer failures' } })
    fireEvent.change(screen.getByLabelText('area'), { target: { value: 'App' } })
    fireEvent.change(screen.getByLabelText('Post from role'), { target: { value: 's-pm' } })
    fireEvent.change(screen.getByLabelText('Priority'), { target: { value: 'urgent' } })
    fireEvent.change(screen.getByLabelText(/Wanted by/), { target: { value: '2099-12-18' } })
    fireEvent.click(screen.getByLabelText(/Confidential/))
    fireEvent.click(screen.getByRole('button', { name: 'Post job' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith('/api/organization/jobs', {
      blueprintId: 'bp-feature', title: 'UPI autopay', brief: 'Pay with UPI', priority: 'urgent', wantedBy: '2099-12-18', confidential: true,
      startValues: { what: 'UPI autopay', why: 'Fewer failures', area: 'App' }, fromSeatId: 's-pm',
    }))
    expect(await screen.findByText('the job page of the new job')).toBeInTheDocument()
  })

  it('shows no confidential box when the blueprint does not allow it, and starts the form again for another blueprint', async () => {
    open()
    fireEvent.change(await screen.findByLabelText('what'), { target: { value: 'typed' } })
    fireEvent.change(screen.getByLabelText('Blueprint'), { target: { value: 'bp-quick' } })
    expect(await screen.findByText('This blueprint does not allow confidential jobs.')).toBeInTheDocument()
    expect(screen.queryByLabelText(/Confidential/)).toBeNull()
    expect(await screen.findByLabelText('what')).toHaveValue('')
  })

  it('takes the only role without asking', async () => {
    open({ seats: [SEATS[0]] })
    expect(await screen.findByText('Delivery Manager, Engineering')).toBeInTheDocument()
    expect(screen.queryByLabelText('Post from role')).toBeNull()
  })

  it('shows the server\'s reason when posting is refused', async () => {
    open({ seats: [SEATS[0]] })
    vi.spyOn(api, 'post').mockRejectedValue(new ApiError(429, { type: 'about:blank', title: 'Too many', status: 429, detail: 'Too many jobs posted in the last hour. Try again later.' }))
    fireEvent.change(await screen.findByLabelText('Title'), { target: { value: 'UPI' } })
    fireEvent.change(await screen.findByLabelText('what'), { target: { value: 'x' } })
    fireEvent.change(screen.getByLabelText('why'), { target: { value: 'y' } })
    fireEvent.change(screen.getByLabelText('area'), { target: { value: 'Web' } })
    fireEvent.click(screen.getByRole('button', { name: 'Post job' }))
    expect(await screen.findByText('Too many jobs posted in the last hour. Try again later.')).toBeInTheDocument()
  })
})

describe('Post a job: states', () => {
  it('says there are no blueprints yet', async () => {
    open({ list: [] })
    expect(await screen.findByText('No blueprints yet')).toBeInTheDocument()
    expect(screen.getByText(/Ask an Admin of Acme\./)).toBeInTheDocument()
  })

  it('says when blueprints exist but none is open to the person', async () => {
    open({ list: [summary({ canStart: false })] })
    expect(await screen.findByText('No blueprint is open to you')).toBeInTheDocument()
  })

  it('is the no-permission state for a person who may not post', async () => {
    open({ permissions: ['org_tree_view'] })
    expect(await screen.findByText('You can\'t post a job')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Post job' })).toBeNull()
  })

  it('shows an error with a retry', async () => {
    open({ list: new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }) })
    expect(await screen.findByText('Couldn\'t load blueprints')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
  })

  it('shows a loading line first', () => {
    open()
    expect(screen.getByRole('status')).toHaveTextContent('Loading')
  })
})
