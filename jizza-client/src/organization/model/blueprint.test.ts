import { describe, expect, it } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { useState } from 'react'
import { useHistory } from '@/components/workflow/history'
import { autoAlign, keepPlaces, placedAt, wiresLayout } from '@/components/workflow/wiresModel'
import type { BpGraph } from '@/organization/blueprintTypes'
import {
  BOARD_RULES, addAfter, connect, decodeGraph, deleteStep, dropOnStep, exitsOf, fieldsBefore, fieldsBeside, insertOnEdge, missingRefs, newStep, needsUnit,
  pruneVisibility, routeRows, ruleFor, sendBackChoices, setCases, settle, stepSummary, targetText, wireAt, wireTargets, whyNot, type OrgNames,
} from './blueprint'
import { FEATURE_START, edge, featureGraph, field, node, stage } from './blueprintFixtures'

const names: OrgNames = {
  unit: id => ({ 'u-eng': { name: 'Engineering', active: true }, 'u-back': { name: 'Backend', active: true }, 'u-old': { name: 'Old', active: false } })[id],
  seat: id => (id === 's-lead' ? { title: 'Team Head', unitName: 'Backend' } : undefined),
}
const feature = () => decodeGraph(featureGraph())
const small = (): BpGraph => ({
  nodes: [node('start', 'start', 'Start'), stage('a', 'A', 'u-eng', 'head_of_unit'), node('done', 'hand_back', 'Hand back')],
  edges: [edge('start', 'a'), edge('a', 'done')],
})

describe('reading a graph from the server', () => {
  it('names the paths of a Side by side step that arrive unnamed, and leaves everything else as it is', () => {
    const g = feature()
    expect(g.edges.filter(e => e.from === 's1').map(e => e.branch)).toEqual(['a', 'b'])
    expect(g.nodes.find(n => n.id === 's1')!.config.lanes).toBe(3)
    expect(g.nodes.find(n => n.id === 'pm')!.config.sendBackTo).toEqual(['start'])
    expect(g.edges.find(e => e.from === 'pm')!.branch).toBeNull()
  })

  it('ignores steps of a kind it does not know and edges without names, instead of failing', () => {
    const g = decodeGraph({ nodes: [{ id: 'x', kind: 'dragon' }, { id: 'start', kind: 'start', label: 'Start' }], edges: [{ from: 'start' }] })
    expect(g.nodes.map(n => n.id)).toEqual(['start'])
    expect(decodeGraph(null)).toEqual({ nodes: [], edges: [] })
  })

  it('settles to the same graph when nothing needs naming', () => {
    const g = feature()
    expect(settle(g)).toBe(g)
  })
})

describe('exits', () => {
  it('gives a Choose path one exit per case and an otherwise, a Side by side one more than its wires, and Hand back none', () => {
    const choose = node('c', 'choose_path', 'C', { cases: [{ id: 'yes', label: 'Yes', condition: 'x' }, { id: 'no', label: 'No', condition: 'y' }] })
    expect(exitsOf(choose)).toEqual(['yes', 'no', 'else'])
    expect(exitsOf(feature().nodes.find(n => n.id === 's1')!)).toEqual(['a', 'b', 'c'])
    expect(exitsOf(node('d', 'hand_back', 'D'))).toEqual([])
    expect(exitsOf(node('s', 'stage', 'S'))).toEqual([null])
  })
})

describe('adding steps', () => {
  it('adds a step on a free exit, wired from it, named so that no two share a label', () => {
    const g = small()
    const first = insertOnEdge(g, wireAt(g, 'a', null)!, 'stage')!
    expect(first.graph.nodes.find(n => n.id === first.id)!.label).toBe('Stage 2')
    const tail = addAfter(first.graph, first.id, null, 'notify')
    expect(tail).toBeNull() // that exit already leads on
    const loose = addAfter({ ...g, edges: g.edges.filter(e => e.from !== 'a') }, 'a', null, 'notify')!
    expect(loose.graph.edges).toContainEqual({ from: 'a', to: loose.id, branch: null })
  })

  it('puts a step between two on a wire, so the wire goes to it and it goes on', () => {
    const g = small()
    const r = insertOnEdge(g, wireAt(g, 'a', null)!, 'gate')!
    expect(r.graph.edges).toContainEqual({ from: 'a', to: r.id, branch: null })
    expect(r.graph.edges).toContainEqual({ from: r.id, to: 'done', branch: null })
    expect(r.graph.edges).toHaveLength(3)
    expect(insertOnEdge(g, wireAt(g, 'a', null)!, 'hand_back')).toBeNull()
  })

  it('dropped on a step: its first free exit, else between it and what follows', () => {
    const g = small()
    const onEnd = dropOnStep(g, 'done', 'stage')
    expect(onEnd).toBeNull() // nothing can follow Hand back
    const between = dropOnStep(g, 'a', 'stage')!
    expect(between.graph.edges.filter(e => e.from === 'a')).toHaveLength(1)
    expect(between.graph.edges.find(e => e.from === between.id)!.to).toBe('done')
    const free = dropOnStep({ ...g, edges: [edge('start', 'a')] }, 'a', 'stage')!
    expect(free.graph.edges).toContainEqual({ from: 'a', to: free.id, branch: null })
  })

  it('never adds a second Start', () => {
    expect(addAfter(small(), 'a', null, 'start')).toBeNull()
    expect(newStep(small(), 'choose_path').config.cases).toEqual([{ id: 'case1', label: 'Case 1', condition: '' }])
  })

  it('opens a new exit on a Side by side step once its last one is wired', () => {
    let g: BpGraph = { nodes: [node('start', 'start', 'Start'), node('s', 'side_by_side', 'S'), node('x', 'hand_back', 'X'), node('y', 'hand_back', 'Y'), node('z', 'hand_back', 'Z')], edges: [edge('start', 's')] }
    g = settle(g)
    expect(exitsOf(g.nodes.find(n => n.id === 's')!)).toEqual(['a', 'b'])
    g = connect(g, 's', 'a', 'x')
    g = connect(g, 's', 'b', 'y')
    expect(exitsOf(g.nodes.find(n => n.id === 's')!)).toEqual(['a', 'b', 'c'])
    g = connect(g, 's', 'c', 'z')
    expect(exitsOf(g.nodes.find(n => n.id === 's')!)).toEqual(['a', 'b', 'c', 'd'])
    g = connect(g, 's', 'c', null)
    expect(exitsOf(g.nodes.find(n => n.id === 's')!)).toEqual(['a', 'b', 'c'])
  })
})

describe('wiring and re-wiring', () => {
  it('wires an exit to a step, replacing the wire the exit had', () => {
    const g = small()
    const wired = connect(g, 'a', null, 'done')
    expect(wired.edges.filter(e => e.from === 'a')).toEqual([{ from: 'a', to: 'done', branch: null }])
    const extra: BpGraph = { ...g, nodes: [...g.nodes, node('b', 'notify', 'B', { to: [] })] }
    const moved = connect(extra, 'a', null, 'b')
    expect(moved.edges.filter(e => e.from === 'a')).toEqual([{ from: 'a', to: 'b', branch: null }])
  })

  it('re-wires a wire by its end: the old wire goes and the exit it came from is free', () => {
    const g: BpGraph = { ...small(), nodes: [...small().nodes, node('b', 'notify', 'B', { to: [] })] }
    const old = wireAt(g, 'a', null)!
    const moved = connect(g, 'a', null, 'b', old)
    expect(moved.edges).toContainEqual({ from: 'a', to: 'b', branch: null })
    expect(moved.edges).not.toContainEqual(old)
    const off = connect(g, 'a', null, null, old)
    expect(wireAt(off, 'a', null)).toBeNull()
  })

  it('offers every step but Start, itself and any step that leads back to it, so the route has no loop', () => {
    const g = small()
    expect([...wireTargets(g, 'a', null, wireAt(g, 'a', null))].sort()).toEqual(['done'])
    const longer = connect({ ...g, nodes: [...g.nodes, node('b', 'notify', 'B', { to: [] })] }, 'a', null, 'b')
    expect(wireTargets(longer, 'b', null).has('a')).toBe(false)
    expect(wireTargets(longer, 'b', null).has('start')).toBe(false)
    expect(whyNot(longer, 'b', 'a')).toMatch(/circle/)
    expect(whyNot(longer, 'b', 'start')).toMatch(/Start/)
  })
})

describe('deleting a step', () => {
  it('steps over a step in a straight line so the steps either side stay joined', () => {
    const r = deleteStep(small(), 'a')
    expect(r.joined).toBe(true)
    expect(r.graph.edges).toEqual([{ from: 'start', to: 'done', branch: null }])
    expect(r.graph.nodes.map(n => n.id)).toEqual(['start', 'done'])
  })

  it('does not delete Start', () => {
    const g = small()
    expect(deleteStep(g, 'start').graph).toBe(g)
  })

  it('keeps the steps either side joined when it deletes a step in a line, even beside a Side by side, and stops other steps pointing at it', () => {
    const g = feature()
    const r = deleteStep(g, 'ba')
    expect(r.joined).toBe(true)
    expect(r.graph.edges.some(e => e.from === 'ba' || e.to === 'ba')).toBe(false)
    expect(r.graph.edges).toContainEqual({ from: 's1', to: 'w1', branch: 'a' })
    // Engineering could send back to BA; it no longer does.
    expect(r.graph.nodes.find(n => n.id === 'eng')!.config.sendBackTo).toEqual(['ui'])
  })

  it('leaves the wires of a step with several wires out of the route', () => {
    const r = deleteStep(feature(), 's1')
    expect(r.joined).toBe(false)
    expect(r.graph.edges.some(e => e.from === 's1' || e.to === 's1')).toBe(false)
  })

  it('takes the deleted step out of a field’s visibility', () => {
    const g = small()
    const withVis = { ...g, nodes: g.nodes.map(n => (n.id === 'a' ? { ...n, config: { ...n.config, returns: [field('x', 'text', true, { onlyStages: ['a', 'done'] })] } } : n)) }
    const r = deleteStep({ ...withVis, nodes: [...withVis.nodes, stage('b', 'B', 'u-eng', 'head_of_unit', { returns: [field('y', 'text', true, { onlyStages: ['a'] })] })] }, 'a')
    const b = r.graph.nodes.find(n => n.id === 'b')!.config.returns as ReturnType<typeof field>[]
    expect(b[0].onlyStages).toBeUndefined()
    const start = pruneVisibility([field('z', 'text', true, { onlyStages: ['gone', 'a'] })], g)
    expect(start[0].onlyStages).toEqual(['a'])
    expect(pruneVisibility(FEATURE_START, g)).toBe(FEATURE_START)
  })
})

describe('cases of a Choose path', () => {
  it('takes the wire off a case that is removed, and keeps the others', () => {
    const base: BpGraph = {
      nodes: [node('start', 'start', 'Start'), node('c', 'choose_path', 'C', { cases: [{ id: 'yes', label: 'Yes', condition: 'a' }, { id: 'no', label: 'No', condition: 'b' }] }),
        node('x', 'hand_back', 'X'), node('y', 'hand_back', 'Y'), node('z', 'hand_back', 'Z')],
      edges: [edge('start', 'c'), edge('c', 'x', 'yes'), edge('c', 'y', 'no'), edge('c', 'z', 'else')],
    }
    const next = setCases(base, 'c', [{ id: 'yes', label: 'Renamed', condition: 'a' }])
    expect(next.edges.map(e => e.branch)).toEqual([null, 'yes', 'else'])
  })
})

describe('what a step can name', () => {
  it('lets a step send back to Start and the stages before it on its own path, not those beside or after it', () => {
    const g = feature()
    expect(sendBackChoices(g, 'eng').map(c => c.id)).toEqual(['start', 'pm', 'ba', 'ui'])
    expect(sendBackChoices(g, 'ba').map(c => c.id)).toEqual(['start', 'pm'])
  })

  it('offers as needs the fields the start form and earlier steps give, and as draft hints those from a step beside', () => {
    const g = feature()
    expect(fieldsBefore(g, FEATURE_START, 'ui').map(k => k.field.key)).toEqual(['what', 'why', 'product', 'priority'])
    expect(fieldsBefore(g, FEATURE_START, 'eng').map(k => k.field.key)).toContain('user_stories')
    expect(fieldsBeside(g, FEATURE_START, 'ui').map(k => k.field.key)).toContain('user_stories')
    expect(fieldsBeside(g, FEATURE_START, 'eng').map(k => k.field.key)).not.toContain('user_stories')
  })

  it('goes with a seat target the seat holder rule, and with a unit target a unit rule', () => {
    expect(ruleFor('seat', 'team_queue')).toBe('seat_holder')
    expect(ruleFor('unit', 'seat_holder')).toBe('head_of_unit')
    expect(ruleFor('unit', 'round_robin')).toBe('round_robin')
    expect(ruleFor('poster_manager', undefined)).toBe('seat_holder')
  })
})

describe('putting names to ids', () => {
  it('describes a stage by its target and rule, a Choose path by its cases, a Notify step by whom it tells', () => {
    const g = feature()
    expect(stepSummary(g.nodes.find(n => n.id === 'eng')!, names)).toBe('Engineering, head of unit')
    expect(targetText({ kind: 'seat', seatId: 's-lead' }, names)).toBe('Team Head')
    expect(targetText({ kind: 'routing_table', field: 'product', rows: [{ value: 'a', unitId: 'u-eng' }], default: { value: '', unitId: 'u-back' } }, names)).toBe('By product, 2 rows')
    expect(stepSummary(node('c', 'choose_path', 'C', { cases: [{ id: 'k', label: 'Big', condition: 'x' }] }), names)).toBe('Big · otherwise')
    expect(stepSummary(node('n', 'notify', 'N', { to: [{ kind: 'unit', unitId: 'u-eng', includeBelow: true }] }), names)).toBe('Tells Engineering and below')
  })

  it('says "choose a unit" for a stage whose unit no longer exists, or was never chosen', () => {
    expect(needsUnit(stage('a', 'A', 'u-old', 'head_of_unit'), names)).toBe(true)
    expect(needsUnit(stage('a', 'A', 'u-nowhere', 'head_of_unit'), names)).toBe(true)
    expect(needsUnit(stage('a', 'A', 'u-eng', 'head_of_unit'), names)).toBe(false)
    expect(needsUnit(node('a', 'stage', 'A', { target: { kind: 'unit' } }), names)).toBe(true)
    expect(needsUnit(node('a', 'stage', 'A', {}), names)).toBe(false)
    expect(missingRefs(node('a', 'stage', 'A', { target: { kind: 'routing_table', field: 'f', rows: [{ value: 'x', unitId: 'u-old' }], default: { value: '', seatId: 'gone' } } }), names))
      .toEqual({ units: 1, seats: 1 })
  })

  it('lists the route in the order a job meets the steps', () => {
    const rows = routeRows(feature())
    expect(rows.map(r => r.node.id)).toEqual(['start', 'pm', 's1', 'ba', 'ui', 'w1', 'eng', 'done'])
    expect(rows[2].then).toEqual([{ via: 'path 1', to: 'BA' }, { via: 'path 2', to: 'UI' }])
    expect(rows[1].sendBack).toEqual(['Start'])
    expect(rows[6].needs).toEqual(['user_stories', 'screens'])
    expect(rows[6].returns).toEqual(['build_link', 'release_version'])
  })
})

describe('the board layout, shared with the workflow builder', () => {
  it('lays the blueprint out top to bottom with Start first and keeps a moved step where it was put', () => {
    const g = feature()
    const layout = wiresLayout(g, BOARD_RULES)
    expect(layout.depth.get('start')).toBe(0)
    expect(layout.depth.get('eng')).toBe(layout.depth.get('w1')! + 1)
    expect(layout.at.get('ba')!.y).toBe(layout.at.get('ui')!.y)
    expect(layout.at.get('ba')!.x).not.toBe(layout.at.get('ui')!.x)
    const added = insertOnEdge(g, wireAt(g, 'eng', null)!, 'gate')!
    const kept = keepPlaces(g, added.graph, layout.at, BOARD_RULES)
    expect(kept.nodes.find(n => n.id === 'ba')!.config.wiresAt).toEqual(layout.at.get('ba'))
    expect(placedAt(kept.nodes.find(n => n.id === added.id)!.config)).not.toBeNull()
    expect(autoAlign(kept).nodes.every(n => placedAt(n.config) === null)).toBe(true)
  })
})

describe('undo, with the board model', () => {
  function useBoard() {
    const [graph, setGraph] = useState<BpGraph>(small())
    return { graph, history: useHistory<BpGraph>(graph, setGraph) }
  }

  it('undoes and redoes add, wire, re-wire and delete, one step at a time', () => {
    const { result } = renderHook(useBoard)
    const ids = () => result.current.graph.nodes.map(n => n.id)
    expect(result.current.history.canUndo).toBe(false)

    let added = ''
    act(() => {
      const r = insertOnEdge(result.current.graph, wireAt(result.current.graph, 'a', null)!, 'notify')!
      added = r.id
      result.current.history.commit(r.graph)
    })
    expect(ids()).toContain(added)

    act(() => result.current.history.commit(connect(result.current.graph, 'a', null, 'done', wireAt(result.current.graph, 'a', null))))
    expect(wireAt(result.current.graph, 'a', null)!.to).toBe('done')

    act(() => result.current.history.commit(deleteStep(result.current.graph, 'a').graph))
    expect(ids()).not.toContain('a')

    act(() => result.current.history.undo())
    expect(ids()).toContain('a')
    act(() => result.current.history.undo())
    expect(wireAt(result.current.graph, 'a', null)!.to).toBe(added)
    act(() => result.current.history.undo())
    expect(ids()).not.toContain(added)
    expect(result.current.history.canUndo).toBe(false)
    act(() => result.current.history.redo())
    expect(ids()).toContain(added)
    expect(result.current.history.canRedo).toBe(true)
  })
})
