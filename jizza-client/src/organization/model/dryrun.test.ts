import { describe, expect, it } from 'vitest'
import { dryResult, dryStep } from './dryrunFixtures'
import { coverageGaps, hoursText, tally, trailOf, whoText } from './dryrun'

describe('whoText', () => {
  it('names a person, a queue and nobody in words', () => {
    expect(whoText(dryStep('a', 'BA'))).toEqual({ kind: 'person', text: 'Rohit Bansal' })
    expect(whoText(dryStep('a', 'BA', { assignee: 'the queue', assigneeKind: 'queue', unit: 'Design' }))).toEqual({ kind: 'queue', text: 'The shared queue of Design' })
    expect(whoText(dryStep('a', 'BA', { assignee: 'nobody', assigneeKind: 'none', unit: null })).kind).toBe('none')
    expect(whoText(dryStep('n', 'Tell', { kind: 'notify', assigneeKind: 'none' })).kind).toBe('notice')
  })
})

describe('hoursText', () => {
  it('says working hours with at most one decimal, and nothing without a length', () => {
    expect(hoursText(8)).toBe('8 working hours')
    expect(hoursText(1)).toBe('1 working hour')
    expect(hoursText(1.54)).toBe('1.5 working hours')
    expect(hoursText(null)).toBeNull()
  })
})

describe('trailOf', () => {
  it('numbers steps along the route and keeps the first place of one that came round again', () => {
    const order = trailOf([dryStep('a', 'A'), dryStep('b', 'B'), dryStep('a', 'A', { attempt: 2 })])
    expect([...order]).toEqual([['a', 1], ['b', 2]])
  })
})

describe('tally and coverage', () => {
  it('counts people, queues, nobody and steps that miss what they need', () => {
    const r = dryResult({
      steps: [dryStep('a', 'A'), dryStep('b', 'B', { assigneeKind: 'queue', assignee: 'the queue' }), dryStep('c', 'C', { assigneeKind: 'none', assignee: 'nobody', needsMissing: ['x'] })],
    })
    expect(tally(r)).toEqual({ steps: 3, people: 1, queues: 1, nobody: 1, missing: 1 })
  })
  it('finds the required hand-back fields nothing fills', () => {
    const gaps = coverageGaps([
      { key: 'a', label: 'A', required: true, covered: true, by: 'BA' },
      { key: 'b', label: 'B', required: true, covered: false, by: null },
      { key: 'c', label: 'C', required: false, covered: false, by: null },
    ])
    expect(gaps.map(g => g.key)).toEqual(['b'])
  })
})
