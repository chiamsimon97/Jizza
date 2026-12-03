import { ApiError } from '@/lib/api'
import type { BpGraph, CheckProblem, CheckReport } from '@/organization/blueprintTypes'

/**
 * The check report of a blueprint: what saving a draft shows as it goes (warnings and errors) and what
 * publishing refuses with. Every problem names its step, its field and the path from Start.
 */

export const problemsOf = (report: CheckReport | null | undefined): CheckProblem[] =>
  Array.isArray(report?.problems) ? report!.problems : []

export const errorsOf = (problems: CheckProblem[]) => problems.filter(p => p.severity === 'ERROR')
export const warningsOf = (problems: CheckProblem[]) => problems.filter(p => p.severity === 'WARNING')

/** Problems by the step they are about, for the red dot on a card. */
export function byStep(problems: CheckProblem[]): Map<string, CheckProblem[]> {
  const map = new Map<string, CheckProblem[]>()
  for (const p of problems) if (p.node) map.set(p.node, [...(map.get(p.node) ?? []), p])
  return map
}

export interface Where { step: string | null; field: string | null; path: string | null }

/** Where a problem is, in the words of the board: the step's label, the field's key, the path as "A, B, C". */
export function whereOf(p: CheckProblem, graph: BpGraph | null): Where {
  const node = p.node ? graph?.nodes.find(n => n.id === p.node) : undefined
  return {
    step: p.node ? node?.label || node?.id || p.node : null,
    field: p.field && p.field !== 'target' && p.field !== 'rule' ? p.field : null,
    path: p.path && p.path.length ? p.path.join(', ') : null,
  }
}

/** The piece of a step's settings a problem is about, in plain words. */
export function settingName(p: CheckProblem): string | null {
  switch (p.field) {
    case 'target': return 'Who it is for'
    case 'rule': return 'How it is given out'
    case 'exclude': return 'Not the person who held'
    case 'sendBackTo': return 'Can send back to'
    case 'positions': return 'Job titles that may claim'
    case 'teamBlueprintId': return 'Team blueprint'
    case 'to': return 'Whom to tell'
    default: return null
  }
}

interface ProblemBody { problems?: unknown }

/** The problems a refused publish names, from the 422 the server answers with. Null when the error is not that. */
export function refusedProblems(err: unknown): CheckProblem[] | null {
  if (!(err instanceof ApiError) || err.status !== 422) return null
  const list = (err.problem as unknown as ProblemBody).problems
  return Array.isArray(list) ? list as CheckProblem[] : []
}
