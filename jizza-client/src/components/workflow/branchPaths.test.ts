import { describe, expect, it } from 'vitest'
import {
  POPUP_CLICK, addChoicePath, addNode, addSidePath, applyStepEdit, choicePathsOf, choicesOf, exitsOf, fromGraph, isSidePathStep,
  issues, mainExitsOf, pathFieldsOf, pathsOf, removeChoicePath, removeSidePath, sidePathChain, sidePathOf, updateSidePath,
  type CanvasGraph,
} from './canvasModel'
import { exitLabel } from './canvasParts'
import { runState } from './runState'
import { CARD_W, dropOnStep, exitPoint, sideChains, wiresLayout } from './wiresModel'
import type { RunDto } from '@/types'

const element = { strategies: [{ by: 'css', value: '#x' }] }

/** The IRCTC case: a passenger form filled row by row, then a choice of add-on. */
function irctc(): CanvasGraph {
  return fromGraph({
    nodes: [
      { id: 'start', type: 'TRIGGER', config: {} },
      {
        id: 'fill', type: 'DEVICE_ACTION', label: 'Fill a row for each passenger', config: {
          preset: 'web', action: 'browser.fillRows', version: 1, target: 'sameBrowser',
          inputs: {
            columns: [
              { key: 'name', label: 'Name', kind: 'text', css: '.n' },
              { key: 'food', label: 'Food preference', kind: 'select', css: '.f' },
            ],
            rows: [{ name: 'A', food: 'Veg' }, { name: 'B', food: 'Non Veg' }, { name: '{{ input.x }}', food: '{{ input.food }}' }],
          },
        },
      },
      {
        id: 'pick', type: 'DEVICE_ACTION', label: 'Choose passenger add-on', config: {
          preset: 'web', action: 'browser.clickOneOf', version: 1, target: 'sameBrowser',
          inputs: { options: [{ name: 'Insurance', element }, { name: 'No insurance', element }] },
        },
      },
      { id: 'end', type: 'END', config: {} },
    ],
    edges: [{ from: 'start', to: 'fill' }, { from: 'fill', to: 'pick' }, { from: 'pick', to: 'end' }],
  })
}

describe('branch paths', () => {
  it('lists the fields and choices a step can have paths on', () => {
    const g = irctc()
    const fill = g.nodes.find(n => n.id === 'fill')!
    expect(pathFieldsOf(fill)).toEqual([
      { key: 'name', label: 'Name', options: ['A', 'B'] },
      { key: 'food', label: 'Food preference', options: ['Veg', 'Non Veg'] },
    ])
    expect(choicesOf(g.nodes.find(n => n.id === 'pick'))).toEqual(['Insurance', 'No insurance'])
    expect(choicesOf(fill)).toEqual([])
    const form = { type: 'DEVICE_ACTION' as const, config: { action: 'browser.fillForm', inputs: { fields: [{ label: 'Email', value: 'a@b' }, { value: 'x' }] } } }
    expect(pathFieldsOf(form).map(f => [f.key, f.label])).toEqual([['0', 'Email'], ['1', 'Field 2']])
    const layer = { type: 'DEVICE_ACTION' as const, config: { action: 'browser.fillLayer', inputs: { fields: [{ id: 'f1', label: 'Meal', options: ['Veg', 'Non Veg'] }] } } }
    expect(pathFieldsOf(layer)).toEqual([{ key: 'f1', label: 'Meal', options: ['Veg', 'Non Veg'] }])
    const select = { type: 'DEVICE_ACTION' as const, config: { action: 'browser.selectOption', inputs: { options: ['Small', 'Large'] } } }
    expect(choicesOf(select)).toEqual(['Small', 'Large'])
  })

  it('adds a side path with a popup click: a port after the usual exit, never wired as a main exit', () => {
    const r = addSidePath(irctc(), 'fill', { field: 'food' }, POPUP_CLICK)
    const fill = r.graph.nodes.find(n => n.id === 'fill')!
    expect(r.pathId).toBe('p1')
    expect(pathsOf(fill)).toEqual([{ id: 'p1', field: 'food', on: 'popup', waitMs: 2000 }])
    expect(exitsOf(fill)).toEqual([null, 'path:p1'])
    expect(mainExitsOf(fill)).toEqual([null])
    const click = r.graph.nodes.find(n => n.id === r.nodeId)!
    expect(click).toMatchObject({ label: 'Click a button in the popup', config: { action: 'browser.click', target: 'sameBrowser' } })
    expect(r.graph.edges).toContainEqual({ from: 'fill', to: click.id, branch: 'path:p1' })
    expect(sidePathOf(r.graph, click.id)).toEqual({ parent: 'fill', pathId: 'p1', index: 0 })
    expect(isSidePathStep(r.graph, click.id)).toBe(true)
    expect(isSidePathStep(r.graph, 'pick')).toBe(false)
    expect(exitLabel('path:p1', fill)).toBe('Food preference · if a popup shows')
  })

  it('names side and choice ports by field, value and choice', () => {
    let g = addSidePath(irctc(), 'fill', { field: 'food', value: 'Non Veg' }).graph
    g = addSidePath(g, 'fill', { on: 'always' }).graph
    g = addChoicePath(g, 'pick', 'Insurance').graph
    const fill = g.nodes.find(n => n.id === 'fill')!
    expect(exitLabel('path:p1', fill)).toBe('Food preference = Non Veg')
    expect(exitLabel('path:p2', fill)).toBe('The whole step · always')
    expect(exitLabel('choice:Insurance', g.nodes.find(n => n.id === 'pick'))).toBe('Insurance')
    g = updateSidePath(g, 'fill', 'p1', { label: 'Food popup', waitMs: 99999 })
    const p1 = pathsOf(g.nodes.find(n => n.id === 'fill'))[0]
    expect(p1.waitMs).toBe(10000)
    expect(exitLabel('path:p1', g.nodes.find(n => n.id === 'fill'))).toBe('Food popup')
  })

  it('never reuses a removed side path\'s id, and removes its steps with it', () => {
    let r = addSidePath(irctc(), 'fill', { field: 'food' }, POPUP_CLICK)
    const first = r.nodeId!
    let g = addNode(r.graph, POPUP_CLICK, 0, 0, first).graph
    expect(sidePathChain(g, 'fill', 'p1')).toHaveLength(2)
    r = addSidePath(g, 'fill', { field: 'name' })
    expect(r.pathId).toBe('p2')
    g = removeSidePath(r.graph, 'fill', 'p2')
    g = removeSidePath(g, 'fill', 'p1')
    expect(g.nodes.map(n => n.id)).toEqual(['start', 'fill', 'pick', 'end'])
    expect(g.edges.filter(e => e.from === 'fill')).toEqual([{ from: 'fill', to: 'pick', branch: null }])
    expect(pathsOf(g.nodes.find(n => n.id === 'fill'))).toEqual([])
    expect(addSidePath(g, 'fill', {}).pathId).toBe('p3')
  })

  it('gives a choice its own exit and takes it away, leaving the steps on it on the canvas', () => {
    const r = addChoicePath(irctc(), 'pick', 'Insurance', 'NOTIFY')
    const pick = r.graph.nodes.find(n => n.id === 'pick')!
    expect(choicePathsOf(pick)).toEqual(['Insurance'])
    expect(exitsOf(pick)).toEqual([null, 'choice:Insurance'])
    expect(mainExitsOf(pick)).toEqual([null])
    expect(r.graph.edges).toContainEqual({ from: 'pick', to: r.nodeId, branch: 'choice:Insurance' })
    const g = removeChoicePath(r.graph, 'pick', 'Insurance')
    expect(exitsOf(g.nodes.find(n => n.id === 'pick')!)).toEqual([null])
    expect(g.nodes.some(n => n.id === r.nodeId)).toBe(true)
    expect(g.edges.some(e => e.to === r.nodeId)).toBe(false)
  })

  it('does not wire new steps after a side path, which goes back to its step', () => {
    const r = addSidePath(irctc(), 'fill', { field: 'food' }, POPUP_CLICK)
    // "pick" leads to end; only the side path's step has a free exit, and it must not be used.
    const added = addNode(r.graph, 'NOTIFY', 0, 0)
    expect(added.graph.edges.some(e => e.from === r.nodeId)).toBe(false)
    // Dropping on the step adds after its usual exit, not onto the empty side path port.
    const g = addSidePath(irctc(), 'fill', { field: 'food' }).graph
    const dropped = dropOnStep(g, 'fill', 'NOTIFY')!
    expect(dropped.graph.edges.some(e => e.branch === 'path:p1')).toBe(false)
  })

  it('flags side path steps that are not browser steps, an always path with no value, and stale ports', () => {
    let g = addSidePath(irctc(), 'fill', { field: 'food', on: 'always' }, 'NOTIFY').graph
    const messages = issues(g).map(i => i.message)
    expect(messages.some(m => m.includes('can only hold browser steps'))).toBe(true)
    expect(messages.some(m => m.includes('needs the value it runs for'))).toBe(true)
    g = { ...irctc(), edges: [...irctc().edges, { from: 'pick', to: 'end', branch: 'choice:Gone' }] }
    expect(issues(g).map(i => i.message)).toContain('"Choose passenger add-on" has a connection from a path that no longer exists.')
    // A valid side path is no problem, and its last step's missing exit is not either: only the
    // placeholder click still needs its button picked.
    expect(issues(addSidePath(irctc(), 'fill', { field: 'food' }, POPUP_CLICK).graph).map(i => i.message)).toEqual(['Pick the element this step works on.'])
  })

  it('keeps steps the step settings add on a path, and drops a removed side path\'s steps', () => {
    const before = irctc()
    const edited = addSidePath(before, 'fill', { field: 'food' }, POPUP_CLICK)
    const saved = applyStepEdit(before, edited.graph, 'fill')
    expect(saved.nodes.some(n => n.id === edited.nodeId)).toBe(true)
    expect(saved.edges).toContainEqual({ from: 'fill', to: edited.nodeId, branch: 'path:p1' })
    const removed = applyStepEdit(saved, removeSidePath(saved, 'fill', 'p1'), 'fill')
    expect(removed.nodes.some(n => n.id === edited.nodeId)).toBe(false)
  })

  it('lays a side path out beside its step with its ports on the right edge', () => {
    let r = addSidePath(irctc(), 'fill', { field: 'food' }, POPUP_CLICK)
    const g = addChoicePath(r.graph, 'pick', 'Insurance').graph
    r = { ...r, graph: g }
    const layout = wiresLayout(g)
    const fill = layout.at.get('fill')!
    const click = layout.at.get(r.nodeId!)!
    expect(click.x).toBeGreaterThan(fill.x)
    expect(sideChains(g).get(r.nodeId!)).toEqual({ parent: 'fill', pathId: 'p1', index: 0, kind: 'path', exit: 'path:p1' })
    const fillNode = g.nodes.find(n => n.id === 'fill')!
    // The port sits on the right edge, level with the path's row under the card's head; the path's
    // first step starts just below it, so the wire leaves the port level.
    const port = exitPoint(exitsOf(fillNode), fill, 'path:p1')
    expect(port).toEqual([fill.x + CARD_W, fill.y + 76 + 13])
    expect(click.y).toBe(port[1] + 22)
    // The card grows a row for the path, and the usual exit stays at its bottom.
    expect(exitPoint(exitsOf(fillNode), fill, null)).toEqual([fill.x + CARD_W / 2, fill.y + 76 + 26 + 8])
    // "pick" still sits below "fill" in the main flow.
    expect(layout.at.get('pick')!.y).toBeGreaterThan(fill.y)
  })

  it('shows a side path step skipped when its step ran and it did not', () => {
    const r = addSidePath(irctc(), 'fill', { field: 'food' }, POPUP_CLICK)
    const run = { status: 'DONE', steps: [{ nodeId: 'fill', status: 'DONE' }] } as unknown as RunDto
    expect(runState(run, 'start', r.graph).nodes.get(r.nodeId!)).toBe('skipped')
    const ran = { status: 'DONE', steps: [{ nodeId: 'fill', status: 'DONE' }, { nodeId: r.nodeId, status: 'DONE' }] } as unknown as RunDto
    expect(runState(ran, 'start', r.graph).nodes.get(r.nodeId!)).toBe('done')
  })
})

describe('side paths that run before their field is set', () => {
  it('reads, keeps and names a before path, and needs no value for it', async () => {
    const { fromGraph, addSidePath, updateSidePath, pathsOf, sidePathLabel, issues } = await import('./canvasModel')
    const g = fromGraph({
      nodes: [
        { id: 'start', type: 'TRIGGER', config: {} },
        { id: 'fill', type: 'DEVICE_ACTION', label: 'Fill rows', config: { preset: 'web', action: 'browser.fillRows', version: 1, target: 'sameBrowser',
          inputs: { columns: [{ key: 'food', label: 'Food preference', kind: 'select', css: '.f' }], rows: [] } } },
      ],
      edges: [{ from: 'start', to: 'fill' }],
    })
    const added = addSidePath(g, 'fill', { field: 'food', on: 'popup' }).graph
    const before = updateSidePath(added, 'fill', 'p1', { when: 'before', on: 'always' })
    const path = pathsOf(before.nodes.find(n => n.id === 'fill'))[0]
    expect(path).toMatchObject({ when: 'before', on: 'always', field: 'food' })
    expect(sidePathLabel(before.nodes.find(n => n.id === 'fill'), path)).toBe('Food preference · before it is set')
    expect(issues(before).some(i => i.message.includes('needs the value'))).toBe(false)
    const back = updateSidePath(before, 'fill', 'p1', { when: undefined, on: 'popup' })
    expect(pathsOf(back.nodes.find(n => n.id === 'fill'))[0].when).toBeUndefined()
  })
})
