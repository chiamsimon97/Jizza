import { describe, expect, it } from 'vitest'
import {
  ASYNC_BROWSER_REASON, POPUP_CLICK, addAsyncPath, addChoicePath, addSidePath, asyncPathsOf, choicePathsOf, fromGraph, setWireKind, wireKindBlock,
  type CanvasGraph,
} from './canvasModel'

const element = { strategies: [{ by: 'css', value: '#x' }] }

/** start → pick (Insurance | No insurance) → pay; Insurance → nominee. */
function flow(nomineeJoins = false): CanvasGraph {
  const g = fromGraph({
    nodes: [
      { id: 'start', type: 'TRIGGER', config: {} },
      { id: 'pick', type: 'DEVICE_ACTION', label: 'Choose add-on', config: {
        preset: 'web', action: 'browser.clickOneOf', version: 1, target: 'sameBrowser',
        inputs: { options: [{ name: 'Insurance', element }, { name: 'No insurance', element }] },
      } },
      { id: 'nominee', type: 'NOTIFY', label: 'Note the nominee', config: { message: 'x' } },
      { id: 'pay', type: 'NOTIFY', label: 'Go to payment', config: { message: 'pay' } },
    ],
    edges: [{ from: 'start', to: 'pick' }, { from: 'pick', to: 'pay' }, ...(nomineeJoins ? [{ from: 'nominee', to: 'pay' }] : [])],
  })
  const c = addChoicePath(g, 'pick', 'Insurance').graph
  return { ...c, edges: [...c.edges, { from: 'pick', to: 'nominee', branch: 'choice:Insurance' }] }
}

describe('changing a wire\'s kind', () => {
  it('turns a choice wire into an async sub wire for that choice, and back', () => {
    const a = setWireKind(flow(), 'pick', 'choice:Insurance', 'async')
    expect(a.error).toBeUndefined()
    expect(a.exit).toBe('async:a1')
    let pick = a.graph.nodes.find(n => n.id === 'pick')!
    expect(asyncPathsOf(pick)).toEqual([{ id: 'a1', choice: 'Insurance' }])
    expect(choicePathsOf(pick)).toEqual([])
    expect(a.graph.edges).toContainEqual({ from: 'pick', to: 'nominee', branch: 'async:a1' })

    const b = setWireKind(a.graph, 'pick', 'async:a1', 'choice')
    expect(b.exit).toBe('choice:Insurance')
    pick = b.graph.nodes.find(n => n.id === 'pick')!
    expect(choicePathsOf(pick)).toEqual(['Insurance'])
    expect(asyncPathsOf(pick)).toEqual([])
    // A removed id is never given out again.
    expect(setWireKind(b.graph, 'pick', 'choice:Insurance', 'async').exit).toBe('async:a2')
  })

  it('refuses, with the reason, what a wire can\'t become', () => {
    // Its steps join the main line again: an async sub wire ends by itself.
    expect(wireKindBlock(flow(true), 'pick', 'choice:Insurance', 'async')).toContain('join the rest of the flow at “Go to payment”')
    expect(setWireKind(flow(true), 'pick', 'choice:Insurance', 'async').error).toContain('Go to payment')
    // Browser steps stay with the main line.
    const browser = flow()
    browser.nodes = browser.nodes.map(n => n.id === 'nominee' ? { ...n, type: 'DEVICE_ACTION', config: { preset: 'web', action: 'browser.click', version: 2, inputs: { element } } } : n)
    expect(wireKindBlock(browser, 'pick', 'choice:Insurance', 'async')).toBe(ASYNC_BROWSER_REASON)
    // The usual exit and the main line stay what they are; sync and choice don't swap.
    expect(wireKindBlock(flow(), 'pick', null, 'async')).toContain('Paths section')
    expect(wireKindBlock(flow(), 'pick', 'choice:Insurance', 'sync')).toContain('comes back')
    // An async sub wire that runs whatever is chosen has no choice to become.
    const any = addAsyncPath(flow(), 'pick', {}, { type: 'NOTIFY', label: 'Log it', group: '', config: { message: 'x' } }).graph
    expect(wireKindBlock(any, 'pick', 'async:a1', 'choice')).toContain('whatever is chosen')
  })

  it('moves a popup path\'s steps onto the main line, right after its step', () => {
    // The IRCTC case: a sync sub wire on a fillRows column can't be a choice (it can be async, by
    // not waiting), and its steps can run on the main line after the step.
    const rows = fromGraph({
      nodes: [
        { id: 'start', type: 'TRIGGER', config: {} },
        { id: 'fill', type: 'DEVICE_ACTION', label: 'Fill a row for each passenger', config: {
          preset: 'web', action: 'browser.fillRows', version: 1, target: 'sameBrowser',
          inputs: { columns: [{ key: 'food', label: 'Food preference', kind: 'select', css: '.f' }], rows: [] },
        } },
        { id: 'next', type: 'NOTIFY', label: 'Choose add-on', config: { message: 'x' } },
      ],
      edges: [{ from: 'start', to: 'fill' }, { from: 'fill', to: 'next' }],
    })
    const side = addSidePath(rows, 'fill', { field: 'food' }, POPUP_CLICK)
    expect(wireKindBlock(side.graph, 'fill', 'path:p1', 'async')).toBeNull()
    expect(wireKindBlock(side.graph, 'fill', 'path:p1', 'choice')).toBeTruthy()
    expect(wireKindBlock(side.graph, 'fill', 'path:p1', 'main')).toBeNull()
    const r = setWireKind(side.graph, 'fill', 'path:p1', 'main')
    expect(r.exit).toBeNull()
    expect(r.graph.nodes.find(n => n.id === 'fill')!.config.paths).toBeUndefined()
    expect(r.graph.edges).toEqual(expect.arrayContaining([
      { from: 'fill', to: side.nodeId, branch: null }, { from: side.nodeId, to: 'next', branch: null },
    ]))
    expect(r.graph.edges.filter(e => e.from === 'fill')).toHaveLength(1)
  })

  it('moves a choice wire\'s steps onto the main line, where they rejoin it or not', () => {
    // Insurance → nominee, nominee ends: nominee now runs after the step, then the usual next step.
    const a = setWireKind(flow(), 'pick', 'choice:Insurance', 'main')
    expect(a.graph.edges.filter(e => e.from === 'pick')).toEqual([{ from: 'pick', to: 'nominee', branch: null }])
    expect(a.graph.edges).toContainEqual({ from: 'nominee', to: 'pay', branch: null })
    expect(choicePathsOf(a.graph.nodes.find(n => n.id === 'pick')!)).toEqual([])
    // nominee → pay already: it simply stays wired there.
    const b = setWireKind(flow(true), 'pick', 'choice:Insurance', 'main')
    expect(b.graph.edges.filter(e => e.to === 'pay')).toEqual([{ from: 'nominee', to: 'pay', branch: null }])
    // Nothing wired to it yet: nothing to move.
    const empty = addChoicePath(flow(), 'pick', 'No insurance').graph
    expect(wireKindBlock(empty, 'pick', 'choice:No insurance', 'main')).toContain('Nothing is wired to it yet')
  })

  it('swaps a whole-step sub wire between sync and async as before', () => {
    const side = addSidePath(flow(), 'pick', {}, POPUP_CLICK)
    expect(wireKindBlock(side.graph, 'pick', 'path:p1', 'async')).toBeNull()
    // A side path with browser steps stays one and doesn't wait; Main and Choice still go as for a side path.
    const noWait = setWireKind(side.graph, 'pick', 'path:p1', 'async')
    expect(noWait.exit).toBe('path:p1')
    expect(wireKindBlock(noWait.graph, 'pick', 'path:p1', 'async')).toBeNull()
    expect(wireKindBlock(noWait.graph, 'pick', 'path:p1', 'choice')).toBeTruthy()
    expect(setWireKind(noWait.graph, 'pick', 'path:p1', 'sync').graph.nodes.find(n => n.id === 'pick')!.config.paths).toEqual([{ id: 'p1', on: 'popup', waitMs: 2000 }])
    const main = setWireKind(noWait.graph, 'pick', 'path:p1', 'main')
    expect(main.exit).toBeNull()
    expect(main.graph.nodes.find(n => n.id === 'pick')!.config.paths).toBeUndefined()
    const tell = addSidePath(flow(), 'pick', {}, { type: 'NOTIFY', label: 'Tell me', group: '', config: { message: 'x' } })
    const r = setWireKind(tell.graph, 'pick', 'path:p1', 'async')
    expect(r.exit).toBe('async:a1')
  })
})
