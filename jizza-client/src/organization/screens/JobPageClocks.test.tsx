import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { screen, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, acmeTree, orgSnapshot } from '@/organization/model/fixtures'
import { T1, jobView, stageView } from '@/organization/model/jobFixtures'
import type { JobView, StageView } from '@/organization/jobTypes'
import type { OrgSettings } from '@/organization/types'
import { JobPage } from './JobPage'

const settings: OrgSettings = {
  workspaceId: 'ws', enabledAt: T1, jobPrefix: 'JOB', agentsMayRead: false, agentsMayRemember: false,
  calendar: { tz: 'Asia/Kolkata', days: [1, 2, 3, 4, 5], start: '09:30', end: '18:30' },
  escalation: { queueUnclaimedPct: 25, reminderPct: 50, pastDuePct: 100, upPct: 150 },
}

const DUE = '2026-12-01T12:00:00Z'
const hoursAfterEntry = (h: number) => new Date(Date.parse(T1) + h * 3_600_000)

function open(view: JobView) {
  vi.spyOn(organizationApi, 'job').mockResolvedValue(view)
  vi.spyOn(organizationApi, 'settings').mockResolvedValue(settings)
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: ['org_tree_view'] }))
  vi.spyOn(organizationApi, 'tree').mockResolvedValue(acmeTree())
  renderWithSnapshot(<Routes><Route path="/work/jobs/:id" element={<JobPage />} /></Routes>, orgSnapshot('OWNER'), '/work/jobs/job-1')
}

const stage = (extra: Partial<StageView> = {}) => stageView('r-ba', 'ba', 'BA', { status: 'active', enteredAt: T1, startedAt: T1, dueAt: DUE, ...extra })
const route = () => screen.findByRole('region', { name: 'Route' })

beforeEach(() => vi.useFakeTimers({ toFake: ['Date'] }))
afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks() })

describe('Job page clocks', () => {
  it('says on track before the account’s reminder point, with the due time', async () => {
    vi.setSystemTime(hoursAfterEntry(1))
    open(jobView({ stages: [stage()] }))
    const card = within(await route()).getByRole('listitem', { name: 'BA' })
    expect(await within(card).findByText('On track')).toBeInTheDocument()
    expect(card).toHaveTextContent(/· due /)
  })

  it('says due soon from the reminder point the settings give (50%, not the default 75%)', async () => {
    vi.setSystemTime(hoursAfterEntry(5))
    open(jobView({ stages: [stage()] }))
    const card = within(await route()).getByRole('listitem', { name: 'BA' })
    expect(await within(card).findByText('Due soon')).toBeInTheDocument()
  })

  it('says past due after the due time, in words and an icon, and shows it in the header too', async () => {
    vi.setSystemTime(hoursAfterEntry(9))
    open(jobView({ stages: [stage()] }))
    const card = within(await route()).getByRole('listitem', { name: 'BA' })
    expect(await within(card).findByText('Past due')).toBeInTheDocument()
    expect(card).toHaveTextContent(/was due/)
    expect((await screen.findAllByText('Past due')).length).toBe(2)
  })

  it('says No clock for an open stage with no due time', async () => {
    vi.setSystemTime(hoursAfterEntry(1))
    open(jobView({ stages: [stage({ dueAt: null })] }))
    const card = within(await route()).getByRole('listitem', { name: 'BA' })
    expect(within(card).getByText('No clock')).toBeInTheDocument()
  })

  it('gives a finished stage no state, only when it was due', async () => {
    vi.setSystemTime(hoursAfterEntry(9))
    open(jobView({ stages: [stage({ status: 'done', doneAt: DUE })] }))
    const card = within(await route()).getByRole('listitem', { name: 'BA' })
    expect(card).toHaveTextContent(/Was due/)
    expect(within(card).queryByText('Past due')).toBeNull()
    expect(within(card).queryByText('No clock')).toBeNull()
  })
})

describe('Job page: badges, child jobs, hand-over notes, estimate', () => {
  beforeEach(() => vi.setSystemTime(hoursAfterEntry(1)))

  it('shows “acting for” and “vacant seat” badges on the stages that carry them', async () => {
    open(jobView({ stages: [
      stage({ badge: 'acting for Ravi Kumar' }),
      stageView('r-ui', 'ui', 'UI', { status: 'waiting', enteredAt: T1, badge: 'vacant seat for Kavya' }),
    ] }))
    const r = await route()
    expect(within(r).getByText('Acting for Ravi Kumar')).toBeInTheDocument()
    expect(within(r).getByText('Vacant seat for Kavya')).toBeInTheDocument()
    expect(within(r).getByText('Acting for Ravi Kumar.')).toBeInTheDocument()
    expect(within(r).getByText(/The seat is vacant, planned for Kavya\./)).toBeInTheDocument()
  })

  it('shows a (left) holder’s name as the server writes it', async () => {
    open(jobView({ stages: [stage({ assigneeName: 'Meera Joshi (left)', status: 'done', doneAt: DUE })] }))
    expect(within(await route()).getByText(/Meera Joshi \(left\)/)).toBeInTheDocument()
  })

  it('shows the hand-over note on a stage that moved with its seat', async () => {
    open(jobView({ stages: [stage({ handoverNote: 'Draft is half done; ask Priya for the figures.' })] }))
    expect(within(await route()).getByText(/Hand-over note:/).parentElement).toHaveTextContent('Draft is half done; ask Priya for the figures.')
  })

  it('shows a child job’s progress on its parent stage, with a link and how often it was sent back', async () => {
    open(jobView({ stages: [stage({
      label: 'Engineering', child: { id: 'job-2', number: 'ENG-7', title: 'Build UPI autopay', status: 'open' }, childRework: 2,
    })] }))
    const child = await screen.findByLabelText('Child job of Engineering')
    expect(within(child).getByRole('link', { name: 'ENG-7' })).toHaveAttribute('href', '/work/jobs/job-2')
    expect(child).toHaveTextContent('In progress')
    expect(child).toHaveTextContent('Sent back 2 times')
  })

  it('shows a child’s progress instead of actions on a stage the person holds', async () => {
    open(jobView({ stages: [stage({
      assigneeUserId: 'user-1', actions: ['open_child'], child: { id: 'job-2', number: 'ENG-7', title: 'Build UPI autopay', status: 'done' }, childRework: 0,
    })] }))
    const mine = await screen.findByRole('region', { name: 'Your stage: BA' })
    expect(mine).toHaveTextContent('done by a child job')
    expect(within(mine).queryByRole('button')).toBeNull()
    expect(mine).toHaveTextContent('Done')
  })

  it('says likely late only when the server gives a lateness, and still shows the estimate when it does not', async () => {
    open(jobView({ stages: [stage()], estimate: { workingDays: 4, likelyDoneAt: '2026-12-20T10:00:00Z', lateByWorkingDays: 1.5, path: ['BA', 'UI'] } }))
    expect(await screen.findByText('Likely late by 1.5 working days.')).toBeInTheDocument()
  })

  it('shows no lateness when lateByWorkingDays is null', async () => {
    open(jobView({ stages: [stage()], estimate: { workingDays: 2, likelyDoneAt: '2026-12-03T10:00:00Z', lateByWorkingDays: null, path: ['BA', 'UI'] } }))
    expect(await screen.findByText(/About 2 working days left along the longest path: BA, UI/)).toBeInTheDocument()
    expect(screen.queryByText(/Likely late/)).toBeNull()
  })

  it('says nothing of an estimate when the job has none', async () => {
    open(jobView({ stages: [stage()], estimate: null }))
    await route()
    expect(screen.queryByText(/Likely late/)).toBeNull()
    expect(screen.queryByText(/along the longest path/)).toBeNull()
  })
})
