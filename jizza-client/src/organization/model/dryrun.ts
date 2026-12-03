import type { DryRunCoverage, DryRunResult, DryRunStep, HealthWarning } from '@/organization/blueprintTypes'

export const DRY_PRIORITIES: { value: 'low' | 'normal' | 'high' | 'urgent'; label: string }[] = [
  { value: 'low', label: 'Low' }, { value: 'normal', label: 'Normal' }, { value: 'high', label: 'High' }, { value: 'urgent', label: 'Urgent' },
]

/** Who gets a step, in words: the person, the team queue of a unit, or nobody. */
export function whoText(step: Pick<DryRunStep, 'kind' | 'assignee' | 'assigneeKind' | 'unit'>): { kind: 'person' | 'queue' | 'none' | 'notice'; text: string } {
  if (step.kind === 'notify') return { kind: 'notice', text: 'Tells the people it names, then moves on' }
  if (step.assigneeKind === 'person' && step.assignee) return { kind: 'person', text: step.assignee }
  if (step.assigneeKind === 'queue') return { kind: 'queue', text: step.unit ? `The shared queue of ${step.unit}` : 'The shared queue' }
  return { kind: 'none', text: 'Nobody can take it yet' }
}

export const stepKindText = (kind: string) => (kind === 'gate' ? 'Approval step' : kind === 'notify' ? 'Notice' : 'Step')

/** "8 working hours", "1.5 working hours"; nothing for a step with no length of its own. */
export function hoursText(h: number | null | undefined): string | null {
  if (h == null || !Number.isFinite(h)) return null
  const rounded = Math.round(h * 10) / 10
  return `${Number.isInteger(rounded) ? rounded : rounded.toFixed(1)} working ${rounded === 1 ? 'hour' : 'hours'}`
}

/** The place of each step along the pretend route, 1 for the first, by the id of the step on the board; a step that came round again keeps its first place. */
export function trailOf(steps: DryRunStep[]): Map<string, number> {
  const order = new Map<string, number>()
  steps.forEach((s, i) => { if (!order.has(s.nodeId)) order.set(s.nodeId, i + 1) })
  return order
}

/** Required fields of the hand-back that nothing along the route fills. */
export const coverageGaps = (coverage: DryRunCoverage[]) => coverage.filter(c => c.required && !c.covered)

export interface DryRunTally { steps: number; people: number; queues: number; nobody: number; missing: number }

/** A line's worth of what the run found, counting only the steps of the route itself. */
export function tally(result: DryRunResult): DryRunTally {
  const out: DryRunTally = { steps: 0, people: 0, queues: 0, nobody: 0, missing: 0 }
  for (const s of result.steps) {
    out.steps++
    const who = whoText(s)
    if (who.kind === 'person') out.people++
    else if (who.kind === 'queue') out.queues++
    else if (who.kind === 'none') out.nobody++
    if (s.needsMissing.length > 0) out.missing++
  }
  return out
}

// ── Health warnings, in the words a person reads ────────────────────────────

export const HEALTH_TITLE: Record<string, string> = {
  vacant_seat: 'A seat on the route is vacant',
  single_seat: 'A team with one seat and no stand-in',
  gate_reaches_poster: 'An approval step can come to the person who posted',
  team_longer_than_stage: 'A team blueprint is longer than its step',
  nobody_may_start: 'Nobody may start this blueprint',
}

export const healthTitle = (w: HealthWarning) => HEALTH_TITLE[w.code] ?? 'Something to look at'
