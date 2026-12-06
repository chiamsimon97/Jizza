import { api } from '@/lib/api'
import type { ConnectionDto, GeneratedToolDto, RunDto, RunStepDto } from '@/types'
import type { StepRun } from './canvasParts'
import { pathExit, subWireOf, wireKindIn, type CanvasGraph } from './canvasModel'
import type { ToolOption } from './CanvasInspector'

export const RUN_LABEL: Record<string, string> = {
  RUNNING: 'Running', PAUSED_WAITING_INSTRUCTION: 'Waiting for you', WAITING: 'Waiting', DONE: 'Last run done', FAILED: 'Last run failed', CANCELLED: 'Last run cancelled',
}

/** Turns a run into what the builder shows: each step's state, its output, and which steps ran. */
export function runState(run: RunDto, startId?: string, graph?: CanvasGraph) {
  const steps = new Map<string, RunStepDto>()
  for (const s of run.steps ?? []) steps.set(s.nodeId, s)
  const nodes = new Map<string, StepRun>()
  for (const [id, s] of steps) nodes.set(id, s.status === 'DONE' ? 'done' : s.status === 'FAILED' ? 'failed' : 'skipped')
  // A side path runs inside its step: once the step has finished, a path step with no record of
  // its own did not run (no popup showed), so it shows as skipped. An async sub wire runs on its
  // own thread: with its step skipped or failed, or the run over, a step of it with no record did
  // not run either; while the run goes on it may still be to come.
  const over = run.status !== 'RUNNING' && run.status !== 'PAUSED_WAITING_INSTRUCTION' && run.status !== 'WAITING'
  /** Failed steps of async sub wires: the run carried on past them, so they don't stop it there. */
  const subFailed = new Set<string>()
  for (const n of graph?.nodes ?? []) {
    const on = subWireOf(graph!, n.id)
    if (!on) continue
    const background = on.kind === 'async' || wireKindIn(graph!.nodes.find(x => x.id === on.parent), pathExit(on.pathId)) === 'async'
    if (background && steps.get(n.id)?.status === 'FAILED') subFailed.add(n.id)
    if (nodes.has(n.id)) continue
    const parent = steps.get(on.parent)
    if (!parent) continue
    if (on.kind === 'path' ? parent.status === 'DONE' || parent.status === 'FAILED' : parent.status !== 'DONE' || over) nodes.set(n.id, 'skipped')
  }
  if (run.currentNode && run.status === 'RUNNING') nodes.set(run.currentNode, 'running')
  if (run.currentNode && (run.status === 'PAUSED_WAITING_INSTRUCTION' || run.status === 'WAITING')) nodes.set(run.currentNode, 'waiting')
  const ran = new Set([...steps].filter(([, s]) => s.status === 'DONE').map(([id]) => id))
  // Start may have no step of its own; it ran if the run started.
  if (startId) { ran.add(startId); if (!nodes.has(startId)) nodes.set(startId, 'done') }
  return { steps, nodes, ran, subFailed, live: run.status === 'RUNNING' }
}

/** One state for a folded group from its steps' states: a failure or a wait shows first. */
export function groupRun(states: Array<StepRun | undefined>): StepRun | undefined {
  const s = states.filter((x): x is StepRun => !!x)
  if (!s.length) return undefined
  for (const k of ['failed', 'running', 'waiting'] as const) if (s.includes(k)) return k
  if (s.every(x => x === 'skipped')) return 'skipped'
  return 'done'
}

/** Every service action the user can put in a workflow. Without connector access the list is empty. */
export async function loadTools(): Promise<ToolOption[]> {
  try {
    const connections = await api.get<ConnectionDto[]>('/api/connections')
    const lists = await Promise.all(connections.map(c =>
      api.get<GeneratedToolDto[]>(`/api/connections/${c.id}/tools`)
        .then(ts => ts.filter(t => t.enabled).map(t => ({ id: t.id, label: `${c.serviceName} · ${t.name}` })))
        .catch(() => [] as ToolOption[])))
    return lists.flat()
  } catch {
    return []
  }
}
