import type { Priority } from '@/organization/jobTypes'

/** On time, past the reminder point, past the due time, or no clock on the stage. */
export type DotClock = 'on_track' | 'due_soon' | 'past_due' | 'none'

/** A stage or a gate on a blueprint's line, and the stations a job can go to from it. `older` is a station only an older version had. */
export interface PanelStation {
  id: string
  label: string
  kind: string
  next: string[]
  older: boolean
}

/** An open job at a station. A job the person may not see is never here. */
export interface PanelDot {
  jobId: string
  number: string
  title: string
  priority: Priority
  confidential: boolean
  runId: string
  stationId: string
  status: 'waiting' | 'queued' | 'active'
  holder: string | null
  queued: boolean
  actingFor: boolean
  sentBack: boolean
  attempt: number
  enteredAt: string
  dueAt: string | null
  clock: DotClock
}

export interface PanelLine {
  blueprintId: string
  name: string
  kind: string
  version: number | null
  stations: PanelStation[]
  jobs: PanelDot[]
}

export interface OrgPanel {
  lines: PanelLine[]
  openJobs: number
  truncated: boolean
  at: string
}

/** One row of "Where work waits". Nobody is named in it. */
export interface WaitRow {
  blueprintId: string
  blueprint: string
  stageId: string
  stage: string
  open: number
  medianWorkingMinutes: number | null
  finished: number
  pastDue: number
  sentBack: number
}

export interface OrgInsights {
  rows: WaitRow[]
  windowDays: number
  truncated: boolean
  at: string
}

export interface ReplayStage { stage: string; who: string | null; hours: number | null }

export interface ReplayJob {
  jobId: string
  number: string
  title: string
  priority: Priority
  actual: ReplayStage[]
  replayed: ReplayStage[]
  differs: boolean
  differences: string[]
}

export interface ReplayResult {
  blueprint: string
  jobs: number
  differing: number
  items: ReplayJob[]
  notes: string[]
}
