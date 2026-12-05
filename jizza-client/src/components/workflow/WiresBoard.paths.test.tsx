import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClientProvider } from '@tanstack/react-query'
import { WiresBoard } from './WiresBoard'
import { POPUP_CLICK, addChoicePath, addSidePath, fromGraph, type CanvasGraph } from './canvasModel'
import { api } from '@/lib/api'
import { queryClient } from '@/lib/queryClient'

const element = { strategies: [{ by: 'css', value: '#x' }] }

function passengers(): { graph: CanvasGraph; click: string } {
  const base = fromGraph({
    nodes: [
      { id: 'start', type: 'TRIGGER', label: 'Start', config: {} },
      { id: 'fill', type: 'DEVICE_ACTION', label: 'Fill a row for each passenger', config: {
        preset: 'web', action: 'browser.fillRows', version: 1, target: 'sameBrowser',
        inputs: { columns: [{ key: 'food', label: 'Food preference', kind: 'select', css: '.f' }], rows: [{ food: 'Non Veg' }] },
      } },
      { id: 'pick', type: 'DEVICE_ACTION', label: 'Choose passenger add-on', config: {
        preset: 'web', action: 'browser.clickOneOf', version: 1, target: 'sameBrowser',
        inputs: { options: [{ name: 'Insurance', element }, { name: 'No insurance', element }] },
      } },
      { id: 'nominee', type: 'NOTIFY', label: 'Fill nominee details', config: { message: 'x' } },
    ],
    edges: [{ from: 'start', to: 'fill' }, { from: 'fill', to: 'pick' }],
  })
  const side = addSidePath(base, 'fill', { field: 'food' }, POPUP_CLICK)
  const graph = addChoicePath(side.graph, 'pick', 'Insurance').graph
  graph.edges.push({ from: 'pick', to: 'nominee', branch: 'choice:Insurance' })
  return { graph, click: side.nodeId! }
}

function show(graph: CanvasGraph, onChange = vi.fn()) {
  const view = render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter><WiresBoard graph={graph} onChange={onChange} /></MemoryRouter>
    </QueryClientProvider>,
  )
  return { onChange, view }
}

describe('WiresBoard branch paths', () => {
  beforeEach(() => {
    queryClient.clear()
    vi.spyOn(api, 'get').mockResolvedValue([])
  })

  it('draws a labelled port per side and choice path, and the side path\'s way back', () => {
    const { graph } = passengers()
    const { view } = show(graph)
    const side = screen.getAllByTestId('side-port')
    expect(side).toHaveLength(1)
    expect(side[0]).toHaveTextContent('Food preference · if a popup shows')
    const choice = screen.getAllByTestId('choice-port')
    expect(choice).toHaveLength(1)
    expect(choice[0]).toHaveTextContent('Insurance')
    expect(screen.getAllByTestId('side-path-return')).toHaveLength(1)
    // The side path's wire is amber and dashed; the choice path's is teal.
    const strokes = [...view.container.querySelectorAll('svg path')].map(p => [p.getAttribute('stroke'), p.getAttribute('stroke-dasharray')])
    expect(strokes).toContainEqual(['#e0a640', '6 4'])
    expect(strokes).toContainEqual(['#5cbcb0', null])
    expect(screen.getByRole('button', { name: /"Food preference · if a popup shows" exit of Fill a row for each passenger/ })).toBeInTheDocument()
  })

  it('wires a path port by hand, from its port or the step menu', () => {
    const { graph } = passengers()
    graph.edges = graph.edges.filter(e => e.branch !== 'choice:Insurance')
    const { onChange } = show(graph)
    fireEvent.contextMenu(screen.getByRole('button', { name: 'Device action: Choose passenger add-on' }))
    fireEvent.click(screen.getByRole('menuitem', { name: 'Wire “Insurance” to a step' }))
    expect(screen.getByText(/Click the step that comes after “Choose passenger add-on” \(Insurance\)/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Device action: Fill a row for each passenger' }))
    // "fill" leads to "pick", so wiring back to it is refused; "Fill nominee details" is fine.
    expect(onChange).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Notify me: Fill nominee details' }))
    const next = onChange.mock.calls.at(-1)![0] as CanvasGraph
    expect(next.edges).toContainEqual({ from: 'pick', to: 'nominee', branch: 'choice:Insurance' })
  })
})
