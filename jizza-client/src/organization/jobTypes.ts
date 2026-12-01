/** The shapes of `/api/organization/jobs` and `/api/me/org-work` (Organization Blueprints, phase 2). */

export type ViewLevel = 'full' | 'progress' | 'brief'
export type Priority = 'low' | 'normal' | 'high' | 'urgent'
export type JobStatus = 'open' | 'done' | 'cancelled'
export type RunStatus = 'waiting' | 'queued' | 'active' | 'done' | 'sent_back' | 'skipped' | 'cancelled'
export type CloseReason = 'declined' | 'duplicate' | 'withdrawn' | 'other'

/** A field of a start form or a contract, as a job page carries it. The server writes the type in capitals. */
export interface JobField {
  key: string
  label: string
  type: string
  required: boolean
  sensitive?: boolean
  subject?: boolean
  choices?: string[]
  onlyStages?: string[]
}

/** What a stage action buttons are called by the server. */
export type StageAction = 'start' | 'hand_back' | 'save_draft' | 'send_back' | 'ask_help' | 'release' | 'claim' | 'decide' | 'open_child' | 'pass_on'

export interface StageView {
  id: string
  nodeId: string
  label: string
  kind: string
  attempt: number
  status: RunStatus
  unitId: string | null
  unitName: string | null
  seatId: string | null
  assigneeUserId: string | null
  assigneeName: string | null
  /** "acting for <Name>", or "vacant seat" with the planned holder's name when there is one. */
  badge: string | null
  enteredAt: string
  startedAt: string | null
  /** Null until clocks are built: nothing is shown for it. */
  dueAt: string | null
  doneAt: string | null
  queued: boolean
  returns: Record<string, unknown> | null
  returnsDraft: boolean
  needs: string[]
  returnFields: JobField[]
  /** Step ids this stage may send back to; `start` is the poster's form. */
  sendBackTo: string[]
  actions: StageAction[]
  /** The child job a team blueprint opened for this stage. */
  child?: JobLink | null
  /** How many times the child job was sent back. */
  childRework?: number
  /** The note left when the seat was handed over, on a stage that moved with it. */
  handoverNote?: string | null
}

export interface JobEvent {
  at: string
  actorName: string
  kind: string
  stageRunId: string | null
  payload: Record<string, unknown> | null
}

export interface JobComment { id: string; authorName: string; body: string; createdAt: string; stageRunId: string | null }
export interface JobFile { id: string; filename: string; contentType: string | null; sizeBytes: number | null; addedByName: string; addedAt: string }

export interface HandBackField {
  key: string
  label: string
  type: string
  required: boolean
  value: unknown
  filledBy: string | null
}

export interface JobLink { id: string; number: string; title: string; status: JobStatus }
export interface Participant { userId: string; name: string; reason: string }

export interface JobView {
  level: ViewLevel
  id: string
  number: string
  title: string
  brief: string
  priority: Priority
  wantedBy: string | null
  status: JobStatus
  confidential: boolean
  blueprint: { id: string; name: string; version: number; kind?: string }
  poster: { userId: string; name: string; seatId: string | null }
  createdAt: string
  closedAt: string | null
  reworkCount: number
  closedReason: CloseReason | null
  closedNote: string | null
  /** The job went back to Start: the poster amends the form and sends it on again. */
  awaitingPoster: boolean
  startForm: JobField[]
  startValues: Record<string, unknown>
  record: Record<string, unknown>
  stages: StageView[]
  handBack: HandBackField[]
  events: JobEvent[]
  comments: JobComment[]
  files: JobFile[]
  participants: Participant[]
  children: JobLink[]
  parent: JobLink | null
  /** `cancel`, `resend` and `comment`, for this person. */
  jobActions: string[]
  /** Whether the job is likely to finish late, from the clocks left on its longest path; null when no stage has a clock. */
  estimate?: JobEstimate | null
  /** Once the job is done: what came back, how long it took and a plain-words summary. Never present while it is open. */
  report?: JobReport | null
}

export interface JobReport {
  fields: HandBackField[]
  filled: number
  total: number
  gates: { stage: string; decision: string; comment: string; by: string | null; at: string }[]
  stages: { stage: string; attempts: number; seconds: number; doneBy: string[] }[]
  totalSeconds: number
  reworkCount: number
  files: JobFile[]
  /** Built from the job's own numbers; not stored, and absent when agents may not read this account's jobs. */
  summary?: { text: string; draft: boolean } | null
}

export interface JobEstimate {
  workingDays: number
  likelyDoneAt: string | null
  lateByWorkingDays: number | null
  path: string[]
}

export interface JobSummary {
  id: string
  number: string
  title: string
  status: JobStatus
  priority: Priority
  confidential: boolean
  blueprintId: string
  blueprintName: string | null
  postedByName: string
  wantedBy: string | null
  createdAt: string
  reworkCount: number
  /** One line per open stage: "Review · Rohit Bansal", "Review · queue" or "Review · —". */
  stations: string[]
}

export interface JobPage { items: JobSummary[]; limit: number; offset: number }

export interface JobFilter {
  status: 'open' | 'done' | 'cancelled' | 'all'
  blueprintId?: string
  mine?: boolean
  q?: string
  limit?: number
  offset?: number
}

export interface PostJobInput {
  blueprintId: string
  title: string
  brief: string
  priority: Priority
  wantedBy?: string | null
  confidential: boolean
  startValues: Record<string, unknown>
  fromSeatId?: string | null
}

export interface UpdateJobInput {
  priority?: Priority
  wantedBy?: string | null
  cancel?: { reason: CloseReason; note?: string; duplicateOf?: string | null }
}

export interface WorkItem {
  workspaceId: string
  runId: string
  jobId: string
  jobNumber: string
  jobTitle: string
  priority: Priority
  stage: string
  status: RunStatus
  gate: boolean
  enteredAt: string
  dueAt: string | null
  queued: boolean
  badge: string | null
}

export interface WorkGroup {
  workspaceId: string
  account: string
  initial: string
  seatTitle: string | null
  assigned: WorkItem[]
  claimable: WorkItem[]
}

export interface MyWork { open: number; groups: WorkGroup[] }

export interface QueueItem { runId: string; jobId: string; jobNumber: string; jobTitle: string; stage: string; enteredAt: string }

/** The stage actions both routes (`/api/organization/jobs/{id}/stages/…` and `/api/me/org-work/{ws}/stages/…`) offer. */
export interface StageApi {
  start: (runId: string) => Promise<JobView>
  claim: (runId: string) => Promise<JobView>
  release: (runId: string) => Promise<JobView>
  saveDraft: (runId: string, returns: Record<string, unknown>) => Promise<JobView>
  handBack: (runId: string, returns: Record<string, unknown>) => Promise<JobView>
  sendBack: (runId: string, target: string, reason: string) => Promise<JobView>
  decide: (runId: string, decision: 'approved' | 'declined', comment: string, sendBackTo?: string) => Promise<JobView>
  askHelp: (runId: string, message: string) => Promise<JobView>
  /** Ad-hoc jobs only: hands the stage to another unit's head or to a seat's holder. */
  passOn: (runId: string, to: { unitId?: string; seatId?: string }, note: string) => Promise<JobView>
}
