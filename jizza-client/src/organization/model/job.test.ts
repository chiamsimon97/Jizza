import { describe, expect, it } from 'vitest'
import {
  closedText, eventText, holderText, levelHelp, routeItems, routeSteps, sectionsFor, sendBackTargets, sentBackNote, sentBackToStart,
  stageNote, takenText, whyYouCanSee,
} from './job'
import { T0, T1, T2, event, jobView, sideBySideStages, stageView } from './jobFixtures'

describe('routeItems: side-by-side grouping', () => {
  it('groups steps opened in the same moment, and leaves a lone step alone', () => {
    const items = routeItems(sideBySideStages())
    expect(items.map(i => i.kind)).toEqual(['step', 'group'])
    const group = items[1]
    expect(group.kind === 'group' && group.steps.map(s => s.label)).toEqual(['BA', 'UI'])
  })

  it('does not group steps that were opened one after the other', () => {
    const items = routeItems([
      stageView('a', 'a', 'A', { status: 'done', enteredAt: T0, doneAt: T1 }),
      stageView('b', 'b', 'B', { status: 'active', enteredAt: T1 }),
    ])
    expect(items.map(i => i.kind)).toEqual(['step', 'step'])
  })

  it('does not count an approval step that settled in the moment it opened as side by side with the step after it', () => {
    const items = routeItems([
      stageView('g', 'g', 'Review approval step', { kind: 'gate', status: 'done', enteredAt: T1, doneAt: T1 }),
      stageView('n', 'n', 'Next', { status: 'waiting', enteredAt: T1 }),
    ])
    expect(items.map(i => i.kind)).toEqual(['step', 'step'])
  })

  it('leaves skipped steps out of a group', () => {
    const items = routeItems([
      stageView('a', 'a', 'Backend', { enteredAt: T1, status: 'active' }),
      stageView('b', 'b', 'Frontend', { enteredAt: T1, status: 'skipped' }),
    ])
    expect(items.map(i => i.kind)).toEqual(['step', 'step'])
  })

  it('groups three paths, and keeps each step once with its attempts after a send back', () => {
    const stages = [
      stageView('a1', 'a', 'A', { enteredAt: T0, status: 'sent_back' }),
      stageView('b1', 'b', 'B', { enteredAt: T0, status: 'done', doneAt: T1 }),
      stageView('c1', 'c', 'C', { enteredAt: T0, status: 'done', doneAt: T1 }),
      stageView('a2', 'a', 'A', { enteredAt: T2, attempt: 2, status: 'active' }),
    ]
    const steps = routeSteps(stages)
    expect(steps.map(s => [s.label, s.attempts.length, s.current.attempt])).toEqual([['A', 2, 2], ['B', 1, 1], ['C', 1, 1]])
    const items = routeItems(stages)
    expect(items).toHaveLength(1)
    expect(items[0].kind === 'group' && items[0].steps.map(s => s.label)).toEqual(['A', 'B', 'C'])
  })

  it('is empty for a job with no step yet', () => {
    expect(routeItems([])).toEqual([])
  })
})

describe('view levels', () => {
  it('Full shows everything, Progress the route without comments, files or returns, Brief only the brief', () => {
    expect(sectionsFor('full')).toMatchObject({ route: true, whatComesBack: true, activity: true, comments: true, files: true, returns: true })
    expect(sectionsFor('progress')).toMatchObject({ route: true, whatComesBack: true, activity: false, comments: false, files: false, returns: false })
    expect(sectionsFor('brief')).toMatchObject({ route: false, whatComesBack: false, activity: false, comments: false, files: false, returns: false })
  })

  it('explains a reduced view in plain words, and says nothing for Full', () => {
    expect(levelHelp('full')).toBe('')
    expect(levelHelp('progress')).toMatch(/not comments, files or other returns/)
    expect(levelHelp('brief')).toMatch(/title, brief, start form and poster only/)
  })
})

describe('whyYouCanSee', () => {
  const me = { userId: 'u-me', isOwner: false }
  it('names the strongest reason first', () => {
    expect(whyYouCanSee(jobView({ poster: { userId: 'u-me', name: 'Me', seatId: null } }), me)).toBe('you posted it')
    expect(whyYouCanSee(jobView({ stages: [stageView('r', 'ba', 'BA', { assigneeUserId: 'u-me' })] }), me)).toMatch(/hold, or held, a step/)
    expect(whyYouCanSee(jobView({ participants: [{ userId: 'u-me', name: 'Me', reason: 'added' }] }), me)).toMatch(/participants/)
  })
  it('says why a child job, a brief and a scope view are visible', () => {
    const parent = { id: 'p', number: 'JOB-1042', title: 'x', status: 'open' as const }
    expect(whyYouCanSee(jobView({ level: 'progress', parent }), me)).toBe('it is a child of JOB-1042, which you can see in full')
    expect(whyYouCanSee(jobView({ level: 'brief', parent }), me)).toBe('it is linked to a job you can see')
    expect(whyYouCanSee(jobView({ level: 'brief' }), me)).toMatch(/shared queue/)
    expect(whyYouCanSee(jobView(), { userId: 'u-me', isOwner: true })).toBe('you are the Owner of this account')
    expect(whyYouCanSee(jobView(), me)).toMatch(/your seat gives you a view/)
  })
})

describe('step notes', () => {
  it('says when a step nobody could take went to the Owner, a seat is vacant, or a stand-in acts', () => {
    const s = stageView('r1', 'ba', 'BA')
    const note = (badge: string) => stageNote(s, [event('entered', { badge }, { stageRunId: 'r1' })])
    expect(note('account Owner')).toBe('Nobody else could take this step, so it went to the account Owner.')
    expect(note('vacant seat')).toMatch(/seat is vacant/)
    expect(note('acting for Ravi Kumar')).toBe('Acting for Ravi Kumar.')
    expect(note('head of Backend')).toMatch(/head of Backend/)
    expect(stageNote(stageView('r2', 'ba', 'BA', { badge: 'acting for someone' }), [])).toBe('Acting for someone.')
    expect(stageNote(s, [])).toBeNull()
  })

  it('finds why a step was sent back to its holder, only on a later attempt', () => {
    const events = [event('sent_back', { from: 'Engineering', to: 'BA', reason: 'Stories are missing' }, { at: T1, actorName: 'Vikram Shah' })]
    expect(sentBackNote(events, stageView('r', 'ba', 'BA', { attempt: 2, enteredAt: T1 }))).toEqual({ by: 'Vikram Shah', reason: 'Stories are missing' })
    expect(sentBackNote(events, stageView('r', 'ba', 'BA', { attempt: 1, enteredAt: T1 }))).toBeNull()
    expect(sentBackNote(events, stageView('r', 'ui', 'UI', { attempt: 2, enteredAt: T1 }))).toBeNull()
    expect(sentBackToStart([event('sent_back', { to: 'Start', reason: 'Wrong product' }, { actorName: 'Priya' })])).toEqual({ by: 'Priya', reason: 'Wrong product' })
  })

  it('names the places a step may send back to, and Start as the poster\'s form', () => {
    const stages = sideBySideStages()
    const s = stageView('r', 'eng', 'Engineering', { sendBackTo: ['ba', 'ui', 'start'] })
    expect(sendBackTargets(s, stages).map(t => t.label)).toEqual(['BA', 'UI', 'Start (the poster amends the form)'])
  })

  it('says who holds a step, a queue, or nobody', () => {
    expect(holderText(stageView('r', 'a', 'A'))).toBe('Rohit Bansal')
    expect(holderText(stageView('r', 'a', 'A', { status: 'queued', assigneeName: null }))).toBe('Waiting in the shared queue')
    expect(holderText(stageView('r', 'a', 'A', { assigneeName: null }))).toBe('Engineering, nobody assigned yet')
  })

  it('says how long a step took', () => {
    expect(takenText(stageView('r', 'a', 'A', { startedAt: T0, doneAt: '2026-11-30T04:40:00Z' }))).toBe('40 min')
    expect(takenText(stageView('r', 'a', 'A', { startedAt: T0, doneAt: '2026-11-30T07:05:00Z' }))).toBe('3 h 5 min')
    expect(takenText(stageView('r', 'a', 'A', { startedAt: T0, doneAt: T2 }))).toBe('2 days')
    expect(takenText(stageView('r', 'a', 'A'))).toBeNull()
  })
})

describe('closed jobs and the activity list', () => {
  it('gives the reason a job was cancelled', () => {
    expect(closedText(jobView())).toBeNull()
    expect(closedText(jobView({ status: 'done' }))).toMatch(/^Done/)
    expect(closedText(jobView({ status: 'cancelled', closedReason: 'duplicate', closedNote: 'Same as JOB-1031' }))).toBe('Cancelled. Reason: Duplicate of another job: Same as JOB-1031.')
    expect(closedText(jobView({ status: 'cancelled', closedReason: 'withdrawn' }))).toBe('Cancelled. Reason: Withdrawn.')
  })

  it('words events plainly', () => {
    expect(eventText(event('sent_back', { from: 'Engineering', to: 'BA', reason: 'Missing' }))).toBe('Sent back from Engineering to BA. Reason: Missing')
    expect(eventText(event('priority_changed', { from: 'normal', to: 'urgent' }))).toBe('Priority changed from Normal to Urgent')
    expect(eventText(event('handed_back', { stage: 'BA' }))).toBe('Handed back BA')
    expect(eventText(event('workflow_started', { workflow: 'Draft the PM notes' }))).toBe('Started the workflow Draft the PM notes')
    expect(eventText(event('app_used', { app: 'Acme Jira', method: 'MCP connector', tool: 'create_issue', ok: false })))
      .toBe('Used create_issue in Acme Jira, lent by the organization (MCP connector), which failed')
    expect(eventText(event('apps_reached', { apps: [{ app: 'Zoho CRM', method: 'MCP connector', calls: 4 }, { app: 'IRCTC', method: 'RPA agent', calls: 1 }] })))
      .toBe('Reached Zoho CRM by MCP connector (4 calls), IRCTC by RPA agent (1 call)')
  })
})
