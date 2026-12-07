import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createEvent, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { QueryClientProvider } from '@tanstack/react-query'
import { WiresBoard } from './WiresBoard'
import { ASYNC_SIDE_NOTE, POPUP_CLICK, addAsyncPath, addChoicePath, addSidePath, asyncPathsOf, fromGraph, pathsOf, type CanvasGraph } from './canvasModel'
import { CARD_H, CARD_W, PORT_ROW, placedAt, wiresLayout } from './wiresModel'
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

  it('draws a port per side and choice path, named in its row in the card, and the side path\'s way back', () => {
    const { graph } = passengers()
    const { view } = show(graph)
    const side = screen.getAllByTestId('side-port')
    expect(side).toHaveLength(1)
    expect(side[0]).toHaveTextContent('⏸ waits')
    expect(screen.getAllByTestId('choice-port')).toHaveLength(1)
    const rows = screen.getAllByTestId('port-row')
    expect(rows.map(r => [r.getAttribute('data-kind'), r.textContent])).toEqual([
      ['sync', 'SyncFood preference · if a popup shows'], ['choice', 'ChoiceInsurance'],
    ])
    expect(screen.getAllByTestId('side-path-return')).toHaveLength(1)
    // The side path's wire is amber and dashed; the choice path's is teal and solid.
    const strokes = [...view.container.querySelectorAll('[data-testid="wire"] > path:first-child')].map(p => [p.getAttribute('stroke'), p.getAttribute('stroke-dasharray')])
    expect(strokes).toContainEqual(['rgb(var(--wire-sync))', '6 4'])
    expect(strokes).toContainEqual(['rgb(var(--wire-choice))', null])
    expect(screen.getByRole('button', { name: /"Food preference · if a popup shows" exit of Fill a row for each passenger/ })).toBeInTheDocument()
  })

  it('lists only the fields that have a path on the card, each port level with its row', () => {
    const { graph } = passengers()
    const fill = graph.nodes.find(n => n.id === 'fill')!
    fill.config = { ...fill.config, inputs: {
      columns: [{ key: 'name', label: 'Name' }, { key: 'age', label: 'Age' }, { key: 'food', label: 'Food preference' }, { key: 'berth', label: 'Berth' }],
      rows: [{ name: 'A', age: '30', food: 'Non Veg', berth: 'Lower' }],
    } }
    const two = addSidePath(graph, 'fill', { field: 'age', value: '30', on: 'always' }).graph
    show(two)
    const card = screen.getByRole('button', { name: 'Do something on a device: Fill a row for each passenger' })
    const rows = within(card).getAllByTestId('port-row')
    // Name and Berth have no path, so they don't show; Food (p1) and Age (p2) do, in path order.
    expect(rows.map(r => r.textContent)).toEqual(['SyncFood preference · if a popup shows', 'SyncAge = 30'])
    expect(within(card).queryByText(/Name|Berth/)).not.toBeInTheDocument()
    const box = wiresLayout(two).at.get('fill')!
    expect(card.style.height).toBe(`${CARD_H + 2 * PORT_ROW + 8}px`)
    const ports = screen.getAllByTestId('side-port')
    ports.forEach((port, j) => {
      expect(port.style.left).toBe(`${box.x + CARD_W}px`)
      // Level with row j: below the card's head, in the middle of the row.
      expect(port.style.top).toBe(`${box.y + CARD_H + j * PORT_ROW + PORT_ROW / 2}px`)
    })
  })

  it('draws each wire kind its own way: main, sync, async and choice', () => {
    const { graph } = passengers()
    const g = addAsyncPath(graph, 'pick', {}, { type: 'NOTIFY', label: 'Note the add-on', group: '', config: { message: 'x' } }).graph
    const { view } = show(g)
    const kinds = [...view.container.querySelectorAll('[data-testid="wire"]')].map(w => w.getAttribute('data-wire-kind'))
    expect(new Set(kinds)).toEqual(new Set(['main', 'sync', 'async', 'choice']))
    const look = (kind: string) => {
      const p = view.container.querySelector(`[data-testid="wire"][data-wire-kind="${kind}"] > path:first-child`)!
      return [p.getAttribute('stroke'), p.getAttribute('stroke-dasharray')]
    }
    expect(look('main')).toEqual(['rgb(var(--wire-main))', null])
    expect(look('sync')).toEqual(['rgb(var(--wire-sync))', '6 4'])
    expect(look('async')).toEqual(['rgb(var(--wire-async))', '1 6'])
    expect(look('choice')).toEqual(['rgb(var(--wire-choice))', null])
    // A mark at each sub wire's port says whether the step waits; sync comes back, async just ends.
    expect(screen.getAllByTestId('wire-mark').map(m => [m.getAttribute('data-kind'), m.textContent])).toEqual([['sync', '⏸ waits'], ['async', '↯ no wait']])
    expect(screen.getAllByTestId('async-port')).toHaveLength(1)
    expect(screen.getAllByTestId('side-path-return')).toHaveLength(1)
    expect(screen.getAllByTestId('async-open-end')).toHaveLength(1)
    expect(within(screen.getByRole('button', { name: 'Do something on a device: Choose passenger add-on' })).getAllByTestId('port-row').map(r => r.getAttribute('data-kind'))).toEqual(['choice', 'async'])
  })

  it('moves marks only along what is picked: a step\'s wires, or one wire', () => {
    const { graph } = passengers()
    const g = addAsyncPath(graph, 'pick', {}, { type: 'NOTIFY', label: 'Note the add-on', group: '', config: { message: 'x' } }).graph
    const { view } = show(g)
    const flowing = () => [...view.container.querySelectorAll('[data-testid="wire"][data-flowing]')]
    expect(flowing()).toHaveLength(0)
    expect(view.container.querySelectorAll('[data-testid="wire-marks"]')).toHaveLength(0)

    fireEvent.click(screen.getByRole('button', { name: 'Do something on a device: Choose passenger add-on' }))
    // fill → pick, pick → nominee (choice), pick → note (async)
    expect(flowing().map(w => w.getAttribute('data-wire-kind')).sort()).toEqual(['async', 'choice', 'main'])
    expect(view.container.querySelectorAll('.jw-marks')).toHaveLength(3)

    fireEvent.click(view.container.querySelector('[data-testid="wire"][data-wire-kind="sync"] [data-testid="wire-hit"]')!)
    expect(flowing().map(w => w.getAttribute('data-wire-kind'))).toEqual(['sync'])
    const info = screen.getByRole('dialog', { name: 'Wire details' })
    expect(info).toHaveTextContent('Sync sub wire')
    expect(info).toHaveTextContent('The step waits for it')
    // It is on a field: it can be async, by not waiting for it; the menu says what that means.
    const asAsync = within(info).getByRole('menuitemradio', { name: /Async sub wire/ })
    expect(asAsync).toBeEnabled()
    expect(within(asAsync).queryByTestId('wire-kind-reason')).toBeNull()
    expect(within(asAsync).getByTestId('wire-kind-note')).toHaveTextContent(ASYNC_SIDE_NOTE)
    expect(within(info).getByRole('menuitemradio', { name: /Sync sub wire/ })).toHaveAttribute('aria-checked', 'true')

    fireEvent.keyDown(window, { key: 'Escape' })
    expect(flowing()).toHaveLength(0)
    expect(screen.queryByRole('dialog', { name: 'Wire details' })).not.toBeInTheDocument()
  })

  it('draws a popup path that doesn\'t wait as an async sub wire: violet, dotted, open end, no way back', () => {
    const { graph } = passengers()
    const fill = graph.nodes.find(n => n.id === 'fill')!
    fill.config = { ...fill.config, paths: (fill.config.paths as Array<Record<string, unknown>>).map(p => ({ ...p, wait: false })) }
    const { view } = show(graph)
    const wire = view.container.querySelector('[data-testid="wire"][data-wire-kind="async"]')!
    expect(wire).toBeTruthy()
    const p = wire.querySelector('path')!
    expect([p.getAttribute('stroke'), p.getAttribute('stroke-dasharray')]).toEqual(['rgb(var(--wire-async))', '1 6'])
    expect(screen.queryAllByTestId('side-path-return')).toHaveLength(0)
    expect(screen.getAllByTestId('async-open-end')).toHaveLength(1)
    const port = screen.getByTestId('side-port')
    expect(port).toHaveAttribute('data-wire-kind', 'async')
    expect(port).toHaveTextContent('↯ no wait')
    expect(screen.getAllByTestId('port-row').map(r => r.getAttribute('data-kind'))).toEqual(['async', 'choice'])
    fireEvent.click(wire.querySelector('[data-testid="wire-hit"]')!)
    const info = screen.getByRole('dialog', { name: 'Wire details' })
    expect(info).toHaveAttribute('data-wire-kind', 'async')
    expect(info).toHaveTextContent('Async sub wire')
    expect(within(info).getByRole('menuitemradio', { name: /Async sub wire/ })).toHaveAttribute('aria-checked', 'true')
  })

  it('lets a fillRows popup path be made async from the wire\'s details: it stops waiting, same exit', () => {
    const { graph, click } = passengers()
    const { onChange, view } = show(graph)
    fireEvent.click(view.container.querySelector('[data-testid="wire"][data-wire-kind="sync"] [data-testid="wire-hit"]')!)
    fireEvent.click(within(screen.getByRole('dialog', { name: 'Wire details' })).getByRole('menuitemradio', { name: /Async sub wire/ }))
    const next = onChange.mock.calls.at(-1)![0] as CanvasGraph
    const fill = next.nodes.find(n => n.id === 'fill')!
    expect(fill.config.paths).toEqual([expect.objectContaining({ id: 'p1', field: 'food', wait: false })])
    expect(asyncPathsOf(fill)).toEqual([])
    expect(next.edges).toContainEqual({ from: 'fill', to: click, branch: 'path:p1' })
  })

  it('switches a whole-step sub wire to async from the wire\'s details, keeping its steps', () => {
    const { graph } = passengers()
    const r = addSidePath(graph, 'pick', {}, { type: 'NOTIFY', label: 'Tell me', group: '', config: { message: 'x' } })
    const { onChange, view } = show(r.graph)
    const wire = [...view.container.querySelectorAll('[data-testid="wire"][data-wire-kind="sync"]')]
      .find(w => w.querySelector('[data-testid="wire-hit"]')!.getAttribute('aria-label') === 'Sync sub wire from Choose passenger add-on')!
    fireEvent.click(wire.querySelector('[data-testid="wire-hit"]')!)
    fireEvent.click(within(screen.getByRole('dialog', { name: 'Wire details' })).getByRole('menuitemradio', { name: /Async sub wire/ }))
    const next = onChange.mock.calls.at(-1)![0] as CanvasGraph
    const pick = next.nodes.find(n => n.id === 'pick')!
    expect(pathsOf(pick)).toEqual([])
    expect(asyncPathsOf(pick)).toEqual([{ id: 'a1' }])
    expect(next.edges).toContainEqual({ from: 'pick', to: r.nodeId, branch: 'async:a1' })
  })

  it('keeps a hovered wire in its own colour, and its toolbar can change what it does', () => {
    const { graph } = passengers()
    const { onChange, view } = show(graph)
    const choice = view.container.querySelector('[data-testid="wire"][data-wire-kind="choice"]')!
    fireEvent.mouseEnter(choice.querySelector('[data-testid="wire-hit"]')!)
    // Hovered, the choice wire stays teal: a halo in its colour, not the blue it used to turn.
    const hot = choice.querySelector('[data-testid="wire-hot"]')!
    expect([...hot.querySelectorAll('path')].map(p => p.getAttribute('stroke'))).toEqual(['rgb(var(--wire-choice))', 'rgb(var(--wire-choice))'])

    // Hovering the behaviour icon lists the kinds right there; a click on one changes the wire.
    const icon = screen.getByRole('button', { name: 'Change behaviour: make it a main wire' })
    expect(screen.queryByTestId('wire-kind-flyout')).not.toBeInTheDocument()
    fireEvent.mouseEnter(icon.parentElement!)
    const items = within(screen.getByTestId('wire-kind-flyout')).getAllByRole('menuitemradio')
    expect(items.map(i => [i.getAttribute('data-kind'), i.getAttribute('aria-checked'), (i as HTMLButtonElement).disabled]))
      .toEqual([['main', 'false', false], ['sync', 'false', true], ['async', 'false', false], ['choice', 'true', false]])
    // A kind it can't become says why on hover.
    expect(items[1].getAttribute('title')).toContain('comes back')
    fireEvent.click(items[2])
    expect(screen.queryByRole('dialog', { name: 'Wire details' })).not.toBeInTheDocument()
    const next = onChange.mock.calls.at(-1)![0] as CanvasGraph
    const pick = next.nodes.find(n => n.id === 'pick')!
    expect(asyncPathsOf(pick)).toEqual([{ id: 'a1', choice: 'Insurance' }])
    expect(pick.config.choicePaths).toBeUndefined()
    expect(next.edges).toContainEqual({ from: 'pick', to: 'nominee', branch: 'async:a1' })
  })

  it('changes a wire to the next kind it can be with a click on the behaviour icon', () => {
    const { graph } = passengers()
    const { onChange, view } = show(graph)
    fireEvent.mouseEnter(view.container.querySelector('[data-testid="wire"][data-wire-kind="choice"] [data-testid="wire-hit"]')!)
    // A choice wire can't be sync; after choice comes main, which it can be.
    fireEvent.click(screen.getByRole('button', { name: 'Change behaviour: make it a main wire' }))
    const next = onChange.mock.calls.at(-1)![0] as CanvasGraph
    expect(next.edges.filter(e => e.from === 'pick')).toEqual([{ from: 'pick', to: 'nominee', branch: null }])
  })

  it('draws every wire of a sub thread in its colour, and its way back can be picked and removed', () => {
    const { graph, click } = passengers()
    graph.nodes.push({ ...graph.nodes.find(n => n.id === 'nominee')!, id: 'more', label: 'Ask me' })
    graph.edges.push({ from: click, to: 'more', branch: null })
    const { onChange, view } = show(graph)
    // The wire between the two steps of the popup path is amber and dashed, like its port wire.
    const inner = [...view.container.querySelectorAll('[data-testid="wire"]')]
      .find(w => w.querySelector('[data-testid="wire-hit"]')!.getAttribute('aria-label') === 'Sync sub wire from Click a button in the popup')!
    expect(inner).toBeTruthy()
    expect(inner.getAttribute('data-thread-depth')).toBe('1')
    const line = inner.querySelector('path')!
    expect([line.getAttribute('stroke'), line.getAttribute('stroke-dasharray')]).toEqual(['rgb(var(--wire-sync))', '6 4'])

    fireEvent.click(view.container.querySelector('[data-testid="return-hit"]')!)
    const bar = screen.getByTestId('return-toolbar')
    fireEvent.click(within(bar).getByRole('button', { name: /Delete the way back/ }))
    const next = onChange.mock.calls.at(-1)![0] as CanvasGraph
    expect(pathsOf(next.nodes.find(n => n.id === 'fill')!)[0].wait).toBe(false)
  })

  it('keeps a step dropped on empty canvas exactly where it was dropped', () => {
    const { graph } = passengers()
    const { onChange } = show(graph)
    const board = screen.getByRole('region', { name: 'Workflow wires' })
    const drop = createEvent.drop(board, { dataTransfer: { getData: (t: string) => (t === 'application/x-jizza-node' ? 'NOTIFY' : '') } })
    Object.defineProperty(drop, 'clientX', { value: 900 })
    Object.defineProperty(drop, 'clientY', { value: 1400 })
    fireEvent(board, drop)
    const next = onChange.mock.calls.at(-1)![0] as CanvasGraph
    const added = next.nodes.find(n => !graph.nodes.some(o => o.id === n.id))!
    // Centred on the pointer, on the 8px grid; the board measures 0×0 here, so the point is the client point.
    expect(placedAt(added.config)).toEqual({ x: 776, y: 1360 })
  })

  it('wires a path port by hand, from its port or the step menu', () => {
    const { graph } = passengers()
    graph.edges = graph.edges.filter(e => e.branch !== 'choice:Insurance')
    const { onChange } = show(graph)
    fireEvent.contextMenu(screen.getByRole('button', { name: 'Do something on a device: Choose passenger add-on' }))
    fireEvent.click(screen.getByRole('menuitem', { name: 'Wire “Insurance” to a step' }))
    expect(screen.getByText(/Click the step that comes after “Choose passenger add-on” \(Insurance\)/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Do something on a device: Fill a row for each passenger' }))
    // "fill" leads to "pick", so wiring back to it is refused; "Fill nominee details" is fine.
    expect(onChange).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Notify me: Fill nominee details' }))
    const next = onChange.mock.calls.at(-1)![0] as CanvasGraph
    expect(next.edges).toContainEqual({ from: 'pick', to: 'nominee', branch: 'choice:Insurance' })
  })
})
