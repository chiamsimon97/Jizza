import { placeStep, rewire, type BoardRules } from '@/components/workflow/wiresModel'
import type {
  BlueprintCase, BlueprintField, BlueprintTarget, BpEdge, BpGraph, BpNode, RuleKind, StepKind, TargetKind,
} from '@/organization/blueprintTypes'

/**
 * The model behind the blueprint board: the steps of spec 2.6, their exits, and every edit the board makes
 * (add, wire, re-wire, delete). Every function takes a graph and returns the next one; nothing here
 * knows about React. Layout, wire routing and re-wiring come from the workflow builder's wiresModel.
 */

export type ExitKey = string | null

export const STEP_ORDER: StepKind[] = ['stage', 'gate', 'side_by_side', 'wait_for_all', 'choose_path', 'notify', 'hand_back']

export interface StepMeta { label: string; desc: string; tone: string }

export const STEP_META: Record<StepKind, StepMeta> = {
  start: { label: 'Start', desc: 'The poster fills in the start form.', tone: 'bg-gray-900 text-white dark:bg-gray-100 dark:text-gray-900' },
  stage: { label: 'Step', desc: 'Work done by a team or a role.', tone: 'bg-brand-500 text-white' },
  side_by_side: { label: 'Side by side', desc: 'Starts every path that leaves it.', tone: 'bg-teal-600 text-white' },
  wait_for_all: { label: 'Wait for all', desc: 'Carries on when every path that comes in has finished.', tone: 'bg-teal-700 text-white' },
  choose_path: { label: 'Choose path', desc: 'Takes the first case that holds, else the default path.', tone: 'bg-green-700 text-white' },
  gate: { label: 'Approval step', desc: 'A person approves, or sends back with a reason.', tone: 'bg-amber-600 text-white' },
  notify: { label: 'Notify', desc: 'Tells roles or teams, then carries on at once.', tone: 'bg-rose-500 text-white' },
  hand_back: { label: 'Hand back', desc: 'Ends the job and hands the result to the poster.', tone: 'bg-gray-500 text-white dark:bg-gray-600' },
}

export const isHuman = (kind: StepKind) => kind === 'stage' || kind === 'gate'

// ── Exits ───────────────────────────────────────────────────────────────────

/** A Side by side step has one exit per path, named a, b, …; there is always one free, up to this many. */
export const LANES = ['a', 'b', 'c', 'd', 'e', 'f'] as const
const MIN_LANES = 2

export function casesOf(node: BpNode): BlueprintCase[] {
  const raw = node.config.cases
  if (!Array.isArray(raw)) return []
  return raw.map((c: Record<string, unknown>) => ({
    id: String(c?.id ?? ''), label: String(c?.label ?? ''), condition: String(c?.condition ?? ''),
  }))
}

export function lanesOf(node: BpNode): string[] {
  const n = typeof node.config.lanes === 'number' ? node.config.lanes : MIN_LANES
  return LANES.slice(0, Math.min(LANES.length, Math.max(MIN_LANES, n)))
}

/** The exits a step has, in the order they sit along its card. Hand back has none. */
export function exitsOf(node: BpNode): ExitKey[] {
  switch (node.kind) {
    case 'hand_back': return []
    case 'side_by_side': return lanesOf(node)
    case 'choose_path': return [...casesOf(node).map(c => c.id), 'else']
    default: return [null]
  }
}

export const BOARD_RULES: BoardRules<BpNode> = { isStart: n => n.kind === 'start', exits: exitsOf }

/** What an exit is called next to its dot. */
export function exitLabel(b: ExitKey, node: BpNode): string {
  if (b === null) return ''
  if (b === 'else') return 'otherwise'
  if (node.kind === 'choose_path') {
    const cases = casesOf(node)
    const i = cases.findIndex(c => c.id === b)
    return i < 0 ? b : cases[i].label.trim() || `case ${i + 1}`
  }
  const i = LANES.indexOf(b as typeof LANES[number])
  return i < 0 ? b : `path ${i + 1}`
}

// ── Reading a graph from the server ─────────────────────────────────────────

const text = (v: unknown) => (typeof v === 'string' ? v : '')
const KINDS = new Set<string>(['start', 'stage', 'side_by_side', 'wait_for_all', 'choose_path', 'gate', 'notify', 'hand_back'])

/**
 * Reads the route as the server holds it. A Side by side step's paths may arrive with no name; they get
 * one (a, b, …) so each path has its own exit on the board. Nothing else is changed.
 */
export function decodeGraph(json: unknown): BpGraph {
  const raw = (json ?? {}) as { nodes?: unknown; edges?: unknown }
  const nodes: BpNode[] = (Array.isArray(raw.nodes) ? raw.nodes : [])
    .filter((n: Record<string, unknown>) => n && KINDS.has(text(n.kind)))
    .map((n: Record<string, unknown>) => ({
      id: text(n.id), kind: text(n.kind) as StepKind, label: text(n.label),
      config: n.config && typeof n.config === 'object' && !Array.isArray(n.config) ? n.config as Record<string, unknown> : {},
    }))
  const edges: BpEdge[] = (Array.isArray(raw.edges) ? raw.edges : []).map((e: Record<string, unknown>) => ({
    from: text(e?.from), to: text(e?.to), branch: typeof e?.branch === 'string' ? e.branch : null,
  }))
  return settle({ nodes, edges })
}

/**
 * Keeps each Side by side step's paths named and its exits one more than its wires, so there is always
 * a free exit to wire. Returns the same graph when nothing needs to change.
 */
export function settle(graph: BpGraph): BpGraph {
  let edges = graph.edges
  let nodes = graph.nodes
  for (const n of graph.nodes) {
    if (n.kind !== 'side_by_side') continue
    const taken = new Set<string>()
    const mine = edges.filter(e => e.from === n.id)
    for (const e of mine) if (e.branch && (LANES as readonly string[]).includes(e.branch) && !taken.has(e.branch)) taken.add(e.branch)
    const named = new Map<BpEdge, string>()
    const seen = new Set<string>()
    for (const e of mine) {
      if (e.branch && (LANES as readonly string[]).includes(e.branch) && !seen.has(e.branch)) { seen.add(e.branch); continue }
      const free = LANES.find(l => !taken.has(l))
      if (!free) continue
      taken.add(free)
      named.set(e, free)
    }
    if (named.size) edges = edges.map(e => (named.has(e) ? { ...e, branch: named.get(e)! } : e))
    const top = Math.max(-1, ...edges.filter(e => e.from === n.id).map(e => LANES.indexOf(e.branch as typeof LANES[number])))
    const lanes = Math.min(LANES.length, Math.max(MIN_LANES, top + 2))
    if (n.config.lanes !== lanes) nodes = nodes.map(m => (m.id === n.id ? { ...m, config: { ...m.config, lanes } } : m))
  }
  return edges === graph.edges && nodes === graph.nodes ? graph : { nodes, edges }
}

// ── Adding steps ────────────────────────────────────────────────────────────

function freshId(graph: BpGraph, base: string): string {
  const ids = new Set(graph.nodes.map(n => n.id))
  for (let i = 1; ; i++) {
    const id = `${base}${i}`
    if (!ids.has(id)) return id
  }
}

const ID_BASE: Record<StepKind, string> = {
  start: 'start', stage: 'stage', side_by_side: 'side', wait_for_all: 'wait', choose_path: 'choice', gate: 'gate', notify: 'notify', hand_back: 'done',
}

/** A new step with its settings empty, named so that no two steps on the board share a label. */
export function newStep(graph: BpGraph, kind: StepKind): BpNode {
  const same = graph.nodes.filter(n => n.kind === kind).length
  const base = STEP_META[kind].label
  const config: Record<string, unknown> =
    kind === 'stage' ? { rule: 'head_of_unit', needs: [], returns: [], checklist: [], sendBackTo: [] }
    : kind === 'gate' ? { rule: 'head_of_unit', sendBackTo: [] }
    : kind === 'choose_path' ? { cases: [{ id: 'case1', label: 'Case 1', condition: '' }] }
    : kind === 'notify' ? { to: [] }
    : {}
  return { id: freshId(graph, ID_BASE[kind]), kind, label: same ? `${base} ${same + 1}` : base, config }
}

export const canAdd = (kind: StepKind) => kind !== 'start'

export const wireAt = (graph: BpGraph, from: string, branch: ExitKey) =>
  graph.edges.find(e => e.from === from && e.branch === branch) ?? null

/** The first exit of a step with no wire, if it has one. */
export function freeExit(graph: BpGraph, id: string): ExitKey | undefined {
  const node = graph.nodes.find(n => n.id === id)
  return node ? exitsOf(node).find(b => !wireAt(graph, id, b)) : undefined
}

/** Adds a step on a free exit of another. */
export function addAfter(graph: BpGraph, from: string, branch: ExitKey, kind: StepKind): { graph: BpGraph; id: string } | null {
  if (!canAdd(kind) || wireAt(graph, from, branch) || !graph.nodes.some(n => n.id === from)) return null
  const node = newStep(graph, kind)
  return { graph: settle({ nodes: [...graph.nodes, node], edges: [...graph.edges, { from, to: node.id, branch }] }), id: node.id }
}

/** Adds a step in the middle of a wire: the wire now goes to it, and it goes where the wire went. */
export function insertOnEdge(graph: BpGraph, edge: BpEdge, kind: StepKind): { graph: BpGraph; id: string } | null {
  if (!canAdd(kind) || kind === 'hand_back') return null
  const node = newStep(graph, kind)
  const edges = graph.edges.map(e => (e.from === edge.from && e.branch === edge.branch ? { ...e, to: node.id } : e))
  return { graph: settle({ nodes: [...graph.nodes, node], edges: [...edges, { from: node.id, to: edge.to, branch: exitsOf(node)[0] ?? null }] }), id: node.id }
}

/** Adds a step as dropping it on another does: on its first free exit, else between it and what follows its first exit. */
export function dropOnStep(graph: BpGraph, id: string, kind: StepKind): { graph: BpGraph; id: string } | null {
  const node = graph.nodes.find(n => n.id === id)
  if (!node) return null
  const exits = exitsOf(node)
  if (exits.length === 0) return null
  const free = exits.find(b => !wireAt(graph, id, b))
  if (free !== undefined) return addAfter(graph, id, free, kind)
  return insertOnEdge(graph, wireAt(graph, id, exits[0])!, kind)
}

// ── Wiring ──────────────────────────────────────────────────────────────────

/** Whether a wire leads from one step to another, through any number of steps. */
export function reaches(graph: BpGraph, from: string, to: string): boolean {
  const seen = new Set<string>()
  const stack = [from]
  while (stack.length) {
    const id = stack.pop()!
    if (id === to) return true
    if (seen.has(id)) continue
    seen.add(id)
    for (const e of graph.edges) if (e.from === id) stack.push(e.to)
  }
  return false
}

/**
 * The steps an exit can be wired to: not Start, not the step itself, and nothing that leads back to it,
 * because the route has no loops. A send back is not a wire; it is set on the step. When a wire is being
 * moved, {@code old} is that wire, which no longer counts.
 */
export function wireTargets(graph: BpGraph, from: string, branch: ExitKey, old?: BpEdge | null): Set<string> {
  const without = old ? { ...graph, edges: graph.edges.filter(e => !(e.from === old.from && e.branch === old.branch)) } : graph
  void branch
  const out = new Set<string>()
  for (const n of graph.nodes) {
    if (n.kind === 'start' || n.id === from) continue
    if (reaches(without, n.id, from)) continue
    out.add(n.id)
  }
  return out
}

/** Why a wire can't go to a step, in plain words, for when it is let go there. */
export function whyNot(graph: BpGraph, from: string, to: string): string {
  const node = graph.nodes.find(n => n.id === to)
  if (!node || to === from) return ''
  if (node.kind === 'start') return 'Nothing can lead into Start.'
  if (reaches(graph, to, from)) return 'That would make the route go round in a circle. To go back, use “can send back to” on the step.'
  return 'That step can’t be wired here.'
}

/** Points an exit at a step, or takes its wire off (to = null). A wire being moved from another exit is replaced. */
export function connect(graph: BpGraph, from: string, branch: ExitKey, to: string | null, old?: BpEdge | null): BpGraph {
  return settle(rewire(graph, from, branch, to, old))
}

// ── Settings and deleting ───────────────────────────────────────────────────

export function updateStep(graph: BpGraph, id: string, patch: { label?: string; config?: Record<string, unknown> }): BpGraph {
  return {
    ...graph,
    nodes: graph.nodes.map(n => (n.id === id
      ? { ...n, ...(patch.label !== undefined ? { label: patch.label } : {}), ...(patch.config ? { config: patch.config } : {}) }
      : n)),
  }
}

/** Changes some settings of a step; a key set to undefined is taken out. */
export function setConfig(graph: BpGraph, id: string, patch: Record<string, unknown>): BpGraph {
  const node = graph.nodes.find(n => n.id === id)
  if (!node) return graph
  const config = { ...node.config, ...patch }
  for (const k of Object.keys(patch)) if (patch[k] === undefined) delete config[k]
  return updateStep(graph, id, { config })
}

/** Sets a Choose path's cases. A wire for a case that is gone is taken off. */
export function setCases(graph: BpGraph, id: string, cases: BlueprintCase[]): BpGraph {
  const keep = new Set([...cases.map(c => c.id), 'else'])
  const next = setConfig(graph, id, { cases })
  return { ...next, edges: next.edges.filter(e => e.from !== id || (e.branch !== null && keep.has(e.branch))) }
}

const without = (v: unknown, id: string) => (Array.isArray(v) ? v.filter(x => x !== id) : v)

/**
 * Deletes a step. One in a straight line (one wire in, one out) is stepped over, so the steps either side
 * stay joined. Start stays. Other steps stop pointing at it: in "can send back to" and "not the person who held".
 */
export function deleteStep(graph: BpGraph, id: string): { graph: BpGraph; joined: boolean } {
  const node = graph.nodes.find(n => n.id === id)
  if (!node || node.kind === 'start') return { graph, joined: false }
  const ins = graph.edges.filter(e => e.to === id)
  const outs = graph.edges.filter(e => e.from === id)
  const nodes = graph.nodes.filter(n => n.id !== id).map(n => {
    const c = n.config
    const fields = Array.isArray(c.returns) ? (c.returns as BlueprintField[]).map(f => dropStageFromField(f, id)) : c.returns
    const changed = [c.sendBackTo, c.exclude].some(v => Array.isArray(v) && v.includes(id)) || fields !== c.returns
    return changed ? { ...n, config: { ...c, sendBackTo: without(c.sendBackTo, id), exclude: without(c.exclude, id), returns: fields } } : n
  })
  const rest = graph.edges.filter(e => e.from !== id && e.to !== id)
  const joined = ins.length === 1 && outs.length === 1 && exitsOf(node).length === 1
  const edges = joined ? [...rest.filter(e => !(e.from === ins[0].from && e.branch === ins[0].branch)), { from: ins[0].from, to: outs[0].to, branch: ins[0].branch }] : rest
  return { graph: settle({ nodes, edges }), joined }
}

function dropStageFromField(f: BlueprintField, id: string): BlueprintField {
  if (!f?.onlyStages?.includes(id)) return f
  const only = f.onlyStages.filter(s => s !== id)
  const { onlyStages: _drop, ...rest } = f
  return only.length ? { ...rest, onlyStages: only } : rest
}

/** Takes a deleted or renamed-away step out of the field visibility of a form's fields. */
export function pruneVisibility(fields: BlueprintField[], graph: BpGraph): BlueprintField[] {
  const ids = new Set(graph.nodes.map(n => n.id))
  let changed = false
  const next = fields.map(f => {
    if (!f.onlyStages?.some(s => !ids.has(s))) return f
    changed = true
    const only = f.onlyStages.filter(s => ids.has(s))
    const { onlyStages: _drop, ...rest } = f
    return only.length ? { ...rest, onlyStages: only } : rest
  })
  return changed ? next : fields
}

/** Moves a step to where it was dragged. */
export const moveStep = placeStep

// ── What a step can name ────────────────────────────────────────────────────

/** Steps that lead to this one, near or far. */
export function stepsBefore(graph: BpGraph, id: string): Set<string> {
  const seen = new Set<string>()
  const stack = [id]
  while (stack.length) {
    const cur = stack.pop()!
    for (const e of graph.edges) if (e.to === cur && !seen.has(e.from)) { seen.add(e.from); stack.push(e.from) }
  }
  seen.delete(id)
  return seen
}

export const START_TARGET = 'start'

/** The steps a stage or gate may send back to: earlier stages and gates on its own path, and Start. */
export function sendBackChoices(graph: BpGraph, id: string): { id: string; label: string }[] {
  const before = stepsBefore(graph, id)
  const out = graph.nodes.filter(n => isHuman(n.kind) && before.has(n.id)).map(n => ({ id: n.id, label: n.label || n.id }))
  return [{ id: START_TARGET, label: 'Start' }, ...out]
}

/** The stages and gates, other than this one, whose holder a stage can keep away from. */
export const excludeChoices = (graph: BpGraph, id: string) =>
  graph.nodes.filter(n => isHuman(n.kind) && n.id !== id).map(n => ({ id: n.id, label: n.label || n.id }))

export interface KnownField { field: BlueprintField; from: string }

/** The fields a gate hands back, named by the gate's id so two gates never clash. */
export function gateFields(gateId: string): BlueprintField[] {
  return [
    { key: `${gateId}_decision`, label: 'Decision', type: 'choice', required: true, choices: ['approved', 'declined'] },
    { key: `${gateId}_comment`, label: 'Comment', type: 'long_text', required: false },
  ]
}

export const returnsOf = (node: BpNode): BlueprintField[] =>
  node.kind === 'gate' ? gateFields(node.id) : Array.isArray(node.config.returns) ? node.config.returns as BlueprintField[] : []

/** Every field the route can have by the time it reaches a step: the start form, and what the steps before it hand back. */
export function fieldsBefore(graph: BpGraph, startForm: BlueprintField[], id: string): KnownField[] {
  const before = stepsBefore(graph, id)
  const out: KnownField[] = startForm.map(field => ({ field, from: 'Start form' }))
  for (const n of graph.nodes) if (before.has(n.id) && isHuman(n.kind)) {
    for (const field of returnsOf(n)) out.push({ field, from: n.label || n.id })
  }
  return out
}

/** Fields other steps hand back that this one cannot be sure of: a step beside it, which may have a draft to look at. */
export function fieldsBeside(graph: BpGraph, startForm: BlueprintField[], id: string): KnownField[] {
  const known = new Set(fieldsBefore(graph, startForm, id).map(k => k.field.key))
  const out: KnownField[] = []
  for (const n of graph.nodes) if (n.id !== id && isHuman(n.kind)) {
    for (const field of returnsOf(n)) if (!known.has(field.key)) out.push({ field, from: n.label || n.id })
  }
  return out
}

/** Every field defined anywhere, for a target that reads a field. */
export function allFields(graph: BpGraph, startForm: BlueprintField[]): KnownField[] {
  const out: KnownField[] = startForm.map(field => ({ field, from: 'Start form' }))
  for (const n of graph.nodes) if (isHuman(n.kind)) for (const field of returnsOf(n)) out.push({ field, from: n.label || n.id })
  return out
}

// ── Targets and rules ───────────────────────────────────────────────────────

export const TARGET_KINDS: { value: TargetKind; label: string }[] = [
  { value: 'seat', label: 'A role' },
  { value: 'unit', label: 'A team' },
  { value: 'poster_manager', label: 'The poster’s manager' },
  { value: 'unit_in_field', label: 'The team in a field of the job' },
  { value: 'person_in_field', label: 'The person in a field of the job' },
  { value: 'manager_of_person_in_field', label: 'The manager of the person in a field' },
  { value: 'routing_table', label: 'A routing table' },
]

export const RULES: { value: RuleKind; label: string; help: string }[] = [
  { value: 'seat_holder', label: 'Role holder', help: 'The role’s holder, or their stand-in, or the head while the role is open.' },
  { value: 'head_of_unit', label: 'Team lead', help: 'The lead of the team.' },
  { value: 'team_queue', label: 'Shared queue (claim)', help: 'Waits in the team’s queue; a member with one of the chosen job titles claims it.' },
  { value: 'round_robin', label: 'Round robin', help: 'The next role in the team’s order after the last one given this step.' },
  { value: 'least_busy', label: 'Least busy', help: 'The role whose holder has the fewest open steps.' },
]

/** Targets that are a seat go with the seat holder rule; targets that are a unit go with the other four. */
export const SEAT_TARGETS: TargetKind[] = ['seat', 'poster_manager', 'person_in_field', 'manager_of_person_in_field']
export const unitRule = (rule: string | undefined) => !!rule && rule !== 'seat_holder'

/** The rule that goes with a target when the one chosen does not. */
export function ruleFor(kind: TargetKind, current: string | undefined): RuleKind {
  if (kind === 'routing_table') return (current as RuleKind) || 'head_of_unit'
  if (SEAT_TARGETS.includes(kind)) return 'seat_holder'
  return unitRule(current) ? current as RuleKind : 'head_of_unit'
}

export const targetOf = (node: BpNode): BlueprintTarget | null => {
  const t = node.config.target
  return t && typeof t === 'object' && !Array.isArray(t) ? t as BlueprintTarget : null
}

export const notifyTargetsOf = (node: BpNode): BlueprintTarget[] =>
  Array.isArray(node.config.to) ? node.config.to as BlueprintTarget[] : []

/** What the board needs to put names to ids: the units and seats of the organization. */
export interface OrgNames {
  unit: (id: string) => { name: string; active: boolean } | undefined
  seat: (id: string) => { title: string; unitName: string | null } | undefined
}

export function targetText(t: BlueprintTarget | null, names: OrgNames, plain = false): string {
  if (!t) return 'Choose who it is for'
  const unit = (id?: string) => (id ? names.unit(id)?.name ?? 'a team that is gone' : 'choose a team')
  switch (t.kind) {
    case 'seat': return t.seatId ? names.seat(t.seatId)?.title ?? 'a role that is gone' : 'choose a role'
    case 'unit': return `${unit(t.unitId)}${t.includeBelow ? ' and below' : ''}`
    case 'poster_manager': return plain ? 'The poster’s manager' : 'Poster’s manager'
    case 'unit_in_field': return !t.field || t.field === 'unit' ? 'The team picked on the start form' : `The team in ${t.field}`
    case 'person_in_field': return `Person in ${t.field || 'a field'}`
    case 'manager_of_person_in_field': return `Manager of ${t.field || 'a person field'}`
    case 'routing_table': return `By ${t.field || 'a field'}, ${(t.rows?.length ?? 0) + (t.default ? 1 : 0)} rows`
  }
}

const ruleLabel = (r: unknown) => RULES.find(x => x.value === r)?.label

/** The third line of a step's card, and the line of the route list. */
export function stepSummary(node: BpNode, names: OrgNames): string {
  switch (node.kind) {
    case 'start': return 'The start form'
    case 'stage': case 'gate': {
      const rule = ruleLabel(node.config.rule)
      const who = targetText(targetOf(node), names)
      return rule && node.config.rule !== 'seat_holder' ? `${who}, ${rule.toLowerCase()}` : who
    }
    case 'side_by_side': return 'Every path starts'
    case 'wait_for_all': return 'Waits for every path'
    case 'choose_path': return [...casesOf(node).map((c, i) => c.label.trim() || `Case ${i + 1}`), 'otherwise'].join(' · ')
    case 'notify': {
      const to = notifyTargetsOf(node).map(t => targetText(t, names, true))
      return to.length ? `Tells ${to.join(', ')}` : 'Choose whom to tell'
    }
    case 'hand_back': return 'To the poster’s role'
  }
}

/** Ids of the units and seats a step names that no longer exist, so the stage can say "choose a unit". */
export function missingRefs(node: BpNode, names: OrgNames): { units: number; seats: number } {
  let units = 0
  let seats = 0
  const row = (r: { unitId?: string; seatId?: string } | undefined | null) => {
    if (!r) return
    if (r.unitId && !names.unit(r.unitId)?.active) units++
    if (r.seatId && !names.seat(r.seatId)) seats++
  }
  const target = (t: BlueprintTarget | null) => {
    if (!t) return
    if (t.kind === 'unit' && !names.unit(t.unitId ?? '')?.active) units++
    if (t.kind === 'seat' && t.seatId && !names.seat(t.seatId)) seats++
    t.rows?.forEach(row)
    row(t.default)
  }
  if (node.kind === 'stage' || node.kind === 'gate') target(targetOf(node))
  if (node.kind === 'notify') notifyTargetsOf(node).forEach(target)
  return { units, seats }
}

/** A stage or gate whose target names no unit at all, or one that is gone: it is shown as "choose a unit". */
export const needsUnit = (node: BpNode, names: OrgNames) => missingRefs(node, names).units > 0

// ── The route as a list ─────────────────────────────────────────────────────

export interface RouteRow {
  node: BpNode
  /** Where each exit leads, with the name of the exit when there is more than one. */
  then: { via: string; to: string }[]
  needs: string[]
  returns: string[]
  sendBack: string[]
}

const strs = (v: unknown): string[] => (Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : [])

/** The steps in the order a job meets them (Start first, each step after the one that leads to it), for a list. */
export function routeRows(graph: BpGraph): RouteRow[] {
  const byId = new Map(graph.nodes.map(n => [n.id, n]))
  const name = (id: string) => (id === START_TARGET && !byId.has(id) ? 'Start' : byId.get(id)?.label || id)
  const order: BpNode[] = []
  const seen = new Set<string>()
  const queue = graph.nodes.filter(n => n.kind === 'start').map(n => n.id)
  while (queue.length) {
    const id = queue.shift()!
    const node = byId.get(id)
    if (!node || seen.has(id)) continue
    seen.add(id)
    order.push(node)
    for (const b of exitsOf(node)) {
      const e = wireAt(graph, id, b)
      if (e) queue.push(e.to)
    }
  }
  for (const n of graph.nodes) if (!seen.has(n.id)) order.push(n)
  return order.map(node => {
    const exits = exitsOf(node)
    const then = exits.flatMap(b => {
      const e = wireAt(graph, node.id, b)
      return e ? [{ via: exits.length > 1 ? exitLabel(b, node) : '', to: name(e.to) }] : []
    })
    return {
      node, then,
      needs: strs(node.config.needs),
      returns: returnsOf(node).map(f => f.key),
      sendBack: strs(node.config.sendBackTo).map(name),
    }
  })
}
