import { describe, expect, it } from 'vitest'
import { POPUP_CLICK, addSidePath, fromGraph, threadOf, wireThread, type CanvasGraph } from './canvasModel'
import { rewireTargets } from './wiresModel'

/** start → fill → next; fill's Food popup path: click → more (a second step on the sub thread). */
function flow(): { graph: CanvasGraph; click: string } {
  const base = fromGraph({
    nodes: [
      { id: 'start', type: 'TRIGGER', config: {} },
      { id: 'fill', type: 'DEVICE_ACTION', label: 'Fill a row for each passenger', config: {
        preset: 'web', action: 'browser.fillRows', version: 1, target: 'sameBrowser',
        inputs: { columns: [{ key: 'food', label: 'Food preference', kind: 'select', css: '.f' }], rows: [] },
      } },
      { id: 'next', type: 'NOTIFY', label: 'Choose add-on', config: { message: 'x' } },
      { id: 'more', type: 'NOTIFY', label: 'Ask me', config: { message: 'x' } },
      { id: 'loose', type: 'NOTIFY', label: 'Not wired yet', config: { message: 'x' } },
    ],
    edges: [{ from: 'start', to: 'fill' }, { from: 'fill', to: 'next' }],
  })
  const side = addSidePath(base, 'fill', { field: 'food' }, POPUP_CLICK)
  const graph = { ...side.graph, edges: [...side.graph.edges, { from: side.nodeId!, to: 'more', branch: null }] }
  return { graph, click: side.nodeId! }
}

describe('sub threads', () => {
  it('knows which sub thread a step and a wire are on, and how deep', () => {
    const { graph, click } = flow()
    expect(threadOf(graph, 'more')).toMatchObject({ kind: 'sync', depth: 1, parent: 'fill', exit: 'path:p1' })
    expect(threadOf(graph, 'next')).toBeNull()
    // The port wire and the wire between two of its steps both belong to the sub thread.
    expect(wireThread(graph, { from: 'fill', branch: 'path:p1' })).toEqual({ kind: 'sync', depth: 1 })
    expect(wireThread(graph, { from: click, branch: null })).toEqual({ kind: 'sync', depth: 1 })
    expect(wireThread(graph, { from: 'fill', branch: null })).toBeNull()
  })

  it('keeps a sub thread to itself when wiring', () => {
    const { graph, click } = flow()
    // From a step on the sub thread: only a step on no line yet; never back into the main line.
    const fromSub = rewireTargets(graph, 'more', null)
    expect(fromSub.has('loose')).toBe(true)
    expect(fromSub.has('next')).toBe(false)
    expect(fromSub.has('fill')).toBe(false)
    // From the main line: nothing may lead into a step of the sub thread.
    const fromMain = rewireTargets(graph, 'next', null)
    expect(fromMain.has(click)).toBe(false)
    expect(fromMain.has('more')).toBe(false)
    expect(fromMain.has('loose')).toBe(true)
  })
})
