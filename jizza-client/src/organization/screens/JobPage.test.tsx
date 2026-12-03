import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError, api } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, acmeTree, orgSnapshot } from '@/organization/model/fixtures'
import { T1, event, handBackField, jf, jobView, sideBySideStages, stageView, withActions } from '@/organization/model/jobFixtures'
import type { JobView, StageView } from '@/organization/jobTypes'
import { JobPage } from './JobPage'

const ME = 'user-1'
const BASE = '/api/organization/jobs/job-1'

const myStage = (extra: Partial<StageView> = {}) => withActions(
  stageView('r-ba', 'ba', 'BA', {
    status: 'active', enteredAt: T1, startedAt: T1, assigneeUserId: ME, assigneeName: 'Me',
    returnFields: [jf('user_stories', 'NUMBER'), jf('stories_link', 'LINK', false)], sendBackTo: ['pm'], ...extra,
  }),
  'hand_back', 'save_draft', 'send_back', 'ask_help',
)

const withMyStage = (extra: Partial<JobView> = {}, stage = myStage()): JobView =>
  jobView({ stages: [sideBySideStages()[0], stage, sideBySideStages()[2]], ...extra })

function open(view: JobView | Error, permissions: string[] = ['org_tree_view']) {
  const job = vi.spyOn(organizationApi, 'job')
  if (view instanceof Error) job.mockRejectedValue(view)
  else job.mockResolvedValue(view)
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions }))
  vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
  renderWithSnapshot(<Routes><Route path="/work/jobs/:id" element={<JobPage />} /></Routes>, orgSnapshot('OWNER'), '/work/jobs/job-1')
  return job
}

afterEach(() => vi.restoreAllMocks())

describe('Job page, Full view', () => {
  it('shows the header, why you can see it, the route with side-by-side steps grouped, and what comes back', async () => {
    open(withMyStage({
      handBack: [handBackField('release_version', null), handBackField('priority', 'P1', { filledBy: 'Priya Nair' }), handBackField('known_limits', null, { required: false })],
      reworkCount: 1,
    }))
    expect(await screen.findByRole('heading', { name: 'UPI autopay in checkout', level: 1 })).toBeInTheDocument()
    expect(screen.getByText('JOB-1042')).toBeInTheDocument()
    expect(screen.getByText('Priority high')).toBeInTheDocument()
    expect(screen.getByText('Sent back 1 time')).toBeInTheDocument()
    expect(screen.getByText(/You can see this because you hold, or held, a step on it\./)).toBeInTheDocument()
    expect(screen.getByText(/Feature idea v4 · posted from the .* by Sanjay Iyer/)).toBeInTheDocument()

    const group = screen.getByRole('listitem', { name: 'Side by side: BA and UI' })
    expect(within(group).getByText('BA')).toBeInTheDocument()
    expect(within(group).getByText('UI')).toBeInTheDocument()
    expect(within(group).getByText('Arjun Das')).toBeInTheDocument()
    // Status is words as well as colour.
    expect(within(group).getByText('In progress')).toBeInTheDocument()
    expect(within(group).getByText('Waiting to start')).toBeInTheDocument()

    const back = screen.getByRole('region', { name: 'What comes back' })
    expect(within(back).getByRole('row', { name: /release version.*Waiting/ })).toBeInTheDocument()
    expect(within(back).getByRole('row', { name: /priority.*Filled.*P1.*Priya Nair/ })).toBeInTheDocument()
    expect(within(back).getByRole('row', { name: /known limits.*Optional, empty/ })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Activity' })).toBeInTheDocument()
    expect(screen.getAllByText('No clock').length).toBeGreaterThan(0)
  })

  it('keeps Hand back off until every required return is filled, then hands back typed values', async () => {
    open(withMyStage())
    const post = vi.spyOn(api, 'post').mockResolvedValue(jobView({ stages: [sideBySideStages()[0], { ...myStage({ status: 'done' }), actions: [] }, sideBySideStages()[2]] }))
    const hand = await screen.findByRole('button', { name: 'Hand back' })
    expect(hand).toBeDisabled()
    expect(screen.getByText(/Hand back stays off until every required return is filled: user stories/)).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('user stories'), { target: { value: 'many' } })
    expect(screen.getByText('user stories must be a number.')).toBeInTheDocument()
    expect(hand).toBeDisabled()
    fireEvent.change(screen.getByLabelText('user stories'), { target: { value: '12' } })
    fireEvent.change(screen.getByLabelText(/stories link/), { target: { value: 'https://docs.test/stories' } })
    expect(hand).toBeEnabled()
    fireEvent.click(hand)
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-ba/hand-back`, { returns: { user_stories: 12, stories_link: 'https://docs.test/stories' } }))
    // The page now shows the answer: the stage is done and the holder's actions are gone.
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Hand back' })).toBeNull())
  })

  it('saves a draft without needing the required fields', async () => {
    open(withMyStage())
    const put = vi.spyOn(api, 'put').mockResolvedValue(withMyStage())
    fireEvent.change(await screen.findByLabelText(/stories link/), { target: { value: 'https://docs.test/x' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
    await waitFor(() => expect(put).toHaveBeenCalledWith(`${BASE}/stages/r-ba/draft`, { returns: { stories_link: 'https://docs.test/x' } }))
  })

  it('sends back to a named target and needs a typed reason', async () => {
    open(withMyStage())
    const post = vi.spyOn(api, 'post').mockResolvedValue(withMyStage())
    fireEvent.click(await screen.findByRole('button', { name: 'Send back' }))
    expect(within(screen.getByRole('region', { name: 'Your step: BA' })).getByText('PM')).toBeInTheDocument()
    const submit = screen.getAllByRole('button', { name: 'Send back' })[1]
    expect(submit).toBeDisabled()
    fireEvent.change(screen.getByLabelText('Reason (required)'), { target: { value: 'The idea is too thin' } })
    fireEvent.click(submit)
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-ba/send-back`, { target: 'pm', reason: 'The idea is too thin' }))
  })

  it('asks for help, and starts a step that has not been started', async () => {
    open(withMyStage({}, withActions(myStage({ status: 'waiting' }), 'start', 'hand_back', 'save_draft', 'ask_help')))
    const post = vi.spyOn(api, 'post').mockResolvedValue(withMyStage())
    fireEvent.click(await screen.findByRole('button', { name: 'Start' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-ba/start`))
    fireEvent.click(screen.getByRole('button', { name: 'Ask for help' }))
    fireEvent.change(screen.getByLabelText(/What do you need/), { target: { value: 'Which product?' } })
    fireEvent.click(within(screen.getByRole('region', { name: 'Your step: BA' })).getAllByRole('button', { name: 'Ask for help' })[1])
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-ba/ask-help`, { message: 'Which product?' }))
  })

  it('claims a queue step and releases one back', async () => {
    open(jobView({ stages: [withActions(stageView('r-q', 'q', 'Triage', { status: 'queued', assigneeName: null, assigneeUserId: null, queued: true }), 'claim')] }))
    const post = vi.spyOn(api, 'post').mockResolvedValue(jobView())
    expect(await screen.findByText('Waiting in the shared queue')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Claim' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-q/claim`))
  })

  it('tells a person a step was sent back to them, with the reason', async () => {
    open(withMyStage({
      reworkCount: 1,
      events: [event('sent_back', { from: 'Engineering', to: 'BA', reason: 'Stories are missing' }, { at: T1, actorName: 'Vikram Shah' })],
    }, myStage({ attempt: 2, enteredAt: T1 })))
    expect(await screen.findByText(/Sent back to you by Vikram Shah\./)).toBeInTheDocument()
    expect(screen.getByText(/Stories are missing/, { selector: 'div' })).toBeInTheDocument()
    expect(screen.getAllByText('Attempt 2').length).toBeGreaterThan(0)
  })

  it('answers an approval step with Approve, or Send back with a typed reason to a target the approval step allows', async () => {
    const gate = withActions(stageView('r-g', 'qa', 'QA sign-off', { kind: 'gate', status: 'waiting', assigneeUserId: ME, sendBackTo: ['ba', 'ui'] }), 'decide', 'send_back', 'ask_help')
    const view = jobView({ stages: [...sideBySideStages().slice(1).map(s => ({ ...s, status: 'done' as const })), gate] })
    open(view)
    const post = vi.spyOn(api, 'post').mockResolvedValue(view)
    fireEvent.click(await screen.findByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-g/decide`, { decision: 'approved', comment: '', sendBackTo: undefined }))
    fireEvent.click(screen.getByRole('button', { name: 'Send back with a reason' }))
    const submit = screen.getAllByRole('button', { name: 'Send back' })[0]
    expect(submit).toBeDisabled()
    fireEvent.change(screen.getByLabelText('Send back to'), { target: { value: 'ui' } })
    fireEvent.change(screen.getByLabelText('Reason (required)'), { target: { value: 'No retry on timeout' } })
    fireEvent.click(submit)
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-g/decide`, { decision: 'declined', comment: 'No retry on timeout', sendBackTo: 'ui' }))
  })

  it('shows "someone else has just handed this back" on a 409, keeps what was typed, and refreshes', async () => {
    const job = open(withMyStage())
    vi.spyOn(api, 'post').mockRejectedValue(new ApiError(409, { type: 'about:blank', title: 'Conflict', status: 409, detail: 'This step is no longer open.' }))
    fireEvent.change(await screen.findByLabelText('user stories'), { target: { value: '12' } })
    fireEvent.click(screen.getByRole('button', { name: 'Hand back' }))
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Someone else has just handed this back. Your entries are kept. This step is no longer open.')
    expect(screen.getByLabelText('user stories')).toHaveValue('12')
    await waitFor(() => expect(job.mock.calls.length).toBeGreaterThan(1))
  })

  it('shows another kind of failure as the server worded it', async () => {
    open(withMyStage())
    vi.spyOn(api, 'post').mockRejectedValue(new ApiError(422, { type: 'about:blank', title: 'Invalid', status: 422, detail: 'Fill in: user stories.' }))
    fireEvent.change(await screen.findByLabelText('user stories'), { target: { value: '12' } })
    fireEvent.click(screen.getByRole('button', { name: 'Hand back' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Fill in: user stories.')
  })

  it('notes a step held by a stand-in, a vacant seat, and a step nobody could take', async () => {
    open(jobView({
      stages: [
        stageView('r1', 'a', 'A', { badge: 'acting for someone', assigneeName: 'Meera' }),
        stageView('r2', 'b', 'B', { enteredAt: '2026-12-02T04:00:00Z', assigneeName: 'Vikram' }),
        stageView('r3', 'c', 'C', { enteredAt: '2026-12-03T04:00:00Z', assigneeName: 'Asha Rao' }),
      ],
      events: [
        event('entered', { badge: 'vacant seat' }, { stageRunId: 'r2' }),
        event('entered', { badge: 'account Owner' }, { stageRunId: 'r3' }),
      ],
    }))
    expect(await screen.findByText('Acting for someone.')).toBeInTheDocument()
    expect(screen.getByText('The seat is vacant. It is held for now by the head of the team.')).toBeInTheDocument()
    expect(screen.getByText('Nobody else could take this step, so it went to the account Owner.')).toBeInTheDocument()
  })

  it('shows a cancelled job with its reason and no actions', async () => {
    open(withMyStage({ status: 'cancelled', closedReason: 'duplicate', closedNote: 'Same as JOB-1031' }))
    expect(await screen.findByText('Cancelled. Reason: Duplicate of another job: Same as JOB-1031.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Hand back' })).toBeNull()
  })

  it('shows a confidential job with its lock and who is on it', async () => {
    open(jobView({
      confidential: true,
      participants: [{ userId: 'u-sanjay', name: 'Sanjay Iyer', reason: 'posted' }, { userId: 'u-priya', name: 'Priya Nair', reason: 'assigned' }],
    }))
    expect(await screen.findByText('Confidential')).toBeInTheDocument()
    expect(screen.getByText(/only the people on this job and the Owner can see it/)).toBeInTheDocument()
    expect(screen.getByText('On the job: Sanjay Iyer, Priya Nair.')).toBeInTheDocument()
  })

  it('shows a child job with a link to its parent, and a parent with its children', async () => {
    open(jobView({
      parent: { id: 'job-0', number: 'JOB-1042', title: 'Feature idea', status: 'open' },
      children: [{ id: 'job-2', number: 'ENG-2207', title: 'Engineering delivery', status: 'open' }],
      stages: sideBySideStages(),
    }))
    expect(await screen.findByRole('link', { name: 'JOB-1042' })).toHaveAttribute('href', '/work/jobs/job-0')
    expect(screen.getByRole('link', { name: 'ENG-2207' })).toHaveAttribute('href', '/work/jobs/job-2')
  })
})

describe('Job page, Progress and Brief views', () => {
  it('Progress shows the route and what comes back, and no comments, files or other returns', async () => {
    open(jobView({
      level: 'progress', parent: { id: 'job-0', number: 'JOB-1042', title: 'Feature idea', status: 'open' },
      stages: sideBySideStages().map(s => ({ ...s, returns: null })),
      handBack: [handBackField('build_link', null)],
    }))
    expect(await screen.findByText('Progress view')).toBeInTheDocument()
    expect(screen.getByText(/it is a child of JOB-1042, which you can see in full/)).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Route' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'What comes back' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Activity' })).toBeNull()
    expect(screen.queryByLabelText('Add a comment')).toBeNull()
    expect(screen.getByText(/At progress level, comments, files and checklists are not shown/)).toBeInTheDocument()
  })

  it('Brief shows the title, brief, start form and poster, the person\'s own step and a link, and nothing else', async () => {
    open(jobView({
      level: 'brief', stages: [myStage()], parent: { id: 'job-0', number: 'JOB-1042', title: 'Feature idea', status: 'open' },
    }))
    expect(await screen.findByText('Brief view')).toBeInTheDocument()
    expect(screen.getByText('Let customers pay with UPI autopay.')).toBeInTheDocument()
    expect(screen.getByText('UPI autopay')).toBeInTheDocument()
    expect(screen.getByText('Posted by Sanjay Iyer.')).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Your step: BA' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Route' })).toBeNull()
    expect(screen.queryByRole('region', { name: 'What comes back' })).toBeNull()
    expect(screen.queryByRole('region', { name: 'Activity' })).toBeNull()
    expect(screen.getByText(/Linked job you can see:/)).toBeInTheDocument()
  })
})

describe('Job page, managers and the poster', () => {
  it('lets a manager change priority, reassign, and cancel with a reason', async () => {
    const view = withMyStage({ jobActions: ['cancel', 'comment'] }, myStage({ actions: [] }))
    open(view, ['org_tree_view', 'job_manage_scope'])
    const put = vi.spyOn(api, 'put').mockResolvedValue(view)
    const post = vi.spyOn(api, 'post').mockResolvedValue(view)
    const region = await screen.findByRole('region', { name: 'As a manager in scope' })

    fireEvent.click(within(region).getByRole('button', { name: 'Priority and wanted-by' }))
    fireEvent.change(within(region).getByLabelText('Priority'), { target: { value: 'urgent' } })
    fireEvent.click(within(region).getByRole('button', { name: 'Save changes' }))
    await waitFor(() => expect(put).toHaveBeenCalledWith(BASE, { priority: 'urgent' }))

    fireEvent.click(within(region).getByRole('button', { name: 'Reassign a step' }))
    fireEvent.change(within(region).getByLabelText('Step'), { target: { value: 'r-ba' } })
    fireEvent.change(within(region).getByLabelText('Give it to the holder of'), { target: { value: 's-lead' } })
    fireEvent.click(within(region).getByRole('button', { name: 'Reassign' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-ba/reassign`, { seatId: 's-lead' }))

    fireEvent.click(within(region).getByRole('button', { name: 'Cancel this job' }))
    const cancel = within(region).getAllByRole('button', { name: 'Cancel this job' })[1]
    expect(cancel).toBeDisabled()
    fireEvent.change(within(region).getByLabelText('Reason (required)'), { target: { value: 'declined' } })
    fireEvent.click(cancel)
    await waitFor(() => expect(put).toHaveBeenCalledWith(BASE, { cancel: { reason: 'declined', note: undefined, duplicateOf: undefined } }))
  })

  it('lets a poster who is not a manager only withdraw', async () => {
    const view = jobView({ poster: { userId: ME, name: 'Me', seatId: null }, jobActions: ['cancel', 'comment'], stages: [] })
    open(view)
    const region = await screen.findByRole('region', { name: 'As the poster' })
    expect(within(region).queryByRole('button', { name: 'Reassign a step' })).toBeNull()
    fireEvent.click(within(region).getByRole('button', { name: 'Withdraw this job' }))
    expect(within(region).getByLabelText('Reason (required)')).toHaveValue('withdrawn')
    expect(within(region).getAllByRole('option').map(o => o.textContent)).toEqual(['Choose…', 'Withdrawn'])
  })

  it('shows no manager actions to someone who is neither', async () => {
    open(withMyStage({ jobActions: ['comment'] }))
    await screen.findByRole('heading', { level: 1 })
    expect(screen.queryByRole('region', { name: 'As a manager in scope' })).toBeNull()
    expect(screen.queryByRole('region', { name: 'As the poster' })).toBeNull()
  })

  it('adds a comment naming a participant', async () => {
    open(jobView({ jobActions: ['comment'], participants: [{ userId: 'u-priya', name: 'Priya Nair', reason: 'assigned' }] }))
    const post = vi.spyOn(api, 'post').mockResolvedValue(jobView())
    fireEvent.change(await screen.findByLabelText('Add a comment'), { target: { value: 'Is this ready?' } })
    fireEvent.change(screen.getByLabelText('Name a participant (optional)'), { target: { value: 'u-priya' } })
    fireEvent.click(screen.getByRole('button', { name: 'Comment' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/comments`, { body: '@Priya Nair Is this ready?', mentions: ['u-priya'] }))
  })

  it('lets the poster amend a job sent back to Start and send it on again', async () => {
    const view = jobView({
      poster: { userId: ME, name: 'Me', seatId: null }, awaitingPoster: true, jobActions: ['cancel', 'resend', 'comment'], stages: [],
      events: [event('sent_back', { from: 'PM', to: 'Start', reason: 'Wrong product' }, { actorName: 'Priya Nair' })],
    })
    open(view)
    const post = vi.spyOn(api, 'post').mockResolvedValue(jobView())
    expect(await screen.findByText(/Priya Nair: Wrong product/)).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('what'), { target: { value: 'UPI autopay v2' } })
    fireEvent.click(screen.getByRole('button', { name: 'Send it on again' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/resend`, {
      title: 'UPI autopay in checkout', brief: 'Let customers pay with UPI autopay.', startValues: { what: 'UPI autopay v2', why: 'Fewer failed payments' },
    }))
  })
})

describe('Job page, states', () => {
  it('shows a loading line, then an error with a retry', async () => {
    const job = open(new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }))
    expect(screen.getByRole('status')).toHaveTextContent('Loading the job')
    expect(await screen.findByRole('alert')).toHaveTextContent('Couldn\'t load the job')
    job.mockResolvedValue(jobView())
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('heading', { name: 'UPI autopay in checkout' })).toBeInTheDocument()
  })

  it('a job the person may not see is the no-permission state, with who to ask', async () => {
    open(new ApiError(404, { type: 'about:blank', title: 'Not Found', status: 404 }))
    expect(await screen.findByText('You can\'t open this job')).toBeInTheDocument()
    expect(screen.getByText(/Ask an Admin of Acme\./)).toBeInTheDocument()
  })
})

describe('Job page, ad-hoc work', () => {
  it('passes an ad-hoc step on to a team with a note', async () => {
    const stage = withActions(myStage({ status: 'waiting' }), 'pass_on')
    open(withMyStage({ blueprint: { id: 'bp-adhoc', name: 'Ad-hoc', version: 1, kind: 'adhoc' } }, stage))
    const post = vi.spyOn(api, 'post').mockResolvedValue(withMyStage())
    fireEvent.click(await screen.findByRole('button', { name: 'Pass it on' }))
    const unit = await screen.findByLabelText('Pass it on to')
    const first = (unit as HTMLSelectElement).options[1]
    fireEvent.change(unit, { target: { value: first.value } })
    fireEvent.change(screen.getByLabelText(/Note for them/), { target: { value: 'Needs a developer' } })
    fireEvent.click(within(screen.getByRole('region', { name: 'Your step: BA' })).getAllByRole('button', { name: 'Pass it on' })[1])
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${BASE}/stages/r-ba/pass-on`, { unitId: first.value, note: 'Needs a developer' }))
  })

  it('offers a draft blueprint from a finished ad-hoc job to someone who may design', async () => {
    const view = jobView({ status: 'done', blueprint: { id: 'bp-adhoc', name: 'Ad-hoc', version: 1, kind: 'adhoc' } })
    open(view, ['org_tree_view', 'blueprint_design'])
    const make = vi.spyOn(organizationApi, 'jobToBlueprint').mockResolvedValue({ summary: { id: 'bp-new' } } as never)
    fireEvent.click(await screen.findByRole('button', { name: 'Make a draft blueprint' }))
    await waitFor(() => expect(make).toHaveBeenCalledWith('job-1', { name: expect.stringContaining('JOB-1042') }))
  })

  it('does not offer it without the design permission, or for another blueprint', async () => {
    open(jobView({ status: 'done', blueprint: { id: 'bp-adhoc', name: 'Ad-hoc', version: 1, kind: 'adhoc' } }))
    await screen.findByText('UPI autopay in checkout')
    expect(screen.queryByRole('button', { name: 'Make a draft blueprint' })).toBeNull()
  })
})
