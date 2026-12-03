import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { agentsApi } from '@/api/agents'
import { meApi } from '@/api/me'
import { organizationApi } from '@/api/organization'
import { orgWorkApi } from '@/api/orgWork'
import { proceduresApi } from '@/api/procedures'
import { tasksApi } from '@/api/tasks'
import { Sidebar } from '@/components/layout/Sidebar'
import { ApiError, api } from '@/lib/api'
import { TasksPage } from '@/pages/TasksPage'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { T1, event, jf, jobView, myWork, stageView, withActions, workGroup, workItem } from '@/organization/model/jobFixtures'
import type { JobView } from '@/organization/jobTypes'

const ME = 'user-1'
const PREFIX = '/api/me/org-work/ws-acme'

const acme = (extra = {}) => workGroup({
  workspaceId: 'ws-acme', account: 'Acme Soft', initial: 'A', seatTitle: 'Business Analyst',
  assigned: [
    workItem({ runId: 'r-late', jobNumber: 'JOB-1050', jobTitle: 'Later job', dueAt: '2026-12-09T04:00:00Z' }),
    workItem({ runId: 'r-soon', jobNumber: 'JOB-1042', jobTitle: 'UPI autopay in checkout', stage: 'BA', dueAt: '2026-12-01T04:00:00Z' }),
  ],
  ...extra,
})
const family = workGroup({
  workspaceId: 'ws-family', account: 'Joshi family', initial: 'J', seatTitle: 'Parent',
  assigned: [workItem({ workspaceId: 'ws-family', runId: 'r-bill', jobNumber: 'FAM-18', jobTitle: 'Pay electricity bill', stage: 'Pay', jobId: 'job-fam' })],
})

function mocks(work: ReturnType<typeof myWork> | Error, enabled = true) {
  vi.spyOn(orgWorkApi, 'status').mockResolvedValue({ enabled })
  const list = vi.spyOn(orgWorkApi, 'list')
  if (work instanceof Error) list.mockRejectedValue(work)
  else list.mockResolvedValue(work)
  vi.spyOn(tasksApi, 'list').mockResolvedValue([])
  vi.spyOn(proceduresApi, 'list').mockResolvedValue([])
  vi.spyOn(agentsApi, 'list').mockResolvedValue([])
  return list
}

function open(route = '/tasks/my-work') {
  renderWithSnapshot(<Routes><Route path="/tasks/:tab?" element={<TasksPage />} /></Routes>, makeSnapshot('PERSONAL'), route)
}

const myStage = (extra = {}) => withActions(
  stageView('r-soon', 'ba', 'BA', {
    status: 'active', enteredAt: T1, startedAt: T1, assigneeUserId: ME, assigneeName: 'Me',
    returnFields: [jf('user_stories', 'NUMBER')], sendBackTo: ['pm'], ...extra,
  }),
  'hand_back', 'save_draft', 'send_back', 'ask_help',
)
const panelJob = (extra: Partial<JobView> = {}): JobView => jobView({
  stages: [stageView('r-pm', 'pm', 'PM', { status: 'done' }), myStage()], ...extra,
})

afterEach(() => vi.restoreAllMocks())

describe('My work as a tab of Tasks', () => {
  it('is not there when the person belongs to no organization with Blueprints on', async () => {
    const list = mocks(myWork([]), false)
    open('/tasks')
    expect(await screen.findByText('No tasks yet')).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Tasks' })).toBeNull()
    expect(list).not.toHaveBeenCalled()
  })

  it('opens first, with the count on its tab, when steps are waiting', async () => {
    mocks(myWork([acme(), family]))
    open('/tasks')
    expect(await screen.findByRole('heading', { name: 'My work' })).toBeInTheDocument()
    const nav = screen.getByRole('navigation', { name: 'Tasks' })
    expect(within(nav).getByLabelText('3 open steps')).toHaveTextContent('3')
    expect(within(nav).getByRole('link', { name: /My work/ })).toHaveAttribute('aria-current', 'page')
    expect(screen.queryByText('No tasks yet')).toBeNull()
  })

  it('opens on Agent tasks when nothing is waiting, and the agent tab is always one click away', async () => {
    mocks(myWork([]))
    open('/tasks')
    expect(await screen.findByText('No tasks yet')).toBeInTheDocument()
    await screen.findByRole('navigation', { name: 'Tasks' })
    fireEvent.click(screen.getByRole('link', { name: /My work/ }))
    expect(await screen.findByText('Nothing is waiting for you')).toBeInTheDocument()
    expect(screen.getByText('New steps assigned to you show up here.')).toBeInTheDocument()
  })

  it('groups cards by account, with its initial, name and the person\'s seat, soonest due first, job numbers beside the account', async () => {
    mocks(myWork([family, acme()]))
    open()
    const section = await screen.findByRole('region', { name: 'Acme Soft: 2 open' })
    expect(within(section).getByText('A')).toBeInTheDocument()
    expect(within(section).getByText('Your seat: Business Analyst')).toBeInTheDocument()
    const cards = within(section).getAllByRole('listitem')
    expect(cards.map(c => c.getAttribute('aria-label'))).toEqual(['JOB-1042 BA', 'JOB-1050 BA'])
    expect(within(cards[0]).getByText('· Acme Soft')).toBeInTheDocument()
    const fam = screen.getByRole('region', { name: 'Joshi family: 1 open' })
    expect(within(fam).getByText('Your seat: Parent')).toBeInTheDocument()
    expect(within(fam).getByText('· Joshi family')).toBeInTheDocument()
  })

  it('shows an error with a retry', async () => {
    const list = mocks(new ApiError(500, { type: 'about:blank', title: 'Oops', status: 500 }))
    open()
    expect(await screen.findByText('Couldn\'t load My work')).toBeInTheDocument()
    list.mockResolvedValue(myWork([acme()]))
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('region', { name: 'Acme Soft: 2 open' })).toBeInTheDocument()
  })
})

describe('My work: doing the work without leaving the Individual account', () => {
  it('starts a step and claims one from a queue through /api/me/org-work only', async () => {
    mocks(myWork([acme({ claimable: [workItem({ runId: 'r-q', jobNumber: 'JOB-1060', jobTitle: 'Queue job', status: 'queued', queued: true, dueAt: '2026-12-02T04:00:00Z' })] })]))
    const post = vi.spyOn(api, 'post').mockResolvedValue(jobView())
    const access = vi.spyOn(organizationApi, 'access')
    const orgStatus = vi.spyOn(organizationApi, 'status')
    open()
    const card = await screen.findByRole('listitem', { name: 'JOB-1042 BA' })
    fireEvent.click(within(card).getByRole('button', { name: 'Start' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${PREFIX}/stages/r-soon/start`))
    const queued = screen.getByRole('listitem', { name: 'JOB-1060 BA' })
    expect(within(queued).getByText('In the shared queue')).toBeInTheDocument()
    fireEvent.click(within(queued).getByRole('button', { name: 'Claim' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${PREFIX}/stages/r-q/claim`))
    expect(access).not.toHaveBeenCalled()
    expect(orgStatus).not.toHaveBeenCalled()
    for (const [path] of post.mock.calls) expect(path).toMatch(/^\/api\/me\/org-work\//)
  })

  it('opens the job in a side panel and hands back with the returns form', async () => {
    mocks(myWork([acme()]))
    const job = vi.spyOn(orgWorkApi, 'job').mockResolvedValue(panelJob())
    const post = vi.spyOn(api, 'post').mockResolvedValue(panelJob({ stages: [stageView('r-pm', 'pm', 'PM', { status: 'done' })] }))
    open()
    const card = await screen.findByRole('listitem', { name: 'JOB-1042 BA' })
    fireEvent.click(within(card).getByRole('button', { name: 'Hand back' }))
    const panel = await screen.findByRole('dialog', { name: 'JOB-1042 · Acme Soft' })
    expect(job).toHaveBeenCalledWith('ws-acme', 'job-1')
    expect(await within(panel).findByText('Let customers pay with UPI autopay.')).toBeInTheDocument()
    const hand = within(panel).getByRole('button', { name: 'Hand back' })
    expect(hand).toBeDisabled()
    fireEvent.change(within(panel).getByLabelText('user stories'), { target: { value: '12' } })
    fireEvent.click(hand)
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${PREFIX}/stages/r-soon/hand-back`, { returns: { user_stories: 12 } }))
    expect(await within(panel).findByText(/Nothing is left for you to do on this job/)).toBeInTheDocument()
    expect(within(panel).getByRole('button', { name: /Open in Acme Soft/ })).toBeInTheDocument()
  })

  it('sends back from the panel with a reason, and tells the person why a step was sent back to them', async () => {
    mocks(myWork([acme()]))
    vi.spyOn(orgWorkApi, 'job').mockResolvedValue(panelJob({
      stages: [stageView('r-pm', 'pm', 'PM', { status: 'done' }), myStage({ attempt: 2, enteredAt: T1 })],
      events: [event('sent_back', { from: 'Engineering', to: 'BA', reason: 'Stories are missing' }, { at: T1, actorName: 'Vikram Shah' })],
    }))
    const post = vi.spyOn(api, 'post').mockResolvedValue(panelJob())
    open()
    fireEvent.click(within(await screen.findByRole('listitem', { name: 'JOB-1042 BA' })).getByRole('button', { name: 'More' }))
    const panel = await screen.findByRole('dialog')
    expect(await within(panel).findByText(/Sent back to you by Vikram Shah\./)).toBeInTheDocument()
    fireEvent.click(within(panel).getByRole('button', { name: 'Send back' }))
    const submit = within(panel).getAllByRole('button', { name: 'Send back' })[1]
    expect(submit).toBeDisabled()
    fireEvent.change(within(panel).getByLabelText('Reason (required)'), { target: { value: 'Not ready' } })
    fireEvent.click(submit)
    await waitFor(() => expect(post).toHaveBeenCalledWith(`${PREFIX}/stages/r-soon/send-back`, { target: 'pm', reason: 'Not ready' }))
  })

  it('answers an approval step card with Approve, or Send back with a typed reason from the panel', async () => {
    mocks(myWork([{ ...family, assigned: [{ ...family.assigned[0], gate: true }] }]))
    const gate = withActions(stageView('r-bill', 'budget', 'Budget', { kind: 'gate', status: 'waiting', assigneeUserId: ME, sendBackTo: ['start'] }), 'decide', 'send_back', 'ask_help')
    vi.spyOn(orgWorkApi, 'job').mockResolvedValue(jobView({ stages: [gate] }))
    const post = vi.spyOn(api, 'post').mockResolvedValue(jobView())
    open()
    const card = await screen.findByRole('listitem', { name: 'FAM-18 Pay' })
    fireEvent.click(within(card).getByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(post).toHaveBeenCalledWith('/api/me/org-work/ws-family/stages/r-bill/decide', { decision: 'approved', comment: '', sendBackTo: undefined }))
    fireEvent.click(within(card).getByRole('button', { name: 'Send back' }))
    const panel = await screen.findByRole('dialog')
    fireEvent.click(await within(panel).findByRole('button', { name: 'Send back with a reason' }))
    const submit = within(panel).getAllByRole('button', { name: 'Send back' })[0]
    expect(submit).toBeDisabled()
    fireEvent.change(within(panel).getByLabelText('Reason (required)'), { target: { value: 'Over budget' } })
    fireEvent.click(submit)
    await waitFor(() => expect(post).toHaveBeenCalledWith('/api/me/org-work/ws-family/stages/r-bill/decide', { decision: 'declined', comment: 'Over budget', sendBackTo: 'start' }))
    // A household has no shared-account screens to switch to.
    expect(within(panel).queryByRole('button', { name: /Open in/ })).toBeNull()
  })

  it('shows "someone else has just handed this back" on a 409 and refreshes the list', async () => {
    const list = mocks(myWork([acme()]))
    vi.spyOn(api, 'post').mockRejectedValue(new ApiError(409, { type: 'about:blank', title: 'Conflict', status: 409, detail: 'This step is no longer open.' }))
    open()
    const card = await screen.findByRole('listitem', { name: 'JOB-1042 BA' })
    fireEvent.click(within(card).getByRole('button', { name: 'Start' }))
    expect(await within(card).findByRole('alert')).toHaveTextContent('Someone else has just handed this back. Your entries are kept. This step is no longer open.')
    await waitFor(() => expect(list.mock.calls.length).toBeGreaterThan(1))
  })

  it('"Open in Acme Soft" switches to that account', async () => {
    mocks(myWork([acme()]))
    vi.spyOn(orgWorkApi, 'job').mockResolvedValue(panelJob())
    const switchTo = vi.spyOn(meApi, 'switchWorkspace').mockReturnValue(new Promise(() => {}))
    open()
    fireEvent.click(within(await screen.findByRole('listitem', { name: 'JOB-1042 BA' })).getByRole('button', { name: 'Hand back' }))
    fireEvent.click(await screen.findByRole('button', { name: /Open in Acme Soft/ }))
    await waitFor(() => expect(switchTo).toHaveBeenCalledWith('ws-acme'))
  })

  it('offers out of office on an organization account, which opens the org chart there for the leave preview', async () => {
    mocks(myWork([acme(), family]))
    const switchTo = vi.spyOn(meApi, 'switchWorkspace').mockReturnValue(new Promise(() => {}))
    open()
    const heading = await screen.findByRole('region', { name: /Acme Soft: 2 open/ })
    fireEvent.click(within(heading).getByRole('button', { name: 'Set my out of office in Acme Soft' }))
    await waitFor(() => expect(switchTo).toHaveBeenCalledWith('ws-acme'))
    expect(screen.queryByRole('button', { name: /Set my out of office in Joshi family/ })).toBeNull()
  })

  it('tells two accounts with the same name apart', async () => {
    mocks(myWork([
      acme({ workspaceId: 'aaaa-1' }),
      workGroup({ workspaceId: 'bbbb-2', account: 'Acme Soft', initial: 'A', seatTitle: 'Analyst', assigned: [workItem({ workspaceId: 'bbbb-2', runId: 'x', jobNumber: 'JOB-1042', dueAt: '2026-12-10T04:00:00Z' })] }),
    ]))
    open()
    expect(await screen.findByRole('region', { name: 'Acme Soft (aaaa): 2 open' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Acme Soft (bbbb): 1 open' })).toBeInTheDocument()
  })
})

describe('The badge on Routines', () => {
  it('shows the count of open steps on the Routines entry (which holds Tasks) of the Individual menu', async () => {
    mocks(myWork([acme(), family]))
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, makeSnapshot('PERSONAL'))
    const badge = await screen.findByLabelText('3 open steps in My work')
    expect(badge).toHaveTextContent('3')
    expect(screen.getByRole('link', { name: /Routines/ })).toContainElement(badge)
  })

  it('shows no badge when nothing is open, or when the person has no organization with Blueprints on', async () => {
    mocks(myWork([]))
    const { unmount } = renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, makeSnapshot('PERSONAL'))
    await waitFor(() => expect(orgWorkApi.list).toHaveBeenCalled())
    expect(screen.queryByLabelText(/open steps in My work/)).toBeNull()
    unmount()
    vi.restoreAllMocks()
    const list = mocks(myWork([acme()]), false)
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, makeSnapshot('PERSONAL'))
    await waitFor(() => expect(orgWorkApi.status).toHaveBeenCalled())
    expect(list).not.toHaveBeenCalled()
    expect(screen.queryByLabelText(/open steps in My work/)).toBeNull()
  })
})
