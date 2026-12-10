import type { DryRunResult, DryRunStep } from '@/organization/blueprintTypes'

export const dryStep = (nodeId: string, name: string, extra: Partial<DryRunStep> = {}): DryRunStep => ({
  nodeId, name, kind: 'stage', attempt: 1, assignee: 'Rohit Bansal', assigneeKind: 'person', unit: 'Product', badge: null,
  why: 'Holds the BA role.', needsMet: [], needsMissing: [], workingHours: 8, teamBlueprint: null, childSteps: null, returns: [], note: null, ...extra,
})

export const dryResult = (extra: Partial<DryRunResult> = {}): DryRunResult => ({
  blueprint: 'Feature idea', version: 'draft', steps: [], coverage: [], estimateWorkingDays: 3, estimatePath: ['BA', 'UI'], notes: [], complete: true, ...extra,
})
