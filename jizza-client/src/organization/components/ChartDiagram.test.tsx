import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { buildChart } from '@/organization/model/chart'
import { acmeTree } from '@/organization/model/fixtures'
import { ChartDiagram } from './ChartDiagram'

describe('ChartDiagram', () => {
  it('draws every unit with the .org-tree styles, its kind, head and seat count', () => {
    const { container } = render(<ChartDiagram roots={buildChart(acmeTree()).roots} onOpen={() => {}} />)
    expect(container.querySelector('.org-tree')).not.toBeNull()
    expect(container.querySelectorAll('.org-tree li')).toHaveLength(4)
    expect(screen.getByRole('button', { name: 'Acme Soft, open in the tree' })).toHaveTextContent('Head: Asha Rao (CEO)')
    expect(screen.getByRole('button', { name: 'Backend, open in the tree' })).toHaveTextContent('5 seats')
    expect(screen.getByRole('button', { name: 'Architecture guild, open in the tree' })).toHaveTextContent('Guild')
  })

  it('opens a unit in the tree when its card is chosen', () => {
    const onOpen = vi.fn()
    render(<ChartDiagram roots={buildChart(acmeTree()).roots} onOpen={onOpen} />)
    fireEvent.click(screen.getByRole('button', { name: 'Backend, open in the tree' }))
    expect(onOpen).toHaveBeenCalledWith('u-back')
  })

  it('hides and shows the units under a unit', () => {
    render(<ChartDiagram roots={buildChart(acmeTree()).roots} onOpen={() => {}} />)
    const hide = screen.getByRole('button', { name: 'Hide the 1 unit under Engineering' })
    fireEvent.click(hide)
    expect(screen.queryByRole('button', { name: 'Backend, open in the tree' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Show the 1 unit under Engineering' }))
    expect(screen.getByRole('button', { name: 'Backend, open in the tree' })).toBeInTheDocument()
  })

  it('says a vacant head seat in words', () => {
    const tree = acmeTree()
    tree.units[2] = { ...tree.units[2], headSeatId: 's-vac' }
    render(<ChartDiagram roots={buildChart(tree).roots} onOpen={() => {}} />)
    expect(screen.getByRole('button', { name: 'Backend, open in the tree' })).toHaveTextContent('Head: vacant seat')
  })
})
