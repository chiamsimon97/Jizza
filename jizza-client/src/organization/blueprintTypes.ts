/** The shapes of `/api/organization/blueprints` (Organization Blueprints, phase 2). */

export type StepKind = 'start' | 'stage' | 'side_by_side' | 'wait_for_all' | 'choose_path' | 'gate' | 'notify' | 'hand_back'
export type BlueprintKind = 'company' | 'team'
export type BlueprintStatus = 'draft' | 'published' | 'archived'

export type FieldType = 'text' | 'long_text' | 'number' | 'money' | 'date' | 'link' | 'file' | 'choice' | 'person' | 'unit' | 'text_list'

/** A field of a start form or a contract. `onlyStages` names the steps whose holders may see it; empty means everyone with the job. */
export interface BlueprintField {
  key: string
  label: string
  type: FieldType
  required: boolean
  sensitive?: boolean
  subject?: boolean
  choices?: string[]
  onlyStages?: string[]
}

export interface BpNode {
  id: string
  kind: StepKind
  label: string
  /** The step's own settings, as the server reads them; where it sits on the board is `wiresAt`. */
  config: Record<string, unknown>
}

/** `branch` is a Choose path's case id or `else`; a Side by side step's paths are `a`, `b`, … */
export interface BpEdge { from: string; to: string; branch: string | null }
export interface BpGraph { nodes: BpNode[]; edges: BpEdge[] }

export type TargetKind =
  | 'seat' | 'unit' | 'poster_manager' | 'unit_in_field' | 'person_in_field' | 'manager_of_person_in_field' | 'routing_table'
export type RuleKind = 'seat_holder' | 'head_of_unit' | 'team_queue' | 'round_robin' | 'least_busy'

export interface TargetRow { value: string; unitId?: string; seatId?: string }
export interface BlueprintTarget {
  kind: TargetKind
  seatId?: string
  unitId?: string
  includeBelow?: boolean
  field?: string
  rows?: TargetRow[]
  default?: TargetRow
  /** For a Notify step: tell the unit's head seat only. */
  headOnly?: boolean
}

export interface BlueprintCase { id: string; label: string; condition: string }

export interface StartRule { positions: string[]; units: string[]; everyoneInScope: boolean }

export interface BlueprintSummary {
  id: string
  name: string
  description: string
  kind: BlueprintKind | 'adhoc'
  status: BlueprintStatus
  currentVersion: number | null
  ownerUnitId: string
  ownerUnitName: string | null
  numberPrefix: string
  allowConfidential: boolean
  hasDraft: boolean
  canEdit: boolean
  canPublish: boolean
  canStart: boolean
  updatedAt: string
}

export type Severity = 'ERROR' | 'WARNING'

/** One problem the check found. `node` is a step's id; `path` runs from Start to that step, by the steps' names. */
export interface CheckProblem {
  severity: Severity
  code: string
  node: string | null
  field: string | null
  path: string[] | null
  message: string
}

export interface CheckReport { problems: CheckProblem[] }

export interface BlueprintVersion {
  version: number
  graph: BpGraph
  startForm: BlueprintField[]
  handBack: BlueprintField[]
  defaults: Record<string, unknown>
  publishedAt: string | null
  publishedByName: string | null
  checkReport: CheckReport | null
  /** Open jobs on this version; the server tells only people who may change the blueprint. */
  runningJobs?: number | null
}

export interface BlueprintDetail {
  summary: BlueprintSummary
  startRule: StartRule
  /** Only for a person who may edit. */
  draft: BlueprintVersion | null
  published: BlueprintVersion | null
}

export interface SaveResult { draft: BlueprintVersion; report: CheckReport }

export interface UsedBy { blueprintId: string; blueprintName: string; version: number; stage: string }

export interface CreateBlueprintInput {
  name: string
  description?: string
  kind: BlueprintKind
  ownerUnitId?: string
  numberPrefix?: string
  startRule?: StartRule
  allowConfidential?: boolean
}

/** What a draft is saved with; a part left out keeps what it was. */
export interface DraftInput {
  name?: string
  description?: string
  numberPrefix?: string
  startRule?: StartRule
  allowConfidential?: boolean
  graph?: BpGraph
  startForm?: BlueprintField[]
  handBack?: BlueprintField[]
  defaults?: Record<string, unknown>
}

// ── Dry run and the health check (Organization Blueprints, phase 3) ─────────

export type DryRunPriority = 'low' | 'normal' | 'high' | 'urgent'

export interface DryRunStep {
  nodeId: string
  name: string
  kind: 'stage' | 'gate' | 'notify' | string
  attempt: number
  assignee: string | null
  assigneeKind: 'person' | 'queue' | 'none' | string
  unit: string | null
  badge: string | null
  why: string | null
  needsMet: string[]
  needsMissing: string[]
  workingHours: number | null
  teamBlueprint: string | null
  childSteps: DryRunStep[] | null
  returns: string[]
  note: string | null
}

export interface DryRunCoverage { key: string; label: string; required: boolean; covered: boolean; by: string | null }

/** A pretend job along a route. Nothing was written and nothing was sent to get it. */
export interface DryRunResult {
  blueprint: string
  version: string
  steps: DryRunStep[]
  coverage: DryRunCoverage[]
  estimateWorkingDays: number | null
  estimatePath: string[]
  notes: string[]
  complete: boolean
}

export interface DryRunInput {
  version?: 'draft' | 'published'
  priority?: DryRunPriority
  startValues?: Record<string, unknown>
  returns?: Record<string, unknown>
}

export type HealthCode =
  | 'vacant_seat' | 'single_seat' | 'gate_reaches_poster' | 'team_longer_than_stage' | 'nobody_may_start'

/** A thing that may go wrong when jobs run. It never blocks publishing. */
export interface HealthWarning { code: HealthCode | string; stage: string | null; message: string }

export interface RouteEstimate { workingDays: number; hours: number; path: string[]; priority: string }

export type PublishResult = BlueprintDetail & { health?: HealthWarning[] }
