import type { BpGraph } from '@/organization/blueprintTypes'
import type { DotClock, PanelDot, PanelLine, PanelStation } from '@/organization/panelTypes'

/** The map's measures, in SVG units. A line is drawn left to right; stations that run side by side stand one above the other. */
export const METRO = { X0: 200, DX: 125, LANE_H: 118, TOP: 14, STATION_Y: 76, DOT_STEP: 24, DOTS_PER_ROW: 4, MAX_DOTS: 8, TRACK_END: 36, MIN_WIDTH: 820 } as const

export interface PlacedDot extends PanelDot { cx: number; cy: number }

export interface PlacedStation extends PanelStation {
  column: number
  lane: number
  x: number
  y: number
  /** The label split into short lines under the station. */
  text: string[]
  dots: PlacedDot[]
  /** How many dots are not drawn, past the most a station shows; the list below the map names them all. */
  hidden: number
  count: number
}

export interface PlacedLine {
  blueprintId: string
  name: string
  version: number | null
  /** Where the line's name and its first lane sit. */
  y: number
  top: number
  height: number
  stations: PlacedStation[]
  /** One path for each wire between stations: along, then a step up or down for a station in another lane. */
  links: { from: string; to: string; d: string }[]
  /** The line's own track along its first lane; null when it has no stations. */
  track: string | null
  jobs: number
}

export interface Placed { lines: PlacedLine[]; width: number; height: number }

/** How a station's name is broken into lines of at most `max` letters; a long word is cut with an ellipsis at three lines. */
export function wrapLabel(label: string, max = 14, lines = 3): string[] {
  const words = label.trim().split(/\s+/).filter(Boolean)
  const out: string[] = []
  let current = ''
  for (const w of words) {
    if (current && (current + ' ' + w).length > max) { out.push(current); current = w } else current = current ? `${current} ${w}` : w
  }
  if (current) out.push(current)
  const cut = out.map(l => (l.length > max + 4 ? `${l.slice(0, max + 3)}…` : l))
  return cut.length > lines ? [...cut.slice(0, lines - 1), `${cut[lines - 1]}…`] : cut
}

/**
 * Which column each station stands in: the longest run of stations before it. A wire that goes back to an earlier station
 * (a loop) is not counted, so a route that loops still lays out; a station nothing leads to starts in column 0.
 */
export function columnsOf(stations: Pick<PanelStation, 'id' | 'next'>[]): Map<string, number> {
  const ids = new Set(stations.map(s => s.id))
  const next = new Map(stations.map(s => [s.id, s.next.filter(n => ids.has(n) && n !== s.id)] as const))
  const incoming = new Map<string, number>(stations.map(s => [s.id, 0]))
  for (const to of next.values()) for (const n of to) incoming.set(n, (incoming.get(n) ?? 0) + 1)

  // Depth-first from the stations nothing leads to (or the first one), dropping the wires that close a loop.
  const forward = new Map<string, string[]>(stations.map(s => [s.id, []]))
  const state = new Map<string, 1 | 2>()
  const visit = (id: string) => {
    state.set(id, 1)
    for (const n of next.get(id) ?? []) {
      if (state.get(n) === 1) continue
      forward.get(id)!.push(n)
      if (!state.has(n)) visit(n)
    }
    state.set(id, 2)
  }
  const roots = stations.filter(s => incoming.get(s.id) === 0).map(s => s.id)
  for (const id of roots.length > 0 ? roots : stations.slice(0, 1).map(s => s.id)) if (!state.has(id)) visit(id)
  for (const s of stations) if (!state.has(s.id)) visit(s.id)

  const depth = new Map<string, number>(stations.map(s => [s.id, 0]))
  const left = new Map<string, number>(stations.map(s => [s.id, 0]))
  for (const to of forward.values()) for (const n of to) left.set(n, (left.get(n) ?? 0) + 1)
  const queue = stations.filter(s => left.get(s.id) === 0).map(s => s.id)
  while (queue.length > 0) {
    const id = queue.shift()!
    for (const n of forward.get(id) ?? []) {
      depth.set(n, Math.max(depth.get(n) ?? 0, (depth.get(id) ?? 0) + 1))
      left.set(n, (left.get(n) ?? 1) - 1)
      if (left.get(n) === 0) queue.push(n)
    }
  }
  return depth
}

/** Dots at a station, in rows above it: four to a row, at most eight in all. */
function placeDots(dots: PanelDot[], x: number, y: number): { shown: PlacedDot[]; hidden: number } {
  const shown = dots.slice(0, METRO.MAX_DOTS).map((d, i) => {
    const row = Math.floor(i / METRO.DOTS_PER_ROW)
    const inRow = Math.min(METRO.DOTS_PER_ROW, dots.length - row * METRO.DOTS_PER_ROW, METRO.MAX_DOTS - row * METRO.DOTS_PER_ROW)
    const col = i % METRO.DOTS_PER_ROW
    return { ...d, cx: x + (col - (inRow - 1) / 2) * METRO.DOT_STEP, cy: y - 26 - row * METRO.DOT_STEP }
  })
  return { shown, hidden: Math.max(0, dots.length - METRO.MAX_DOTS) }
}

/** Places one blueprint's line starting at `top`. */
export function layoutLine(line: PanelLine, top: number): PlacedLine {
  const cols = columnsOf(line.stations)
  const lanes = new Map<number, number>()
  const byStation = new Map<string, PanelDot[]>()
  for (const d of line.jobs) byStation.set(d.stationId, [...(byStation.get(d.stationId) ?? []), d])
  const placed: PlacedStation[] = line.stations.map(s => {
    const column = cols.get(s.id) ?? 0
    const lane = lanes.get(column) ?? 0
    lanes.set(column, lane + 1)
    const x = METRO.X0 + column * METRO.DX
    const y = top + lane * METRO.LANE_H + METRO.STATION_Y
    const dots = byStation.get(s.id) ?? []
    const { shown, hidden } = placeDots(dots, x, y)
    return { ...s, column, lane, x, y, text: wrapLabel(s.label), dots: shown, hidden, count: dots.length }
  })
  const laneCount = Math.max(1, ...lanes.values())
  const at = new Map(placed.map(s => [s.id, s]))
  const links: PlacedLine['links'] = []
  for (const s of placed) {
    for (const n of s.next) {
      const to = at.get(n)
      if (!to || to.column <= s.column) continue
      const mid = s.x + (to.x - s.x) / 2
      links.push({ from: s.id, to: n, d: s.y === to.y ? `M${s.x} ${s.y}H${to.x}` : `M${s.x} ${s.y}H${mid}V${to.y}H${to.x}` })
    }
  }
  // The line itself: a track along the first lane from just before the first station to just past the last, so a line
  // with one station still shows as a line.
  const xs = placed.filter(s => s.lane === 0).map(s => s.x)
  const y = top + METRO.STATION_Y
  const track = xs.length === 0 ? null : `M${Math.min(...xs) - METRO.TRACK_END} ${y}H${Math.max(...xs) + METRO.TRACK_END}`
  return {
    blueprintId: line.blueprintId, name: line.name, version: line.version, y, top, height: laneCount * METRO.LANE_H + 8,
    stations: placed, links, track, jobs: line.jobs.length,
  }
}

/** Every line, one under the other. */
export function layoutMap(lines: PanelLine[]): Placed {
  let top = METRO.TOP
  const out: PlacedLine[] = []
  let columns = 1
  for (const line of lines) {
    const placed = layoutLine(line, top)
    out.push(placed)
    top += placed.height + 14
    for (const s of placed.stations) columns = Math.max(columns, s.column + 1)
  }
  // At least MIN_WIDTH wide, so a short map starts at the left edge instead of being stretched or centred.
  return { lines: out, width: Math.max(METRO.MIN_WIDTH, METRO.X0 + columns * METRO.DX), height: top + 8 }
}

// ── What a dot says ─────────────────────────────────────────────────────────

export const CLOCK_WORDS: Record<DotClock, string> = { on_track: 'On track', due_soon: 'Due soon', past_due: 'Past due', none: 'No clock' }
export const CLOCK_GLYPH: Record<DotClock, string> = { on_track: '✓', due_soon: '!', past_due: '×', none: '–' }
export const SENT_BACK_GLYPH = '↺'

/** Icon and words together, for the legend and the readout: never colour alone. */
export function dotWords(d: Pick<PanelDot, 'clock' | 'sentBack' | 'attempt'>): string {
  return d.sentBack ? `${CLOCK_WORDS[d.clock]}, sent back (attempt ${d.attempt})` : CLOCK_WORDS[d.clock]
}

/** What a screen reader hears for a dot, and what the readout shows. */
export function dotLabel(d: PanelDot, now = Date.now()): string {
  const holder = d.queued ? 'waiting in the shared queue' : d.holder ? `held by ${d.holder}${d.actingFor ? ' (acting for someone)' : ''}` : 'nobody assigned yet'
  const left = timeLeft(d.dueAt, now)
  return `${d.number}, ${d.confidential ? 'confidential job' : d.title}, ${dotWords(d)}, ${holder}${left ? `, ${left}` : ''}`
}

/** "2 h left", "due in 3 days", "was due 1 day ago"; nothing without a due time. */
export function timeLeft(dueAt: string | null, now = Date.now()): string | null {
  if (!dueAt) return null
  const ms = Date.parse(dueAt) - now
  if (!Number.isFinite(ms)) return null
  const abs = Math.abs(ms)
  const text = abs < 3_600_000 ? `${Math.max(1, Math.round(abs / 60_000))} min`
    : abs < 48 * 3_600_000 ? `${Math.round(abs / 3_600_000)} h`
      : `${Math.round(abs / 86_400_000)} days`
  return ms >= 0 ? `${text} left` : `was due ${text} ago`
}

/** The stations of a line with their jobs, for the list that replaces the map on a phone and for people who prefer a list. */
export function stationRows(line: PanelLine): { station: PanelStation; dots: PanelDot[] }[] {
  return line.stations.map(station => ({ station, dots: line.jobs.filter(d => d.stationId === station.id) }))
}

/** Counts for the legend and the page: how many dots are in each state, and how many were sent back. */
export function tally(lines: PanelLine[]): Record<DotClock, number> & { sentBack: number; total: number } {
  const t = { on_track: 0, due_soon: 0, past_due: 0, none: 0, sentBack: 0, total: 0 }
  for (const l of lines) for (const d of l.jobs) { t[d.clock]++; t.total++; if (d.sentBack) t.sentBack++ }
  return t
}

// ── From a drawn graph, for the designer ────────────────────────────────────

/**
 * The stations of a drawn route, as the server reports them for a published one: stages and gates in route order, and
 * the stations each leads to once Side by side, Wait for all, Choose path and Notify steps are passed through.
 */
export function stationsOfGraph(graph: BpGraph): PanelStation[] {
  const byId = new Map(graph.nodes.map(n => [n.id, n]))
  const human = (id: string) => { const k = byId.get(id)?.kind; return k === 'stage' || k === 'gate' }
  const order: string[] = []
  const seen = new Set<string>()
  const start = graph.nodes.find(n => n.kind === 'start')
  const queue = start ? [start.id] : []
  while (queue.length > 0) {
    const id = queue.shift()!
    if (seen.has(id)) continue
    seen.add(id)
    order.push(id)
    for (const e of graph.edges) if (e.from === id) queue.push(e.to)
  }
  for (const n of graph.nodes) if (!seen.has(n.id)) order.push(n.id)

  const nextOf = (from: string): string[] => {
    const out: string[] = []
    const visited = new Set<string>()
    const q = graph.edges.filter(e => e.from === from).map(e => e.to)
    while (q.length > 0) {
      const id = q.shift()!
      if (visited.has(id) || !byId.has(id)) continue
      visited.add(id)
      if (human(id)) { if (id !== from && !out.includes(id)) out.push(id); continue }
      for (const e of graph.edges) if (e.from === id) q.push(e.to)
    }
    return out
  }
  return order.filter(human).map(id => {
    const n = byId.get(id)!
    return { id, label: n.label || id, kind: n.kind, next: nextOf(id), older: false }
  })
}

/** The station ids a dry run visits, in order and without repeating one twice in a row; for a token that moves along the line. */
export function trailOfSteps(steps: { nodeId: string; kind: string }[]): string[] {
  const out: string[] = []
  for (const s of steps) if ((s.kind === 'stage' || s.kind === 'gate') && out[out.length - 1] !== s.nodeId) out.push(s.nodeId)
  return out
}
