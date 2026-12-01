import type { CloseReason, JobEvent, JobSummary, JobView, Priority, RunStatus, StageView, ViewLevel } from '@/organization/jobTypes'

export const PRIORITIES: { value: Priority; label: string }[] = [
  { value: 'low', label: 'Low' },
  { value: 'normal', label: 'Normal' },
  { value: 'high', label: 'High' },
  { value: 'urgent', label: 'Urgent' },
]

export const priorityLabel = (p: string) => PRIORITIES.find(x => x.value === p)?.label ?? p

export const CLOSE_REASONS: { value: CloseReason; label: string }[] = [
  { value: 'declined', label: 'Declined' },
  { value: 'duplicate', label: 'Duplicate of another job' },
  { value: 'withdrawn', label: 'Withdrawn' },
  { value: 'other', label: 'Other' },
]

// ── Status, in words and an icon, never colour alone ────────────────────────

export type StatusIcon = 'waiting' | 'active' | 'done' | 'back' | 'skipped' | 'queue' | 'cancelled'

export const STAGE_STATUS: Record<RunStatus, { label: string; icon: StatusIcon }> = {
  waiting: { label: 'Waiting to start', icon: 'waiting' },
  queued: { label: 'In the team queue', icon: 'queue' },
  active: { label: 'In progress', icon: 'active' },
  done: { label: 'Done', icon: 'done' },
  sent_back: { label: 'Sent back', icon: 'back' },
  skipped: { label: 'Skipped', icon: 'skipped' },
  cancelled: { label: 'Cancelled', icon: 'cancelled' },
}

export const stageStatus = (s: string) => STAGE_STATUS[s as RunStatus] ?? { label: s, icon: 'waiting' as StatusIcon }

// ── The route: attempts and side-by-side groups ─────────────────────────────

/** One step of the route with every attempt it has had; `current` is the latest. */
export interface RouteStep {
  nodeId: string
  label: string
  kind: string
  attempts: StageView[]
  current: StageView
}

export type RouteItem =
  | { kind: 'step'; step: RouteStep }
  | { kind: 'group'; steps: RouteStep[] }

/** The stage runs gathered by step: attempts in order, steps in the order a job first met them. */
export function routeSteps(stages: StageView[]): RouteStep[] {
  const byNode = new Map<string, StageView[]>()
  for (const s of stages) {
    const list = byNode.get(s.nodeId)
    if (list) list.push(s)
    else byNode.set(s.nodeId, [s])
  }
  return [...byNode.values()].map(list => {
    const attempts = [...list].sort((a, b) => a.attempt - b.attempt)
    const current = attempts[attempts.length - 1]
    return { nodeId: current.nodeId, label: current.label, kind: current.kind, attempts, current }
  })
}

/** A step that settled in the moment it was entered (a gate with nobody to decide it) was not run beside anything. */
const instant = (s: StageView) => s.status === 'skipped' || (s.doneAt !== null && s.doneAt === s.enteredAt)

/**
 * The route as it is drawn: steps in order, with stages that were opened at the same moment grouped as
 * "Side by side". The server does not send the graph with a job, but a Side by side step opens every path in
 * one transaction, so their first attempts share a time; a stage that was finished or skipped in that same
 * moment is not part of a group.
 */
export function routeItems(stages: StageView[]): RouteItem[] {
  const steps = routeSteps(stages)
  const out: RouteItem[] = []
  let i = 0
  while (i < steps.length) {
    const first = steps[i].attempts[0]
    const group = [steps[i]]
    if (!instant(first)) {
      let j = i + 1
      while (j < steps.length && steps[j].attempts[0].enteredAt === first.enteredAt && !instant(steps[j].attempts[0])) {
        group.push(steps[j])
        j++
      }
    }
    if (group.length > 1) {
      out.push({ kind: 'group', steps: group })
      i += group.length
    } else {
      out.push({ kind: 'step', step: steps[i] })
      i++
    }
  }
  return out
}

/** Who has a stage, in words: the person, the queue, or nobody yet. */
export function holderText(s: StageView): string {
  if (s.status === 'queued') return 'Waiting in the team queue'
  if (s.status === 'skipped') return 'Not needed on this job'
  return s.assigneeName ?? (s.unitName ? `${s.unitName}, nobody assigned yet` : 'Nobody assigned yet')
}

const enteredEvent = (events: JobEvent[], s: StageView) =>
  [...events].reverse().find(e => e.kind === 'entered' && e.stageRunId === s.id)

/**
 * A short note about how a stage was given out: acting for someone, a vacant seat, or a stage nobody else
 * could take that went to the Owner. The server writes these into the stage's "entered" event; the stage
 * itself carries only "acting for someone".
 */
export function stageNote(s: StageView, events: JobEvent[]): string | null {
  const badge = (enteredEvent(events, s)?.payload?.badge as string | null | undefined) ?? s.badge
  if (!badge) return null
  if (badge === 'account Owner') return 'Nobody else could take this stage, so it went to the account Owner.'
  if (badge.startsWith('vacant seat')) {
    const planned = badge.slice('vacant seat'.length).replace(/^\s*for\s+/, '').trim()
    return `The seat is vacant${planned ? `, planned for ${planned}` : ''}. It is held for now by the head of the unit.`
  }
  if (badge.startsWith('acting for')) return `Acting for ${badge.slice('acting for'.length).trim() || 'someone'}.`
  if (badge.startsWith('head of')) return `Held by the ${badge}, because the seat is vacant.`
  return badge.charAt(0).toUpperCase() + badge.slice(1) + '.'
}

/** The kind of badge a stage carries, to pick its icon: a stand-in, or a vacant seat. */
export function badgeKind(badge: string | null | undefined): 'acting' | 'vacant' | 'other' | null {
  if (!badge) return null
  if (badge.startsWith('acting for')) return 'acting'
  if (badge.startsWith('vacant seat')) return 'vacant'
  return 'other'
}

/** What a stage that came with a seat says of it: the note the person who handed the seat over left. */
export const handoverNoteOf = (s: Pick<StageView, 'handoverNote'>): string | null => s.handoverNote?.trim() || null

/** A stage with a child job: the child's progress in words, "sent back N times" from how often it came back. */
export function childProgress(s: Pick<StageView, 'child' | 'childRework'>): { status: string; rework: string | null } | null {
  if (!s.child) return null
  const n = s.childRework ?? 0
  return {
    status: s.child.status === 'open' ? 'In progress' : s.child.status === 'done' ? 'Done' : 'Cancelled',
    rework: n > 0 ? `Sent back ${n} time${n === 1 ? '' : 's'}` : null,
  }
}

/** The reason a stage was sent back to, when this attempt began that way. */
export function sentBackNote(events: JobEvent[], s: StageView): { by: string; reason: string } | null {
  if (s.attempt < 2) return null
  const hit = [...events].reverse().find(e => e.kind === 'sent_back' && e.payload?.to === s.label && Date.parse(e.at) <= Date.parse(s.enteredAt))
  if (!hit) return null
  return { by: hit.actorName, reason: String(hit.payload?.reason ?? '') }
}

/** The places a stage may send back to, named. `start` is the poster's form. */
export function sendBackTargets(stage: StageView, stages: StageView[]): { id: string; label: string }[] {
  const names = new Map(stages.map(s => [s.nodeId, s.label]))
  return stage.sendBackTo.map(id => ({ id, label: id === 'start' ? 'Start (the poster amends the form)' : names.get(id) ?? id }))
}

// ── Views: Full, Progress, Brief ────────────────────────────────────────────

/** What the job page draws at each level of view (spec 2.5). */
export interface Sections {
  /** Title, brief, start form and poster: every level. */
  brief: true
  route: boolean
  whatComesBack: boolean
  /** Returns, checklists and files of stages, events, comments, participants. */
  activity: boolean
  comments: boolean
  files: boolean
  returns: boolean
}

export function sectionsFor(level: ViewLevel): Sections {
  const full = level === 'full'
  const progress = level !== 'brief'
  return { brief: true, route: progress, whatComesBack: progress, activity: full, comments: full, files: full, returns: full }
}

export const levelLabel = (l: ViewLevel) => (l === 'full' ? 'Full view' : l === 'progress' ? 'Progress view' : 'Brief view')

export const levelHelp = (l: ViewLevel) =>
  l === 'progress'
    ? 'You see stages, holders, attempts and the hand-back, not comments, files or other returns.'
    : l === 'brief'
      ? 'You see the title, brief, start form and poster only, and your own stage.'
      : ''

/**
 * The line "You can see this because …". The server decides the level; this says why in the words of 2.5,
 * from what the page shows about the person.
 */
export function whyYouCanSee(view: JobView, me: { userId: string; isOwner: boolean }): string {
  if (view.poster.userId === me.userId) return 'you posted it'
  if (view.stages.some(s => s.assigneeUserId === me.userId)) return view.level === 'full' ? 'you hold, or held, a stage on it' : 'you hold a stage on it'
  if (view.participants.some(p => p.userId === me.userId)) return 'you are on its list of participants'
  if (view.level === 'progress') return view.parent ? `it is a child of ${view.parent.number}, which you can see in full` : 'it is a child of a job you can see in full'
  if (view.level === 'brief') return view.children.length > 0 || view.parent
    ? 'it is linked to a job you can see'
    : 'you may take a stage that is waiting in a team queue, or you can see one of its child jobs'
  if (me.isOwner) return 'you are the Owner of this account'
  return 'your seat gives you a view of the units this job passes through'
}

// ── Header words ────────────────────────────────────────────────────────────

const shortDate = (iso: string) => new Date(iso).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })

/** "12 Dec 2026" for a date ("2026-12-12") or an instant. */
export function dateText(v: string | null | undefined): string {
  if (!v) return ''
  const d = /^\d{4}-\d{2}-\d{2}$/.test(v) ? new Date(`${v}T12:00:00`) : new Date(v)
  return Number.isNaN(d.getTime()) ? v : shortDate(d.toISOString())
}

export function whenText(iso: string | null | undefined): string {
  if (!iso) return ''
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString(undefined, { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })
}

export function closedText(v: JobView): string | null {
  if (v.status === 'open') return null
  if (v.status === 'done') return 'Done. Everything has been handed back to the poster.'
  const reason = CLOSE_REASONS.find(r => r.value === v.closedReason)?.label ?? 'No reason given'
  return `Cancelled. Reason: ${reason}${v.closedNote ? `: ${v.closedNote}` : ''}.`
}

export const eventText = (e: JobEvent): string => {
  const p = e.payload ?? {}
  const stage = typeof p.stage === 'string' ? p.stage : ''
  switch (e.kind) {
    case 'posted': return `Posted on ${String(p.blueprint ?? 'the blueprint')}`
    case 'entered': return `${stage} opened${p.attempt && Number(p.attempt) > 1 ? `, attempt ${p.attempt}` : ''}${p.explanation ? `. ${String(p.explanation)}` : ''}`
    case 'claimed': return `Claimed ${stage}`
    case 'released': return `Released ${stage} to the queue`
    case 'started': return `Started ${stage}`
    case 'draft_saved': return `Saved a draft of ${stage}`
    case 'handed_back': return `Handed back ${stage}`
    case 'gate_decided': return `${stage}: ${String(p.decision ?? '')}${p.comment ? `. ${String(p.comment)}` : ''}`
    case 'sent_back': return `Sent back from ${String(p.from ?? stage)} to ${String(p.to ?? '')}. Reason: ${String(p.reason ?? '')}`
    case 'help_asked': return `Asked for help on ${stage}`
    case 'reassigned': return `${stage} moved from ${String(p.from ?? 'nobody')} to ${String(p.to ?? '')}`
    case 'priority_changed': return `Priority changed from ${priorityLabel(String(p.from))} to ${priorityLabel(String(p.to))}`
    case 'wanted_by_changed': return `Wanted by changed to ${dateText(String(p.to))}`
    case 'participant_added': return 'Added a participant'
    case 'participant_removed': return 'Removed a participant'
    case 'file_added': return 'Added a file'
    case 'resent': return 'Amended the form and sent it on again'
    case 'cancelled': return `Cancelled${p.reason ? `. Reason: ${String(p.reason)}` : ''}`
    case 'job_done': return 'Handed back to the poster'
    case 'path_chosen': return `${String(p.step ?? 'A choice')} chose a path`
    case 'notified': return `${String(p.step ?? 'A notice')} told ${String(p.people ?? 0)} people`
    case 'workflow_started': return `Started the workflow ${String(p.workflow ?? 'one of theirs')}`
    case 'viewed': return 'Opened the job'
    default: return e.kind.replace(/_/g, ' ')
  }
}

// ── Jobs list: where work waits ─────────────────────────────────────────────

export interface WaitRow {
  stage: string
  blueprint: string
  /** Open jobs with a stage open here. */
  waiting: number
  /** Of those, stages in a team queue nobody has claimed. */
  inQueue: number
  /** Of those, jobs that have been sent back at least once. */
  sentBack: number
}

/**
 * "Where work waits", from the open stages the jobs list already carries ("Review · Rohit Bansal",
 * "Review · queue"). Median time and past-due counts need the clocks, which are not built yet.
 */
export function whereWorkWaits(jobs: JobSummary[]): WaitRow[] {
  const rows = new Map<string, WaitRow>()
  for (const j of jobs) {
    if (j.status !== 'open') continue
    for (const station of j.stations) {
      const cut = station.lastIndexOf(' · ')
      const stage = cut < 0 ? station : station.slice(0, cut)
      const who = cut < 0 ? '' : station.slice(cut + 3)
      const blueprint = j.blueprintName ?? 'Blueprint'
      const key = `${blueprint}\u0000${stage}`
      const row = rows.get(key) ?? { stage, blueprint, waiting: 0, inQueue: 0, sentBack: 0 }
      row.waiting++
      if (who === 'queue') row.inQueue++
      if (j.reworkCount > 0) row.sentBack++
      rows.set(key, row)
    }
  }
  return [...rows.values()].sort((a, b) => b.waiting - a.waiting || a.blueprint.localeCompare(b.blueprint) || a.stage.localeCompare(b.stage))
}

export function stationParts(station: string): { stage: string; who: string } {
  const cut = station.lastIndexOf(' · ')
  return cut < 0 ? { stage: station, who: '' } : { stage: station.slice(0, cut), who: station.slice(cut + 3) }
}

/** How long a stage took, in plain words: "40 min", "3 h 5 min", "2 days". Nothing for a stage still open. */
export function takenText(s: StageView): string | null {
  if (!s.doneAt) return null
  const ms = Date.parse(s.doneAt) - Date.parse(s.startedAt ?? s.enteredAt)
  if (!Number.isFinite(ms) || ms < 60_000) return ms >= 0 ? 'under a minute' : null
  const min = Math.round(ms / 60_000)
  if (min < 60) return `${min} min`
  const h = Math.floor(min / 60)
  if (h < 24) return min % 60 ? `${h} h ${min % 60} min` : `${h} h`
  const d = Math.round(h / 24)
  return `${d} day${d === 1 ? '' : 's'}`
}

/** Why a job went back to Start, for the poster who must amend it. */
export function sentBackToStart(events: JobEvent[]): { by: string; reason: string } | null {
  const hit = [...events].reverse().find(e => e.kind === 'sent_back' && e.payload?.to === 'Start')
  return hit ? { by: hit.actorName, reason: String(hit.payload?.reason ?? '') } : null
}
