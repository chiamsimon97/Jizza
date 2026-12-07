/**
 * The canvas builder's model and its translation to and from the engine's workflow graph.
 *
 * Ported from the original Jizza builder (frontend/src/domain/builder.ts). Two changes: node
 * settings are real fields instead of free "key: value" text, and connections can be set
 * explicitly, including a branch's yes and no exits.
 */

import { contractIssues } from './moduleContract'
import { readGroups, writeGroups, type StepGroup } from './groupModel'

export type NodeType = 'TRIGGER' | 'AGENT_STEP' | 'HUMAN_INTERVENTION' | 'CONNECTOR_TOOL' | 'TRANSFORM' | 'BRANCH' | 'END'
  | 'PARALLEL' | 'JOIN' | 'WAIT' | 'SUB_WORKFLOW' | 'FOR_EACH'
  | 'APPROVAL' | 'HTTP_REQUEST' | 'FILTER' | 'SWITCH' | 'SET_VARIABLE' | 'STORAGE' | 'NOTIFY'
  | 'MCP_TOOL' | 'SCRIPT' | 'DEVICE_ACTION' | 'ORG_JOB'

/**
 * Which exit of a node an edge leaves from: "true"/"false" on a branch, a lane letter on a
 * parallel step (every lane runs), "approved"/"rejected" on an approval, a case id or "else" on
 * a paths step, null on a node with a single exit. A paths step's exits come from its config,
 * so this is any string; {@link exitsOf} says which ones a node has.
 */
export type ExitKey = string | null

/** A parallel step's lanes. Two must be connected; the third is there when needed. */
export const LANES = ['a', 'b', 'c'] as const

/** One of a paths step's cases. The id is the exit's key and stays put when the label changes. */
export interface SwitchCase { id: string; label: string; condition: string }

/** The most cases a paths step can have, besides "else" (the engine allows the same). */
export const MAX_CASES = 10

export const NODE_W = 200
export const NODE_H = 92
const COL_W = 250
const ROW_H = 130

export interface CanvasNode {
  id: string
  type: NodeType
  label: string
  /** The engine's node config, minus the canvas position. */
  config: Record<string, unknown>
  x: number
  y: number
}

/** {@code branch} names the exit the edge leaves from; see {@link ExitKey}. */
export interface CanvasEdge {
  from: string
  to: string
  branch: ExitKey
}

export interface CanvasGraph {
  nodes: CanvasNode[]
  edges: CanvasEdge[]
  /** Step groups drawn on the canvas; the engine ignores them. See groupModel. */
  groups?: StepGroup[]
}

/** A palette item may be a plain node type or a ready-configured version of one. */
export interface PaletteEntry {
  type: NodeType
  label: string
  group: string
  config?: Record<string, unknown>
}

export const NODE_META: Record<NodeType, { label: string; desc: string; tone: string }> = {
  TRIGGER: { label: 'Start', desc: 'Where the workflow begins.', tone: 'bg-gray-900 text-white dark:bg-gray-100 dark:text-gray-900' },
  AGENT_STEP: { label: 'Ask an agent', desc: 'A specialist does a task.', tone: 'bg-brand-500 text-white' },
  HUMAN_INTERVENTION: { label: 'Ask me', desc: 'Pauses and asks you.', tone: 'bg-amber-500 text-white' },
  CONNECTOR_TOOL: { label: 'Run a service action', desc: 'Calls a tool on a connected service.', tone: 'bg-sky-600 text-white' },
  TRANSFORM: { label: 'Work out a value', desc: 'Reshapes data between steps.', tone: 'bg-violet-600 text-white' },
  BRANCH: { label: 'Split yes or no', desc: 'Splits on a yes/no condition.', tone: 'bg-emerald-600 text-white' },
  END: { label: 'End the run', desc: 'Finishes the run.', tone: 'bg-gray-400 text-white dark:bg-gray-600' },
  PARALLEL: { label: 'Run paths at once', desc: 'Runs several paths at once.', tone: 'bg-teal-600 text-white' },
  JOIN: { label: 'Wait for all paths', desc: 'Waits for every path (an hour at most, unless you change it), then carries on.', tone: 'bg-teal-700 text-white' },
  WAIT: { label: 'Wait a while', desc: 'Pauses for a while or until a time.', tone: 'bg-orange-500 text-white' },
  SUB_WORKFLOW: { label: 'Run a module', desc: 'Runs another workflow as one step: give it inputs, map its outputs.', tone: 'bg-indigo-600 text-white' },
  FOR_EACH: { label: 'Repeat for each item', desc: 'Runs a workflow once per item in a list.', tone: 'bg-fuchsia-600 text-white' },
  APPROVAL: { label: 'Ask for approval', desc: 'Waits for you to approve or reject.', tone: 'bg-amber-600 text-white' },
  HTTP_REQUEST: { label: 'Call a web address', desc: 'Calls any URL or API.', tone: 'bg-cyan-600 text-white' },
  FILTER: { label: 'Carry on only if', desc: 'Carries on only when a condition is true.', tone: 'bg-lime-600 text-white' },
  SWITCH: { label: 'Choose a path', desc: 'Picks one of several paths by condition.', tone: 'bg-green-700 text-white' },
  SCRIPT: { label: 'Run a function', desc: 'Runs one of your functions: map its inputs; later steps map its result.', tone: 'bg-violet-800 text-white' },
  SET_VARIABLE: { label: 'Set variables', desc: 'Keeps values for later steps.', tone: 'bg-purple-600 text-white' },
  STORAGE: { label: 'Remember between runs', desc: 'Remembers values between runs.', tone: 'bg-slate-600 text-white' },
  NOTIFY: { label: 'Notify me', desc: 'Sends you a notification.', tone: 'bg-rose-500 text-white' },
  MCP_TOOL: { label: 'Use an MCP tool', desc: 'Calls a tool on an MCP server you added.', tone: 'bg-violet-700 text-white' },
  ORG_JOB: { label: 'Work a job', desc: 'Reads, fills in, starts or hands back the job that reached you in an organization, as your agent would.', tone: 'bg-indigo-700 text-white' },
  DEVICE_ACTION: { label: 'Do something on a device', desc: 'Runs an action on your computer or phone with the Jizza Agent app.', tone: 'bg-stone-700 text-white' },
}

const entries = (group: string, ...types: NodeType[]): PaletteEntry[] => types.map(type => ({ type, label: NODE_META[type].label, group }))
const web = (label: string, action: string, version = 1): PaletteEntry => ({
  type: 'DEVICE_ACTION', label, group: 'Web Automation', config: { preset: 'web', action, version, target: 'sameBrowser' },
})

/** Web steps are deliberately ordered to match the browser action contract. */
export const WEB_PALETTE: PaletteEntry[] = [
  web('Open URL', 'browser.open', 2),
  web('Click', 'browser.click', 2),
  web('Point at it', 'browser.hover'),
  web('Type text', 'browser.setText'),
  web('Read text', 'browser.getText'),
  web('Set checkbox', 'browser.setCheckbox'),
  web('Get checkbox state', 'browser.getCheckbox'),
  web('Make sure it is on, off or open', 'browser.ensureState'),
  web('Set a number with + and −', 'browser.setNumber'),
  web('Always close this if it shows up', 'browser.alwaysClose'),
  web('Select item', 'browser.selectItem'),
  web('Read a table', 'browser.extractTable'),
  web('Act on a table row', 'browser.tableRow'),
  web('Select radio button', 'browser.selectRadio'),
  web('Get radio button state', 'browser.getRadio'),
  web('Scroll', 'browser.scroll'),
  web('Press a key', 'browser.sendKeys'),
  web('Type text key by key', 'browser.typeInto'),
  web('Check it is on the page', 'browser.exists'),
  web('Check the page shows', 'browser.assert'),
  web('Switch to', 'browser.switchTo'),
  web('Refresh page', 'browser.refresh'),
  web('Get element selectors', 'browser.getSelectors'),
  web('Get web page details', 'browser.pageInfo'),
  web('Go forward a page', 'browser.forward'),
  web('Go back a page', 'browser.back'),
  web('Close browser', 'browser.close'),
  web('Wait', 'browser.wait'),
  web('Wait until the page answers', 'browser.waitFor'),
  web('Screenshot', 'browser.screenshot'),
  web('Upload a file', 'browser.uploadFile'),
  web('Download a file', 'browser.download'),
  web('Answer browser pop-ups', 'browser.handleDialog'),
  web('Drag this onto that', 'browser.dragDrop'),
  web('Tap on a picture', 'browser.tapPoints'),
  web('Fill several fields', 'browser.fillForm'),
  {
    ...web('Fill a whole form', 'browser.fillLayer'),
    config: {
      preset: 'web', action: 'browser.fillLayer', version: 1, target: 'sameBrowser',
      inputs: { groups: [{ id: 'g1', title: 'Details' }], fields: [], buttons: [] },
    },
  },
  web('Type a date', 'browser.setDate'),
  web('Pick a date in a calendar', 'browser.pickDate'),
  web('Type and pick a suggestion', 'browser.chooseOption'),
  web('Tick several boxes', 'browser.checkItems'),
  web('Add tags', 'browser.addTags'),
  web('Pick a date range', 'browser.pickDateRange'),
  web('Pick a time slot', 'browser.pickSlot'),
  web('Write formatted text', 'browser.setRichText'),
  web('Answer a grid of choices', 'browser.answerGrid'),
  web('Let the site fill this', 'browser.siteFills'),
  web('Open the sign-in link from my email', 'browser.signInLink'),
  web('Sign in through the window that opens', 'browser.signInWindow'),
  web('Choose from a list', 'browser.clickItem'),
  web('Pick from a dropdown', 'browser.selectOption'),
  web('Read a list', 'browser.listItems'),
  web('Ask me', 'browser.ask'),
  web('Hand over to me', 'browser.handOff'),
]

/** Browser actions whose contract requires a concrete element locator. */
export const WEB_ELEMENT_ACTIONS = new Set([
  'browser.click', 'browser.hover', 'browser.setText', 'browser.getText', 'browser.setCheckbox',
  'browser.getCheckbox', 'browser.ensureState', 'browser.setNumber', 'browser.selectItem', 'browser.extractTable', 'browser.typeInto', 'browser.exists',
  'browser.dragDrop', 'browser.setDate', 'browser.checkItems', 'browser.clickItem', 'browser.listItems',
  'browser.pickDate', 'browser.chooseOption', 'browser.selectOption', 'browser.listOptions',
  'browser.tableRow', 'browser.addTags', 'browser.pickDateRange', 'browser.pickSlot',
  'browser.setRichText', 'browser.answerGrid', 'browser.siteFills', 'browser.uploadFile', 'browser.tapPoints',
])

/** Actions that can use an element, including those where it is an optional targeting mode. */
export const WEB_ELEMENT_INPUT_ACTIONS = new Set([
  ...WEB_ELEMENT_ACTIONS,
  'browser.selectRadio', 'browser.getRadio', 'browser.scroll', 'browser.sendKeys', 'browser.switchTo',
  'browser.getSelectors', 'browser.wait', 'browser.screenshot', 'browser.alwaysClose', 'browser.download',
  'browser.assert',
])

/** What "Check the page shows" can check. The page's address and title need no element. */
export const ASSERT_CHECKS: Array<{ value: string; label: string }> = [
  { value: 'shown', label: 'Is shown' },
  { value: 'gone', label: 'Is gone' },
  { value: 'text', label: 'Text' },
  { value: 'value', label: 'Field value' },
  { value: 'checked', label: 'Is ticked' },
  { value: 'unchecked', label: 'Is not ticked' },
  { value: 'number', label: 'Number' },
  { value: 'url', label: 'Page address' },
  { value: 'title', label: 'Page title' },
]
export const ASSERT_PAGE_CHECKS = new Set(['url', 'title'])
/** Checks that compare what the page shows with an expected text. */
export const ASSERT_TEXT_CHECKS = new Set(['text', 'value', 'url', 'title'])
/** How a number check compares the first number the element shows with its number. */
export const NUMBER_COMPARES: Array<{ value: string; label: string }> = [
  { value: 'lt', label: 'Less than' },
  { value: 'lte', label: 'At most' },
  { value: 'eq', label: 'Equal to' },
  { value: 'gte', label: 'At least' },
  { value: 'gt', label: 'More than' },
]

/** Whether a web step needs an element: always for some actions, and for a check of an element. */
export function webStepNeedsElement(action: string, inputs: Record<string, unknown>): boolean {
  if (action === 'browser.assert') return !ASSERT_PAGE_CHECKS.has(typeof inputs.check === 'string' ? inputs.check : '')
  return WEB_ELEMENT_ACTIONS.has(action)
}

/** The palette's steps, grouped by what they do. Start is added once, automatically. */
export const PALETTE_GROUPS: Array<{ title: string; icon?: 'globe'; entries: PaletteEntry[] }> = [
  { title: 'Agents and people', entries: entries('Agents and people', 'AGENT_STEP', 'HUMAN_INTERVENTION', 'APPROVAL', 'NOTIFY') },
  { title: 'Apps and webhooks', entries: entries('Apps and webhooks', 'CONNECTOR_TOOL', 'MCP_TOOL', 'HTTP_REQUEST', 'DEVICE_ACTION') },
  { title: 'Organization', entries: entries('Organization', 'ORG_JOB') },
  { title: 'Web Automation', icon: 'globe', entries: WEB_PALETTE },
  { title: 'Data', entries: entries('Data', 'TRANSFORM', 'SCRIPT', 'SET_VARIABLE', 'STORAGE') },
  { title: 'Conditions and paths', entries: entries('Conditions and paths', 'BRANCH', 'SWITCH', 'FILTER', 'PARALLEL', 'JOIN') },
  { title: 'Flow control', entries: entries('Flow control', 'WAIT', 'FOR_EACH', 'SUB_WORKFLOW', 'END') },
]

/** What can be dragged from the palette, in group order. */
export const PALETTE: PaletteEntry[] = PALETTE_GROUPS.flatMap(g => g.entries)

/** The title of the group a step type is listed under. */
export const groupOf = (type: NodeType): string => PALETTE.find(e => e.type === type && !e.config)?.group ?? ''

const toExit = (v: unknown): ExitKey => (v === true ? 'true' : v === false ? 'false' : typeof v === 'string' && v ? v : null)

const NODE_TYPES = new Set<string>(Object.keys(NODE_META))

let counter = 0
export function newId(type: NodeType): string {
  counter += 1
  return `${type.toLowerCase()}_${Date.now().toString(36)}${counter}`
}

/**
 * A new step. Paths and set-variable steps start with one empty row, so there is something to fill
 * in; a wait starts at an hour and a webhook as a JSON POST, which is what their settings show.
 */
export function newNode(typeOrEntry: NodeType | PaletteEntry, x: number, y: number): CanvasNode {
  const entry = typeof typeOrEntry === 'string' ? undefined : typeOrEntry
  const type = entry?.type ?? typeOrEntry as NodeType
  const config: Record<string, unknown> = type === 'SWITCH' ? { cases: [{ id: 'case1', label: 'Path 1', condition: '' }] }
    : type === 'SET_VARIABLE' ? { variables: [{ name: '', expr: '' }] }
    : type === 'WAIT' ? { duration: 'PT1H' }
    : type === 'HTTP_REQUEST' ? { method: 'POST', bodyType: 'json' } : {}
  return {
    id: type === 'TRIGGER' ? 'start' : newId(type), type, label: entry?.label ?? NODE_META[type].label,
    config: { ...config, ...entry?.config }, x, y,
  }
}

export function emptyGraph(): CanvasGraph {
  return { nodes: [newNode('TRIGGER', 30, 150)], edges: [] }
}

/** Reads an engine graph. Saved canvas positions are used; anything else is laid out left to right. */
export function fromGraph(graph: unknown): CanvasGraph {
  const g = graph as { nodes?: Array<Record<string, unknown>>; edges?: Array<Record<string, unknown>>; groups?: unknown } | null
  if (!g || !Array.isArray(g.nodes) || g.nodes.length === 0) return emptyGraph()

  const edges: CanvasEdge[] = (Array.isArray(g.edges) ? g.edges : []).map(e => ({
    from: String(e.from), to: String(e.to), branch: toExit(e.branch),
  }))
  const layout = autoLayout(g.nodes.map(n => String(n.id)), edges, g.nodes.find(n => n.type === 'TRIGGER')?.id as string | undefined)

  const nodes: CanvasNode[] = g.nodes.map(n => {
    const { ui, ...config } = (n.config ?? {}) as Record<string, unknown> & { ui?: { x?: number; y?: number } }
    const type = (NODE_TYPES.has(String(n.type)) ? n.type : 'TRANSFORM') as NodeType
    const at = layout.get(String(n.id)) ?? { x: 30, y: 150 }
    return {
      id: String(n.id), type, label: typeof n.label === 'string' && n.label ? n.label : NODE_META[type].label,
      config, x: typeof ui?.x === 'number' ? ui.x : at.x, y: typeof ui?.y === 'number' ? ui.y : at.y,
    }
  })
  const groups = readGroups(g.groups, nodes)
  return groups.length ? { nodes, edges, groups } : { nodes, edges }
}

/** Columns by the longest path from the start (so every edge points right), rows in order. */
function autoLayout(ids: string[], edges: CanvasEdge[], start?: string): Map<string, { x: number; y: number }> {
  const depth = new Map<string, number>()
  if (start) depth.set(start, 0)
  // The graph is acyclic, so relaxing every edge |nodes| times settles the longest paths.
  for (let i = 0; i < ids.length; i++) {
    let changed = false
    for (const e of edges) {
      const d = depth.get(e.from)
      if (d !== undefined && (depth.get(e.to) ?? -1) < d + 1) { depth.set(e.to, d + 1); changed = true }
    }
    if (!changed) break
  }
  let orphan = Math.max(0, ...depth.values()) + 1
  for (const id of ids) if (!depth.has(id)) depth.set(id, orphan++)
  const rows = new Map<number, number>()
  const out = new Map<string, { x: number; y: number }>()
  for (const id of ids) {
    const col = depth.get(id)!
    const row = rows.get(col) ?? 0
    rows.set(col, row + 1)
    out.set(id, { x: 30 + col * COL_W, y: 40 + row * ROW_H })
  }
  return out
}

/** Re-arranges every node left to right ("Tidy up"). */
export function tidy(graph: CanvasGraph): CanvasGraph {
  const at = autoLayout(graph.nodes.map(n => n.id), graph.edges, graph.nodes.find(n => n.type === 'TRIGGER')?.id)
  return { ...graph, nodes: graph.nodes.map(n => ({ ...n, ...(at.get(n.id) ?? {}) })) }
}

/** Every step reachable from {@code id}, not counting itself. */
export function descendantsOf(graph: CanvasGraph, id: string): string[] {
  const seen = new Set<string>()
  const stack = graph.edges.filter(e => e.from === id).map(e => e.to)
  while (stack.length) {
    const next = stack.pop()!
    if (next === id || seen.has(next)) continue
    seen.add(next)
    for (const e of graph.edges) if (e.from === next) stack.push(e.to)
  }
  return [...seen]
}

/**
 * Puts a step's edited copy back into the graph: its settings, and the connections leaving it.
 * Everything else comes from {@code graph}, so changes made on the canvas meanwhile are kept.
 */
export function applyStepEdit(graph: CanvasGraph, edited: CanvasGraph, id: string): CanvasGraph {
  const node = edited.nodes.find(n => n.id === id)
  if (!node || !graph.nodes.some(n => n.id === id)) return graph
  // The step's paths can add steps (a path's first step) and take a side path's or async sub wire's steps away.
  const had = new Set(graph.nodes.map(n => n.id))
  const kept = new Set(edited.nodes.map(n => n.id))
  const added = edited.nodes.filter(n => !had.has(n.id))
  const addedIds = new Set(added.map(n => n.id))
  const gone = new Set(graph.nodes.filter(n => !kept.has(n.id) && subWireOf(graph, n.id)?.parent === id).map(n => n.id))
  const ids = new Set([...had, ...addedIds].filter(x => !gone.has(x)))
  const groups = gone.size ? graph.groups?.map(g => ({ ...g, nodes: g.nodes.filter(n => !gone.has(n)) })).filter(g => g.nodes.length > 0) : graph.groups
  return {
    ...graph,
    nodes: [...graph.nodes.filter(n => !gone.has(n.id)).map(n => (n.id === id ? { ...node, x: n.x, y: n.y } : n)), ...added],
    edges: [
      ...graph.edges.filter(e => e.from !== id && !gone.has(e.from) && !gone.has(e.to)),
      ...edited.edges.filter(e => (e.from === id || addedIds.has(e.from)) && ids.has(e.to)),
    ],
    ...(graph.groups ? { groups } : {}),
  }
}

/** The nearest spot at or below (x, y) where a new step would not sit on top of another. */
export function freeSpot(graph: CanvasGraph, x: number, y: number): { x: number; y: number } {
  const clashes = (ty: number) => graph.nodes.some(n => Math.abs(n.x - x) < NODE_W && Math.abs(n.y - ty) < NODE_H)
  for (let i = 0; i < 50; i++) {
    for (const ty of i === 0 ? [y] : [y + i * ROW_H, y - i * ROW_H]) if (ty >= 0 && !clashes(ty)) return { x, y: ty }
  }
  return { x, y }
}

/** Puts a new step on an existing connection: from → new → to, keeping the from side's exit. */
export function insertOnEdge(graph: CanvasGraph, edge: CanvasEdge, type: NodeType | PaletteEntry): { graph: CanvasGraph; id: string } {
  const from = graph.nodes.find(n => n.id === edge.from)
  const to = graph.nodes.find(n => n.id === edge.to)
  const at = freeSpot(graph, from && to ? Math.round((from.x + to.x) / 2) : 0, from && to ? Math.round((from.y + to.y) / 2) + ROW_H : 0)
  const node = newNode(type, at.x, at.y)
  const edges = graph.edges.filter(e => !(e.from === edge.from && e.to === edge.to && e.branch === edge.branch))
  edges.push({ from: edge.from, to: node.id, branch: edge.branch })
  // The onward path leaves from the first exit: a branch's "yes", a parallel step's first lane,
  // an approval's "approved", a paths step's first case.
  if (node.type !== 'END') edges.push({ from: node.id, to: edge.to, branch: exitsOf(node)[0] })
  return { graph: { ...graph, nodes: [...graph.nodes, node], edges }, id: node.id }
}

/** Adds a step on a given exit of a node, replacing whatever that exit pointed at before. */
export function addAfter(graph: CanvasGraph, from: string, branch: ExitKey, type: NodeType | PaletteEntry): { graph: CanvasGraph; id: string } {
  const source = graph.nodes.find(n => n.id === from)
  const siblings = graph.edges.filter(e => e.from === from).length
  // One row down per exit; the first of several goes up a row when something is already connected.
  const lane = Math.max(0, source ? exitsOf(source).indexOf(branch) : 0)
  const offset = lane === 0 && branch !== null && siblings ? -ROW_H : lane * ROW_H
  const at = freeSpot(graph, (source?.x ?? 0) + COL_W, (source?.y ?? 0) + offset)
  const node = newNode(type, at.x, at.y)
  const withNode = { ...graph, nodes: [...graph.nodes, node] }
  return { graph: setNext(withNode, from, branch, node.id), id: node.id }
}

/**
 * Puts a chain of steps (such as a recording) after a node, under new ids. Whatever followed that
 * exit now follows the chain, so the chain is spliced in, not added beside it.
 */
export function insertChain(graph: CanvasGraph, from: string, branch: ExitKey, chain: { nodes: CanvasNode[]; edges: CanvasEdge[] }): { graph: CanvasGraph; ids: string[] } {
  if (chain.nodes.length === 0) return { graph, ids: [] }
  const ids = new Map(chain.nodes.map(n => [n.id, newId(n.type)]))
  const source = graph.nodes.find(n => n.id === from)
  const heads = chain.nodes.filter(n => !chain.edges.some(e => e.to === n.id))
  const tails = chain.nodes.filter(n => !chain.edges.some(e => e.from === n.id))
  const at = freeSpot(graph, (source?.x ?? 0) + COL_W, source?.y ?? 0)
  const first = chain.nodes[0]
  const nodes = chain.nodes.map(n => ({ ...n, id: ids.get(n.id)!, config: structuredClone(n.config), x: at.x + (n.x - first.x), y: at.y + (n.y - first.y) }))
  const edges = chain.edges.map(e => ({ ...e, from: ids.get(e.from)!, to: ids.get(e.to)! }))
  const previous = graph.edges.find(e => e.from === from && e.branch === branch)?.to
  let next: CanvasGraph = { ...graph, nodes: [...graph.nodes, ...nodes], edges: [...graph.edges, ...edges] }
  next = setNext(next, from, branch, ids.get(heads[0].id)!)
  if (previous && tails.length === 1) next = setNext(next, ids.get(tails[0].id)!, null, previous)
  return { graph: next, ids: nodes.map(n => n.id) }
}

/**
 * Copies nodes (with the connections between them) to new ids, offset so the copy is visible.
 * Start is never copied: a workflow has exactly one.
 */
export function cloneNodes(graph: CanvasGraph, ids: string[], source: CanvasGraph = graph, offset = 40): { graph: CanvasGraph; ids: string[] } {
  const picked = source.nodes.filter(n => ids.includes(n.id) && n.type !== 'TRIGGER')
  const map = new Map(picked.map(n => [n.id, newId(n.type)]))
  const nodes = picked.map(n => ({ ...n, id: map.get(n.id)!, config: structuredClone(n.config), x: n.x + offset, y: n.y + offset }))
  const edges = source.edges.filter(e => map.has(e.from) && map.has(e.to)).map(e => ({ ...e, from: map.get(e.from)!, to: map.get(e.to)! }))
  return { graph: { ...graph, nodes: [...graph.nodes, ...nodes], edges: [...graph.edges, ...edges] }, ids: nodes.map(n => n.id) }
}

/** Steps further up the flow, whose results a step can read as nodes.<id>. */
export function upstreamOf(graph: CanvasGraph, id: string): CanvasNode[] {
  return graph.nodes.filter(n => n.id !== id && n.type !== 'END' && reaches(graph, n.id, id))
}

/** Writes the engine graph, keeping each node's canvas position in its config. */
export function toGraph(graph: CanvasGraph) {
  return {
    nodes: graph.nodes.map(n => ({ id: n.id, type: n.type, label: n.label, config: { ...n.config, ui: { x: n.x, y: n.y } } })),
    edges: graph.edges.map(e => ({ from: e.from, to: e.to, branch: e.branch })),
    ...writeGroups(graph),
  }
}

/**
 * The exits a node has: one, a yes and a no for a branch, lanes for a parallel step, approved and
 * rejected for an approval, or one per case plus "else" for a paths step. End has none.
 */
export function exitsOf(node: Pick<CanvasNode, 'type' | 'config'>): ExitKey[] {
  if (node.type === 'END') return []
  // Any step but Start and End can start async sub wires; their ports come after the step's own.
  const async = asyncPathsOf(node).map(p => asyncExit(p.id))
  if (isBrowserStep(node)) {
    // A browser step's own exits come first; then a port per side path and per choice path.
    const own: ExitKey[] = isCheckStep(node) ? [null, 'false'] : isLayerStep(node) ? layerButtonsOf(node).map(b => b.id) : [null]
    return [...own, ...pathsOf(node).map(p => pathExit(p.id)), ...choicePathsOf(node).map(choiceExit), ...async]
  }
  if (node.type === 'BRANCH') return ['true', 'false', ...async]
  if (node.type === 'PARALLEL') return [...LANES, ...async]
  if (node.type === 'APPROVAL') return ['approved', 'rejected', ...async]
  if (node.type === 'SWITCH') return [...casesOf(node.config).map(c => c.id), 'else', ...async]
  return [null, ...async]
}

/**
 * Device steps that answer yes or no ("is this on the page?"). Their usual exit is taken on yes
 * and an optional "no" exit on no; with nothing wired to "no" they carry on either way.
 */
export const CHECK_ACTIONS: readonly string[] = ['browser.exists', 'browser.getCheckbox', 'browser.getRadio']

export function isCheckStep(node: Pick<CanvasNode, 'type' | 'config'> | undefined): boolean {
  return !!node && node.type === 'DEVICE_ACTION' && CHECK_ACTIONS.includes(String(node.config.action ?? ''))
}

/** A device layer: a whole area of a page filled in one step, then one of its buttons clicked. */
export const LAYER_ACTION = 'browser.fillLayer'

export function isLayerStep(node: Pick<CanvasNode, 'type' | 'config'> | undefined): boolean {
  return !!node && node.type === 'DEVICE_ACTION' && node.config.action === LAYER_ACTION
}

export interface LayerButton { id: string; name: string; kind?: 'submit' | 'cancel' | 'other'; element?: unknown }

/** A device layer's buttons, in order: each is a way out of the step, by its id. */
export function layerButtonsOf(node: Pick<CanvasNode, 'type' | 'config'> | undefined): LayerButton[] {
  if (!isLayerStep(node)) return []
  const inputs = node!.config.inputs as Record<string, unknown> | undefined
  const buttons = Array.isArray(inputs?.buttons) ? inputs!.buttons as Array<Record<string, unknown>> : []
  const seen = new Set<string>()
  const out: LayerButton[] = []
  for (const b of buttons) {
    const id = typeof b?.id === 'string' ? b.id.trim() : ''
    if (!id || seen.has(id)) continue
    seen.add(id)
    out.push({ ...b, id, name: typeof b.name === 'string' ? b.name : '' } as LayerButton)
  }
  return out
}

/** An id for a new layer button or field: one past the highest, so a removed one's id is never reused. */
export function nextLayerId(prefix: string, ids: string[]): string {
  const top = Math.max(0, ...ids.map(id => Number(new RegExp(`^${prefix}(\\d+)$`).exec(id)?.[1] ?? 0)))
  return `${prefix}${top + 1}`
}

/**
 * A layer button is going away: the steps on its path either move to another button's path or
 * are left on the canvas, disconnected, so nothing is deleted without the person seeing it.
 */
export function dropLayerButton(graph: CanvasGraph, stepId: string, buttonId: string, moveTo?: string): CanvasGraph {
  const edges: CanvasEdge[] = []
  for (const e of graph.edges) {
    if (e.from !== stepId || e.branch !== buttonId) { edges.push(e); continue }
    if (moveTo && !graph.edges.some(o => o.from === stepId && o.branch === moveTo)) edges.push({ ...e, branch: moveTo })
  }
  return { ...graph, edges }
}

/**
 * The exits a step needs wired: every exit except a check step's optional "no", a side path (it
 * comes back to its step) and a choice path (any other choice takes the usual exit).
 */
export function mainExitsOf(node: Pick<CanvasNode, 'type' | 'config'>): ExitKey[] {
  return isCheckStep(node) ? [null] : exitsOf(node).filter(b => !isPathExit(b))
}

// ---- Branch paths ----------------------------------------------------------------------------
//
// A browser step can have side paths (config.paths): steps run inside the step's own command when
// a field sets off a popup (or always), which then come back to the step. Its first step hangs off
// the exit "path:<id>", the rest follow by plain wires and the last has no exit (= back to the
// step). A choice step can give a choice its own exit, "choice:<name>" (listed in
// config.choicePaths); any other choice takes the usual exit.

/** A side path of a step, as config.paths keeps it. */
export interface SidePath {
  id: string
  /** fillRows: a column key; fillForm: a field's index ("0", "1"…); fillLayer: a field id. Absent: the whole step. */
  field?: string
  /** Only when the field was set to this value (trimmed, ignoring case). */
  value?: string
  /** popup: only when a popup shows after the field is set; always: whenever the field gets the value. */
  on: 'popup' | 'always'
  /** How long to wait for the popup, 0 to 10000 ms. */
  waitMs?: number
  label?: string
  /** false: its steps run in the background while the step goes on (an async sub wire in the builder). Absent: true. */
  wait?: boolean
  /** before: it runs just before its field is set (for its value, or always), with nothing to watch for yet. Absent: after. */
  when?: 'before'
}

export const PATH_ID = /^[a-z][a-z0-9_-]{0,39}$/
export const DEFAULT_PATH_WAIT = 2000
export const MAX_PATH_WAIT = 10000

/** Steps that choose one of several options, whose choices can each have their own exit. */
export const CHOICE_ACTIONS: readonly string[] = ['browser.clickOneOf', 'browser.selectOption', 'browser.selectRadio', 'browser.chooseOption']

export const pathExit = (id: string): string => `path:${id}`
export const choiceExit = (name: string): string => `choice:${name}`
export const asyncExit = (id: string): string => `async:${id}`
/** Whether an exit is a side path's, an async sub wire's or a choice path's port rather than one of the step's own exits. */
export const isPathExit = (b: ExitKey): b is string => typeof b === 'string' && (b.startsWith('path:') || b.startsWith('choice:') || b.startsWith('async:'))

/** What a path exit is: a side path (sync sub wire) or an async sub wire by id, or a choice path by the choice's name. */
export function parsePathExit(b: ExitKey): { kind: 'path'; id: string } | { kind: 'async'; id: string } | { kind: 'choice'; name: string } | null {
  if (typeof b !== 'string') return null
  if (b.startsWith('path:')) return { kind: 'path', id: b.slice(5) }
  if (b.startsWith('async:')) return { kind: 'async', id: b.slice(6) }
  if (b.startsWith('choice:')) return { kind: 'choice', name: b.slice(7) }
  return null
}

/**
 * The four kinds of wire: the main line (each step waits for the one before), a sync sub wire (a
 * side path: the step waits for it), an async sub wire (nothing waits for it) and a choice wire
 * (a branch of the main line).
 */
export type WireKind = 'main' | 'sync' | 'async' | 'choice'

export function wireKindOf(b: ExitKey): WireKind {
  const p = parsePathExit(b)
  return !p ? 'main' : p.kind === 'path' ? 'sync' : p.kind
}

/**
 * A wire's kind as drawn and listed, knowing its step: a side path that doesn't wait
 * ({@code wait: false}) is an async sub wire in the builder; otherwise as {@link wireKindOf}.
 */
export function wireKindIn(node: Pick<CanvasNode, 'type' | 'config'> | undefined, b: ExitKey): WireKind {
  const p = parsePathExit(b)
  if (p?.kind === 'path' && pathsOf(node).find(x => x.id === p.id)?.wait === false) return 'async'
  return wireKindOf(b)
}

export function isBrowserStep(node: Pick<CanvasNode, 'type' | 'config'> | undefined): boolean {
  return !!node && node.type === 'DEVICE_ACTION' && typeof node.config.action === 'string' && node.config.action.startsWith('browser.')
}

export function isChoiceStep(node: Pick<CanvasNode, 'type' | 'config'> | undefined): boolean {
  return !!node && node.type === 'DEVICE_ACTION' && CHOICE_ACTIONS.includes(String(node.config.action ?? ''))
}

/** A step's side paths, skipping anything that isn't one (and a second path with the same id). */
export function pathsOf(node: Pick<CanvasNode, 'type' | 'config'> | undefined): SidePath[] {
  if (!isBrowserStep(node)) return []
  const raw = Array.isArray(node!.config.paths) ? node!.config.paths as Array<Record<string, unknown>> : []
  const seen = new Set<string>()
  const out: SidePath[] = []
  for (const p of raw) {
    const id = typeof p?.id === 'string' ? p.id : ''
    if (!PATH_ID.test(id) || seen.has(id)) continue
    seen.add(id)
    const path: SidePath = { id, on: p.on === 'always' ? 'always' : 'popup' }
    if (typeof p.field === 'string' && p.field) path.field = p.field
    if (typeof p.value === 'string' && p.value.trim()) path.value = p.value
    if (typeof p.waitMs === 'number' && Number.isFinite(p.waitMs)) path.waitMs = p.waitMs
    if (typeof p.label === 'string' && p.label.trim()) path.label = p.label
    if (p.wait === false) path.wait = false
    if (p.when === 'before') { path.when = 'before'; path.on = 'always' }
    out.push(path)
  }
  return out
}

/** The choices of a step that have their own exit, in order, once each. */
export function choicePathsOf(node: Pick<CanvasNode, 'type' | 'config'> | undefined): string[] {
  if (!isBrowserStep(node)) return []
  const raw = Array.isArray(node!.config.choicePaths) ? node!.config.choicePaths : []
  const out: string[] = []
  for (const c of raw) {
    const name = typeof c === 'string' ? c.trim() : ''
    if (name && !out.some(o => o.toLowerCase() === name.toLowerCase())) out.push(name)
  }
  return out
}

const optionNames = (v: unknown): string[] => (Array.isArray(v) ? v : []).map(o => (
  typeof o === 'string' ? o : o && typeof o === 'object' ? String((o as { name?: unknown; label?: unknown; value?: unknown }).name
    ?? (o as { label?: unknown }).label ?? (o as { value?: unknown }).value ?? '') : ''
).trim()).filter(Boolean)

/** The choices a choice step knows of: a button group's buttons, a dropdown's or radio group's options. */
export function choicesOf(node: Pick<CanvasNode, 'type' | 'config'> | undefined): string[] {
  if (!isChoiceStep(node)) return []
  const action = String(node!.config.action)
  const inputs = (node!.config.inputs && typeof node!.config.inputs === 'object' ? node!.config.inputs : {}) as Record<string, unknown>
  const names = action === 'browser.clickOneOf' ? groupButtonsOf(node) : optionNames(inputs.options)
  const out: string[] = []
  for (const n of names) if (!out.some(o => o.toLowerCase() === n.toLowerCase())) out.push(n)
  return out
}

/** A field a side path can be on: a column of fillRows, a field of fillForm or of fillLayer. */
export interface PathField { key: string; label: string; options?: string[] }

const isTemplate = (v: string) => v.includes('{{')

/** The fields of a step a side path can be on, by the key the path names them with. */
export function pathFieldsOf(node: Pick<CanvasNode, 'type' | 'config'> | undefined): PathField[] {
  if (!isBrowserStep(node)) return []
  const action = String(node!.config.action)
  const inputs = (node!.config.inputs && typeof node!.config.inputs === 'object' ? node!.config.inputs : {}) as Record<string, unknown>
  const list = (v: unknown) => (Array.isArray(v) ? v.filter(x => x && typeof x === 'object') as Array<Record<string, unknown>> : [])
  const distinct = (values: unknown[]) => {
    const out: string[] = []
    for (const v of values) {
      const s = typeof v === 'string' ? v.trim() : ''
      if (s && !isTemplate(s) && !out.some(o => o.toLowerCase() === s.toLowerCase())) out.push(s)
    }
    return out.length ? out : undefined
  }
  if (action === 'browser.fillRows') {
    const rows = list(inputs.rows)
    return list(inputs.columns).filter(c => typeof c.key === 'string' && c.key).map(c => {
      const key = String(c.key)
      const options = distinct([...optionNames(c.options), ...rows.map(r => r[key])])
      return { key, label: typeof c.label === 'string' && c.label.trim() ? c.label.trim() : key, ...(options ? { options } : {}) }
    })
  }
  if (action === 'browser.fillForm') {
    return list(inputs.fields).map((f, i) => {
      const options = distinct([...optionNames(f.options), f.value])
      return { key: String(i), label: typeof f.label === 'string' && f.label.trim() ? f.label.trim() : `Field ${i + 1}`, ...(options ? { options } : {}) }
    })
  }
  if (action === LAYER_ACTION) {
    return list(inputs.fields).filter(f => typeof f.id === 'string' && f.id).map((f, i) => {
      const options = distinct([...optionNames(f.options), f.value])
      return { key: String(f.id), label: typeof f.label === 'string' && f.label.trim() ? f.label.trim() : `Field ${i + 1}`, ...(options ? { options } : {}) }
    })
  }
  return []
}

/** What a side path is on, as the person reads it: the field's name, or "The whole step". */
export function pathFieldLabel(node: Pick<CanvasNode, 'type' | 'config'> | undefined, field?: string): string {
  if (field === undefined) return 'The whole step'
  return pathFieldsOf(node).find(f => f.key === field)?.label ?? field
}

/** A side path's name on its port: "Food preference · if a popup shows", "Food preference = Non Veg". */
export function sidePathLabel(node: Pick<CanvasNode, 'type' | 'config'> | undefined, path: SidePath): string {
  if (path.label?.trim()) return path.label.trim()
  const on = pathFieldLabel(node, path.field)
  if (path.when === 'before') return path.value?.trim() ? `before ${on} = ${path.value.trim()}` : `${on} · before it is set`
  if (path.value?.trim()) return `${on} = ${path.value.trim()}`
  return path.on === 'always' ? `${on} · always` : `${on} · if a popup shows`
}

/**
 * An id for a new side path: one past the highest number ever given out on this step, so a removed
 * path's id is never reused (the step keeps the count in config.pathCounter).
 */
export function nextPathId(node: Pick<CanvasNode, 'type' | 'config'>): string {
  const counter = typeof node.config.pathCounter === 'number' ? node.config.pathCounter : 0
  const top = Math.max(counter, ...pathsOf(node).map(p => Number(/^p(\d+)$/.exec(p.id)?.[1] ?? 0)))
  return `p${top + 1}`
}

/** The steps of a side path, in order: its first step, then each plain wire on, while nothing else leads in. */
export function sidePathChain(graph: CanvasGraph, stepId: string, pathId: string): string[] {
  return subWireChain(graph, stepId, pathExit(pathId))
}

/** The steps of an async sub wire, in order, the same way as a side path's. */
export function asyncPathChain(graph: CanvasGraph, stepId: string, pathId: string): string[] {
  return subWireChain(graph, stepId, asyncExit(pathId))
}

function subWireChain(graph: CanvasGraph, stepId: string, exit: string): string[] {
  const out: string[] = []
  let next = graph.edges.find(e => e.from === stepId && e.branch === exit)?.to
  while (next && !out.includes(next) && next !== stepId) {
    const id: string = next
    if (graph.edges.filter(e => e.to === id).length !== 1) break
    out.push(id)
    next = graph.edges.find(e => e.from === id && e.branch === null)?.to
  }
  return out
}

/** The step and sub wire (side path or async sub wire) a step is on, if it is on one. */
export function subWireOf(graph: CanvasGraph, id: string): { parent: string; pathId: string; index: number; kind: 'path' | 'async' } | null {
  let at = id
  for (let i = 0; i <= graph.nodes.length; i++) {
    const ins = graph.edges.filter(e => e.to === at)
    if (ins.length !== 1) return null
    const e = ins[0]
    const p = parsePathExit(e.branch)
    if (p?.kind === 'path' || p?.kind === 'async') return { parent: e.from, pathId: p.id, index: i, kind: p.kind }
    if (e.branch !== null) return null
    at = e.from
  }
  return null
}

/**
 * The sub thread a step is on: whether its step waits for it (sync) or not (async), and how deep it
 * is (1 for a sub thread of the main line, 2 for one started from inside a sub thread, and so on).
 */
export function threadOf(graph: CanvasGraph, id: string, seen: Set<string> = new Set()): { kind: 'sync' | 'async'; depth: number; parent: string; exit: string } | null {
  if (seen.has(id)) return null
  seen.add(id)
  const on = subWireOf(graph, id)
  if (!on) return null
  const exit = on.kind === 'path' ? pathExit(on.pathId) : asyncExit(on.pathId)
  const kind = wireKindIn(graph.nodes.find(n => n.id === on.parent), exit) === 'async' ? 'async' : 'sync'
  return { kind, depth: (threadOf(graph, on.parent, seen)?.depth ?? 0) + 1, parent: on.parent, exit }
}

/**
 * The sub thread a wire belongs to, if any: a sub wire's own port wire, or a wire between two
 * steps of a sub thread. Wires of the main line (and choice wires) belong to none.
 */
export function wireThread(graph: CanvasGraph, edge: Pick<CanvasEdge, 'from' | 'branch'>): { kind: 'sync' | 'async'; depth: number } | null {
  const p = parsePathExit(edge.branch)
  const up = threadOf(graph, edge.from)
  if (p && p.kind !== 'choice') {
    const kind = wireKindIn(graph.nodes.find(n => n.id === edge.from), edge.branch) === 'async' ? 'async' : 'sync'
    return { kind, depth: (up?.depth ?? 0) + 1 }
  }
  return up ? { kind: up.kind, depth: up.depth } : null
}

/** The step and side path a step is on, if it is on one. */
export function sidePathOf(graph: CanvasGraph, id: string): { parent: string; pathId: string; index: number } | null {
  const on = subWireOf(graph, id)
  return on?.kind === 'path' ? { parent: on.parent, pathId: on.pathId, index: on.index } : null
}

/**
 * A step on a side path or an async sub wire: its missing exit means "back to the step" (sync) or
 * "the sub thread ends here" (async), so it needs no next step.
 */
export const isSidePathStep = (graph: CanvasGraph, id: string) => subWireOf(graph, id) !== null

/** A starting first step for a new side path: a click in the popup. */
export const POPUP_CLICK: PaletteEntry = {
  type: 'DEVICE_ACTION', label: 'Click a button in the popup', group: 'Web Automation',
  config: { preset: 'web', action: 'browser.click', version: 2, target: 'sameBrowser' },
}

/**
 * Adds a side path to a step, with {@code first} as its first step when given (Record path adds
 * one with no steps and records them onto it). The path's id is never one used before on the step.
 */
export function addSidePath(graph: CanvasGraph, stepId: string, spec: Omit<SidePath, 'id' | 'on'> & { on?: SidePath['on'] }, first?: NodeType | PaletteEntry | null): { graph: CanvasGraph; pathId: string; nodeId?: string } {
  const step = graph.nodes.find(n => n.id === stepId)
  if (!step) return { graph, pathId: '' }
  const pathId = nextPathId(step)
  const path: SidePath = { id: pathId, on: spec.on ?? 'popup' }
  if (spec.field !== undefined && spec.field !== '') path.field = spec.field
  if (spec.value?.trim()) path.value = spec.value.trim()
  path.waitMs = Math.max(0, Math.min(MAX_PATH_WAIT, Math.round(spec.waitMs ?? DEFAULT_PATH_WAIT)))
  if (spec.label?.trim()) path.label = spec.label.trim()
  const raw = Array.isArray(step.config.paths) ? step.config.paths : []
  let next = updateNode(graph, stepId, { config: { ...step.config, paths: [...raw, path], pathCounter: Number(pathId.slice(1)) } })
  if (!first) return { graph: next, pathId }
  const at = freeSpot(next, step.x + COL_W, step.y + ROW_H)
  const node = newNode(first, at.x, at.y)
  next = { ...next, nodes: [...next.nodes, node], edges: [...next.edges, { from: stepId, to: node.id, branch: pathExit(pathId) }] }
  return { graph: next, pathId, nodeId: node.id }
}

/** Changes a side path's settings (not its id). */
export function updateSidePath(graph: CanvasGraph, stepId: string, pathId: string, patch: Partial<Omit<SidePath, 'id'>>): CanvasGraph {
  const step = graph.nodes.find(n => n.id === stepId)
  if (!step) return graph
  const raw = Array.isArray(step.config.paths) ? step.config.paths as Array<Record<string, unknown>> : []
  const paths = raw.map(p => {
    if (p?.id !== pathId) return p
    const merged: Record<string, unknown> = { ...p, ...patch }
    for (const k of ['field', 'value', 'label'] as const) if (merged[k] === undefined || merged[k] === '') delete merged[k]
    if (merged.wait !== false) delete merged.wait
    if (merged.when !== 'before') delete merged.when
    else merged.on = 'always'
    if (typeof merged.waitMs === 'number') merged.waitMs = Math.max(0, Math.min(MAX_PATH_WAIT, Math.round(merged.waitMs)))
    return merged
  })
  return updateNode(graph, stepId, { config: { ...step.config, paths } })
}

/** Takes a side path off a step, with its steps (they run only as part of it). */
export function removeSidePath(graph: CanvasGraph, stepId: string, pathId: string): CanvasGraph {
  const step = graph.nodes.find(n => n.id === stepId)
  if (!step) return graph
  const chain = new Set(sidePathChain(graph, stepId, pathId))
  const raw = Array.isArray(step.config.paths) ? step.config.paths as Array<Record<string, unknown>> : []
  const paths = raw.filter(p => p?.id !== pathId)
  const { paths: _drop, ...rest } = step.config
  const config = paths.length ? { ...rest, paths } : rest
  const groups = graph.groups?.map(g => ({ ...g, nodes: g.nodes.filter(n => !chain.has(n)) })).filter(g => g.nodes.length > 0)
  return {
    ...graph,
    nodes: graph.nodes.filter(n => !chain.has(n.id)).map(n => (n.id === stepId ? { ...n, config } : n)),
    edges: graph.edges.filter(e => !chain.has(e.from) && !chain.has(e.to) && !(e.from === stepId && e.branch === pathExit(pathId))),
    ...(graph.groups ? { groups } : {}),
  }
}

/** Gives a choice its own exit, with {@code first} as the step on it when given. */
export function addChoicePath(graph: CanvasGraph, stepId: string, choice: string, first?: NodeType | PaletteEntry | null): { graph: CanvasGraph; nodeId?: string } {
  const step = graph.nodes.find(n => n.id === stepId)
  const name = choice.trim()
  if (!step || !name) return { graph }
  const have = choicePathsOf(step)
  const next = have.some(c => c.toLowerCase() === name.toLowerCase()) ? graph
    : updateNode(graph, stepId, { config: { ...step.config, choicePaths: [...have, name] } })
  const existing = have.find(c => c.toLowerCase() === name.toLowerCase()) ?? name
  if (!first) return { graph: next }
  const r = addAfter(next, stepId, choiceExit(existing), first)
  return { graph: r.graph, nodeId: r.id }
}

/**
 * Takes a choice's own exit away: the choice takes the usual exit again. The steps that were on it
 * stay on the canvas, disconnected, so nothing is deleted without the person seeing it.
 */
export function removeChoicePath(graph: CanvasGraph, stepId: string, choice: string): CanvasGraph {
  const step = graph.nodes.find(n => n.id === stepId)
  if (!step) return graph
  const left = choicePathsOf(step).filter(c => c !== choice)
  const { choicePaths: _drop, ...rest } = step.config
  return {
    ...updateNode(graph, stepId, { config: left.length ? { ...rest, choicePaths: left } : rest }),
    edges: graph.edges.filter(e => !(e.from === stepId && e.branch === choiceExit(choice))),
  }
}

// ---- Async sub wires ---------------------------------------------------------------------------
//
// Any step but Start and End can start async sub wires (config.asyncPaths): when the step
// finishes, the sub wire's steps start on their own thread and nothing waits for them. On a choice
// step one can fire only when a given choice was made. Its first step hangs off "async:<id>", the
// rest follow by plain wires and the last has no exit (the sub thread ends there). It holds no
// browser steps: the main line goes on using the browser, and two threads can't share a tab.

/** An async sub wire of a step, as config.asyncPaths keeps it. */
export interface AsyncPath {
  id: string
  /** Only on choice steps: fires only when the step chose this (trimmed, ignoring case). */
  choice?: string
  label?: string
}

/** Whether a step can start async sub wires: any step but Start and End. */
export const canHaveAsyncPaths = (node: Pick<CanvasNode, 'type'> | undefined) => !!node && node.type !== 'TRIGGER' && node.type !== 'END'

/** A step's async sub wires, skipping anything that isn't one (and a second one with the same id). */
export function asyncPathsOf(node: Pick<CanvasNode, 'type' | 'config'> | undefined): AsyncPath[] {
  if (!canHaveAsyncPaths(node)) return []
  const raw = Array.isArray(node!.config.asyncPaths) ? node!.config.asyncPaths as Array<Record<string, unknown>> : []
  const seen = new Set<string>()
  const out: AsyncPath[] = []
  for (const p of raw) {
    const id = typeof p?.id === 'string' ? p.id : ''
    if (!PATH_ID.test(id) || seen.has(id)) continue
    seen.add(id)
    const path: AsyncPath = { id }
    if (typeof p.choice === 'string' && p.choice.trim()) path.choice = p.choice.trim()
    if (typeof p.label === 'string' && p.label.trim()) path.label = p.label
    out.push(path)
  }
  return out
}

/** An async sub wire's name on its port: its label, or when it starts. */
export function asyncPathLabel(path: AsyncPath): string {
  if (path.label?.trim()) return path.label.trim()
  return path.choice ? `When “${path.choice}” is chosen` : 'When the step finishes'
}

/** An id for a new async sub wire: never one used before on the step (it keeps the count in config.asyncCounter). */
export function nextAsyncId(node: Pick<CanvasNode, 'type' | 'config'>): string {
  const counter = typeof node.config.asyncCounter === 'number' ? node.config.asyncCounter : 0
  const top = Math.max(counter, ...asyncPathsOf(node).map(p => Number(/^a(\d+)$/.exec(p.id)?.[1] ?? 0)))
  return `a${top + 1}`
}

/**
 * Adds an async sub wire to a step, with {@code first} as its first step when given; with none its
 * port is there to wire. On a choice step, {@code choice} makes it fire only for that choice.
 */
export function addAsyncPath(graph: CanvasGraph, stepId: string, spec: Omit<AsyncPath, 'id'> = {}, first?: NodeType | PaletteEntry | null): { graph: CanvasGraph; pathId: string; nodeId?: string } {
  const step = graph.nodes.find(n => n.id === stepId)
  if (!step || !canHaveAsyncPaths(step)) return { graph, pathId: '' }
  const pathId = nextAsyncId(step)
  const path: AsyncPath = { id: pathId }
  if (spec.choice?.trim() && isChoiceStep(step)) path.choice = spec.choice.trim()
  if (spec.label?.trim()) path.label = spec.label.trim()
  const raw = Array.isArray(step.config.asyncPaths) ? step.config.asyncPaths : []
  let next = updateNode(graph, stepId, { config: { ...step.config, asyncPaths: [...raw, path], asyncCounter: Number(pathId.slice(1)) } })
  if (!first) return { graph: next, pathId }
  const at = freeSpot(next, step.x + COL_W, step.y + ROW_H)
  const node = newNode(first, at.x, at.y)
  next = { ...next, nodes: [...next.nodes, node], edges: [...next.edges, { from: stepId, to: node.id, branch: asyncExit(pathId) }] }
  return { graph: next, pathId, nodeId: node.id }
}

/** Takes an async sub wire off a step, with its steps (they run only as part of it). */
export function removeAsyncPath(graph: CanvasGraph, stepId: string, pathId: string): CanvasGraph {
  const step = graph.nodes.find(n => n.id === stepId)
  if (!step) return graph
  const chain = new Set(asyncPathChain(graph, stepId, pathId))
  const raw = Array.isArray(step.config.asyncPaths) ? step.config.asyncPaths as Array<Record<string, unknown>> : []
  const left = raw.filter(p => p?.id !== pathId)
  const { asyncPaths: _drop, ...rest } = step.config
  const config = left.length ? { ...rest, asyncPaths: left } : rest
  const groups = graph.groups?.map(g => ({ ...g, nodes: g.nodes.filter(n => !chain.has(n)) })).filter(g => g.nodes.length > 0)
  return {
    ...graph,
    nodes: graph.nodes.filter(n => !chain.has(n.id)).map(n => (n.id === stepId ? { ...n, config } : n)),
    edges: graph.edges.filter(e => !chain.has(e.from) && !chain.has(e.to) && !(e.from === stepId && e.branch === asyncExit(pathId))),
    ...(graph.groups ? { groups } : {}),
  }
}

/** Why a sub wire's steps can't run on their own thread: the browser is the main line's. */
export const ASYNC_BROWSER_REASON = 'Its steps use the browser, and the main line goes on using it; two threads can’t share a tab.'
/** What making a side path async means: it stays a side path that doesn't wait ({@code wait: false}). */
export const ASYNC_SIDE_NOTE = 'Its steps run in the background in the same tab while the step goes on; they may overlap with the next fields.'

/**
 * Whether switching side path {@code id} to async turns it into a real async sub wire
 * (config.asyncPaths), as before: a whole-step path with no browser steps (or none at all). Any
 * other side path stays one, with {@code wait: false}.
 */
function sideBecomesAsyncPath(graph: CanvasGraph, step: CanvasNode, id: string): boolean {
  const side = pathsOf(step).find(x => x.id === id)
  if (!side || side.field !== undefined) return false
  return !sidePathChain(graph, step.id, id).some(n => isBrowserStep(graph.nodes.find(x => x.id === n)))
}

/**
 * A note (not a block) on switching a sub wire to {@code mode}: for a side path that becomes, or
 * is, one that doesn't wait, what that means. Null otherwise.
 */
export function subWireModeNote(graph: CanvasGraph, stepId: string, exit: string, mode: 'sync' | 'async'): string | null {
  const step = graph.nodes.find(n => n.id === stepId)
  const p = parsePathExit(exit)
  if (!step || p?.kind !== 'path' || mode !== 'async') return null
  return sideBecomesAsyncPath(graph, step, p.id) ? null : ASYNC_SIDE_NOTE
}

/**
 * Why a sub wire can't be switched to {@code mode}, in the person's words, or null when it can.
 * A side path can always be either (async: it doesn't wait); an async sub wire becomes a side path
 * only for the whole step, on a browser step, with browser steps on it.
 */
export function subWireModeBlock(graph: CanvasGraph, stepId: string, exit: string, mode: 'sync' | 'async'): string | null {
  const step = graph.nodes.find(n => n.id === stepId)
  const p = parsePathExit(exit)
  if (!step || !p || p.kind === 'choice') return 'Only sub wires can wait or not.'
  // A side path can always wait or not: async keeps it a side path with wait: false.
  if (p.kind === 'path' || mode === 'async') return null
  const chain = subWireChain(graph, stepId, exit).map(id => graph.nodes.find(n => n.id === id)).filter((n): n is CanvasNode => !!n)
  if (!isBrowserStep(step)) return 'A sync sub wire runs inside a browser step, as part of it; this step isn’t one.'
  const a = asyncPathsOf(step).find(x => x.id === p.id)
  if (a?.choice) return `It fires only when “${a.choice}” is chosen; a sync sub wire runs for the whole step.`
  if (chain.some(n => !isBrowserStep(n))) return 'A sync sub wire runs inside the browser step, so it can only hold browser steps.'
  return null
}

/**
 * Switches a sub wire between sync (the step waits for it) and async (the step goes on). A side
 * path stays one and only gets (or loses) {@code wait: false}, keeping its exit; a whole-step side
 * path with no steps, and an async sub wire, move between config.paths and config.asyncPaths, and
 * the wire's exit is renamed, keeping its steps. Refused, with the reason, when {@link subWireModeBlock} says so.
 */
export function setSubWireMode(graph: CanvasGraph, stepId: string, exit: string, mode: 'sync' | 'async'): { graph: CanvasGraph; exit: string; error?: string } {
  const block = subWireModeBlock(graph, stepId, exit, mode)
  if (block) return { graph, exit, error: block }
  const step = graph.nodes.find(n => n.id === stepId)!
  const p = parsePathExit(exit) as { kind: 'path' | 'async'; id: string }
  if (wireKindIn(step, exit) === mode) return { graph, exit }
  if (p.kind === 'path' && (mode === 'sync' || !sideBecomesAsyncPath(graph, step, p.id))) {
    // A side path stays one: async only means it doesn't wait.
    return { graph: updateSidePath(graph, stepId, p.id, { wait: mode === 'sync' ? undefined : false }), exit }
  }
  const paths = Array.isArray(step.config.paths) ? step.config.paths as Array<Record<string, unknown>> : []
  const asyncs = Array.isArray(step.config.asyncPaths) ? step.config.asyncPaths as Array<Record<string, unknown>> : []
  const { paths: _p, asyncPaths: _a, ...rest } = step.config
  let config: Record<string, unknown>
  let to: string
  if (mode === 'async') {
    const old = pathsOf(step).find(x => x.id === p.id)
    const id = nextAsyncId(step)
    const entry: AsyncPath = { id, ...(old?.label ? { label: old.label } : {}) }
    const leftPaths = paths.filter(x => x?.id !== p.id)
    config = { ...rest, ...(leftPaths.length ? { paths: leftPaths } : {}), asyncPaths: [...asyncs, entry], asyncCounter: Number(id.slice(1)) }
    to = asyncExit(id)
  } else {
    const old = asyncPathsOf(step).find(x => x.id === p.id)
    const id = nextPathId(step)
    const entry: SidePath = { id, on: 'popup', waitMs: DEFAULT_PATH_WAIT, ...(old?.label ? { label: old.label } : {}) }
    const leftAsync = asyncs.filter(x => x?.id !== p.id)
    config = { ...rest, paths: [...paths, entry], pathCounter: Number(id.slice(1)), ...(leftAsync.length ? { asyncPaths: leftAsync } : {}) }
    to = pathExit(id)
  }
  const next = updateNode(graph, stepId, { config })
  return { graph: { ...next, edges: next.edges.map(e => (e.from === stepId && e.branch === exit ? { ...e, branch: to } : e)) }, exit: to }
}

/** The wire kinds, in the order the behaviour menu lists them. */
export const WIRE_KINDS: readonly WireKind[] = ['main', 'sync', 'async', 'choice']

/**
 * The steps that are a wire's own, from its first step: each reached only from the one before,
 * left by one plain wire. Stops at the step where it joins (or forks into) the rest of the flow.
 */
function ownLine(graph: CanvasGraph, first: string): { ids: string[]; joins?: string } {
  const ids: string[] = []
  let next: string | undefined = first
  while (next && !ids.includes(next)) {
    const at: string = next
    if (graph.edges.filter(e => e.to === at).length !== 1) return { ids, joins: at }
    ids.push(at)
    const outs = graph.edges.filter(e => e.from === at)
    if (outs.length === 0) return { ids }
    if (outs.length > 1 || outs[0].branch !== null) return { ids, joins: at }
    next = outs[0].to
  }
  return { ids }
}

/**
 * Why the wire leaving {@code stepId} by {@code exit} can't become a wire of kind {@code to}; null
 * when it can (or already is one). Sync and async swap as {@link subWireModeBlock} says; a choice
 * wire can become an async sub wire for that choice when its steps are its own and hold no browser
 * steps, and back again; the main line and the step's usual exit stay as they are.
 */
export function wireKindBlock(graph: CanvasGraph, stepId: string, exit: ExitKey, to: WireKind): string | null {
  const step = graph.nodes.find(n => n.id === stepId)
  const now = wireKindIn(step, exit)
  if (now === to) return null
  if (!step) return 'This wire is no longer on the canvas.'
  if (to === 'main') return toMainLine(graph, stepId, exit).error ?? null
  if (now === 'main') {
    return to === 'choice'
      ? 'Choice wires leave from a choice: add one in the step\u2019s Paths section (choice steps only).'
      : 'Sub wires leave from their own port: add one in the step\u2019s Paths section, then wire its steps there.'
  }
  const p = parsePathExit(exit)!
  if ((now === 'sync' || now === 'async') && (to === 'sync' || to === 'async')) return subWireModeBlock(graph, stepId, exit as string, to)
  if (now === 'sync' || p.kind === 'path') return 'A sync sub wire runs inside the step and comes back to it; a choice wire goes on after one choice.'
  if (to === 'sync') return 'A choice wire goes on after the step; a sync sub wire runs inside the step and comes back to it.'
  if (now === 'choice' && to === 'async') {
    if (!canHaveAsyncPaths(step)) return `${step.label || 'This step'} can\u2019t start async sub wires.`
    const first = graph.edges.find(e => e.from === stepId && e.branch === exit)?.to
    if (!first) return null
    const line = ownLine(graph, first)
    if (line.joins) {
      const at = graph.nodes.find(n => n.id === line.joins)
      return `Its steps join the rest of the flow at \u201c${at?.label ?? line.joins}\u201d; an async sub wire ends by itself after its last step.`
    }
    const steps = line.ids.map(id => graph.nodes.find(n => n.id === id)).filter((n): n is CanvasNode => !!n)
    if (steps.some(n => n.type === 'END' || n.type === 'TRIGGER')) return 'It leads to the end; an async sub wire ends by itself after its last step.'
    if (steps.some(n => isBrowserStep(n))) return ASYNC_BROWSER_REASON
    if (steps.some(n => pathsOf(n).length || choicePathsOf(n).length || asyncPathsOf(n).length)) return 'One of its steps has paths of its own; a sub thread can\u2019t.'
    return null
  }
  if (now === 'async' && to === 'choice') {
    if (!isChoiceStep(step)) return 'Only a step that makes a choice has choice wires.'
    const a = asyncPathsOf(step).find(x => p.kind === 'async' && x.id === p.id)
    if (!a?.choice) return 'It runs whatever is chosen; a choice wire belongs to one choice. Add one from that choice in the Paths section.'
    const taken = choicePathsOf(step).find(c => c.trim().toLowerCase() === a.choice!.trim().toLowerCase())
    if (taken && graph.edges.some(e => e.from === stepId && e.branch === choiceExit(taken))) return `\u201c${a.choice}\u201d already has its own choice wire.`
    return null
  }
  return null
}

/**
 * Turns the wire leaving {@code stepId} by {@code exit} into a wire of kind {@code to}, keeping its
 * steps: the step's paths, async sub wires or choice paths are rewritten to match and the wire's
 * exit renamed. Refused, with the reason, when {@link wireKindBlock} says so.
 */
/**
 * How a path wire's steps would move onto the main line, right after its step: its own steps, and
 * the step the main line goes on to after them (the step's usual next step). The error says why
 * they can't: nothing is wired to it yet, or its steps lead somewhere else.
 */
function toMainLine(graph: CanvasGraph, stepId: string, exit: ExitKey): { chain: string[]; onward?: string; joined?: boolean; error?: string } {
  const first = graph.edges.find(e => e.from === stepId && e.branch === exit)?.to
  if (!first) return { chain: [], error: 'Nothing is wired to it yet: wire a step to it first, or delete it.' }
  const onward = graph.edges.find(e => e.from === stepId && e.branch === null)?.to
  const name = (id: string) => graph.nodes.find(n => n.id === id)?.label ?? id
  if (wireKindOf(exit) === 'choice') {
    const line = ownLine(graph, first)
    if (!line.ids.length) return { chain: [], error: `Its first step, \u201c${name(first)}\u201d, is also reached another way, so it is already on the main line.` }
    if (line.joins && line.ids.includes(line.joins)) return { chain: [], error: `\u201c${name(line.joins)}\u201d on it branches off; give it one way on first.` }
    if (line.joins && line.joins !== onward) return { chain: [], error: `Its steps lead on to \u201c${name(line.joins)}\u201d, not to where this step goes next; re-wire them first.` }
    return { chain: line.ids, onward, joined: !!line.joins }
  }
  const chain = subWireChain(graph, stepId, exit as string)
  if (!chain.length) return { chain: [], error: 'Nothing is wired to it yet: wire a step to it first, or delete it.' }
  const last = chain[chain.length - 1]
  if (graph.edges.some(e => e.from === last)) return { chain: [], error: `\u201c${name(last)}\u201d at its end leads on elsewhere; re-wire it first.` }
  return { chain, onward }
}

export function setWireKind(graph: CanvasGraph, stepId: string, exit: ExitKey, to: WireKind): { graph: CanvasGraph; exit: ExitKey; error?: string } {
  const block = wireKindBlock(graph, stepId, exit, to)
  if (block) return { graph, exit, error: block }
  const now = wireKindIn(graph.nodes.find(n => n.id === stepId), exit)
  if (now === to) return { graph, exit }
  if ((now === 'sync' || now === 'async') && (to === 'sync' || to === 'async')) return setSubWireMode(graph, stepId, exit as string, to)
  const step = graph.nodes.find(n => n.id === stepId)!
  const p = parsePathExit(exit)!
  if (to === 'main') {
    // Its steps move onto the main line, right after the step: the step goes to them, and the
    // last of them goes where the step used to go next. The step no longer lists the path.
    const plan = toMainLine(graph, stepId, exit)
    const config = { ...step.config }
    const drop = (key: 'paths' | 'asyncPaths' | 'choicePaths', keep: (x: unknown) => boolean) => {
      const raw = Array.isArray(config[key]) ? (config[key] as unknown[]).filter(keep) : []
      if (raw.length) config[key] = raw
      else delete config[key]
    }
    if (p.kind === 'path') drop('paths', x => (x as { id?: unknown })?.id !== p.id)
    if (p.kind === 'async') drop('asyncPaths', x => (x as { id?: unknown })?.id !== p.id)
    if (p.kind === 'choice') drop('choicePaths', x => x !== p.name)
    const next = updateNode(graph, stepId, { config })
    const edges = next.edges
      .filter(e => !(e.from === stepId && e.branch === null))
      .map(e => (e.from === stepId && e.branch === exit ? { ...e, branch: null } : e))
    const last = plan.chain[plan.chain.length - 1]
    if (plan.onward && !plan.joined && !edges.some(e => e.from === last)) edges.push({ from: last, to: plan.onward, branch: null })
    return { graph: { ...next, edges }, exit: null }
  }
  const rename = (g: CanvasGraph, next: string): CanvasGraph => ({ ...g, edges: g.edges.map(e => (e.from === stepId && e.branch === exit ? { ...e, branch: next } : e)) })
  const asyncs = Array.isArray(step.config.asyncPaths) ? step.config.asyncPaths as Array<Record<string, unknown>> : []
  if (now === 'choice' && p.kind === 'choice') {
    const id = nextAsyncId(step)
    const leftChoices = choicePathsOf(step).filter(c => c !== p.name)
    const { choicePaths: _c, ...rest } = step.config
    const config = { ...rest, ...(leftChoices.length ? { choicePaths: leftChoices } : {}), asyncPaths: [...asyncs, { id, choice: p.name }], asyncCounter: Number(id.slice(1)) }
    const next = asyncExit(id)
    return { graph: rename(updateNode(graph, stepId, { config }), next), exit: next }
  }
  if (now === 'async' && p.kind === 'async') {
    const a = asyncPathsOf(step).find(x => x.id === p.id)!
    const have = choicePathsOf(step)
    const name = have.find(c => c.trim().toLowerCase() === a.choice!.trim().toLowerCase()) ?? a.choice!
    const leftAsync = asyncs.filter(x => x?.id !== p.id)
    const { asyncPaths: _a, ...rest } = step.config
    const config = { ...rest, ...(leftAsync.length ? { asyncPaths: leftAsync } : {}), choicePaths: have.includes(name) ? have : [...have, name] }
    const next = choiceExit(name)
    return { graph: rename(updateNode(graph, stepId, { config }), next), exit: next }
  }
  return { graph, exit }
}

/** What is wrong with a step's async sub wires, in the person's words. */
function asyncIssues(graph: CanvasGraph, n: CanvasNode, name: string): string[] {
  const out: string[] = []
  const raw = Array.isArray(n.config.asyncPaths) ? n.config.asyncPaths : []
  if (!canHaveAsyncPaths(n)) {
    if (raw.length) out.push(`${name} can't start async sub wires.`)
    return out
  }
  for (const p of asyncPathsOf(n)) {
    const what = asyncPathLabel(p)
    if (p.choice && !isChoiceStep(n)) out.push(`${name}: the async sub wire "${what}" is for a choice, but the step doesn't choose one.`)
    const first = graph.edges.find(e => e.from === n.id && e.branch === asyncExit(p.id))?.to
    if (first && graph.edges.filter(e => e.to === first).length > 1) {
      out.push(`${name}: the async sub wire "${what}" leads to a step that is also reached another way; its steps must be its own.`)
    }
    for (const id of asyncPathChain(graph, n.id, p.id)) {
      const s = graph.nodes.find(x => x.id === id)
      if (!s) continue
      if (isBrowserStep(s)) out.push(`${name}: the async sub wire "${what}" can't hold browser steps ("${s.label}"). ${ASYNC_BROWSER_REASON}`)
      if (s.type === 'END' || s.type === 'TRIGGER') out.push(`${name}: the async sub wire "${what}" can't hold "${s.label}"; it ends by itself after its last step.`)
      if (pathsOf(s).length || choicePathsOf(s).length || asyncPathsOf(s).length) out.push(`${name}: "${s.label}" is on an async sub wire, so it can't have paths of its own.`)
      if (graph.edges.some(e => e.from === id && e.branch !== null)) out.push(`${name}: "${s.label}" is on an async sub wire, so it can only lead to the next step of that sub wire.`)
    }
  }
  return out
}

/** What is wrong with a step's branch paths, in the person's words. */
function pathIssues(graph: CanvasGraph, n: CanvasNode, name: string): string[] {
  const out: string[] = []
  const paths = pathsOf(n)
  const fields = new Set(pathFieldsOf(n).map(f => f.key))
  for (const p of paths) {
    const what = sidePathLabel(n, p)
    if (p.field !== undefined && fields.size > 0 && !fields.has(p.field)) out.push(`${name} has a side path on a field it no longer has ("${what}").`)
    if (p.on === 'always' && p.when !== 'before' && p.field !== undefined && !p.value) out.push(`${name}: the side path "${what}" runs always, so it needs the value it runs for.`)
    const chain = sidePathChain(graph, n.id, p.id)
    for (const id of chain) {
      const s = graph.nodes.find(x => x.id === id)
      if (!s) continue
      if (!isBrowserStep(s)) out.push(`${name}: the side path "${what}" can only hold browser steps; "${s.label}" isn't one.`)
      if (pathsOf(s).length || choicePathsOf(s).length || asyncPathsOf(s).length) out.push(`${name}: "${s.label}" is on a side path, so it can't have paths of its own.`)
      if (graph.edges.some(e => e.from === id && e.branch !== null)) out.push(`${name}: "${s.label}" is on a side path, so it can only lead to the next step of that path.`)
    }
  }
  return out
}

/** A paths step's cases, skipping anything that isn't one. */
export function casesOf(config: Record<string, unknown>): SwitchCase[] {
  const cases = Array.isArray(config.cases) ? config.cases as Array<Record<string, unknown>> : []
  return cases.filter(c => c && typeof c.id === 'string' && c.id).map(c => ({
    id: String(c.id), label: typeof c.label === 'string' ? c.label : '', condition: typeof c.condition === 'string' ? c.condition : '',
  }))
}

/** An id for a new case: one past the highest "caseN", so a removed case's id is never reused. */
export function nextCaseId(cases: SwitchCase[]): string {
  const top = Math.max(0, ...cases.map(c => Number(/^case(\d+)$/.exec(c.id)?.[1] ?? 0)))
  return `case${top + 1}`
}

/** The buttons of a "one of these buttons" web step (browser.clickOneOf), by name. */
export function groupButtonsOf(node: Pick<CanvasNode, 'type' | 'config'> | undefined): string[] {
  if (!node || node.type !== 'DEVICE_ACTION' || node.config.action !== 'browser.clickOneOf') return []
  const inputs = node.config.inputs as Record<string, unknown> | undefined
  const options = Array.isArray(inputs?.options) ? inputs!.options as Array<{ name?: unknown }> : []
  return [...new Set(options.map(o => (typeof o?.name === 'string' ? o.name.trim() : '')).filter(Boolean))]
}

/** The condition of a paths case that holds when {@code button} was the one the step clicked. */
export function clickedCondition(stepId: string, button: string): string {
  return `nodes.${stepId}.clicked == "${button.replace(/\\/g, '\\\\').replace(/"/g, '\\"')}"`
}

/** The paths step that branches on which button {@code stepId} clicked, if one follows it. */
export function buttonPathsAfter(graph: CanvasGraph, stepId: string): CanvasNode | undefined {
  return graph.nodes.find(n => n.type === 'SWITCH' && n.config.byButton === stepId
    && graph.edges.some(e => e.from === stepId && e.to === n.id))
}

/**
 * Branches the flow on which of a group's buttons was clicked: a paths step goes right after the
 * step, with one path per button and "otherwise" for the rest. Every path starts out connected to
 * what followed the step, so the workflow runs as before until steps are put on a path; a button
 * that needs nothing of its own just keeps that connection (or its path is removed).
 */
export function branchByButton(graph: CanvasGraph, stepId: string, buttons?: string[]): { graph: CanvasGraph; id: string } | null {
  const step = graph.nodes.find(n => n.id === stepId)
  const names = (buttons ?? groupButtonsOf(step)).slice(0, MAX_CASES)
  if (!step || names.length === 0) return null
  const existing = buttonPathsAfter(graph, stepId)
  if (existing) return { graph, id: existing.id }
  const list = step.config.list as { title?: unknown } | undefined
  const title = typeof list?.title === 'string' && list.title.trim() ? list.title.trim() : 'button'
  const cases: SwitchCase[] = names.map((name, i) => ({ id: `case${i + 1}`, label: name, condition: clickedCondition(stepId, name) }))
  const at = freeSpot(graph, step.x + COL_W, step.y)
  const node: CanvasNode = {
    ...newNode('SWITCH', at.x, at.y),
    label: `Which ${title} was clicked`,
    config: { cases, byButton: stepId },
  }
  const onward = graph.edges.filter(e => e.from === stepId).map(e => e.to)
  const edges = graph.edges.filter(e => e.from !== stepId)
  edges.push({ from: stepId, to: node.id, branch: null })
  for (const to of onward) for (const exit of exitsOf(node)) edges.push({ from: node.id, to, branch: exit })
  return { graph: { ...graph, nodes: [...graph.nodes, node], edges }, id: node.id }
}

/** Points one exit of a node at another node, or clears it. */
export function setNext(graph: CanvasGraph, from: string, branch: ExitKey, to: string | null): CanvasGraph {
  const edges = graph.edges.filter(e => !(e.from === from && e.branch === branch))
  return { ...graph, edges: to ? [...edges, { from, to, branch }] : edges }
}

/**
 * Adds a node and connects it to the flow: from the selected node if it has a free exit,
 * otherwise from the nearest node with one.
 */
export function addNode(graph: CanvasGraph, type: NodeType | PaletteEntry, x: number, y: number, after?: string | null): { graph: CanvasGraph; id: string } {
  const node = newNode(type, x, y)
  const freeExit = (n: CanvasNode) => (n.id === after ? exitsOf(n) : mainExitsOf(n)).find(b => !graph.edges.some(e => e.from === n.id && e.branch === b))
  // A side path's last step has no next step on purpose: it goes back to its step.
  const candidates = graph.nodes.filter(n => freeExit(n) !== undefined && (n.id === after || !isSidePathStep(graph, n.id)))
  const chosen = candidates.find(n => n.id === after)
    ?? candidates.sort((a, b) => dist(a, x, y) - dist(b, x, y))[0]
  const edges = chosen ? [...graph.edges, { from: chosen.id, to: node.id, branch: freeExit(chosen)! }] : graph.edges
  return { graph: { ...graph, nodes: [...graph.nodes, node], edges }, id: node.id }
}

const dist = (n: CanvasNode, x: number, y: number) => (n.x - x) ** 2 + (n.y - y) ** 2

/** Whether {@code to} can be reached from {@code from}; connecting back to it would make a loop. */
export function reaches(graph: CanvasGraph, from: string, to: string): boolean {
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

/** Nodes an exit of {@code from} may point at: anything but Start, itself, or what leads back to it. */
export function targetsFor(graph: CanvasGraph, from: string): CanvasNode[] {
  return graph.nodes.filter(n => n.type !== 'TRIGGER' && n.id !== from && !reaches(graph, n.id, from))
}

export function removeNode(graph: CanvasGraph, id: string): CanvasGraph {
  const groups = graph.groups?.map(g => ({ ...g, nodes: g.nodes.filter(n => n !== id) })).filter(g => g.nodes.length > 0)
  return {
    ...graph, nodes: graph.nodes.filter(n => n.id !== id), edges: graph.edges.filter(e => e.from !== id && e.to !== id),
    ...(graph.groups ? { groups } : {}),
  }
}

export function updateNode(graph: CanvasGraph, id: string, patch: Partial<CanvasNode>): CanvasGraph {
  return { ...graph, nodes: graph.nodes.map(n => (n.id === id ? { ...n, ...patch } : n)) }
}

const text = (v: unknown) => (typeof v === 'string' ? v.trim() : '')

/** What a later step reads a set variable as: vars.<name>. */
const VAR_NAME = /^[A-Za-z_][A-Za-z0-9_]{0,63}$/

/** A webhook's URL: absolute, or a {{ template }} that gives one. */
const URL_OK = (url: string) => /^https?:\/\//.test(url) || url.startsWith('{{')

/** The ISO-8601 durations the engine reads, such as PT30M, PT2H or P1D. */
export const ISO_DURATION = /^P(?!$)(\d+D)?(T(?=\d)(\d+H)?(\d+M)?(\d+(\.\d+)?S)?)?$/

/** Writes a number and unit as an ISO-8601 duration, and reads one back; null when it isn't one of these. */
export function toDuration(amount: number, unit: 'minutes' | 'hours' | 'days'): string {
  return unit === 'days' ? `P${amount}D` : `PT${amount}${unit === 'hours' ? 'H' : 'M'}`
}

export function fromDuration(iso: string): { amount: number; unit: 'minutes' | 'hours' | 'days' } | null {
  const m = /^P(?:(\d+)D|T(\d+)([HM]))$/.exec(iso.trim())
  if (!m) return null
  if (m[1]) return { amount: Number(m[1]), unit: 'days' }
  return { amount: Number(m[2]), unit: m[3] === 'H' ? 'hours' : 'minutes' }
}

/** One thing wrong with the graph, tied to the step it is about when there is one. */
export interface Issue { nodeId?: string; message: string }

/** A setting a step can't run without, left empty or unusable; {@code field} is the config key it is about. */
export interface FieldIssue { field: string; message: string }

/** A Script step saved before Functions existed holds its own script instead of naming a function. */
export const isInlineScript = (config: Record<string, unknown>) => !text(config.functionId) && typeof config.script === 'string'

/**
 * What a step's own settings are missing, field by field. These are the mandatory fields: the step
 * settings can't be saved until they are filled in. Connections are checked by {@link issues}.
 */
export function fieldIssues(n: CanvasNode, name = `"${n.label}"`): FieldIssue[] {
  const out: FieldIssue[] = []
  const add = (field: string, message: string) => out.push({ field, message })
  if (n.type === 'AGENT_STEP' && !text(n.config.agentId)) add('agentId', `${name} needs an agent.`)
  if (n.type === 'AGENT_STEP' && !text(n.config.instruction) && !text(n.config.instructionExpr)) add('instruction', `${name} needs an instruction.`)
  if (n.type === 'CONNECTOR_TOOL' && !text(n.config.toolId)) add('toolId', `${name} needs a service action.`)
  if (n.type === 'ORG_JOB' && !text(n.config.action)) add('action', `${name} needs what to do with the job.`)
  if (n.type === 'MCP_TOOL' && !text(n.config.serverId)) add('serverId', `${name} needs an MCP server.`)
  if (n.type === 'DEVICE_ACTION' && !text(n.config.action)) add('action', `${name} needs an action to run on the device.`)
  const webInputs = n.config.inputs && typeof n.config.inputs === 'object' && !Array.isArray(n.config.inputs)
    ? n.config.inputs as Record<string, unknown> : {}
  if (n.type === 'DEVICE_ACTION' && n.config.preset === 'web' && webStepNeedsElement(text(n.config.action), webInputs)) {
    const inputs = webInputs
    const element = inputs.element
    const template = typeof element === 'string' && /^\{\{(?:(?!\{\{|}})[\s\S])+}}$/.test(element.trim())
    const bundle = element && typeof element === 'object' && !Array.isArray(element) ? element as Record<string, unknown> : {}
    if (!template && (!Array.isArray(bundle.strategies) || bundle.strategies.length === 0)) {
      add('inputs.element', 'Pick the element this step works on.')
    }
  }
  if (n.type === 'MCP_TOOL' && text(n.config.serverId) && !text(n.config.tool)) add('tool', `${name} needs a tool to call.`)
  if (n.type === 'TRANSFORM' && !text(n.config.expression)) add('expression', `${name} needs an expression.`)
  if ((n.type === 'BRANCH' || n.type === 'FILTER') && !text(n.config.condition)) add('condition', `${name} needs a condition.`)
  if (n.type === 'WAIT' && !text(n.config.duration) && !text(n.config.until)) add('until' in n.config ? 'until' : 'duration', `${name} needs how long to wait or until when.`)
  if (n.type === 'WAIT' && text(n.config.duration) && !ISO_DURATION.test(text(n.config.duration))) add('duration', `${name} has a wait length the engine can't read.`)
  if ((n.type === 'SUB_WORKFLOW' || n.type === 'FOR_EACH') && !text(n.config.workflowId)) add('workflowId', `${name} needs a workflow to run.`)
  if (n.type === 'FOR_EACH' && !text(n.config.items)) add('items', `${name} needs the list to go through.`)
  if (n.type === 'APPROVAL' && text(n.config.timeout) && !ISO_DURATION.test(text(n.config.timeout))) add('timeout', `${name} has a time limit the engine can't read.`)
  if (n.type === 'HTTP_REQUEST') {
    if (!text(n.config.url)) add('url', `${name} needs a URL.`)
    else if (!URL_OK(text(n.config.url))) add('url', `${name} needs a URL starting with http:// or https://.`)
    const auth = (n.config.auth ?? {}) as Record<string, unknown>
    if (auth.type === 'basic' && !text(auth.username)) add('auth.username', `${name} needs a username to sign in with.`)
    if (auth.type === 'bearer' && !text(auth.token)) add('auth.token', `${name} needs a token to sign in with.`)
    if (auth.type === 'apiKey' && !text(auth.name)) add('auth.name', `${name} needs the API key's name.`)
    if (auth.type === 'apiKey' && !text(auth.value)) add('auth.value', `${name} needs the API key.`)
    if (n.config.bodyType === 'expression' && !text(n.config.bodyExpr)) add('bodyExpr', `${name} needs an expression for the body.`)
    if (n.config.bodyType === 'raw' && !text(n.config.body)) add('body', `${name} needs a body to send.`)
  }
  if (n.type === 'TRIGGER') contractIssues(n.config, 'inputs', name).forEach(([f, m]) => add(f, m))
  if (n.type === 'END') contractIssues(n.config, 'outputs', name).forEach(([f, m]) => add(f, m))
  if (n.type === 'SCRIPT' && !text(n.config.functionId)) {
    if (isInlineScript(n.config)) {
      // A step saved before Functions existed, with its own script.
      if (!text(n.config.script)) add('script', `${name} needs a script.`)
      contractIssues(n.config, 'inputs', name, true).forEach(([f, m]) => add(f, m))
      contractIssues(n.config, 'outputs', name, false).forEach(([f, m]) => add(f, m))
    } else {
      add('functionId', `${name} needs a function to run.`)
    }
  }
  if (n.type === 'SWITCH') {
    const cases = casesOf(n.config)
    if (cases.length === 0) add('cases', `${name} needs at least one path.`)
    if (cases.length > MAX_CASES) add('cases', `${name} can have at most ${MAX_CASES} paths besides "else".`)
    cases.forEach((c, i) => { if (!text(c.condition)) add(`cases.${c.id}`, `${name} needs a condition for "${c.label || `path ${i + 1}`}".`) })
    if (new Set(cases.map(c => c.id)).size !== cases.length) add('cases', `${name} has two paths with the same id.`)
  }
  if (n.type === 'SET_VARIABLE') {
    const vars = Array.isArray(n.config.variables) ? n.config.variables as Array<Record<string, unknown>> : []
    if (vars.length === 0) add('variables', `${name} needs at least one variable.`)
    vars.forEach((v, i) => {
      if (!VAR_NAME.test(text(v?.name))) add(`variables.${i}.name`, `${name} needs a name for variable ${i + 1} (letters, digits and _).`)
      if (!text(v?.expr)) add(`variables.${i}.expr`, `${name} needs an expression for ${text(v?.name) ? `"${text(v.name)}"` : `variable ${i + 1}`}.`)
    })
  }
  if (n.type === 'STORAGE') {
    if (!text(n.config.key)) add('key', `${name} needs a key.`)
    const action = text(n.config.action) || 'get'
    if ((action === 'set' || action === 'append') && !text(n.config.valueExpr)) add('valueExpr', `${name} needs a value to ${action === 'set' ? 'store' : 'add'}.`)
  }
  if (n.type === 'NOTIFY' && !text(n.config.message)) add('message', `${name} needs a message.`)
  if (isLayerStep(n)) layerIssues(n, name).forEach(([f, m]) => add(f, m))
  return out
}

/** A device layer field, as the step keeps it. */
export interface LayerField {
  id: string
  label?: string
  kind: 'text' | 'select' | 'checkbox' | 'checkboxes' | 'radio' | 'date' | 'datepicker' | 'combobox' | 'list'
  element?: unknown
  section?: 'static' | 'config'
  group?: string
  value?: unknown
  options?: string[]
  mode?: 'static' | 'dynamic'
  dependsOn?: string
  required?: boolean
  format?: string
  [key: string]: unknown
}

export interface LayerGroup { id: string; title?: string }

/** A device layer's fields, groups and buttons, read from its inputs. */
export function layerOf(config: Record<string, unknown>): { fields: LayerField[]; groups: LayerGroup[]; buttons: LayerButton[] } {
  const inputs = (config.inputs && typeof config.inputs === 'object' ? config.inputs : {}) as Record<string, unknown>
  const list = <T,>(v: unknown) => (Array.isArray(v) ? v.filter(x => x && typeof x === 'object') as T[] : [])
  return {
    fields: list<LayerField>(inputs.fields),
    groups: list<LayerGroup>(inputs.groups),
    buttons: layerButtonsOf({ type: 'DEVICE_ACTION', config }),
  }
}

/**
 * Puts a layer's fields in the order it runs them: fixed values first, then the values for this
 * run group by group, and a field that follows another after it.
 */
export function orderLayerFields(fields: LayerField[], groups: LayerGroup[]): LayerField[] {
  const rank = new Map(groups.map((g, i) => [g.id, i]))
  const fixed = fields.filter(f => f.section === 'static')
  const perRun = fields.filter(f => f.section !== 'static')
    .map((f, i) => ({ f, i }))
    .sort((a, b) => (rank.get(a.f.group ?? '') ?? groups.length) - (rank.get(b.f.group ?? '') ?? groups.length) || a.i - b.i)
    .map(x => x.f)
  const out: LayerField[] = []
  const placed = new Set<string>()
  const place = (f: LayerField, seen: Set<string>) => {
    if (placed.has(f.id) || seen.has(f.id)) return
    seen.add(f.id)
    const parent = f.dependsOn ? perRun.find(p => p.id === f.dependsOn) : undefined
    if (parent) place(parent, seen)
    placed.add(f.id)
    out.push(f)
  }
  for (const f of perRun) place(f, new Set())
  return [...fixed, ...out]
}

function layerIssues(n: CanvasNode, name: string): Array<[string, string]> {
  const out: Array<[string, string]> = []
  const { fields, buttons } = layerOf(n.config)
  if (buttons.length === 0) out.push(['inputs.buttons', `${name} needs at least one button to click.`])
  buttons.forEach((b, i) => { if (!b.name.trim()) out.push(['inputs.buttons', `${name} needs a name for button ${i + 1}.`]) })
  const names = buttons.map(b => b.name.trim().toLowerCase()).filter(Boolean)
  if (new Set(names).size !== names.length) out.push(['inputs.buttons', `${name} has two buttons with the same name.`])
  const hasElement = (e: unknown) => !!e && typeof e === 'object' && Array.isArray((e as { strategies?: unknown }).strategies)
    && ((e as { strategies: unknown[] }).strategies.length > 0)
  buttons.forEach(b => { if (!hasElement(b.element)) out.push(['inputs.buttons', `${name}: pick "${b.name || 'the button'}" on the page.`]) })
  fields.forEach((f, i) => {
    if (!hasElement(f.element)) out.push([`inputs.fields.${f.id}`, `${name}: pick "${f.label || `field ${i + 1}`}" on the page.`])
  })
  return out
}

/**
 * What would stop the engine accepting this graph, in the user's words, so the canvas can say so
 * before saving and mark the step it is about. The server checks again regardless.
 */
export function issues(graph: CanvasGraph, label: (n: CanvasNode) => string = n => n.label): Issue[] {
  const out: Issue[] = []
  const starts = graph.nodes.filter(n => n.type === 'TRIGGER')
  if (starts.length !== 1) out.push({ message: 'The workflow needs exactly one Start.' })
  if (!graph.nodes.some(n => n.type !== 'TRIGGER' && n.type !== 'END')) out.push({ message: 'Add at least one step after Start.' })
  for (const n of graph.nodes) {
    const name = `"${label(n)}"`
    const add = (message: string) => out.push({ nodeId: n.id, message })
    for (const f of fieldIssues(n, name)) add(f.message)
    if (n.type === 'BRANCH') {
      for (const b of ['true', 'false'] as const) {
        if (!graph.edges.some(e => e.from === n.id && e.branch === b)) add(`${name} needs a step for "${b === 'true' ? 'yes' : 'no'}".`)
      }
    }
    if (n.type === 'PARALLEL' && graph.edges.filter(e => e.from === n.id).length < 2) add(`${name} needs at least two paths.`)
    if (n.type === 'APPROVAL' && !graph.edges.some(e => e.from === n.id && e.branch === 'approved')) add(`${name} needs a step for "approved".`)
    if (n.type === 'SWITCH' || isLayerStep(n) || graph.edges.some(e => e.from === n.id && isPathExit(e.branch))) {
      const exits = new Set(exitsOf(n))
      if (graph.edges.some(e => e.from === n.id && !exits.has(e.branch))) add(`${name} has a connection from a path that no longer exists.`)
    }
    if (isBrowserStep(n)) pathIssues(graph, n, name).forEach(add)
    asyncIssues(graph, n, name).forEach(add)
  }
  return out
}

export function problems(graph: CanvasGraph, label?: (n: CanvasNode) => string): string[] {
  return issues(graph, label).map(i => i.message)
}

/** Steps nothing leads to from Start. They are allowed, but they will never run. */
export function unreachable(graph: CanvasGraph): Set<string> {
  const start = graph.nodes.find(n => n.type === 'TRIGGER')
  return new Set(graph.nodes.filter(n => n.type !== 'TRIGGER' && !(start && reaches(graph, start.id, n.id))).map(n => n.id))
}

/**
 * What a recorded click chose, to start a "Choose from a list" step with: the element's own text
 * as it was recorded, so the step still chooses the same item until the person maps another.
 */
export function recordedItem(element: unknown): string {
  if (typeof element !== 'object' || element === null) return ''
  const e = element as { fingerprint?: { text?: unknown }; label?: unknown; strategies?: unknown }
  const text = typeof e.fingerprint?.text === 'string' ? e.fingerprint.text : ''
  if (text.trim()) return text.replace(/\s+/g, ' ').trim().slice(0, 200)
  if (Array.isArray(e.strategies)) {
    for (const s of e.strategies as { by?: string; name?: unknown; value?: unknown }[]) {
      if (s.by === 'role' && typeof s.name === 'string' && s.name.trim()) return s.name.trim().slice(0, 200)
      if (s.by === 'text' && typeof s.value === 'string' && s.value.trim()) return s.value.trim().slice(0, 200)
    }
  }
  return typeof e.label === 'string' ? e.label.replace(/^Click\s+/, '').replace(/^"|"$/g, '').slice(0, 200) : ''
}
