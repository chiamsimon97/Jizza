import { describe, expect, it } from 'vitest'
import { badgeText, byDue, groupWork, openCount, seatLine } from './work'
import { myWork, workGroup, workItem } from './jobFixtures'

describe('groupWork', () => {
  it('groups cards by account and sorts each group by due time, with steps that have no clock last', () => {
    const groups = groupWork(myWork([
      workGroup({
        assigned: [
          workItem({ runId: 'a', jobNumber: 'JOB-3', dueAt: null, enteredAt: '2026-11-29T04:00:00Z' }),
          workItem({ runId: 'b', jobNumber: 'JOB-2', dueAt: '2026-12-03T04:00:00Z' }),
          workItem({ runId: 'c', jobNumber: 'JOB-1', dueAt: '2026-12-01T04:00:00Z' }),
        ],
      }),
    ]))
    expect(groups).toHaveLength(1)
    expect(groups[0].cards.map(c => c.runId)).toEqual(['c', 'b', 'a'])
  })

  it('puts the account with the soonest step first, and drops an account with nothing in it', () => {
    const groups = groupWork(myWork([
      workGroup({ workspaceId: 'ws-1', account: 'Joshi family', assigned: [workItem({ runId: 'f', dueAt: '2026-12-05T04:00:00Z' })] }),
      workGroup({ workspaceId: 'ws-2', account: 'Acme Soft', assigned: [workItem({ runId: 'a', dueAt: '2026-12-01T04:00:00Z' })] }),
      workGroup({ workspaceId: 'ws-3', account: 'Empty Co' }),
    ]))
    expect(groups.map(g => g.account)).toEqual(['Acme Soft', 'Joshi family'])
  })

  it('marks cards waiting in a queue as claimable, and sorts them in with the rest', () => {
    const [g] = groupWork(myWork([
      workGroup({
        assigned: [workItem({ runId: 'mine', dueAt: '2026-12-02T04:00:00Z' })],
        claimable: [workItem({ runId: 'queue', status: 'queued', queued: true, dueAt: '2026-12-01T04:00:00Z' })],
      }),
    ]))
    expect(g.cards.map(c => [c.runId, c.claimable])).toEqual([['queue', true], ['mine', false]])
  })

  it('tells two accounts with the same name apart, and groups by account id, not by name', () => {
    const groups = groupWork(myWork([
      workGroup({ workspaceId: 'aaaa-1', account: 'Acme Soft', assigned: [workItem({ runId: '1', dueAt: '2026-12-01T04:00:00Z' })] }),
      workGroup({ workspaceId: 'bbbb-2', account: 'Acme Soft', assigned: [workItem({ runId: '2', dueAt: '2026-12-02T04:00:00Z' })] }),
    ]))
    expect(groups.map(g => g.label)).toEqual(['Acme Soft (aaaa)', 'Acme Soft (bbbb)'])
    expect(new Set(groups.map(g => g.workspaceId)).size).toBe(2)
  })

  it('is empty before anything has loaded', () => {
    expect(groupWork(undefined)).toEqual([])
  })

  it('puts an approval step before a step when both are due at the same moment', () => {
    const items = [workItem({ runId: 'stage' }), workItem({ runId: 'gate', gate: true })].sort(byDue)
    expect(items.map(i => i.runId)).toEqual(['gate', 'stage'])
  })
})

describe('the badge', () => {
  it('counts the steps assigned to the person, not those only waiting in a queue', () => {
    const work = myWork([workGroup({ assigned: [workItem(), workItem({ runId: 'r2' })], claimable: [workItem({ runId: 'q', queued: true })] })])
    expect(openCount(work)).toBe(2)
    expect(openCount(undefined)).toBe(0)
  })
  it('is capped at 99+', () => {
    expect(badgeText(7)).toBe('7')
    expect(badgeText(100)).toBe('99+')
  })
  it('names the role, or says there is none', () => {
    expect(seatLine({ seatTitle: 'Business Analyst' })).toBe('Your role: Business Analyst')
    expect(seatLine({ seatTitle: null })).toBe('You have no role here yet')
  })
})
