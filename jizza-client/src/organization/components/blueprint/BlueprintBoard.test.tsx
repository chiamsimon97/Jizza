import { describe, expect, it } from 'vitest'
import { useState } from 'react'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { useHistory } from '@/components/workflow/history'
import type { BpGraph, CheckProblem } from '@/organization/blueprintTypes'
import { byStep } from '@/organization/model/checks'
import { decodeGraph, type OrgNames } from '@/organization/model/blueprint'
import { edge, featureGraph, node, problem, stage } from '@/organization/model/blueprintFixtures'
import { BlueprintBoard } from './BlueprintBoard'

const names: OrgNames = {
  unit: id => (id === 'u-gone' ? { name: 'Gone', active: false } : { name: id === 'u-eng' ? 'Engineering' : 'Backend', active: true }),
  seat: () => undefined,
}

function Board({ initial = decodeGraph(featureGraph()), readOnly = false, problems = [] }: { initial?: BpGraph; readOnly?: boolean; problems?: CheckProblem[] }) {
  const [graph, setGraph] = useState(initial)
  const [selected, setSelected] = useState<string | null>(null)
  const history = useHistory<BpGraph>(graph, setGraph)
  return (
    <>
      <BlueprintBoard graph={graph} history={history} names={names} selected={selected} onSelect={setSelected} readOnly={readOnly} problems={byStep(problems)} />
      <div data-testid="graph">{JSON.stringify({ ids: graph.nodes.map(n => n.id), edges: graph.edges.map(e => `${e.from}>${e.to}${e.branch ? `:${e.branch}` : ''}`) })}</div>
      <div data-testid="selected">{selected ?? ''}</div>
    </>
  )
}
const read = () => JSON.parse(screen.getByTestId('graph').textContent!) as { ids: string[]; edges: string[] }
const card = (name: string) => screen.getByRole('button', { name })

describe('BlueprintBoard', () => {
  it('draws a card for each step, and the send-back paths dashed', () => {
    const { container } = render(<Board />)
    expect(['Start: Start', 'Stage: PM', 'Side by side: Side by side', 'Stage: BA', 'Stage: UI', 'Wait for all: Wait for all', 'Stage: Engineering', 'Hand back: Hand back']
      .every(n => screen.queryByRole('button', { name: n }))).toBe(true)
    const back = container.querySelectorAll('[data-send-back]')
    expect([...back].map(b => b.getAttribute('data-send-back'))).toEqual(['pm>start', 'ba>pm', 'ui>pm', 'eng>ba', 'eng>ui'])
    for (const b of back) expect(b.querySelector('path')).toHaveAttribute('stroke-dasharray')
    // The route's own wires are solid.
    expect(container.querySelectorAll('svg path[data-wire]').length).toBe(8)
    expect(container.querySelector('svg path[data-wire]')).not.toHaveAttribute('stroke-dasharray')
  })

  it('says what each card is for, and "Choose a unit" where the unit is gone', () => {
    const g = decodeGraph({ nodes: [node('start', 'start', 'Start'), stage('a', 'Review', 'u-gone', 'head_of_unit'), stage('b', 'Build', 'u-eng', 'head_of_unit'), node('done', 'hand_back', 'Hand back')], edges: [edge('start', 'a'), edge('a', 'b'), edge('b', 'done')] })
    render(<Board initial={g} />)
    expect(card('Stage: Review')).toHaveTextContent('Choose a unit')
    expect(card('Stage: Build')).toHaveTextContent('Engineering, head of unit')
    expect(card('Start: Start')).toHaveTextContent('The start form')
  })

  it('marks a step the check found an error in, with the count in words for a screen reader', () => {
    render(<Board problems={[problem({ node: 'eng' }), problem({ node: 'eng', code: 'b' }), problem({ node: 'ba', severity: 'WARNING' })]} />)
    expect(card('Stage: Engineering')).toHaveTextContent('2 things to fix')
    expect(card('Stage: BA')).not.toHaveTextContent('to fix')
  })

  it('selects a step on click, and unselects it on a second click', () => {
    render(<Board />)
    fireEvent.click(card('Stage: BA'))
    expect(screen.getByTestId('selected')).toHaveTextContent('ba')
    expect(card('Stage: BA')).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(card('Stage: BA'))
    expect(screen.getByTestId('selected')).toHaveTextContent('')
  })

  it('adds a step after the selected one from the palette, wired in, and selects it; undo takes it back', () => {
    render(<Board />)
    fireEvent.click(card('Stage: Engineering'))
    fireEvent.click(screen.getByRole('button', { name: 'Add Gate' }))
    const g = read()
    expect(g.ids).toContain('gate1')
    expect(g.edges).toContain('eng>gate1')
    expect(g.edges).toContain('gate1>done')
    expect(g.edges).not.toContain('eng>done')
    expect(screen.getByTestId('selected')).toHaveTextContent('gate1')
    expect(card('Gate: Gate')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Undo' }))
    expect(read().ids).not.toContain('gate1')
    expect(read().edges).toContain('eng>done')
    fireEvent.click(screen.getByRole('button', { name: 'Redo' }))
    expect(read().ids).toContain('gate1')
  })

  it('wires by hand: click an exit, then the step it should lead to; a step that would make a loop cannot be picked', () => {
    const g: BpGraph = {
      nodes: [node('start', 'start', 'Start'), stage('a', 'A', 'u-eng', 'head_of_unit'), stage('b', 'B', 'u-eng', 'head_of_unit'), node('done', 'hand_back', 'Hand back')],
      edges: [edge('start', 'a'), edge('a', 'done')],
    }
    render(<Board initial={g} />)
    fireEvent.click(screen.getByRole('button', { name: /^Exit of B\./ }))
    expect(screen.getByRole('status')).toHaveTextContent('Click the step this exit should lead to')
    fireEvent.click(card('Hand back: Hand back'))
    expect(read().edges).toContain('b>done')
    // A's exit is wired already; picking it and then B re-wires it, and B can then go nowhere back to A.
    fireEvent.click(screen.getByRole('button', { name: /^Exit of A\./ }))
    fireEvent.click(card('Stage: B'))
    expect(read().edges).toContain('a>b')
    expect(read().edges).not.toContain('a>done')
    fireEvent.click(screen.getByRole('button', { name: /^Exit of B\./ }))
    fireEvent.click(card('Stage: A')) // would loop: refused
    expect(read().edges).toContain('b>done')
    expect(read().edges).not.toContain('b>a')
  })

  it('names the exits of a Choose path by its cases and wires each', () => {
    const g: BpGraph = {
      nodes: [node('start', 'start', 'Start'), node('c', 'choose_path', 'Backend needed?', { cases: [{ id: 'yes', label: 'Yes', condition: 'x' }] }), node('x', 'hand_back', 'X'), node('y', 'hand_back', 'Y')],
      edges: [edge('start', 'c')],
    }
    render(<Board initial={g} />)
    expect(screen.getByRole('button', { name: /^“Yes” exit of Backend needed\?/ })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /^“otherwise” exit of Backend needed\?/ }))
    fireEvent.click(card('Hand back: Y'))
    expect(read().edges).toContain('c>y:else')
  })

  it('deletes the selected step with Delete and steps over it, then undo brings it back', () => {
    render(<Board />)
    fireEvent.click(card('Stage: Engineering'))
    fireEvent.keyDown(card('Stage: Engineering'), { key: 'Delete' })
    expect(read().ids).not.toContain('eng')
    expect(read().edges).toContain('w1>done')
    fireEvent.keyDown(screen.getByRole('group', { name: 'Blueprint board' }), { key: 'z', ctrlKey: true })
    expect(read().ids).toContain('eng')
    expect(read().edges).toContain('eng>done')
  })

  it('never deletes Start', () => {
    render(<Board />)
    fireEvent.click(card('Start: Start'))
    fireEvent.keyDown(card('Start: Start'), { key: 'Delete' })
    expect(read().ids).toContain('start')
  })

  it('is read-only for a person who may not change it: no palette, no exits, no undo, but steps can still be selected', () => {
    render(<Board readOnly />)
    expect(screen.queryByRole('complementary', { name: 'Add a step' })).toBeNull()
    expect(screen.queryByRole('button', { name: /^Exit of/ })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Undo' })).toBeNull()
    fireEvent.click(card('Stage: BA'))
    expect(screen.getByTestId('selected')).toHaveTextContent('ba')
    fireEvent.keyDown(card('Stage: BA'), { key: 'Delete' })
    expect(read().ids).toContain('ba')
    expect(within(screen.getByRole('group', { name: 'Blueprint board' })).getByRole('status')).toHaveTextContent('Read-only')
  })

  it('does not offer a Start step to add', () => {
    render(<Board />)
    const palette = screen.getByRole('complementary', { name: 'Add a step' })
    expect(within(palette).getAllByRole('button').map(b => b.getAttribute('aria-label'))).toEqual([
      'Add Stage', 'Add Gate', 'Add Side by side', 'Add Wait for all', 'Add Choose path', 'Add Notify', 'Add Hand back',
    ])
  })
})
