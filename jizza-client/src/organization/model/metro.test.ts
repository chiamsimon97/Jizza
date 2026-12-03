import { describe, expect, it } from 'vitest'
import type { BpGraph } from '@/organization/blueprintTypes'
import type { PanelDot, PanelLine, PanelStation } from '@/organization/panelTypes'
import {
  columnsOf, dotLabel, dotWords, layoutLine, layoutMap, METRO, stationRows, stationsOfGraph, tally, timeLeft, trailOfSteps, wrapLabel,
} from './metro'

const st = (id: string, next: string[] = [], label = id.toUpperCase()): PanelStation => ({ id, label, kind: 'stage', next, older: false })
const dot = (stationId: string, extra: Partial<PanelDot> = {}): PanelDot => ({
  jobId: `j-${stationId}-${Math.random()}`, number: 'JOB-1', title: 'UPI autopay', priority: 'normal', confidential: false, runId: 'r', stationId,
  status: 'waiting', holder: 'Priya Nair', queued: false, actingFor: false, sentBack: false, attempt: 1, enteredAt: '2026-12-01T00:00:00Z', dueAt: null,
  clock: 'on_track', ...extra,
})
const line = (stations: PanelStation[], jobs: PanelDot[] = []): PanelLine => ({ blueprintId: 'bp', name: 'Feature idea', kind: 'company', version: 4, stations, jobs })

describe('columnsOf', () => {
  it('puts a station after the longest run before it, and side-by-side stations in one column', () => {
    const cols = columnsOf([st('pm', ['ba', 'ui']), st('ba', ['eng']), st('ui', ['eng']), st('eng')])
    expect([...cols.entries()]).toEqual([['pm', 0], ['ba', 1], ['ui', 1], ['eng', 2]])
  })

  it('uses the longest path when two routes meet', () => {
    const cols = columnsOf([st('a', ['b', 'c']), st('b', ['c']), st('c')])
    expect(cols.get('c')).toBe(2)
  })

  it('lays out a route that loops, and ignores wires to unknown or the same station', () => {
    const cols = columnsOf([st('a', ['b', 'a', 'zz']), st('b', ['a'])])
    expect(cols.get('a')).toBe(0)
    expect(cols.get('b')).toBe(1)
    expect(columnsOf([st('x', ['y']), st('y', ['x'])]).size).toBe(2)
    expect(columnsOf([]).size).toBe(0)
  })

  it('starts a station nothing leads to in the first column', () => {
    expect(columnsOf([st('a'), st('b')]).get('b')).toBe(0)
  })
})

describe('layoutLine', () => {
  const l = layoutLine(line([st('pm', ['ba', 'ui']), st('ba', ['eng']), st('ui', ['eng']), st('eng')]), 10)

  it('spaces columns evenly and stacks lanes', () => {
    const at = Object.fromEntries(l.stations.map(s => [s.id, s]))
    expect(at.pm.x).toBe(METRO.X0)
    expect(at.ba.x).toBe(METRO.X0 + METRO.DX)
    expect(at.ui.x).toBe(at.ba.x)
    expect(at.ui.y - at.ba.y).toBe(METRO.LANE_H)
    expect(at.eng.x).toBe(METRO.X0 + 2 * METRO.DX)
    expect(l.height).toBe(2 * METRO.LANE_H + 8)
  })

  it('draws a straight wire in one lane and a stepped one between lanes', () => {
    const wires = Object.fromEntries(l.links.map(k => [`${k.from}>${k.to}`, k.d]))
    expect(wires['ba>eng']).toBe(`M${METRO.X0 + METRO.DX} ${10 + METRO.STATION_Y}H${METRO.X0 + 2 * METRO.DX}`)
    expect(wires['pm>ba']).toMatch(/^M[\d.]+ [\d.]+H[\d.]+$/)
    expect(wires['pm>ui']).toMatch(/^M[\d.]+ [\d.]+H[\d.]+V[\d.]+H[\d.]+$/)
    expect(l.links).toHaveLength(4)
  })

  it('draws the line itself along the first lane, past the first and last stations', () => {
    const y = 10 + METRO.STATION_Y
    expect(l.track).toBe(`M${METRO.X0 - METRO.TRACK_END} ${y}H${METRO.X0 + 2 * METRO.DX + METRO.TRACK_END}`)
  })

  it('shows a line with one station as a short line, not a bare circle', () => {
    const one = layoutLine(line([st('review')]), 0)
    expect(one.links).toHaveLength(0)
    expect(one.track).toBe(`M${METRO.X0 - METRO.TRACK_END} ${METRO.STATION_Y}H${METRO.X0 + METRO.TRACK_END}`)
    expect(layoutLine(line([]), 0).track).toBeNull()
  })

  it('does not draw a wire that goes back', () => {
    expect(layoutLine(line([st('a', ['b']), st('b', ['a'])]), 0).links).toHaveLength(1)
  })

  it('puts the dots above their station, four to a row, and counts the ones it does not draw', () => {
    const many = layoutLine(line([st('pm')], Array.from({ length: 11 }, () => dot('pm'))), 0)
    const pm = many.stations[0]
    expect(pm.count).toBe(11)
    expect(pm.dots).toHaveLength(METRO.MAX_DOTS)
    expect(pm.hidden).toBe(3)
    expect(new Set(pm.dots.map(d => d.cy)).size).toBe(2)
    expect(pm.dots.every(d => d.cy < pm.y)).toBe(true)
    const xs = pm.dots.slice(0, 4).map(d => d.cx)
    expect(xs[0]).toBeLessThan(pm.x)
    expect(xs[3]).toBeGreaterThan(pm.x)
  })

  it('centres a single dot over its station', () => {
    const one = layoutLine(line([st('pm')], [dot('pm')]), 0).stations[0]
    expect(one.dots[0].cx).toBe(one.x)
  })

  it('a dot at a station the line no longer has is not lost: the server adds an older station for it', () => {
    const l2 = layoutLine(line([{ ...st('old'), older: true }], [dot('old')]), 0)
    expect(l2.stations[0].older).toBe(true)
    expect(l2.stations[0].count).toBe(1)
  })
})

describe('layoutMap', () => {
  it('stacks the lines and is wide enough for the longest', () => {
    const m = layoutMap([line([st('a', ['b']), st('b')]), line([st('x', ['y']), st('y', ['z']), st('z')])])
    expect(m.lines).toHaveLength(2)
    expect(m.lines[1].top).toBeGreaterThan(m.lines[0].top + m.lines[0].height - 1)
    expect(m.width).toBe(Math.max(METRO.MIN_WIDTH, METRO.X0 + 3 * METRO.DX))
    const long = layoutMap([line(Array.from({ length: 6 }, (_, i) => st(`s${i}`, i < 5 ? [`s${i + 1}`] : [])))])
    expect(long.width).toBe(METRO.X0 + 6 * METRO.DX)
    expect(m.height).toBeGreaterThan(m.lines[1].top + m.lines[1].height)
  })

  it('is small but valid with no lines', () => {
    const m = layoutMap([])
    expect(m.lines).toEqual([])
    expect(m.width).toBeGreaterThan(0)
  })

  it('is never narrower than the scroll box, so a short map starts at the left instead of being centred', () => {
    expect(layoutMap([line([st('a')])]).width).toBe(METRO.MIN_WIDTH)
  })
})

describe('wrapLabel', () => {
  it('breaks on spaces and caps the lines', () => {
    expect(wrapLabel('QA sign-off')).toEqual(['QA sign-off'])
    expect(wrapLabel('Head of engineering review')).toEqual(['Head of', 'engineering', 'review'])
    expect(wrapLabel('A B C D E F G H I J K L M N O P Q R S T U V W X Y Z', 3, 2)).toHaveLength(2)
    expect(wrapLabel('Supercalifragilisticexpialidocious')[0].endsWith('…')).toBe(true)
    expect(wrapLabel('   ')).toEqual([])
  })
})

describe('what a dot says', () => {
  it('names the clock in words and adds the sent-back ring', () => {
    expect(dotWords({ clock: 'past_due', sentBack: false, attempt: 1 })).toBe('Past due')
    expect(dotWords({ clock: 'on_track', sentBack: true, attempt: 2 })).toBe('On track, sent back (attempt 2)')
  })

  it('reads out number, title, state, holder and time left; a confidential title is not spoken', () => {
    const now = Date.parse('2026-12-01T00:00:00Z')
    expect(dotLabel(dot('pm', { clock: 'due_soon', dueAt: '2026-12-01T02:00:00Z' }), now)).toBe('JOB-1, UPI autopay, Due soon, held by Priya Nair, 2 h left')
    expect(dotLabel(dot('pm', { queued: true, holder: null }), now)).toContain('waiting in the shared queue')
    expect(dotLabel(dot('pm', { holder: null }), now)).toContain('nobody assigned yet')
    expect(dotLabel(dot('pm', { confidential: true }), now)).toBe('JOB-1, confidential job, On track, held by Priya Nair')
    expect(dotLabel(dot('pm', { actingFor: true }), now)).toContain('acting for someone')
  })

  it('says how long is left or how late it is', () => {
    const now = Date.parse('2026-12-01T00:00:00Z')
    expect(timeLeft(null, now)).toBeNull()
    expect(timeLeft('nonsense', now)).toBeNull()
    expect(timeLeft('2026-12-01T00:20:00Z', now)).toBe('20 min left')
    expect(timeLeft('2026-11-30T21:00:00Z', now)).toBe('was due 3 h ago')
    expect(timeLeft('2026-12-05T00:00:00Z', now)).toBe('4 days left')
  })
})

describe('lists and counts', () => {
  const l = line([st('a', ['b']), st('b')], [dot('a'), dot('a', { clock: 'past_due', sentBack: true }), dot('b', { clock: 'none' })])

  it('gives every station its jobs, empty ones too', () => {
    const rows = stationRows(l)
    expect(rows.map(r => r.dots.length)).toEqual([2, 1])
    expect(stationRows(line([st('a')]))[0].dots).toEqual([])
  })

  it('counts dots by state', () => {
    expect(tally([l])).toEqual({ on_track: 1, due_soon: 0, past_due: 1, none: 1, sentBack: 1, total: 3 })
    expect(tally([]).total).toBe(0)
  })
})

describe('from a drawn graph', () => {
  const graph: BpGraph = {
    nodes: [
      { id: 'start', kind: 'start', label: 'Start', config: {} }, { id: 'pm', kind: 'stage', label: 'PM', config: {} },
      { id: 's1', kind: 'side_by_side', label: 'Side by side', config: {} }, { id: 'ba', kind: 'stage', label: 'BA', config: {} },
      { id: 'ui', kind: 'stage', label: '', config: {} }, { id: 'w1', kind: 'wait_for_all', label: 'Wait', config: {} },
      { id: 'qa', kind: 'gate', label: 'QA', config: {} }, { id: 'done', kind: 'hand_back', label: 'Hand back', config: {} },
      { id: 'lost', kind: 'stage', label: 'Not on the route', config: {} },
    ],
    edges: [
      { from: 'start', to: 'pm', branch: null }, { from: 'pm', to: 's1', branch: null }, { from: 's1', to: 'ba', branch: 'a' }, { from: 's1', to: 'ui', branch: 'b' },
      { from: 'ba', to: 'w1', branch: null }, { from: 'ui', to: 'w1', branch: null }, { from: 'w1', to: 'qa', branch: null }, { from: 'qa', to: 'done', branch: null },
    ],
  }

  it('finds the stations in route order and sees through the connecting steps', () => {
    const s = stationsOfGraph(graph)
    expect(s.map(x => x.id)).toEqual(['pm', 'ba', 'ui', 'qa', 'lost'])
    expect(s[0].next).toEqual(['ba', 'ui'])
    expect(s[1].next).toEqual(['qa'])
    expect(s[2].label).toBe('ui')
    expect(s[3].kind).toBe('gate')
    expect(s[3].next).toEqual([])
  })

  it('matches how the columns come out for the same route', () => {
    const cols = columnsOf(stationsOfGraph(graph))
    expect(cols.get('qa')).toBe(2)
  })

  it('copes with a graph with no start or no edges', () => {
    expect(stationsOfGraph({ nodes: [], edges: [] })).toEqual([])
    expect(stationsOfGraph({ nodes: [graph.nodes[1]], edges: [] }).map(s => s.id)).toEqual(['pm'])
  })
})

describe('trailOfSteps', () => {
  it('lists the stations a pretend job visits, once in a row', () => {
    expect(trailOfSteps([
      { nodeId: 'pm', kind: 'stage' }, { nodeId: 'n', kind: 'notify' }, { nodeId: 'ba', kind: 'stage' }, { nodeId: 'ba', kind: 'stage' }, { nodeId: 'qa', kind: 'gate' },
    ])).toEqual(['pm', 'ba', 'qa'])
  })
})
