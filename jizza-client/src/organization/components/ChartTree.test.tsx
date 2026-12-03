import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { buildChart } from '@/organization/model/chart'
import { acmeTree } from '@/organization/model/fixtures'
import type { ChartActions } from './actions'
import { ChartTree, headLine } from './ChartTree'

function actions(over: Partial<ChartActions> = {}): ChartActions {
  return {
    canTree: true, canSeats: true, addUnit: vi.fn(), renameUnit: vi.fn(), moveUnit: vi.fn(), archiveUnit: vi.fn(),
    addSeat: vi.fn(), makeHead: vi.fn(), seatPerson: vi.fn(), handOver: vi.fn(), ...over,
  }
}

function renderTree(a = actions(), collapsed = new Set<string>(), toggle = vi.fn()) {
  const chart = buildChart(acmeTree())
  render(<ChartTree roots={chart.roots} collapsed={collapsed} toggle={toggle} actions={a} />)
  return { chart, toggle }
}

describe('ChartTree', () => {
  it('shows each team with its kind, head and seat count', () => {
    renderTree()
    const root = screen.getByRole('region', { name: 'Acme Soft' })
    expect(within(root).getAllByText('Company')[0]).toBeInTheDocument()
    expect(within(root).getByText('Head: Asha Rao (CEO)')).toBeInTheDocument()
    const back = screen.getByRole('region', { name: 'Backend' })
    expect(within(back).getByText('Team')).toBeInTheDocument()
    expect(within(back).getByText('5 seats')).toBeInTheDocument()
    expect(within(back).getByText('Head: none')).toBeInTheDocument()
  })

  it('shows a person with the email under the name, their seat, job title and level', () => {
    renderTree()
    const back = screen.getByRole('region', { name: 'Backend' })
    expect(within(back).getByText('Ravi Kumar')).toBeInTheDocument()
    expect(within(back).getByText('ravi@acme.test')).toBeInTheDocument()
    expect(within(back).getByText('L3 Lead')).toBeInTheDocument()
  })

  it('draws vacant, planned and invited seats in words', () => {
    renderTree()
    expect(screen.getByText('Vacant seat')).toBeInTheDocument()
    expect(screen.getByText('for Kavya, invitation sent')).toBeInTheDocument()
    expect(screen.getByText('for Aarav, no account')).toBeInTheDocument()
    expect(screen.getByText('for Sunita, no invitation waiting')).toBeInTheDocument()
  })

  it('collapses and expands a team', () => {
    const { toggle } = renderTree(actions(), new Set(['u-back']))
    expect(screen.queryByText('Vacant seat')).not.toBeInTheDocument()
    const button = screen.getByRole('button', { name: 'Expand Backend' })
    expect(button).toHaveAttribute('aria-expanded', 'false')
    fireEvent.click(button)
    expect(toggle).toHaveBeenCalledWith('u-back')
    expect(screen.getByRole('button', { name: 'Collapse Engineering' })).toHaveAttribute('aria-expanded', 'true')
  })

  it('opens the right action for a seat', () => {
    const a = actions()
    const { chart } = renderTree(a)
    fireEvent.click(screen.getByRole('button', { name: 'Seat a person in Backend Engineer' }))
    expect(a.seatPerson).toHaveBeenCalledWith(chart.entries.get('s-vac'))
    fireEvent.click(screen.getByRole('button', { name: 'Hand over Team Head' }))
    expect(a.handOver).toHaveBeenCalledWith(chart.entries.get('s-lead'))
    fireEvent.click(screen.getByRole('button', { name: 'Seat a person in Tester' }))
    expect(a.seatPerson).toHaveBeenCalledTimes(2)
  })

  it('opens the right action for a team, and keeps the top team from moving or archiving', () => {
    const a = actions()
    renderTree(a)
    fireEvent.click(screen.getByRole('button', { name: 'Move Backend' }))
    fireEvent.click(screen.getByRole('button', { name: 'Archive Backend' }))
    fireEvent.click(screen.getByRole('button', { name: 'Rename Backend' }))
    fireEvent.click(screen.getByRole('button', { name: 'Add a team under Backend' }))
    fireEvent.click(screen.getByRole('button', { name: 'Add a seat to Backend' }))
    expect(a.moveUnit).toHaveBeenCalled(); expect(a.archiveUnit).toHaveBeenCalled(); expect(a.renameUnit).toHaveBeenCalled()
    expect(a.addUnit).toHaveBeenCalled(); expect(a.addSeat).toHaveBeenCalled()
    expect(screen.queryByRole('button', { name: 'Move Acme Soft' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Archive Acme Soft' })).not.toBeInTheDocument()
  })

  it('marks the head seat and offers "Make head" on the others', () => {
    const a = actions()
    renderTree(a)
    expect(screen.getAllByText('Head seat')).toHaveLength(1)
    expect(screen.queryByRole('button', { name: 'Make CEO the head of Acme Soft' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Make Team Head the head of Backend' }))
    expect(a.makeHead).toHaveBeenCalled()
  })

  it('has no edit button at all for a person who may only look', () => {
    renderTree(actions({ canTree: false, canSeats: false }))
    expect(screen.queryByRole('button', { name: /Seat a person|Hand over|Add a|Rename|Move|Archive|Make /i })).not.toBeInTheDocument()
    expect(screen.getAllByText('Ravi Kumar')).toHaveLength(2)
  })

  it('gives a seat manager seat buttons but no team buttons', () => {
    renderTree(actions({ canTree: false }))
    expect(screen.getByRole('button', { name: 'Add a seat to Backend' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add a team under Backend' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Make .* the head/ })).not.toBeInTheDocument()
  })
})

describe('headLine', () => {
  it('says vacant for a head seat nobody holds', () => {
    const tree = acmeTree()
    tree.units[2] = { ...tree.units[2], headSeatId: 's-vac' }
    const back = buildChart(tree).roots[0].children[0].children[0]
    expect(headLine(back)).toBe('vacant (Backend Engineer)')
  })
})
