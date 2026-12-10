import type { OrgLevel, OrgMember, OrgPosition, OrgSeat, OrgTree, OrgUnit, UnitKind } from '@/organization/types'

/** What a seat looks like on the chart. Words and an icon carry it, never colour alone (spec 7.12). */
export type SeatState =
  /** Someone holds it. */
  | 'filled'
  /** Empty, with a planned holder whose invitation is waiting. */
  | 'invited'
  /** Empty, with a planned holder whose invitation ran out. */
  | 'expired'
  /** Empty, with a planned holder and no invitation waiting (or no account yet). */
  | 'planned'
  /** Empty and nobody planned. */
  | 'vacant'

export function seatState(seat: OrgSeat): SeatState {
  if (seat.holderUserId) return 'filled'
  const planned = !!(seat.plannedHolderName || seat.plannedHolderEmail)
  if (!planned) return 'vacant'
  if (seat.invited) return 'invited'
  if (seat.invitationExpired) return 'expired'
  return 'planned'
}

/** The words under a seat's state: "Open role, nobody yet", "for Kavya, invitation sent". */
export function seatStateLine(seat: OrgSeat): string {
  const who = seat.plannedHolderName ?? seat.plannedHolderEmail ?? ''
  switch (seatState(seat)) {
    case 'filled': return ''
    case 'invited': return `for ${who}, invitation sent`
    case 'expired': return `for ${who}, invitation expired`
    case 'planned': return seat.plannedHolderEmail ? `for ${who}, no invitation waiting` : `for ${who}, no account`
    default: return 'Open role, nobody yet'
  }
}

export interface SeatEntry {
  seat: OrgSeat
  state: SeatState
  position: OrgPosition | null
  level: OrgLevel | null
  /** The name shown for the holder: the organization's display name, else the email. */
  holderLabel: string | null
}

export interface UnitNode {
  unit: OrgUnit
  seats: SeatEntry[]
  children: UnitNode[]
  depth: number
  /** The unit's head seat, when it has one among its own seats. */
  head: SeatEntry | null
  /** Seats in this unit and every unit below it. */
  seatsBelow: number
}

export interface Chart {
  roots: UnitNode[]
  units: number
  seats: number
  /** Every active seat by id, for pickers. */
  entries: Map<string, SeatEntry>
}

const byOrder = (a: OrgUnit, b: OrgUnit) => a.sort - b.sort || a.name.localeCompare(b.name)

/** Builds the nested tree of units with their seats. Heads are shown first among a unit's seats. */
export function buildChart(tree: OrgTree): Chart {
  const positions = new Map(tree.positions.map(p => [p.id, p]))
  const levels = new Map(tree.levels.map(l => [l.id, l]))
  const entries = new Map<string, SeatEntry>()
  const seatsOf = new Map<string, SeatEntry[]>()
  for (const seat of tree.seats) {
    const position = positions.get(seat.positionId) ?? null
    const entry: SeatEntry = {
      seat, state: seatState(seat), position,
      level: position ? levels.get(position.levelId) ?? null : null,
      holderLabel: seat.holderUserId ? seat.holderName ?? seat.holderEmail : null,
    }
    entries.set(seat.id, entry)
    const list = seatsOf.get(seat.unitId) ?? []
    list.push(entry)
    seatsOf.set(seat.unitId, list)
  }

  const known = new Set(tree.units.map(u => u.id))
  const kids = new Map<string | null, OrgUnit[]>()
  for (const unit of tree.units) {
    // A unit whose parent is not in the list is drawn at the top rather than lost.
    const key = unit.parentId && known.has(unit.parentId) ? unit.parentId : null
    kids.set(key, [...(kids.get(key) ?? []), unit])
  }

  const build = (unit: OrgUnit, depth: number): UnitNode => {
    const seats = [...(seatsOf.get(unit.id) ?? [])].sort((a, b) =>
      Number(b.seat.id === unit.headSeatId) - Number(a.seat.id === unit.headSeatId) || a.seat.sort - b.seat.sort)
    const children = (kids.get(unit.id) ?? []).sort(byOrder).map(c => build(c, depth + 1))
    return {
      unit, seats, children, depth,
      head: seats.find(s => s.seat.id === unit.headSeatId) ?? null,
      seatsBelow: seats.length + children.reduce((n, c) => n + c.seatsBelow, 0),
    }
  }
  const roots = (kids.get(null) ?? []).sort(byOrder).map(u => build(u, 0))
  return { roots, units: tree.units.length, seats: tree.seats.length, entries }
}

/** Every node in the chart, parents first. */
export function flatten(nodes: UnitNode[]): UnitNode[] {
  return nodes.flatMap(n => [n, ...flatten(n.children)])
}

/** The ids of a unit and every unit below it: where it can never be moved to. */
export function descendantIds(node: UnitNode): Set<string> {
  return new Set(flatten([node]).map(n => n.unit.id))
}

/** Units a unit may be moved under: not itself, not anything below it, and not where it already is. */
export function moveTargets(chart: Chart, node: UnitNode): UnitNode[] {
  const blocked = descendantIds(node)
  return flatten(chart.roots).filter(n => !blocked.has(n.unit.id) && n.unit.id !== node.unit.parentId)
}

const KIND_LABELS: Record<UnitKind, string> = {
  COMPANY: 'Company', HOUSEHOLD: 'Household', DIVISION: 'Division', DEPARTMENT: 'Department',
  TEAM: 'Team', SQUAD: 'Squad', FUNCTION: 'Function', GUILD: 'Guild',
}

export const kindLabel = (kind: UnitKind) => KIND_LABELS[kind] ?? kind

/** Kinds a person can choose for a new unit; the root kinds are made when Blueprints is turned on. */
export const CHOOSABLE_KINDS: UnitKind[] = ['DIVISION', 'DEPARTMENT', 'TEAM', 'SQUAD', 'FUNCTION', 'GUILD']

export const levelLabel = (level: OrgLevel | null) => (level ? `L${level.rank} ${level.name}` : '')

export function initials(label: string): string {
  const parts = label.replace(/@.*$/, '').split(/[\s._-]+/).filter(Boolean)
  return ((parts[0]?.[0] ?? '?') + (parts.length > 1 ? parts[parts.length - 1][0] : '')).toUpperCase()
}

/** Directory rows. `kind` says what the row is: a seat someone holds, a vacant seat, or a member with no seat. */
export interface DirectoryRow {
  key: string
  kind: 'seat' | 'vacant' | 'no-seat'
  name: string
  email: string
  seatTitle: string
  unitName: string
  positionName: string
  levelLabel: string
  /** Seats the person holds. */
  load: number
  state: SeatState | null
  seatId: string | null
}

/**
 * The directory: one row for each seat a person holds, one for each empty seat, and one for each
 * member with no seat yet. Sorted by name; empty seats and unseated members follow.
 */
export function directoryRows(chart: Chart, members: OrgMember[]): DirectoryRow[] {
  const nodes = flatten(chart.roots)
  const unitOf = new Map<string, string>()
  nodes.forEach(n => n.seats.forEach(s => unitOf.set(s.seat.id, n.unit.name)))
  const memberById = new Map(members.map(m => [m.userId, m]))
  const held = new Map<string, number>()
  chart.entries.forEach(e => e.seat.holderUserId && held.set(e.seat.holderUserId, (held.get(e.seat.holderUserId) ?? 0) + 1))

  const people: DirectoryRow[] = []
  const empty: DirectoryRow[] = []
  chart.entries.forEach(e => {
    const base = {
      seatTitle: e.seat.title, unitName: unitOf.get(e.seat.id) ?? '', positionName: e.position?.name ?? '',
      levelLabel: levelLabel(e.level), state: e.state, seatId: e.seat.id,
    }
    if (e.seat.holderUserId) {
      const m = memberById.get(e.seat.holderUserId)
      people.push({
        ...base, key: `seat-${e.seat.id}`, kind: 'seat', name: e.holderLabel ?? m?.email ?? '',
        email: e.seat.holderEmail ?? m?.email ?? '', load: held.get(e.seat.holderUserId) ?? 1,
      })
    } else {
      empty.push({
        ...base, key: `seat-${e.seat.id}`, kind: 'vacant', name: seatStateLine(e.seat),
        email: e.seat.plannedHolderEmail ?? '', load: 0,
      })
    }
  })
  const unseated: DirectoryRow[] = members.filter(m => !held.has(m.userId)).map(m => ({
    key: `member-${m.userId}`, kind: 'no-seat', name: m.displayName ?? m.email, email: m.email, seatTitle: '',
    unitName: '', positionName: '', levelLabel: '', load: 0, state: null, seatId: null,
  }))
  const byName = (a: DirectoryRow, b: DirectoryRow) => a.name.localeCompare(b.name) || a.seatTitle.localeCompare(b.seatTitle)
  return [...people.sort(byName), ...unseated.sort(byName), ...empty.sort(byName)]
}

/** Rows matching every word of the search, in the name, email, seat, unit or position. */
export function searchRows(rows: DirectoryRow[], query: string): DirectoryRow[] {
  const words = query.toLowerCase().split(/\s+/).filter(Boolean)
  if (words.length === 0) return rows
  return rows.filter(r => {
    const hay = `${r.name} ${r.email} ${r.seatTitle} ${r.unitName} ${r.positionName}`.toLowerCase()
    return words.every(w => hay.includes(w))
  })
}

export const PAGE_SIZE = 25

export interface Page<T> { rows: T[]; page: number; pages: number; from: number; to: number; total: number }

/** One page of rows; the page number is kept within range. */
export function paginate<T>(rows: T[], page: number, size = PAGE_SIZE): Page<T> {
  const pages = Math.max(1, Math.ceil(rows.length / size))
  const at = Math.min(Math.max(1, page), pages)
  const start = (at - 1) * size
  const slice = rows.slice(start, start + size)
  return { rows: slice, page: at, pages, from: slice.length ? start + 1 : 0, to: start + slice.length, total: rows.length }
}
