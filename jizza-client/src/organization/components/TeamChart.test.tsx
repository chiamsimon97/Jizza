import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { buildChart } from '@/organization/model/chart'
import { acmeTree } from '@/organization/model/fixtures'
import type { ChartActions } from './actions'
import { TeamChart, openRolesIn, peopleIn } from './TeamChart'

function actions(over: Partial<ChartActions> = {}): ChartActions {
  return {
    canTree: true, canSeats: true, addUnit: vi.fn(), renameUnit: vi.fn(), moveUnit: vi.fn(), archiveUnit: vi.fn(),
    addSeat: vi.fn(), makeHead: vi.fn(), seatPerson: vi.fn(), handOver: vi.fn(), ...over,
  }
}

function renderChart(a = actions()) {
  const chart = buildChart(acmeTree())
  render(<TeamChart roots={chart.roots} actions={a} />)
  return { chart }
}

describe('TeamChart', () => {
  it('counts people once and open roles in a team and below it', () => {
    const { roots } = buildChart(acmeTree())
    expect(peopleIn(roots[0]).sort()).toEqual(['Asha Rao', 'Ravi Kumar'])
    expect(openRolesIn(roots[0].children[0])).toBe(4)
  })

  it('draws the lead on top and the teams as cards, the first one open in the panel', () => {
    renderChart()
    const chart = screen.getByRole('region', { name: 'Org chart' })
    expect(within(chart).getByText('Asha Rao')).toBeInTheDocument()
    expect(within(chart).getByRole('button', { name: 'Engineering, 1 person' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(chart).getByText('4 open roles')).toBeInTheDocument()
    expect(screen.getByRole('complementary', { name: 'Engineering details' })).toBeInTheDocument()
  })

  it('opens a team inside from the panel, and goes back', () => {
    renderChart()
    fireEvent.click(screen.getByRole('button', { name: 'Backend · 1' }))
    const panel = screen.getByRole('complementary', { name: 'Backend details' })
    expect(within(panel).getByText('Ravi Kumar')).toBeInTheDocument()
    expect(within(panel).getAllByText('Open role')).toHaveLength(4)
    fireEvent.click(screen.getByRole('button', { name: '← Back to Acme Soft' }))
    expect(screen.getByRole('button', { name: 'Engineering, 1 person' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('assigns someone to an open role and keeps the rest behind More', () => {
    const a = actions()
    const { chart } = renderChart(a)
    fireEvent.click(screen.getByRole('button', { name: 'Backend · 1' }))
    fireEvent.click(screen.getByRole('button', { name: 'Assign someone to Backend Engineer' }))
    expect(a.seatPerson).toHaveBeenCalledWith(chart.entries.get('s-vac'))
    expect(screen.queryByRole('button', { name: 'Hand over Team Head' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'More for Ravi Kumar' }))
    fireEvent.click(screen.getByRole('button', { name: 'Hand over Team Head' }))
    expect(a.handOver).toHaveBeenCalledWith(chart.entries.get('s-lead'))
  })

  it('shows no change buttons to someone who may only look', () => {
    renderChart(actions({ canTree: false, canSeats: false }))
    expect(screen.queryByRole('button', { name: /Role a person|Add a|Rename|Move|Archive|More for/ })).not.toBeInTheDocument()
  })
})
