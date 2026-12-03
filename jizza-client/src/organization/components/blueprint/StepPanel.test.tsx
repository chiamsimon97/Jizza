import { describe, expect, it } from 'vitest'
import { useState } from 'react'
import { fireEvent, render, screen, within } from '@testing-library/react'
import type { BlueprintField, BlueprintSummary, BpGraph } from '@/organization/blueprintTypes'
import { acmeTree } from '@/organization/model/fixtures'
import { decodeGraph } from '@/organization/model/blueprint'
import { FEATURE_START, edge, featureGraph, field, node, stage, summary } from '@/organization/model/blueprintFixtures'
import { StepPanel } from './StepPanel'

const tree = acmeTree()
const org = { units: tree.units, seats: tree.seats, positions: tree.positions }

/** Holds the board's graph so a change in the panel can be read back from it. */
function Harness({ graph = decodeGraph(featureGraph()), selected, startForm = FEATURE_START, team = [], readOnly = false }: {
  graph?: BpGraph; selected: string; startForm?: BlueprintField[]; team?: BlueprintSummary[]; readOnly?: boolean
}) {
  const [g, setG] = useState(graph)
  const [sf, setSf] = useState(startForm)
  const [hb, setHb] = useState<BlueprintField[]>([])
  const n = g.nodes.find(x => x.id === selected)!
  return (
    <>
      <StepPanel node={n} graph={g} startForm={sf} handBack={hb} org={org} teamBlueprints={team} readOnly={readOnly}
        onEdit={next => setG(next)} onStartForm={setSf} onHandBack={setHb} />
      <output data-testid="state">{JSON.stringify({ node: g.nodes.find(x => x.id === selected), edges: g.edges, sf, hb })}</output>
    </>
  )
}
const state = () => JSON.parse(screen.getByTestId('state').textContent!) as { node: { id: string; label: string; config: Record<string, any> }; edges: unknown[]; sf: BlueprintField[]; hb: BlueprintField[] }
const change = (el: HTMLElement, value: string) => fireEvent.change(el, { target: { value } })

describe('Step panel: target and rule', () => {
  it('chooses a team target and keeps a rule that fits it; a seat target brings the seat holder rule', () => {
    render(<Harness selected="ba" />)
    expect(screen.getByLabelText('Target: team')).toHaveValue('u-back')
    expect(screen.getByLabelText('Assignment rule')).toHaveValue('least_busy')
    change(screen.getByLabelText('Target: who it is for'), 'seat')
    expect(state().node.config.target).toEqual({ kind: 'seat' })
    expect(state().node.config.rule).toBe('seat_holder')
    change(screen.getByLabelText('Target: seat'), 's-lead')
    expect(state().node.config.target).toEqual({ kind: 'seat', seatId: 's-lead' })
    // A seat is given to its holder, so the other four rules are not on offer.
    const rule = screen.getByLabelText('Assignment rule')
    expect(within(rule).getAllByRole('option').map(o => o.textContent)).toEqual(['Seat holder'])
  })

  it('offers the team rules for a team, and job titles to claim from a queue', () => {
    render(<Harness selected="pm" />)
    expect(within(screen.getByLabelText('Assignment rule')).getAllByRole('option').map(o => o.textContent))
      .toEqual(['Head of team', 'Shared queue (claim)', 'Round robin', 'Least busy'])
    const claim = screen.getByRole('group', { name: 'Job titles that may claim it' })
    expect(within(claim).getByLabelText('Team Head')).toBeChecked()
    fireEvent.click(within(claim).getByLabelText('CEO'))
    expect(state().node.config.positions).toEqual(['p-lead', 'p-ceo'])
    change(screen.getByLabelText('Assignment rule'), 'head_of_unit')
    expect(screen.queryByRole('group', { name: 'Job titles that may claim it' })).toBeNull()
  })

  it('includes the teams below, and says a team that no longer exists must be chosen again', () => {
    render(<Harness selected="eng" />)
    fireEvent.click(screen.getByLabelText('and the teams below it'))
    expect(state().node.config.target.includeBelow).toBe(true)
  })

  it('shows "choose a team" for a team that is gone', () => {
    const g = decodeGraph({ nodes: [node('start', 'start', 'Start'), stage('a', 'A', 'u-gone', 'head_of_unit'), node('done', 'hand_back', 'Hand back')], edges: [edge('start', 'a'), edge('a', 'done')] })
    render(<Harness graph={g} selected="a" />)
    expect(screen.getByLabelText('Target: team')).toHaveValue('')
    expect(screen.getByRole('alert')).toHaveTextContent('This team no longer exists. Choose a team.')
    change(screen.getByLabelText('Target: team'), 'u-eng')
    expect(state().node.config.target.unitId).toBe('u-eng')
    expect(screen.queryByText(/no longer exists/)).toBeNull()
  })

  it('reads the team or the person from a required field of the right type', () => {
    const start = [...FEATURE_START, field('owner_unit', 'unit'), field('lead', 'person'), field('optional_unit', 'unit', false)]
    render(<Harness selected="ba" startForm={start} />)
    change(screen.getByLabelText('Target: who it is for'), 'unit_in_field')
    const fieldPick = screen.getByLabelText('Target: field')
    expect(within(fieldPick).getAllByRole('option').map(o => o.getAttribute('value'))).toEqual(['', 'owner_unit'])
    change(fieldPick, 'owner_unit')
    expect(state().node.config.target).toEqual({ kind: 'unit_in_field', field: 'owner_unit' })
    change(screen.getByLabelText('Target: who it is for'), 'person_in_field')
    expect(within(screen.getByLabelText('Target: field')).getAllByRole('option').map(o => o.getAttribute('value'))).toEqual(['', 'lead'])
    expect(state().node.config.rule).toBe('seat_holder')
  })

  it('builds a routing table: a field, rows of value to team, and a default row', () => {
    const start = [...FEATURE_START, field('product_line', 'choice', true, { choices: ['web', 'mobile'] })]
    render(<Harness selected="ba" startForm={start} />)
    change(screen.getByLabelText('Target: who it is for'), 'routing_table')
    change(screen.getByLabelText('Target: routing field'), 'product_line')
    fireEvent.click(screen.getByRole('button', { name: 'Add a row' }))
    change(screen.getByLabelText('Row 1 value'), 'web')
    change(screen.getByLabelText('Row 1 team'), 'u-eng')
    fireEvent.click(screen.getByRole('button', { name: 'Add a row' }))
    change(screen.getByLabelText('Row 2 value'), 'mobile')
    change(screen.getByLabelText('Row 2 goes to'), 'seat')
    change(screen.getByLabelText('Row 2 seat'), 's-lead')
    change(screen.getByLabelText('Default row team'), 'u-back')
    expect(state().node.config.target).toEqual({
      kind: 'routing_table', field: 'product_line',
      rows: [{ value: 'web', unitId: 'u-eng' }, { value: 'mobile', seatId: 's-lead' }],
      default: { value: '', unitId: 'u-back' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Remove row 1' }))
    expect(state().node.config.target.rows).toEqual([{ value: 'mobile', seatId: 's-lead' }])
  })
})

describe('Step panel: a step', () => {
  it('keeps a review away from the people who held other steps', () => {
    render(<Harness selected="eng" />)
    const group = screen.getByRole('group', { name: 'Not the person who held' })
    expect(within(group).getAllByRole('checkbox').map(c => c.parentElement!.textContent)).toEqual(['PM', 'BA', 'UI'])
    fireEvent.click(within(group).getByLabelText('BA'))
    expect(state().node.config.exclude).toEqual(['ba'])
    fireEvent.click(within(group).getByLabelText('BA'))
    expect(state().node.config.exclude).toBeUndefined()
  })

  it('offers as needs only the required fields that come before it, and draft hints from a step beside', () => {
    render(<Harness selected="ui" />)
    const needs = screen.getByRole('group', { name: 'Needs' })
    expect(within(needs).getAllByRole('checkbox').map(c => c.parentElement!.textContent)).toEqual([
      'what (Start form)', 'why (Start form)', 'product (Start form)', 'priority (PM)',
    ])
    fireEvent.click(within(needs).getByLabelText('priority (PM)'))
    expect(state().node.config.needs).toEqual(['what', 'priority'])
    const hints = screen.getByRole('group', { name: 'Draft from a step beside it' })
    fireEvent.click(within(hints).getByLabelText('user stories (BA)'))
    expect(state().node.config.draftHints).toEqual(['user_stories'])
  })

  it('keeps a need that is no longer on offer visible, so it can be taken off', () => {
    const g = decodeGraph(featureGraph())
    const bad = { ...g, nodes: g.nodes.map(n => (n.id === 'ba' ? { ...n, config: { ...n.config, needs: ['what', 'ghost'] } } : n)) }
    render(<Harness graph={bad} selected="ba" />)
    const needs = screen.getByRole('group', { name: 'Needs' })
    fireEvent.click(within(needs).getByLabelText('ghost (not available)'))
    expect(state().node.config.needs).toEqual(['what'])
  })

  it('edits what it returns, with a type, required, choices and who sees it', () => {
    render(<Harness selected="ba" />)
    const returns = screen.getByRole('group', { name: 'Returns' })
    fireEvent.click(within(returns).getByRole('button', { name: 'Add a field to return' }))
    const fresh = within(returns).getByRole('group', { name: 'Field field_2' })
    change(within(fresh).getByLabelText('Label'), 'Risk level')
    expect(state().node.config.returns[1].key).toBe('risk_level')
    change(within(screen.getByRole('group', { name: 'Field Risk level' })).getByLabelText('Type'), 'choice')
    change(within(screen.getByRole('group', { name: 'Field Risk level' })).getByLabelText('Choices, one per line'), 'low\nhigh\n')
    fireEvent.click(within(screen.getByRole('group', { name: 'Field Risk level' })).getByLabelText('Required'))
    expect(state().node.config.returns[1]).toEqual({ key: 'risk_level', label: 'Risk level', type: 'choice', required: false, choices: ['low', 'high'] })
    // Field visibility: everyone with the job, or only some steps.
    const box = within(screen.getByRole('group', { name: 'Field Risk level' }))
    fireEvent.click(box.getByLabelText('Everyone with the job'))
    expect(state().node.config.returns[1].onlyStages).toEqual(['pm'])
    fireEvent.click(box.getByLabelText('UI'))
    expect(state().node.config.returns[1].onlyStages).toEqual(['pm', 'ui'])
    // A key that is not a key is said so.
    change(box.getByLabelText('Key'), 'Bad Key')
    expect(within(screen.getByRole('group', { name: 'Field Risk level' })).getByRole('alert')).toHaveTextContent('lower-case letters')
    fireEvent.click(box.getByRole('button', { name: 'Remove field Risk level' }))
    expect(state().node.config.returns).toHaveLength(1)
  })

  it('keeps a checklist, and a limit on attempts that falls back to Jizza’s default of 5', () => {
    render(<Harness selected="ba" />)
    const list = screen.getByRole('group', { name: 'Checklist' })
    fireEvent.click(within(list).getByRole('button', { name: 'Add a line' }))
    change(within(list).getByLabelText('Checklist 1'), 'Stories reviewed')
    expect(state().node.config.checklist).toEqual(['Stories reviewed'])
    fireEvent.click(within(list).getByRole('button', { name: 'Remove checklist 1' }))
    expect(state().node.config.checklist).toEqual([])
    const limit = screen.getByRole('spinbutton', { name: 'Attempt limit' })
    expect(limit).toHaveValue(null)
    expect(screen.getByText(/5 is Jizza’s default/)).toBeInTheDocument()
    change(limit, '3')
    expect(state().node.config.maxAttempts).toBe(3)
    change(limit, '')
    expect(state().node.config.maxAttempts).toBeUndefined()
  })

  it('chooses where it can send back to: Start and earlier steps only', () => {
    render(<Harness selected="eng" />)
    const back = screen.getByRole('group', { name: 'Can send back to' })
    expect(within(back).getAllByRole('checkbox').map(c => c.parentElement!.textContent)).toEqual(['Start', 'PM', 'BA', 'UI'])
    fireEvent.click(within(back).getByLabelText('Start'))
    expect(state().node.config.sendBackTo).toEqual(['ba', 'ui', 'start'])
    fireEvent.click(within(back).getByLabelText('BA'))
    expect(state().node.config.sendBackTo).toEqual(['ui', 'start'])
  })

  it('picks a team blueprint only from the published team blueprints of the target team', () => {
    const team = [
      summary({ id: 'tb1', name: 'Engineering delivery', kind: 'team', ownerUnitId: 'u-eng', currentVersion: 3 }),
      summary({ id: 'tb2', name: 'Draft only', kind: 'team', ownerUnitId: 'u-eng', status: 'draft', currentVersion: null }),
      summary({ id: 'tb3', name: 'Backend flow', kind: 'team', ownerUnitId: 'u-back', currentVersion: 1 }),
      summary({ id: 'co', name: 'Company one', kind: 'company', ownerUnitId: 'u-eng', currentVersion: 1 }),
    ]
    render(<Harness selected="eng" team={team} />)
    const pick = screen.getByRole('combobox', { name: 'Team blueprint' })
    expect(within(pick).getAllByRole('option').map(o => o.textContent)).toEqual(['None, the team does the work itself', 'Engineering delivery (v3)'])
    change(pick, 'tb1')
    expect(state().node.config.teamBlueprintId).toBe('tb1')
    change(pick, '')
    expect(state().node.config.teamBlueprintId).toBeUndefined()
  })

  it('asks for a team target before offering a team blueprint, and flags one that is not available', () => {
    const g = decodeGraph({ nodes: [node('start', 'start', 'Start'), node('a', 'stage', 'A', { rule: 'seat_holder', target: { kind: 'seat', seatId: 's-lead' } }), node('done', 'hand_back', 'Hand back')], edges: [] })
    const { unmount } = render(<Harness graph={g} selected="a" />)
    expect(screen.getByText(/Choose a team as the target first/)).toBeInTheDocument()
    unmount()
    const withGone = { ...g, nodes: g.nodes.map(n => (n.id === 'a' ? { ...n, config: { ...n.config, target: { kind: 'unit', unitId: 'u-eng' }, teamBlueprintId: 'tb-gone' } } : n)) }
    render(<Harness graph={withGone} selected="a" team={[]} />)
    expect(screen.getAllByRole('alert').some(a => /not published for this team/.test(a.textContent ?? ''))).toBe(true)
  })

  it('is read-only when the person may not change the blueprint', () => {
    render(<Harness selected="ba" readOnly />)
    expect(screen.getByLabelText('Assignment rule')).toBeDisabled()
    expect(screen.getByLabelText('Name of this step')).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Add a field to return' })).toBeNull()
  })
})

describe('Step panel: the other steps', () => {
  it('renames a step', () => {
    render(<Harness selected="ba" />)
    change(screen.getByLabelText('Name of this step'), 'Business analysis')
    expect(state().node.label).toBe('Business analysis')
  })

  it('edits the cases of a Choose path and drops the wire of a case that is removed', () => {
    const g: BpGraph = {
      nodes: [node('start', 'start', 'Start'), node('c', 'choose_path', 'Backend needed?', { cases: [{ id: 'yes', label: 'Yes', condition: "record.needs_backend == 'yes'" }] }),
        node('x', 'hand_back', 'X'), node('y', 'hand_back', 'Y')],
      edges: [edge('start', 'c'), edge('c', 'x', 'yes'), edge('c', 'y', 'else')],
    }
    render(<Harness graph={g} selected="c" />)
    fireEvent.click(screen.getByRole('button', { name: 'Add a case' }))
    change(screen.getByLabelText('Case 2 name'), 'Frontend')
    change(screen.getByLabelText('Case 2 condition'), "record.needs_frontend == 'yes'")
    expect(state().node.config.cases[1]).toEqual({ id: 'case2', label: 'Frontend', condition: "record.needs_frontend == 'yes'" })
    expect(screen.getByText(/otherwise path/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Remove case 1' }))
    expect(state().edges).toEqual([{ from: 'start', to: 'c', branch: null }, { from: 'c', to: 'y', branch: 'else' }])
  })

  it('names the seats and teams a Notify step tells, and can limit a team to its head', () => {
    const g: BpGraph = { nodes: [node('start', 'start', 'Start'), node('n', 'notify', 'Tell QA', { to: [] }), node('done', 'hand_back', 'Hand back')], edges: [] }
    render(<Harness graph={g} selected="n" />)
    fireEvent.click(screen.getByRole('button', { name: 'Add a seat or team' }))
    change(screen.getByLabelText('Tell 1: team'), 'u-back')
    fireEvent.click(screen.getByLabelText('the head seat only'))
    expect(state().node.config.to).toEqual([{ kind: 'unit', unitId: 'u-back', headOnly: true }])
    fireEvent.click(screen.getByRole('button', { name: 'Add a seat or team' }))
    change(screen.getByLabelText('Tell 2: who it is for'), 'seat')
    change(screen.getByLabelText('Tell 2: seat'), 's-lead')
    expect(state().node.config.to[1]).toEqual({ kind: 'seat', seatId: 's-lead' })
    // A Notify step can tell seats and units, not the poster's manager or a field.
    expect(within(screen.getByLabelText('Tell 2: who it is for')).getAllByRole('option').map(o => o.textContent)).toEqual(['A seat', 'A team'])
    fireEvent.click(screen.getByRole('button', { name: 'Remove tell 1' }))
    expect(state().node.config.to).toEqual([{ kind: 'seat', seatId: 's-lead' }])
  })

  it('says what an Approval step hands back and gives it the same send-back and limit settings', () => {
    const g = decodeGraph({
      nodes: [node('start', 'start', 'Start'), stage('review', 'Review', 'u-eng', 'head_of_unit'), node('qa', 'gate', 'QA sign-off', { target: { kind: 'unit', unitId: 'u-back' }, rule: 'head_of_unit', sendBackTo: [] }), node('done', 'hand_back', 'Hand back')],
      edges: [edge('start', 'review'), edge('review', 'qa'), edge('qa', 'done')],
    })
    render(<Harness graph={g} selected="qa" />)
    expect(screen.getByText(/qa_decision/)).toBeInTheDocument()
    expect(screen.getByText(/qa_comment/)).toBeInTheDocument()
    expect(screen.getByText(/Nobody decides an approval step on a job they posted/)).toBeInTheDocument()
    fireEvent.click(within(screen.getByRole('group', { name: 'Can send back to' })).getByLabelText('Review'))
    expect(state().node.config.sendBackTo).toEqual(['review'])
    expect(screen.queryByRole('group', { name: 'Returns' })).toBeNull()
  })

  it('holds the start form in Start, and the hand-back contract in Hand back', () => {
    const { unmount } = render(<Harness selected="start" />)
    const form = screen.getByRole('group', { name: 'Start form' })
    expect(within(form).getAllByRole('group').map(g => g.getAttribute('aria-label')).filter(l => l?.startsWith('Field '))).toEqual(['Field what', 'Field why', 'Field product'])
    fireEvent.click(within(form).getByRole('button', { name: 'Add a field' }))
    change(within(form).getByRole('group', { name: 'Field field_4' }).querySelector('input')!, 'Deadline')
    expect(state().sf[3]).toMatchObject({ key: 'deadline', label: 'Deadline', type: 'text', required: true })
    unmount()
    render(<Harness selected="done" />)
    const contract = screen.getByRole('group', { name: 'Hand-back contract' })
    expect(within(contract).getByText('No fields yet.')).toBeInTheDocument()
    fireEvent.click(within(contract).getByRole('button', { name: 'Add a field' }))
    expect(state().hb).toHaveLength(1)
  })

  it('shows what is wrong with the step in plain words at the top', () => {
    const n = node('a', 'stage', 'A', {})
    render(
      <StepPanel node={n} graph={{ nodes: [n], edges: [] }} startForm={[]} handBack={[]} org={org} teamBlueprints={[]}
        problems={[{ severity: 'ERROR', code: 'target', node: 'a', field: 'target', path: null, message: '‘A’ has no valid target: choose who the work is for.' }]}
        onEdit={() => {}} onStartForm={() => {}} onHandBack={() => {}} />,
    )
    expect(screen.getByRole('alert', { name: 'Things to fix in this step' })).toHaveTextContent('no valid target')
  })
})
