import type { HandBackField, JobEvent, JobField, JobSummary, JobView, MyWork, StageAction, StageView, WorkGroup, WorkItem } from '@/organization/jobTypes'

/** JOB-1042 of Acme Soft, drawn from the server's shapes: stages, events and fields as `JobUseCase` writes them. */
export const T0 = '2026-11-30T04:00:00Z'
export const T1 = '2026-12-01T04:00:00Z'
export const T2 = '2026-12-02T04:00:00Z'

export const jf = (key: string, type = 'TEXT', required = true, extra: Partial<JobField> = {}): JobField =>
  ({ key, label: key.replace(/_/g, ' '), type, required, choices: [], onlyStages: [], ...extra })

export function stageView(id: string, nodeId: string, label: string, extra: Partial<StageView> = {}): StageView {
  return {
    id, nodeId, label, kind: 'stage', attempt: 1, status: 'waiting', unitId: 'u-eng', unitName: 'Engineering', seatId: 's-1',
    assigneeUserId: 'u-rohit', assigneeName: 'Rohit Bansal', badge: null, enteredAt: T0, startedAt: null, dueAt: null, doneAt: null,
    queued: false, returns: null, returnsDraft: false, needs: [], returnFields: [], sendBackTo: [], actions: [], ...extra,
  }
}

export const withActions = (s: StageView, ...actions: StageAction[]): StageView => ({ ...s, actions })

export function jobView(extra: Partial<JobView> = {}): JobView {
  return {
    level: 'full', id: 'job-1', number: 'JOB-1042', title: 'UPI autopay in checkout', brief: 'Let customers pay with UPI autopay.',
    priority: 'high', wantedBy: '2026-12-18', status: 'open', confidential: false,
    blueprint: { id: 'bp-feature', name: 'Feature idea', version: 4 },
    poster: { userId: 'u-sanjay', name: 'Sanjay Iyer', seatId: 's-dm' },
    createdAt: T0, closedAt: null, reworkCount: 0, closedReason: null, closedNote: null, awaitingPoster: false,
    startForm: [jf('what'), jf('why', 'LONG_TEXT')], startValues: { what: 'UPI autopay', why: 'Fewer failed payments' }, record: {},
    stages: [], handBack: [], events: [], comments: [], files: [], participants: [], children: [], parent: null, jobActions: [],
    ...extra,
  }
}

export const event = (kind: string, payload: Record<string, unknown> = {}, extra: Partial<JobEvent> = {}): JobEvent =>
  ({ at: T0, actorName: 'Jizza', kind, stageRunId: null, payload, ...extra })

export const handBackField = (key: string, value: unknown, extra: Partial<HandBackField> = {}): HandBackField =>
  ({ key, label: key.replace(/_/g, ' '), type: 'TEXT', required: true, value, filledBy: value == null ? null : 'Rohit Bansal', ...extra })

/** PM done, then BA and UI side by side (opened in the same moment), then Engineering not yet reached. */
export function sideBySideStages(): StageView[] {
  return [
    stageView('r-pm', 'pm', 'PM', { status: 'done', enteredAt: T0, startedAt: T0, doneAt: T1, assigneeName: 'Priya Nair', assigneeUserId: 'u-priya' }),
    stageView('r-ba', 'ba', 'BA', { status: 'active', enteredAt: T1, startedAt: T1 }),
    stageView('r-ui', 'ui', 'UI', { status: 'waiting', enteredAt: T1, assigneeName: 'Arjun Das', assigneeUserId: 'u-arjun' }),
  ]
}

export const summary = (extra: Partial<JobSummary> = {}): JobSummary => ({
  id: 'job-1', number: 'JOB-1042', title: 'UPI autopay in checkout', status: 'open', priority: 'normal', confidential: false,
  blueprintId: 'bp-feature', blueprintName: 'Feature idea', postedByName: 'Sanjay Iyer', wantedBy: null, createdAt: T0, reworkCount: 0,
  stations: ['BA · Rohit Bansal', 'UI · queue'], ...extra,
})

export const workItem = (extra: Partial<WorkItem> = {}): WorkItem => ({
  workspaceId: 'ws-acme', runId: 'run-1', jobId: 'job-1', jobNumber: 'JOB-1042', jobTitle: 'UPI autopay in checkout', priority: 'normal',
  stage: 'BA', status: 'waiting', gate: false, enteredAt: T0, dueAt: null, queued: false, badge: null, ...extra,
})

export const workGroup = (extra: Partial<WorkGroup> = {}): WorkGroup => ({
  workspaceId: 'ws-acme', account: 'Acme Soft', initial: 'A', seatTitle: 'Business Analyst', assigned: [], claimable: [], ...extra,
})

export const myWork = (groups: WorkGroup[]): MyWork => ({ open: groups.reduce((n, g) => n + g.assigned.length, 0), groups })
