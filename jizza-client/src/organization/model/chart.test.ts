import { describe, expect, it } from 'vitest'
import {
  buildChart, descendantIds, directoryRows, flatten, initials, kindLabel, levelLabel, moveTargets, paginate,
  searchRows, seatState, seatStateLine, PAGE_SIZE,
} from './chart'
import { acmeTree, seat } from './fixtures'

describe('seatState and seatStateLine', () => {
  it('tells every kind of seat apart, in words', () => {
    const tree = acmeTree()
    const line = (id: string) => seatStateLine(tree.seats.find(s => s.id === id)!)
    const state = (id: string) => seatState(tree.seats.find(s => s.id === id)!)
    expect(state('s-ceo')).toBe('filled')
    expect(state('s-vac')).toBe('vacant')
    expect(line('s-vac')).toBe('Open role, nobody yet')
    expect(state('s-kav')).toBe('invited')
    expect(line('s-kav')).toBe('for Kavya, invitation sent')
    expect(state('s-aar')).toBe('planned')
    expect(line('s-aar')).toBe('for Aarav, no account')
    expect(line('s-old')).toBe('for Sunita, no invitation waiting')
    expect(line('s-ceo')).toBe('')
  })

  it('knows an invitation that ran out when the server says so', () => {
    const s = seat('x', 'u', 'QA', { plannedHolderName: 'Kavya', plannedHolderEmail: 'k@acme.test', invitationExpired: true })
    expect(seatState(s)).toBe('expired')
    expect(seatStateLine(s)).toBe('for Kavya, invitation expired')
  })

  it('uses the email when a planned holder has no name', () => {
    expect(seatStateLine(seat('x', 'u', 'QA', { plannedHolderEmail: 'k@acme.test', invited: true }))).toBe('for k@acme.test, invitation sent')
  })
})

describe('buildChart', () => {
  const chart = buildChart(acmeTree())

  it('nests teams by parent and orders them by sort, then name', () => {
    expect(chart.roots).toHaveLength(1)
    expect(chart.roots[0].children.map(c => c.unit.name)).toEqual(['Engineering', 'Architecture guild'])
    expect(flatten(chart.roots).map(n => n.depth)).toEqual([0, 1, 2, 1])
  })

  it('counts seats in a team and below, and finds the head seat', () => {
    const root = chart.roots[0]
    expect(root.seats).toHaveLength(1)
    expect(root.head?.holderLabel).toBe('Asha Rao')
    expect(root.seatsBelow).toBe(7)
    expect(root.children[0].head).toBeNull()
  })

  it('gives each seat its job title and level chip', () => {
    const lead = chart.entries.get('s-lead')!
    expect(lead.position?.name).toBe('Team Head')
    expect(levelLabel(lead.level)).toBe('L3 Lead')
    expect(levelLabel(null)).toBe('')
  })

  it('shows a team whose parent is missing at the top instead of losing it', () => {
    const tree = acmeTree()
    tree.units = tree.units.filter(u => u.id !== 'u-eng')
    expect(buildChart(tree).roots.map(r => r.unit.name).sort()).toEqual(['Acme Soft', 'Backend'])
  })

  it('draws an empty organization as no teams', () => {
    expect(buildChart(acmeTree({ units: [], seats: [] })).roots).toEqual([])
  })
})

describe('moveTargets', () => {
  const chart = buildChart(acmeTree())
  const eng = chart.roots[0].children[0]

  it('never offers the team itself, anything below it, or where it already is', () => {
    expect([...descendantIds(eng)].sort()).toEqual(['u-back', 'u-eng'])
    expect(moveTargets(chart, eng).map(n => n.unit.name)).toEqual(['Architecture guild'])
  })

  it('offers every other team for a team', () => {
    const back = eng.children[0]
    expect(moveTargets(chart, back).map(n => n.unit.name)).toEqual(['Acme Soft', 'Architecture guild'])
  })
})

describe('directory', () => {
  const tree = acmeTree()
  const chart = buildChart(tree)
  const rows = directoryRows(chart, tree.members)

  it('has a row per held seat, per member with no seat, and per empty seat', () => {
    expect(rows.map(r => r.kind)).toEqual(['seat', 'seat', 'seat', 'no-seat', 'vacant', 'vacant', 'vacant', 'vacant'])
    expect(rows.filter(r => r.kind === 'seat').map(r => r.name)).toEqual(['Asha Rao', 'Ravi Kumar', 'Ravi Kumar'])
  })

  it('shows the email with every person and counts the seats they hold as load', () => {
    const ravi = rows.filter(r => r.name === 'Ravi Kumar')
    expect(ravi.every(r => r.email === 'ravi@acme.test' && r.load === 2)).toBe(true)
    const nikhil = rows.find(r => r.kind === 'no-seat')!
    expect(nikhil).toMatchObject({ name: 'Nikhil Verma', email: 'nikhil@acme.test', load: 0 })
  })

  it('describes empty seats with their planned holder', () => {
    expect(rows.filter(r => r.kind === 'vacant').map(r => r.name).sort()).toEqual([
      'Open role, nobody yet', 'for Aarav, no account', 'for Kavya, invitation sent', 'for Sunita, no invitation waiting',
    ])
  })

  it('searches every word across name, email, seat, team and job title', () => {
    expect(searchRows(rows, 'ravi backend').map(r => r.seatTitle)).toEqual(['Team Head'])
    expect(searchRows(rows, 'ACME.TEST nikhil')).toHaveLength(1)
    expect(searchRows(rows, 'guild')).toHaveLength(1)
    expect(searchRows(rows, 'team head')).toHaveLength(1)
    expect(searchRows(rows, '   ')).toHaveLength(rows.length)
    expect(searchRows(rows, 'nobody here')).toEqual([])
  })
})

describe('paginate', () => {
  const rows = Array.from({ length: 60 }, (_, i) => i)

  it('pages a long directory', () => {
    const p = paginate(rows, 1)
    expect(p).toMatchObject({ page: 1, pages: 3, from: 1, to: PAGE_SIZE, total: 60 })
    expect(paginate(rows, 3)).toMatchObject({ from: 51, to: 60 })
  })

  it('keeps the page in range and handles nothing', () => {
    expect(paginate(rows, 99).page).toBe(3)
    expect(paginate(rows, -4).page).toBe(1)
    expect(paginate([], 1)).toMatchObject({ rows: [], pages: 1, from: 0, to: 0, total: 0 })
  })
})

describe('labels', () => {
  it('names kinds and makes initials', () => {
    expect(kindLabel('GUILD')).toBe('Guild')
    expect(initials('Ravi Kumar')).toBe('RK')
    expect(initials('asha@acme.test')).toBe('A')
    expect(initials('')).toBe('?')
  })
})
