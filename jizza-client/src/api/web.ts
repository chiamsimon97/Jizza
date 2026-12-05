import { api } from '@/lib/api'

export interface BrowserAgent {
  id: string
  workspaceId: string | null
  name: string
  online: boolean
  family: string | null
  version: string | null
  allowedSites: string[]
  sessions: number | null
  lastSeenAt: string | null
}

export interface WebTestError {
  kind: string | null
  detail: string | null
  candidates?: unknown
}

export interface WebTestResult {
  status: 'succeeded' | 'failed' | 'timed_out' | string
  output?: unknown
  error?: WebTestError | null
  files: string[]
  message?: string | null
}

export interface PickResult {
  status: 'waiting' | 'done' | 'failed'
  element?: Record<string, unknown>
  preview?: string | null
  /** The visible page with the element outlined (newer browser agents only). */
  pagePreview?: string | null
  url?: string | null
  error?: WebTestError | null
}

export interface RecordedStepData {
  action: string
  version?: number
  label?: string
  input?: Record<string, unknown>
  mappings?: Record<string, RecordingInput>
  secretRef?: string | null
  /** Edit recording: turned off (not run), or optional (skipped when not on the page). */
  disabled?: boolean
  optional?: boolean
  meta?: { url?: string; title?: string; window?: string; app?: string; preview?: string; pagePreview?: string; sensitive?: boolean; truncated?: boolean; list?: RecordedList
    /** Pay, Place order, Confirm booking: never sent twice (Try again only once checked). */
    irreversible?: boolean
    /** A read text taken as a number, amount, date or by a pattern (its value output). */
    readAs?: ReadAsRule
    poll?: PollRule
    /** The pop-up a "browser.handleDialog" step answers, as the page showed it while recording. */
    dialog?: { type?: 'alert' | 'confirm' | 'prompt'; message?: string }
    /** A "Read text" step's name for what it reads, so later steps can use it ("fare"). */
    variable?: string
    /** Why the step is there, in the person's words (up to 500 characters). */
    note?: string
    /** Too large to send while recording: kept turned off with no inputs, to record again. */
    tooLarge?: boolean
    /** Edit recording: the saved workflow a loop's steps were read from. */
    childId?: string
    /** Made from a file: a Jizza recording file, or a Chrome DevTools Recorder recording. */
    imported?: 'jizza' | 'devtools'
    /** Imported: the name of the saved login the file's step used; one is chosen here. */
    loginName?: string
    /** Imported: the step typed that login's username (kept off until a login is chosen). */
    loginField?: 'username'
    /** Record with Jizza: milliseconds into the video when the step happened. */
    videoMs?: number | null
    /** Record with Jizza review: the person accepted or changed this suggested step. */
    review?: 'accepted' | 'edited'
    ai?: SuggestedStepNotes
    /** A step on a branch path of the step {@code parent} (its seq): a side path when no choice is set. */
    path?: RecordedPath }
}

/**
 * Where a recorded step sits on a branch path. A choice path when {@code choice} is set: the step
 * runs when the parent chose it. Otherwise a side path of the parent (or of one of its fields):
 * it runs when a popup shows (or always) and then the parent carries on.
 */
export interface RecordedPath {
  parent: number
  id?: string
  /** fillRows: a column key; fillForm: a field index ("0", "1"…). Absent: the whole step. */
  field?: string
  value?: string
  choice?: string
  on?: 'popup' | 'always'
}

/** What a condition on the page checks, as "Check the page shows" takes it. */
export interface ConditionCheck {
  check: 'shown' | 'gone' | 'text' | 'value' | 'checked' | 'unchecked' | 'url' | 'title' | 'number'
  element?: Record<string, unknown>
  text?: string
  match?: 'contains' | 'equals' | 'matches'
  ignoreCase?: boolean
  compare?: NumberCompare
  number?: number | string
}

/** How a number check compares: less than, at most, equal to, at least, more than. */
export type NumberCompare = 'lt' | 'lte' | 'eq' | 'gte' | 'gt'

/** A field that takes a value read earlier in the recording, by the name its read step gave it. */
export interface ValueFrom { variable: string; key: 'text' | 'value' }

export interface ReadAsRule { as: 'text' | 'number' | 'money' | 'date' | 'pattern'; pattern?: string; format?: string }

/** One thing "Wait until the page answers" waits for, and what the run does when the page shows it. */
export interface WaitOutcome {
  name: string
  element?: Record<string, unknown>
  text?: string
  urlContains?: string
  gone?: boolean
  then?: 'continue' | 'stop'
  message?: string
}

/** A "Choose from a list" step (browser agent 0.4.0+): what the list is, and the input names offered. */
export interface RecordedList {
  title?: string
  kind?: 'date' | 'time' | 'text'
  count?: number
  inputName?: string
  withinTitle?: string
  withinInputName?: string
  /** Marked by the person while recording (Choose from a list of cards): read with its saved patterns. */
  marked?: boolean
  /** title and withinTitle are names the person gave the items and cards (browser agent 0.8.0+). */
  named?: boolean
  /** The item names the list showed, and each card's name with its items' names. */
  options?: string[]
  groups?: { label: string; items: string[] }[]
  /** Mapped before recording (browser agent 0.9.0+): the list this one follows. */
  dependsOn?: { title: string; inputName?: string; relation: 'inside' | 'after' }
}

export interface RecordedStep {
  seq: number
  position: number
  step: RecordedStepData
  deleted: boolean
}

/** A draft made from a file: where it came from, and what the file had that was not imported. */
export interface RecordingImport {
  /** jizza-suggestion: not a file but a workflow Record with Jizza suggested (its recording and suggestion). */
  from: 'jizza' | 'devtools' | 'jizza-suggestion'
  /** A Jizza file's description of the recording. */
  description?: string
  skipped?: string[]
  recordingId?: string
  suggestionId?: string
}

export interface Recording {
  id: string
  name: string
  status: 'recording' | 'review' | 'saved' | 'discarded' | 'failed' | string
  /** Null for a draft made from a file: no browser recorded it. */
  deviceId: string | null
  deviceName?: string
  /** Empty for a recording made in Windows apps. */
  startUrl?: string | null
  stepCount: number
  workflowId?: string
  updatedAt: string
  steps?: RecordedStep[]
  /** web: in Chrome; desktop: in Windows apps, started with the hotkey on the PC. */
  kind?: 'web' | 'desktop'
  /** The app a desktop recording started in. */
  app?: string | null
  /** Edit recording: the saved recording these steps came from, and its version then. */
  sourceWorkflowId?: string | null
  sourceVersion?: number | null
  /** Made from a file instead of a browser. */
  imported?: RecordingImport | null
  /** jizza: Record with Jizza (with a video); jizza-suggestion: a workflow the AI suggested from one. */
  source?: 'jizza' | 'jizza-suggestion' | null
  /** Record with Jizza: where its video and suggestions are (see RecordWithJizzaMedia.status). */
  jizza?: RecordWithJizzaStatus | null
}

export type RecordWithJizzaStatus = 'waiting' | 'received' | 'analysing' | 'ready' | 'empty' | 'failed'
  | 'steps_only' | 'discarded' | 'deleted'

/** What the AI said about a suggested step, and what the review must still do. */
export interface SuggestedStepNotes {
  /** recorded: as recorded; changed: values made inputs or steps joined; added: a check, wait or loop; unmapped: no action does it. */
  origin?: 'recorded' | 'changed' | 'added' | 'unmapped'
  does?: string
  why?: string
  confidence?: 'high' | 'medium' | 'low'
  events?: number[]
  /** Seen only in the video: pick its element on the page before saving. */
  needsPick?: boolean
  unmapped?: boolean
  flag?: string
}

export interface RecordWithJizzaSuggestion {
  id: string
  idx: number
  name: string
  purpose?: string
  draftId?: string | null
  status: 'open' | 'approved' | 'dismissed'
  workflowId?: string | null
  stepCount: number
  flagCount: number
  addedCount: number
  unmappedCount: number
  inputs: string[]
  fromMs?: number | null
  toMs?: number | null
}

export interface RecordWithJizzaMedia {
  recordingId: string
  status: RecordWithJizzaStatus
  maxMinutes: number
  durationMs?: number | null
  videoBytes: number
  segments: { idx: number; startMs: number; endMs: number; bytes: number }[]
  frames: { idx: number; seq: number; kind: 'before' | 'after'; videoMs?: number | null }[]
  cut?: [number, number][]
  hidden?: { page: string; x: number; y: number; w: number; h: number }[]
  reason?: string | null
  errorKind?: string | null
  errorMessage?: string | null
  costUnits?: number | null
  model?: string | null
  suggestions: RecordWithJizzaSuggestion[]
  leftOut: { when: string; what: string }[]
  receivedAt?: string | null
  analysedAt?: string | null
  expiresAt?: string | null
}

/** Record with Jizza. Every route is absent (404) while the feature is off on this Jizza. */
export const recordWithJizzaApi = {
  /** Null when Record with Jizza is turned off here. */
  status: async (): Promise<{ enabled: boolean; maxMinutes: number } | null> => {
    try {
      return await api.get<{ enabled: boolean; maxMinutes: number }>('/api/web/jizza-status')
    } catch {
      return null
    }
  },
  media: (id: string) => api.get<RecordWithJizzaMedia>(`/api/web/recordings/${id}/jizza`),
  segment: (id: string, idx: number) => api.blob(`/api/web/recordings/${id}/jizza/video/${idx}`),
  frame: (id: string, idx: number) => api.blob(`/api/web/recordings/${id}/jizza/frames/${idx}`),
  analyse: (id: string) => api.post<RecordWithJizzaMedia>(`/api/web/recordings/${id}/jizza/analyse`, {}),
  dismiss: (id: string, suggestionId: string) =>
    api.delete<RecordWithJizzaMedia>(`/api/web/recordings/${id}/jizza/suggestions/${suggestionId}`),
}

/** A workflow with steps that run a saved recording. */
export interface LinkedWorkflow {
  workflowId: string
  name: string
  status: string
  stepLabels: string[]
  /** Inputs the recording needs that those steps do not give. */
  missingInputs: string[]
  /** Values those steps give for inputs the recording no longer has. */
  unknownInputs: string[]
  canUpdate: boolean
  note?: string | null
}

export interface LinkedUpdate { workflowId: string; name: string; updated: boolean; version?: number | null; note?: string | null }

export interface SaveRecordingResult {
  workflowId: string
  version: number
  /** An existing recording got a new version (Edit recording). */
  updated?: boolean
  linked?: LinkedWorkflow[]
}

export interface RecordingEvent { recordingId: string; status: string; stepCount: number; lastStep?: RecordedStep }

export interface EditOp {
  op: 'delete' | 'restore' | 'move' | 'relabel' | 'map' | 'secret' | 'insertCheck' | 'update' | 'removeField' | 'note'
    /** Record with Jizza review: keep a suggested step as it is / join it with the next one. */
    | 'accept' | 'merge'
    /** Branch paths: set or clear a step's path / copy a recording made in Chrome onto a path of step {@code seq}. */
    | 'path' | 'attachRecording'
  seq: number
  toIndex?: number
  label?: string
  field?: string
  /** A date input keeps the site's format (DD/MM/YYYY), so any date given is written that way.
   *  `{ from }` takes the value from one read earlier instead: no input is made. */
  input?: RecordingInput | { from: ValueFrom } | null
  secretRef?: string | null
  check?: { action: string; afterSeq: number }
  /** op note: why the step is there; empty takes it away. */
  note?: string
  /** op path: the step's path (null takes it off its path); op attachRecording: the path the copied steps go on. */
  path?: RecordedPath | Omit<RecordedPath, 'parent' | 'id'> | null
  /** op attachRecording: the finished recording whose steps are copied in. */
  recordingId?: string
  /** op update: step settings to change. `variable` names what a Read text step reads ("" takes
   *  the name away); `check` is what a condition on the page checks; `max` the most items a loop
   *  goes through. */
  patch?: { disabled?: boolean; optional?: boolean; timeoutMs?: number; when?: 'shown' | 'missing' | 'check'; irreversible?: boolean; outcomes?: WaitOutcome[]; readAs?: ReadAsRule | null; transform?: PictureFit | null; poll?: PollRule | null; tapPicture?: true; check?: ConditionCheck; variable?: string; max?: number; element?: Record<string, unknown> }
}

export interface FixCandidate {
  /** The step worked by a backup way: this candidate only puts that way first. */
  backup?: boolean
  element: Record<string, unknown> & { label?: string; strategies?: Array<Record<string, unknown>> }
  score?: number
  text?: string
}

/** A suggested new element for a web step that could no longer find its own. */
export interface LocatorFix {
  id: string
  workflowId: string
  workflowName: string
  nodeId: string
  nodeLabel: string
  candidates: FixCandidate[]
  status: 'open' | 'applied' | 'dismissed' | string
  runId?: string | null
  createdAt: string
}

/** The largest recording file Jizza imports. */
export const MAX_RECORDING_FILE = 1024 * 1024

/** `Book a train ticket.jizza.json`: a recording's name as a file name, as the server names it. */
export function recordingFileName(name: string): string {
  let clean = Array.from(name, ch => (ch.charCodeAt(0) < 32 || '\\/:*?"<>|'.includes(ch) ? ' ' : ch)).join('')
    .replace(/\s+/g, ' ').trim().replace(/^\.+/, '').trim()
  if (!clean) clean = 'recording'
  if (clean.length > 100) clean = clean.slice(0, 100).trim()
  return `${clean}.jizza.json`
}

export const webApi = {
  startRecording: (body: { deviceId: string; url: string; name: string; withJizza?: boolean }) => api.post<Recording>('/api/web/recordings', body),
  listRecordings: (status?: string[]) =>
    api.get<Recording[]>(`/api/web/recordings${status?.length ? `?${status.map(s => `status=${s}`).join('&')}` : ''}`),
  getRecording: (id: string) => api.get<Recording>(`/api/web/recordings/${id}`),
  editRecording: (id: string, ops: EditOp[]) => api.patch<Recording>(`/api/web/recordings/${id}/steps`, { ops }),
  stopRecording: (id: string) => api.post<Recording>(`/api/web/recordings/${id}/stop`, {}),
  discardRecording: (id: string) => api.delete<void>(`/api/web/recordings/${id}`),
  /** asNew: an edited recording is saved as a new recording instead of a new version. */
  saveRecording: (id: string, body: { name: string; description?: string; asNew?: boolean }) =>
    api.post<SaveRecordingResult>(`/api/web/recordings/${id}/save`, body),
  /** Edit recording: opens a saved recording in a browser to step through and change it. */
  editSavedRecording: (body: { workflowId: string; deviceId: string; testValues: Record<string, unknown> }) =>
    api.post<Recording>('/api/web/recordings/edit', body),
  linkedWorkflows: (workflowId: string) => api.get<LinkedWorkflow[]>(`/api/web/recordings/linked/${workflowId}`),
  updateLinkedWorkflows: (workflowId: string, workflowIds: string[]) =>
    api.post<LinkedUpdate[]>(`/api/web/recordings/linked/${workflowId}/update`, { workflowIds }),
  /** A saved recording as a file to share: its steps and inputs, nothing personal. */
  exportRecording: (workflowId: string) => api.blob(`/api/web/recordings/export/${workflowId}`),
  /** A recording file (Jizza's own or Chrome DevTools Recorder's, at most 1 MB) made into a draft to review. */
  importRecording: (file: Blob) => api.postJsonFile<Recording>('/api/web/recordings/import', file),
  insertRecording: (id: string) =>
    api.post<{ nodes: unknown[]; edges: unknown[] }>(`/api/web/recordings/${id}/insert`, {}),

  pick: (body: { deviceId: string; sessionId?: string; url?: string; prompt?: string }) =>
    api.post<{ commandId: string }>('/api/web/pick', body),
  pickResult: (commandId: string) => api.get<PickResult>(`/api/web/pick/${commandId}`),
  browsers: () => api.get<BrowserAgent[]>('/api/web/browsers'),
  fixes: (status?: string) => api.get<LocatorFix[]>(`/api/web/fixes${status ? `?status=${status}` : ''}`),
  applyFix: (id: string, candidateIndex: number) =>
    api.post<{ workflowId: string; version: number }>(`/api/web/fixes/${id}/apply`, { candidateIndex }),
  /** Applies the element the person picked on the page (the pick's command id) instead of a suggestion. */
  applyPickedFix: (id: string, pickCommandId: string) =>
    api.post<{ workflowId: string; version: number }>(`/api/web/fixes/${id}/apply`, { pickCommandId }),
  dismissFix: (id: string) => api.post<void>(`/api/web/fixes/${id}/dismiss`, {}),
  testStep: (body: { deviceId: string; action: string; version: number; inputs: Record<string, unknown> }) =>
    api.post<WebTestResult>('/api/web/test-step', body),
}

/**
 * A recorded value turned into a module input. Besides its name and type, the person may say how
 * the run form shows it (label, group), when a run asks for it, and what it accepts; every run
 * path then checks a value against these before anything touches a page.
 */
export interface RecordingInput {
  name: string
  type: string
  /** Not an input: the value is one read earlier in the recording (name and type are then absent). */
  from?: ValueFrom
  default?: unknown
  format?: string
  required?: boolean
  label?: string
  group?: string
  ask?: 'upFront' | 'atStep' | 'ifMissing'
  options?: string[]
  synonyms?: Record<string, string>
  min?: number
  max?: number
  pattern?: string
  patternHint?: string
}

/** What a site asks of an uploaded picture: at most this many KB, this size, this format. */
export interface PictureFit { maxKb?: number; width?: number; height?: number; format?: 'jpeg' | 'png' | 'webp' }

/** How a "Wait until the page answers" keeps looking when nothing shows yet. */
export interface PollRule { everySec: number; forMinutes?: number; until?: string; maxTries?: number }
