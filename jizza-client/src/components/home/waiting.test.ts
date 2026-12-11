import { describe, expect, it } from 'vitest'
import type { NotificationDto } from '@/types'
import type { MyWork } from '@/organization/jobTypes'
import { waitingFromNotifications, waitingFromWork } from './waiting'

const n = (extra: Partial<NotificationDto>): NotificationDto => ({
  id: 'x', kind: 'PERMISSION_REQUEST', status: 'UNREAD', createdAt: '2026-12-10T10:00:00Z', ...extra,
} as NotificationDto)

describe('what is waiting for the person', () => {
  it('takes open approvals, questions and hand-offs, and leaves out answered, archived and snoozed ones', () => {
    const now = Date.parse('2026-12-10T12:00:00Z')
    const items = waitingFromNotifications([
      n({ id: 'a', sourceAgentName: 'Kai', body: 'Kai needs approval', context: { reason: 'Moves money' } }),
      n({ id: 'q', kind: 'INSTRUCTION_REQUIRED', body: 'Which date?' }),
      n({ id: 'h', kind: 'INFO', body: 'Prepared for you', context: { handOff: true } }),
      n({ id: 'i', kind: 'INFO', body: 'Just an update' }),
      n({ id: 'd', status: 'APPROVED' as NotificationDto['status'] }),
      n({ id: 'z', archivedAt: '2026-12-10T11:00:00Z' }),
      n({ id: 's', snoozedUntil: '2026-12-11T00:00:00Z' }),
    ], now)
    expect(items.map(i => [i.id, i.kind])).toEqual([['n:a', 'approval'], ['n:q', 'question'], ['n:h', 'handoff']])
    expect(items[0]).toMatchObject({ who: 'Kai', why: 'Moves money', to: '/notifications' })
  })

  it('puts urgent ones first', () => {
    const items = waitingFromNotifications([
      n({ id: 'old', createdAt: '2026-12-09T10:00:00Z', priority: 'URGENT' }),
      n({ id: 'new', createdAt: '2026-12-10T10:00:00Z' }),
    ], Date.now())
    expect(items.map(i => i.id)).toEqual(['n:old', 'n:new'])
  })

  it('adds the Job stages assigned to the person', () => {
    const work = { open: 1, groups: [{ workspaceId: 'w', account: 'Acme Soft', initial: 'A', seatTitle: null, claimable: [], assigned: [
      { workspaceId: 'w', runId: 'r1', jobId: 'j1', jobNumber: 'JOB-7', jobTitle: 'Saved carts', priority: 'normal', stage: 'Review',
        status: 'active', gate: true, enteredAt: '2026-12-10T09:00:00Z', dueAt: null, queued: false, badge: null },
    ] }] } as unknown as MyWork
    expect(waitingFromWork(work)).toEqual([expect.objectContaining({
      kind: 'stage', title: 'Saved carts', who: 'Acme Soft', why: 'Review: a decision for you', to: '/tasks/my-work',
    })])
    // Inside the organization, each step opens its own job page.
    expect(waitingFromWork(work, true)[0].to).toBe('/work/jobs/j1')
  })
})
