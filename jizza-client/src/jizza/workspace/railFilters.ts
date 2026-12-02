import type { ConversationStage, ConversationSummary } from '@/types'

/**
 * What the conversation list shows and how, as the filter menu beside "Recents" sets it. Every
 * choice is applied here, on the rows the server returned, except two the server has to know:
 * {@link RailFilters.status} picks active or archived rows, and a {@link RailFilters.ledBy} other
 * than Jizza asks for threads as well as main chats.
 */
export type RailStatus = 'active' | 'archived' | 'all'
export type RailState = 'any' | ConversationStage
export type RailActivity = 'all' | 'today' | '7d' | '30d' | '90d'
/** 'jizza': main chats, as the list always showed; 'anyone': threads too; else an agent key. */
export type RailLedBy = 'jizza' | 'anyone' | (string & {})
export type RailScheduled = 'shown' | 'grouped' | 'hidden'
export type RailGroupBy = 'none' | 'date' | 'state' | 'lead'
export type RailSortBy = 'activity' | 'created' | 'title'

export interface RailFilters {
  status: RailStatus
  state: RailState
  activity: RailActivity
  ledBy: RailLedBy
  scheduled: RailScheduled
  groupBy: RailGroupBy
  sortBy: RailSortBy
}

export const DEFAULT_FILTERS: RailFilters = {
  status: 'active', state: 'any', activity: 'all', ledBy: 'jizza', scheduled: 'shown', groupBy: 'date', sortBy: 'activity',
}

export const STATUS_OPTIONS: { value: RailStatus; label: string }[] = [
  { value: 'active', label: 'Active' },
  { value: 'archived', label: 'Archived' },
  { value: 'all', label: 'All' },
]

export const STATE_OPTIONS: { value: RailState; label: string }[] = [
  { value: 'any', label: 'All' },
  { value: 'working', label: 'In process' },
  { value: 'waiting', label: 'Waiting on you' },
  { value: 'idle', label: 'Idle' },
  { value: 'resolved', label: 'Resolved' },
]

export const ACTIVITY_OPTIONS: { value: RailActivity; label: string }[] = [
  { value: 'all', label: 'All' },
  { value: 'today', label: 'Today' },
  { value: '7d', label: 'Last 7 days' },
  { value: '30d', label: 'Last 30 days' },
  { value: '90d', label: 'Last 90 days' },
]

export const SCHEDULED_OPTIONS: { value: RailScheduled; label: string }[] = [
  { value: 'shown', label: 'Shown' },
  { value: 'grouped', label: 'Grouped' },
  { value: 'hidden', label: 'Hidden' },
]

export const GROUP_OPTIONS: { value: RailGroupBy; label: string }[] = [
  { value: 'none', label: 'None' },
  { value: 'date', label: 'Date' },
  { value: 'state', label: 'State' },
  { value: 'lead', label: 'Led by' },
]

export const SORT_OPTIONS: { value: RailSortBy; label: string }[] = [
  { value: 'activity', label: 'Last activity' },
  { value: 'created', label: 'Date created' },
  { value: 'title', label: 'Title' },
]

const DAY = 86_400_000

export function stageOf(c: ConversationSummary): ConversationStage {
  return c.stage ?? (c.archived ? 'resolved' : 'idle')
}

export function labelOf(c: ConversationSummary): string {
  return c.title || c.preview || 'Untitled conversation'
}

function movedAt(c: ConversationSummary): number {
  return new Date(c.lastMessageAt ?? c.createdAt).getTime()
}

function startOfToday(now: Date) {
  return new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime()
}

/** When a conversation last moved, in the coarse buckets a list of chats is usually grouped by. */
export function dateBucket(iso: string | undefined, now = new Date()): string {
  if (!iso) return 'Older'
  const then = new Date(iso).getTime()
  const today = startOfToday(now)
  if (then >= today) return 'Today'
  if (then >= today - DAY) return 'Yesterday'
  if (then >= today - 7 * DAY) return 'Previous 7 days'
  if (then >= today - 30 * DAY) return 'Previous 30 days'
  return 'Older'
}

function activityFloor(activity: RailActivity, now: Date): number {
  const today = startOfToday(now)
  switch (activity) {
    case 'today': return today
    case '7d': return today - 7 * DAY
    case '30d': return today - 30 * DAY
    case '90d': return today - 90 * DAY
    default: return -Infinity
  }
}

/** The rows that pass every filter, sorted. A search keeps the threads it found, as it always did. */
export function applyFilters(rows: ConversationSummary[], f: RailFilters, searching: boolean, now = new Date()) {
  const floor = activityFloor(f.activity, now)
  const kept = rows.filter(c => {
    if (f.ledBy === 'jizza' && !searching && c.kind === 'thread') return false
    if (f.ledBy !== 'jizza' && f.ledBy !== 'anyone' && (c.kind !== 'thread' || c.lead?.key !== f.ledBy)) return false
    if (f.state !== 'any' && stageOf(c) !== f.state) return false
    if (movedAt(c) < floor) return false
    if (f.scheduled === 'hidden' && c.scheduled) return false
    return true
  })
  const sorted = [...kept]
  if (f.sortBy === 'title') sorted.sort((a, b) => labelOf(a).localeCompare(labelOf(b), undefined, { sensitivity: 'base' }))
  else if (f.sortBy === 'created') sorted.sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime())
  else sorted.sort((a, b) => movedAt(b) - movedAt(a))
  return sorted
}

const STATE_ORDER: ConversationStage[] = ['waiting', 'working', 'idle', 'resolved']
const DATE_ORDER = ['Today', 'Yesterday', 'Previous 7 days', 'Previous 30 days', 'Older']

export interface RailGroup { key: string; label: string; rows: ConversationSummary[] }

/**
 * The list's sections: pinned first, then scheduled ones when they are grouped, then the rest by
 * the chosen grouping. Empty sections are left out. With no grouping the rest has no heading.
 */
export function groupRows(rows: ConversationSummary[], f: RailFilters, now = new Date()): RailGroup[] {
  const out: RailGroup[] = []
  const pinned = rows.filter(c => c.pinned)
  if (pinned.length) out.push({ key: 'pinned', label: 'Pinned', rows: pinned })
  let rest = rows.filter(c => !c.pinned)
  if (f.scheduled === 'grouped') {
    const scheduled = rest.filter(c => c.scheduled)
    if (scheduled.length) out.push({ key: 'scheduled', label: 'Scheduled', rows: scheduled })
    rest = rest.filter(c => !c.scheduled)
  }
  if (rest.length === 0) return out

  const bucketed = new Map<string, ConversationSummary[]>()
  const add = (k: string, c: ConversationSummary) => bucketed.set(k, [...(bucketed.get(k) ?? []), c])
  let order: string[] = []
  let label = (k: string) => k
  switch (f.groupBy) {
    case 'none':
      out.push({ key: 'all', label: '', rows: rest })
      return out
    case 'date':
      // Grouping by date follows the sort's own date, so "Date created" groups by creation.
      for (const c of rest) add(dateBucket(f.sortBy === 'created' ? c.createdAt : c.lastMessageAt ?? c.createdAt, now), c)
      order = DATE_ORDER
      break
    case 'state':
      for (const c of rest) add(stageOf(c), c)
      order = STATE_ORDER
      label = k => STATE_OPTIONS.find(o => o.value === k)?.label ?? k
      break
    case 'lead':
      for (const c of rest) add(c.kind === 'thread' ? c.lead?.name ?? 'Jizza' : 'Jizza', c)
      order = ['Jizza', ...[...bucketed.keys()].filter(k => k !== 'Jizza').sort()]
      break
  }
  for (const k of order) {
    const g = bucketed.get(k)
    if (g?.length) out.push({ key: `${f.groupBy}:${k}`, label: label(k), rows: g })
  }
  return out
}

/** How many choices differ from the defaults; the filter button shows a dot when any do. */
export function changedCount(f: RailFilters) {
  return (Object.keys(DEFAULT_FILTERS) as (keyof RailFilters)[]).filter(k => f[k] !== DEFAULT_FILTERS[k]).length
}

// ── Sections ─────────────────────────────────────────────────────────────────
/** A saved view of the list: a name and its filters. "Recents" is always there and can't be removed. */
export interface RailSection { id: string; name: string; filters: RailFilters }
export interface RailSections { activeId: string; sections: RailSection[] }

export const RECENTS_ID = 'recents'
const STORAGE_KEY = 'jizza.conversationRail.v1'

export function defaultSections(): RailSections {
  return { activeId: RECENTS_ID, sections: [{ id: RECENTS_ID, name: 'Recents', filters: DEFAULT_FILTERS }] }
}

export function loadSections(): RailSections {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return defaultSections()
    const parsed = JSON.parse(raw) as RailSections
    const sections = (parsed.sections ?? [])
      .filter(s => s && typeof s.id === 'string' && typeof s.name === 'string')
      .map(s => ({ ...s, filters: { ...DEFAULT_FILTERS, ...s.filters } }))
    if (!sections.some(s => s.id === RECENTS_ID)) sections.unshift(defaultSections().sections[0])
    const activeId = sections.some(s => s.id === parsed.activeId) ? parsed.activeId : RECENTS_ID
    return { activeId, sections }
  } catch {
    return defaultSections()
  }
}

export function saveSections(s: RailSections) {
  try { localStorage.setItem(STORAGE_KEY, JSON.stringify(s)) } catch { /* private mode: the list still works */ }
}
