import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { CanvasInspector } from './CanvasInspector'
import { PathsSection } from './PathsSection'
import { ASYNC_SIDE_NOTE, addAsyncPath, addSidePath, asyncPathsOf, pathsOf, type CanvasGraph } from './canvasModel'
import { api } from '@/lib/api'
import { devicesApi } from '@/api/devices'
import { queryClient } from '@/lib/queryClient'
import type { DeviceActionSpec } from '@/types'

/** The web actions these steps use, as the device catalog gives them; their inputs need nothing more here. */
const catalog = ['browser.fillRows', 'browser.clickOneOf'].map(action => ({
  action, version: 1, capability: 'browser', actionType: 'UPDATE', title: action, description: '',
  input: { type: 'object', properties: {} }, output: null, conditions: [], platforms: [], defaultTimeoutSec: 60,
})) as unknown as DeviceActionSpec[]

const element = { strategies: [{ by: 'css', value: '#x' }] }

function graph(): CanvasGraph {
  return {
    nodes: [
      { id: 'start', type: 'TRIGGER', label: 'Start', config: {}, x: 0, y: 0 },
      { id: 'fill', type: 'DEVICE_ACTION', label: 'Fill a row for each passenger', x: 0, y: 130, config: {
        preset: 'web', action: 'browser.fillRows', version: 1, target: 'sameBrowser',
        inputs: {
          columns: [{ key: 'name', label: 'Name', kind: 'text', css: '.n' }, { key: 'food', label: 'Food preference', kind: 'select', css: '.f' }],
          rows: [{ name: 'A', food: 'Veg' }, { name: 'B', food: 'Non Veg' }],
        },
      } },
      { id: 'pick', type: 'DEVICE_ACTION', label: 'Choose passenger add-on', x: 0, y: 260, config: {
        preset: 'web', action: 'browser.clickOneOf', version: 1, target: 'sameBrowser',
        inputs: { options: [{ name: 'Insurance', element }, { name: 'No insurance', element }] },
      } },
    ],
    edges: [{ from: 'start', to: 'fill', branch: null }, { from: 'fill', to: 'pick', branch: null }],
  }
}

function open(g: CanvasGraph, id: string) {
  const onSave = vi.fn()
  const onRecordPath = vi.fn()
  render(
    <MemoryRouter>
      <CanvasInspector node={g.nodes.find(n => n.id === id)!} graph={g} issues={[]} readOnly={false}
        onDirty={() => {}} onSave={onSave} onRecordPath={onRecordPath} onClose={() => {}} />
    </MemoryRouter>,
  )
  return { onSave, onRecordPath }
}

describe('PathsSection', () => {
  beforeEach(() => {
    queryClient.clear()
    vi.spyOn(api, 'get').mockResolvedValue([])
    vi.spyOn(devicesApi, 'catalog').mockResolvedValue(catalog)
    vi.spyOn(devicesApi, 'list').mockResolvedValue([])
  })

  it('lists each column and the whole step, and adds a side path with a popup click', async () => {
    const { onSave } = open(graph(), 'fill')
    const paths = screen.getByRole('region', { name: 'Paths' })
    for (const name of ['Name', 'Food preference', 'The whole step']) expect(within(paths).getByText(name)).toBeInTheDocument()

    fireEvent.click(within(paths).getByRole('button', { name: 'Add path for Food preference' }))
    expect(within(paths).getByText('Side path')).toBeInTheDocument()
    expect(within(paths).getByText('When: a popup shows · value: any')).toBeInTheDocument()
    expect(within(paths).getByText(/1 step: Click a button in the popup · waits up to 2 s/)).toBeInTheDocument()

    // Its settings open at once: narrow it to one value from the column's values.
    const value = within(paths).getByRole('combobox', { name: 'Path value' })
    expect([...value.querySelectorAll('option')].map(o => o.textContent)).toEqual(['Any value', 'Veg', 'Non Veg'])
    fireEvent.change(value, { target: { value: 'Non Veg' } })
    fireEvent.change(within(paths).getByRole('spinbutton', { name: 'Path wait' }), { target: { value: '3000' } })

    const save = screen.getByRole('button', { name: 'Save' })
    await waitFor(() => expect(save).toBeEnabled())
    fireEvent.click(save)
    const saved = onSave.mock.calls[0][0] as CanvasGraph
    const fill = saved.nodes.find(n => n.id === 'fill')!
    expect(pathsOf(fill)).toEqual([{ id: 'p1', field: 'food', value: 'Non Veg', on: 'popup', waitMs: 3000 }])
    const edge = saved.edges.find(e => e.branch === 'path:p1')!
    expect(saved.nodes.find(n => n.id === edge.to)).toMatchObject({ label: 'Click a button in the popup', config: { action: 'browser.click' } })
  })

  it('removes a side path with its steps', async () => {
    const r = addSidePath(graph(), 'fill', { field: 'food' }, 'NOTIFY')
    const { onSave } = open(r.graph, 'fill')
    fireEvent.click(screen.getByRole('button', { name: 'Remove path Food preference · if a popup shows' }))
    expect(screen.queryByText('Side path')).not.toBeInTheDocument()
    const save = screen.getByRole('button', { name: 'Save' })
    await waitFor(() => expect(save).toBeEnabled())
    fireEvent.click(save)
    const saved = onSave.mock.calls[0][0] as CanvasGraph
    expect(pathsOf(saved.nodes.find(n => n.id === 'fill'))).toEqual([])
    expect(saved.nodes.some(n => n.id === r.nodeId)).toBe(false)
  })

  it('records a side path: the path is made first, then recorded onto its port', () => {
    const { onRecordPath } = open(graph(), 'fill')
    fireEvent.click(screen.getByRole('button', { name: 'Record path for Food preference' }))
    const [edited, branch] = onRecordPath.mock.calls[0] as [CanvasGraph, string]
    expect(branch).toBe('path:p1')
    expect(pathsOf(edited.nodes.find(n => n.id === 'fill'))).toEqual([{ id: 'p1', field: 'food', on: 'popup', waitMs: 2000 }])
  })

  it('gives a choice its own exit, or records a path onto it', () => {
    const onGraph = vi.fn()
    const onRecord = vi.fn()
    const g = graph()
    render(<PathsSection node={g.nodes.find(n => n.id === 'pick')!} graph={g} onGraph={onGraph} onRecord={onRecord} />)
    const choices = screen.getByRole('list', { name: 'Choice paths' })
    expect(within(choices).getByText('Insurance')).toBeInTheDocument()
    expect(within(choices).getByText('No insurance')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Add path for Insurance' }))
    expect((onGraph.mock.calls[0][0] as CanvasGraph).nodes.find(n => n.id === 'pick')!.config.choicePaths).toEqual(['Insurance'])
    fireEvent.click(screen.getByRole('button', { name: 'Record path for No insurance' }))
    expect(onRecord.mock.calls[0][1]).toBe('choice:No insurance')
    expect((onRecord.mock.calls[0][0] as CanvasGraph).nodes.find(n => n.id === 'pick')!.config.choicePaths).toEqual(['No insurance'])
  })

  it('removes a choice path and shows where it goes', () => {
    const onGraph = vi.fn()
    const g = graph()
    g.nodes[2].config.choicePaths = ['Insurance']
    g.edges.push({ from: 'pick', to: 'fill', branch: 'choice:Insurance' })
    render(<PathsSection node={g.nodes[2]} graph={g} onGraph={onGraph} />)
    expect(screen.getByText('goes on to “Fill a row for each passenger”')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Record path/ })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Remove path for Insurance' }))
    const next = onGraph.mock.calls[0][0] as CanvasGraph
    expect(next.nodes[2].config.choicePaths).toBeUndefined()
    expect(next.edges.some(e => e.branch === 'choice:Insurance')).toBe(false)
  })

  it('offers just the async sub wire on a step that is not a browser step, and adds one', async () => {
    const g = graph()
    g.nodes.push({ id: 'note', type: 'NOTIFY', label: 'Tell me', x: 0, y: 390, config: { message: 'Booked' } })
    g.edges.push({ from: 'pick', to: 'note', branch: null })
    const { onSave } = open(g, 'note')
    const paths = screen.getByRole('region', { name: 'Paths' })
    expect(within(paths).queryByRole('list', { name: 'Side paths' })).not.toBeInTheDocument()
    expect(within(paths).queryByRole('button', { name: /Record path/ })).not.toBeInTheDocument()
    fireEvent.click(within(paths).getByRole('button', { name: 'Add async sub wire' }))
    const row = within(paths).getByTestId('async-path')
    expect(row).toHaveTextContent('Async sub wire')
    expect(row).toHaveTextContent('When the step finishes')
    // Sync runs inside a browser step, so it is shown off, with the reason.
    expect(within(row).getByRole('button', { name: '↯ Async · doesn’t wait' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(row).getByRole('button', { name: '⏸ Sync · waits' })).toBeDisabled()
    expect(within(row).getByTestId('mode-reason')).toHaveTextContent(/Can’t be sync: .*runs inside a browser step/)
    const save = screen.getByRole('button', { name: 'Save' })
    await waitFor(() => expect(save).toBeEnabled())
    fireEvent.click(save)
    const saved = onSave.mock.calls[0][0] as CanvasGraph
    expect(asyncPathsOf(saved.nodes.find(n => n.id === 'note'))).toEqual([{ id: 'a1' }])
  })

  it('adds an async sub wire for a choice on a choice step', () => {
    const onGraph = vi.fn()
    const g = graph()
    render(<PathsSection node={g.nodes[2]} graph={g} onGraph={onGraph} />)
    fireEvent.click(screen.getByRole('button', { name: 'Add async sub wire when Insurance is chosen' }))
    expect(asyncPathsOf((onGraph.mock.calls[0][0] as CanvasGraph).nodes[2])).toEqual([{ id: 'a1', choice: 'Insurance' }])
  })

  it('switches a sub wire between sync and async, or says why it can\'t', () => {
    const onGraph = vi.fn()
    const onPick = vi.fn()
    const field = addSidePath(graph(), 'fill', { field: 'food' }, 'NOTIFY').graph
    const whole = addSidePath(field, 'fill', {}, 'NOTIFY').graph
    render(<PathsSection node={whole.nodes[1]} graph={whole} onGraph={onGraph} onPick={onPick} picked="path:p2" />)
    const [onField, onStep] = screen.getAllByTestId('side-path')
    // A popup path on a field can be async too: it stays a side path that doesn't wait.
    expect(within(onField).getByRole('button', { name: '↯ Async · doesn’t wait' })).toBeEnabled()
    expect(within(onField).queryByTestId('mode-reason')).toBeNull()
    expect(within(onField).getByRole('button', { name: '⏸ Sync · waits' })).toHaveAttribute('aria-pressed', 'true')
    // The whole step's can: its entry moves to asyncPaths, its steps stay, and its wire stays picked.
    expect(within(onStep).getByRole('button', { name: /Pick the wire of/ })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(within(onStep).getByRole('button', { name: '↯ Async · doesn’t wait' }))
    const next = onGraph.mock.calls[0][0] as CanvasGraph
    expect(pathsOf(next.nodes[1]).map(p => p.id)).toEqual(['p1'])
    expect(asyncPathsOf(next.nodes[1])).toEqual([{ id: 'a1' }])
    expect(next.edges.filter(e => e.from === 'fill').map(e => e.branch)).toContain('async:a1')
    expect(onPick).toHaveBeenLastCalledWith('async:a1')
  })

  it('makes a side path holding a browser step async by not waiting for it', () => {
    const onGraph = vi.fn()
    const g = addAsyncPath(graph(), 'fill', {}).graph
    const side = addSidePath(g, 'fill', {}, 'DEVICE_ACTION')
    side.graph.nodes = side.graph.nodes.map(n => (n.id === side.nodeId ? { ...n, config: { preset: 'web', action: 'browser.click' } } : n))
    const { rerender } = render(<PathsSection node={side.graph.nodes[1]} graph={side.graph} onGraph={onGraph} />)
    const row = screen.getByTestId('side-path')
    fireEvent.click(within(row).getByRole('button', { name: '↯ Async · doesn’t wait' }))
    const next = onGraph.mock.calls[0][0] as CanvasGraph
    expect(pathsOf(next.nodes[1])).toEqual([expect.objectContaining({ id: 'p1', wait: false })])
    expect(asyncPathsOf(next.nodes[1])).toHaveLength(1)
    rerender(<PathsSection node={next.nodes[1]} graph={next} onGraph={onGraph} />)
    const after = screen.getByTestId('side-path')
    expect(within(after).getByRole('button', { name: '↯ Async · doesn’t wait' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(after).getByTestId('mode-note')).toHaveTextContent(ASYNC_SIDE_NOTE)
    expect(within(after).getByText('Async sub wire')).toBeInTheDocument()
  })
})
