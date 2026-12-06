import { describe, expect, it } from 'vitest'
import {
  ASYNC_BROWSER_REASON, ASYNC_SIDE_NOTE, POPUP_CLICK, addAsyncPath, addNode, addSidePath, applyStepEdit, asyncPathChain, asyncPathsOf, exitsOf,
  fromGraph, isSidePathStep, issues, mainExitsOf, pathsOf, removeAsyncPath, setSubWireMode, subWireModeBlock, subWireModeNote, subWireOf, wireKindIn, wireKindOf,
  type CanvasGraph, type PaletteEntry,
} from './canvasModel'
import { exitLabel } from './canvasParts'
import { runState } from './runState'
import { sideChains, wiresLayout } from './wiresModel'
import type { RunDto } from '@/types'

const element = { strategies: [{ by: 'css', value: '#x' }] }
const NOTE: PaletteEntry = { type: 'NOTIFY', label: 'Note the add-on', group: '', config: { message: 'Add-on chosen' } }
const SHEET: PaletteEntry = { type: 'HTTP_REQUEST', label: 'Add a row to my sheet', group: '', config: { method: 'POST', url: 'https://x.test' } }

function flow(): CanvasGraph {
  return fromGraph({
    nodes: [
      { id: 'start', type: 'TRIGGER', config: {} },
      { id: 'ask', type: 'APPROVAL', label: 'OK to book?', config: {} },
      {
        id: 'pick', type: 'DEVICE_ACTION', label: 'Choose passenger add-on', config: {
          preset: 'web', action: 'browser.clickOneOf', version: 1, target: 'sameBrowser',
          inputs: { options: [{ name: 'Insurance', element }, { name: 'No insurance', element }] },
        },
      },
      { id: 'pay', type: 'NOTIFY', label: 'Go to payment', config: { message: 'pay' } },
      { id: 'end', type: 'END', config: {} },
    ],
    edges: [
      { from: 'start', to: 'ask' }, { from: 'ask', to: 'pick', branch: 'approved' }, { from: 'pick', to: 'pay' }, { from: 'pay', to: 'end' },
    ],
  })
}

describe('async sub wires', () => {
  it('can be added to any step but Start and End, each with its own port after the step\'s own exits', () => {
    let g = flow()
    const a = addAsyncPath(g, 'ask', {}, NOTE)
    g = a.graph
    const ask = g.nodes.find(n => n.id === 'ask')!
    expect(asyncPathsOf(ask)).toEqual([{ id: 'a1' }])
    expect(exitsOf(ask)).toEqual(['approved', 'rejected', 'async:a1'])
    expect(mainExitsOf(ask)).toEqual(['approved', 'rejected'])
    expect(g.edges).toContainEqual({ from: 'ask', to: a.nodeId, branch: 'async:a1' })
    expect(exitLabel('async:a1', ask)).toBe('When the step finishes')
    expect(wireKindOf('async:a1')).toBe('async')
    expect(wireKindOf('path:p1')).toBe('sync')
    expect(wireKindOf('choice:X')).toBe('choice')
    expect(wireKindOf(null)).toBe('main')
    for (const id of ['start', 'end']) {
      expect(addAsyncPath(g, id).pathId).toBe('')
      expect(exitsOf(g.nodes.find(n => n.id === id)!).some(b => String(b).startsWith('async:'))).toBe(false)
    }
    expect(issues(g)).toEqual([])
  })

  it('fires on a choice only on choice steps, and never reuses an id', () => {
    let g = addAsyncPath(flow(), 'pick', { choice: ' Insurance ' }, NOTE).graph
    g = addAsyncPath(g, 'pick', {}, SHEET).graph
    const pick = () => g.nodes.find(n => n.id === 'pick')!
    expect(asyncPathsOf(pick())).toEqual([{ id: 'a1', choice: 'Insurance' }, { id: 'a2' }])
    expect(exitLabel('async:a1', pick())).toBe('When “Insurance” is chosen')
    // On a step that chooses nothing, the choice is dropped.
    expect(asyncPathsOf(addAsyncPath(flow(), 'pay', { choice: 'Insurance' }).graph.nodes.find(n => n.id === 'pay'))).toEqual([{ id: 'a1' }])

    const chain = asyncPathChain(g, 'pick', 'a2')
    expect(chain).toHaveLength(1)
    g = removeAsyncPath(g, 'pick', 'a2')
    expect(asyncPathsOf(pick())).toEqual([{ id: 'a1', choice: 'Insurance' }])
    expect(g.nodes.some(n => n.id === chain[0])).toBe(false)
    expect(g.edges.some(e => e.branch === 'async:a2')).toBe(false)
    // a2 was given out once: the next one is a3.
    expect(addAsyncPath(g, 'pick').pathId).toBe('a3')
    g = removeAsyncPath(g, 'pick', 'a1')
    expect(pick().config.asyncPaths).toBeUndefined()
    expect(addAsyncPath(g, 'pick').pathId).toBe('a3')
  })

  it('lets its steps end without a next step, beside their step, with an open end', () => {
    const a = addAsyncPath(flow(), 'pay', {}, NOTE)
    const g = a.graph
    expect(isSidePathStep(g, a.nodeId!)).toBe(true)
    expect(subWireOf(g, a.nodeId!)).toEqual({ parent: 'pay', pathId: 'a1', index: 0, kind: 'async' })
    expect(sideChains(g).get(a.nodeId!)).toMatchObject({ parent: 'pay', kind: 'async', exit: 'async:a1' })
    const at = wiresLayout(g).at
    expect(at.get(a.nodeId!)!.x).toBeGreaterThan(at.get('pay')!.x)
    // A new step joins the main line, not the end of the sub wire.
    const added = addNode(g, 'NOTIFY', at.get(a.nodeId!)!.x, at.get(a.nodeId!)!.y + 40)
    expect(added.graph.edges.some(e => e.from === a.nodeId)).toBe(false)
  })

  it('flags what the engine refuses: browser steps, steps reached another way, paths of its own', () => {
    // Any browser step, whatever its target: the main line goes on using the browser.
    let a = addAsyncPath(flow(), 'pay', {}, { ...POPUP_CLICK, config: { ...POPUP_CLICK.config, target: 'newSession', inputs: { element } } })
    expect(issues(a.graph).map(i => i.message)).toContainEqual(expect.stringContaining(ASYNC_BROWSER_REASON))

    a = addAsyncPath(flow(), 'pay', {}, NOTE)
    let g: CanvasGraph = { ...a.graph, edges: [...a.graph.edges, { from: 'ask', to: a.nodeId!, branch: 'rejected' }] }
    expect(issues(g).map(i => i.message)).toContainEqual(expect.stringContaining('also reached another way'))

    a = addAsyncPath(flow(), 'pay', {}, NOTE)
    g = addAsyncPath(a.graph, a.nodeId!, {}, SHEET).graph
    expect(issues(g).map(i => i.message)).toContainEqual(expect.stringContaining('is on an async sub wire, so it can\'t have paths of its own'))

    g = { ...flow(), nodes: flow().nodes.map(n => (n.id === 'pay' ? { ...n, config: { ...n.config, asyncPaths: [{ id: 'a1', choice: 'Insurance' }] } } : n)) }
    expect(issues(g).map(i => i.message)).toContainEqual(expect.stringContaining('is for a choice, but the step doesn\'t choose one'))
    g = { ...flow(), nodes: flow().nodes.map(n => (n.id === 'end' ? { ...n, config: { asyncPaths: [{ id: 'a1' }] } } : n)) }
    expect(issues(g).map(i => i.message)).toContainEqual('"End the run" can\'t start async sub wires.')
  })

  it('switches a whole-step sub wire between sync and async, keeping its steps', () => {
    const side = addSidePath(flow(), 'pick', { label: 'Note it' }, NOTE)
    let g = side.graph
    // Sync → async: the entry moves to asyncPaths and the wire's exit is renamed.
    const r = setSubWireMode(g, 'pick', 'path:p1', 'async')
    expect(r.error).toBeUndefined()
    expect(r.exit).toBe('async:a1')
    g = r.graph
    let pick = g.nodes.find(n => n.id === 'pick')!
    expect(pathsOf(pick)).toEqual([])
    expect(asyncPathsOf(pick)).toEqual([{ id: 'a1', label: 'Note it' }])
    expect(g.edges).toContainEqual({ from: 'pick', to: side.nodeId, branch: 'async:a1' })
    expect(asyncPathChain(g, 'pick', 'a1')).toEqual([side.nodeId])
    // Async → sync is refused: a sync sub wire can only hold browser steps.
    expect(setSubWireMode(g, 'pick', 'async:a1', 'sync').error).toMatch(/can only hold browser steps/)
    // With a browser step on it instead, it can go back to sync, under a new side path id.
    g = { ...g, nodes: g.nodes.map(n => (n.id === side.nodeId ? { ...n, type: 'DEVICE_ACTION' as const, config: { ...POPUP_CLICK.config, inputs: { element } } } : n)) }
    expect(subWireModeBlock(g, 'pick', 'async:a1', 'async')).toBeNull()
    const back = setSubWireMode(g, 'pick', 'async:a1', 'sync')
    expect(back.exit).toBe('path:p2')
    pick = back.graph.nodes.find(n => n.id === 'pick')!
    expect(pathsOf(pick)).toEqual([{ id: 'p2', on: 'popup', waitMs: 2000, label: 'Note it' }])
    expect(asyncPathsOf(pick)).toEqual([])
    expect(back.graph.edges).toContainEqual({ from: 'pick', to: side.nodeId, branch: 'path:p2' })
    // ...and while it holds a browser step, async keeps it a side path that doesn't wait.
    const again = setSubWireMode(back.graph, 'pick', 'path:p2', 'async')
    expect(again.error).toBeUndefined()
    expect(again.exit).toBe('path:p2')
    expect(pathsOf(again.graph.nodes.find(n => n.id === 'pick'))[0].wait).toBe(false)
  })

  it('makes a popup path on a field async by not waiting for it, and back, keeping its exit', () => {
    const g = fromGraph({
      nodes: [
        { id: 'start', type: 'TRIGGER', config: {} },
        { id: 'fill', type: 'DEVICE_ACTION', label: 'Fill', config: { preset: 'web', action: 'browser.fillRows', inputs: { columns: [{ key: 'food', label: 'Food' }], rows: [] } } },
      ],
      edges: [{ from: 'start', to: 'fill' }],
    })
    const side = addSidePath(g, 'fill', { field: 'food' }, POPUP_CLICK)
    expect(subWireModeBlock(side.graph, 'fill', 'path:p1', 'async')).toBeNull()
    expect(subWireModeNote(side.graph, 'fill', 'path:p1', 'async')).toBe(ASYNC_SIDE_NOTE)
    const r = setSubWireMode(side.graph, 'fill', 'path:p1', 'async')
    expect(r.error).toBeUndefined()
    expect(r.exit).toBe('path:p1')
    const fill = r.graph.nodes.find(n => n.id === 'fill')!
    expect((fill.config.paths as Array<Record<string, unknown>>)[0].wait).toBe(false)
    expect(asyncPathsOf(fill)).toEqual([])
    expect(r.graph.edges).toContainEqual({ from: 'fill', to: side.nodeId, branch: 'path:p1' })
    expect(wireKindIn(fill, 'path:p1')).toBe('async')
    expect(wireKindOf('path:p1')).toBe('sync')
    expect(issues(r.graph).map(i => i.message).filter(m => m.includes('side path') || m.includes('async'))).toEqual([])
    // Back to sync: wait is dropped.
    const back = setSubWireMode(r.graph, 'fill', 'path:p1', 'sync')
    expect(back.exit).toBe('path:p1')
    const raw = (back.graph.nodes.find(n => n.id === 'fill')!.config.paths as Array<Record<string, unknown>>)[0]
    expect('wait' in raw).toBe(false)
    expect(wireKindIn(back.graph.nodes.find(n => n.id === 'fill'), 'path:p1')).toBe('sync')
  })

  it('still turns a whole-step side path with no steps into a real async sub wire', () => {
    const side = addSidePath(flow(), 'pick', { label: 'Later' })
    expect(subWireModeNote(side.graph, 'pick', 'path:p1', 'async')).toBeNull()
    const r = setSubWireMode(side.graph, 'pick', 'path:p1', 'async')
    expect(r.exit).toBe('async:a1')
    const pick = r.graph.nodes.find(n => n.id === 'pick')!
    expect(pathsOf(pick)).toEqual([])
    expect(asyncPathsOf(pick)).toEqual([{ id: 'a1', label: 'Later' }])
  })

  it('allows async for a side path on a field, and refuses sync for a non-browser step or a choice', () => {
    const g = fromGraph({
      nodes: [
        { id: 'start', type: 'TRIGGER', config: {} },
        { id: 'fill', type: 'DEVICE_ACTION', label: 'Fill', config: { preset: 'web', action: 'browser.fillRows', inputs: { columns: [{ key: 'food', label: 'Food' }], rows: [] } } },
      ],
      edges: [{ from: 'start', to: 'fill' }],
    })
    const field = addSidePath(g, 'fill', { field: 'food' }, NOTE).graph
    expect(subWireModeBlock(field, 'fill', 'path:p1', 'async')).toBeNull()

    const nonBrowser = addAsyncPath(flow(), 'pay', {}, NOTE).graph
    expect(subWireModeBlock(nonBrowser, 'pay', 'async:a1', 'sync')).toMatch(/runs inside a browser step/)
    const choice = addAsyncPath(flow(), 'pick', { choice: 'Insurance' }).graph
    expect(subWireModeBlock(choice, 'pick', 'async:a1', 'sync')).toMatch(/fires only when “Insurance” is chosen/)
    expect(subWireModeBlock(choice, 'pick', 'choice:Insurance', 'async')).toBeTruthy()
  })

  it('keeps an edited copy\'s async sub wire steps, and drops the ones it removed', () => {
    const a = addAsyncPath(flow(), 'pay', {}, NOTE)
    expect(applyStepEdit(flow(), a.graph, 'pay').nodes.some(n => n.id === a.nodeId)).toBe(true)
    const removed = removeAsyncPath(a.graph, 'pay', 'a1')
    expect(applyStepEdit(a.graph, removed, 'pay').nodes.some(n => n.id === a.nodeId)).toBe(false)
  })
})

describe('async sub wires in a run', () => {
  const a = addAsyncPath(flow(), 'pay', {}, NOTE)
  const more = addAsyncPath(a.graph, 'ask', {}, SHEET)
  const g = more.graph
  const run = (status: string, steps: Array<[string, string]>, currentNode?: string) =>
    runState({ status, currentNode, steps: steps.map(([nodeId, s]) => ({ nodeId, status: s })) } as unknown as RunDto, 'start', g)

  it('shows its steps as normal run steps: done, skipped, or not yet', () => {
    expect(run('DONE', [['ask', 'DONE'], ['pay', 'DONE'], [a.nodeId!, 'DONE']]).nodes.get(a.nodeId!)).toBe('done')
    // The run is over and it has no record: it did not run.
    expect(run('DONE', [['ask', 'DONE'], ['pay', 'DONE']]).nodes.get(a.nodeId!)).toBe('skipped')
    // Its step was skipped: so was it.
    expect(run('RUNNING', [['ask', 'DONE'], ['pay', 'SKIPPED']], 'end').nodes.get(a.nodeId!)).toBe('skipped')
    // The run goes on: it may still be to come.
    expect(run('RUNNING', [['ask', 'DONE'], ['pay', 'DONE']], 'end').nodes.has(a.nodeId!)).toBe(false)
  })

  it('marks a failed sub thread step, without stopping the run there', () => {
    const state = run('RUNNING', [['ask', 'DONE'], [more.nodeId!, 'FAILED'], ['pick', 'DONE']], 'pay')
    expect(state.nodes.get(more.nodeId!)).toBe('failed')
    expect(state.subFailed.has(more.nodeId!)).toBe(true)
    expect(state.nodes.get('pay')).toBe('running')
    expect(state.live).toBe(true)
    // A failed main line step is not a sub thread's.
    expect(run('FAILED', [['ask', 'DONE'], ['pick', 'FAILED']]).subFailed.size).toBe(0)
  })
})
