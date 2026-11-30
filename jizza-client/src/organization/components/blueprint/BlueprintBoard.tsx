import { useCallback, useEffect, useMemo, useRef, useState, type DragEvent, type ReactNode } from 'react'
import {
  Bell, Cable, ClipboardList, Flag, GitMerge, Play, Plus, Redo2, Scissors, ShieldCheck, Signpost, Sparkles, Split, Undo2, type LucideIcon,
} from 'lucide-react'
import { ContextMenu, type MenuAt, type MenuItem } from '@/components/workflow/canvasParts'
import type { History } from '@/components/workflow/history'
import {
  CARD_H, CARD_W, autoAlign, distanceTo, exitPoint, inPoint, isArranged, keepPlaces, placeStep, route, wireKey, wiresLayout,
  type Box, type Point, type Route,
} from '@/components/workflow/wiresModel'
import type { BpEdge, BpGraph, BpNode, CheckProblem, StepKind } from '@/organization/blueprintTypes'
import {
  BOARD_RULES, STEP_META, STEP_ORDER, addAfter, connect, deleteStep, dropOnStep, exitLabel, exitsOf, insertOnEdge, isHuman, needsUnit,
  stepSummary, whyNot, wireAt, wireTargets, type ExitKey, type OrgNames,
} from '@/organization/model/blueprint'

export const STEP_ICON: Record<StepKind, LucideIcon> = {
  start: Play, stage: ClipboardList, side_by_side: Split, wait_for_all: GitMerge, choose_path: Signpost, gate: ShieldCheck, notify: Bell, hand_back: Flag,
}

const HOVER_BLUE = '#2f6fde'
const WIRE_TONE = (b: ExitKey) => (b === 'else'
  ? { line: '#ebbd92', head: '#e2a268', text: 'text-orange-700 dark:text-orange-300' }
  : b !== null && !'abcdef'.includes(b)
    ? { line: '#9db9ec', head: '#7fa3e6', text: 'text-blue-700 dark:text-blue-300' }
    : { line: '#c8bdb3', head: '#ab9d91', text: 'text-gray-600 dark:text-gray-300' })
const BACK_TONE = { line: '#d49a45', head: '#b97d22' }

const ARROW_HEAD = (b: Point, big = false) => {
  const w = big ? 6 : 4.5
  const h = big ? 11 : 8
  return `${b[0] - w},${b[1] - h} ${b[0] + w},${b[1] - h} ${b[0]},${b[1]}`
}

/** A wire being dragged: out of an exit dot ('exit'), or by the end of a wire already there ('end'). */
interface WireDrag { kind: 'exit' | 'end'; from: string; branch: ExitKey; old: BpEdge | null; start: Point; at: Point; over: string | null }

interface Props {
  graph: BpGraph
  /** The undo history, which lives above the board so the side panel's edits share it. */
  history: History<BpGraph>
  names: OrgNames
  selected: string | null
  onSelect: (id: string | null) => void
  /** What the check found, by step, for the red dot on a card. */
  problems?: Map<string, CheckProblem[]>
  readOnly?: boolean
  /** A dry run's pretend job: each step's place along the route, and the step it is at now. */
  trail?: { order: Map<string, number>; current: string | null } | null
}

/**
 * The blueprint board: the steps of a blueprint laid out top to bottom with circuit-style wires, as in the
 * workflow builder. Drag a step to move it; drag from an exit dot to a step to wire it, or drag a wire's end
 * to another step to re-wire it (let go on empty space to take it off); hover a wire to delete it, re-wire it
 * or put a step on it. Send-back paths are dashed. The layout and the wire shapes come from wiresModel.
 */
export function BlueprintBoard({ graph, history, names, selected, onSelect, problems, readOnly = false, trail = null }: Props) {
  const content = useRef<HTMLDivElement>(null)
  const [hoverWire, setHoverWire] = useState<string | null>(null)
  const wireTimer = useRef<number>()
  const [wireDrag, setWireDrag] = useState<WireDrag | null>(null)
  const wireGrab = useRef<{ drag: WireDrag; sx: number; sy: number; moved: boolean } | null>(null)
  const justWired = useRef(false)
  const [pending, setPending] = useState<{ from: string; branch: ExitKey } | null>(null)
  const [moving, setMoving] = useState<Map<string, Box> | null>(null)
  const grab = useRef<{ bases: Map<string, Box>; id: string; sx: number; sy: number; moved: boolean } | null>(null)
  const justMoved = useRef(false)
  const dragged = useRef<StepKind | null>(null)
  const [suggest, setSuggest] = useState<{ kind: 'step'; id: string } | { kind: 'wire'; edge: BpEdge } | null>(null)
  const [dragging, setDragging] = useState(false)
  const [menu, setMenu] = useState<{ at: MenuAt; items: MenuItem[] } | null>(null)
  const [toast, setToast] = useState('')
  const toastTimer = useRef<number>()
  const placesRef = useRef<Map<string, Box>>(new Map())

  useEffect(() => () => { window.clearTimeout(wireTimer.current); window.clearTimeout(toastTimer.current) }, [])
  const flash = useCallback((text: string) => {
    setToast(text)
    window.clearTimeout(toastTimer.current)
    toastTimer.current = window.setTimeout(() => setToast(''), 3200)
  }, [])

  /** Every edit goes through here, as its own undo step. Steps stay where they are drawn: only dragging or Auto align moves them. */
  const commit = useCallback((edited: BpGraph, opts?: { reflow?: boolean }) => {
    history.commit(opts?.reflow ? edited : keepPlaces(graph, edited, placesRef.current, BOARD_RULES))
  }, [history, graph])

  // While a step is being moved, everything (its wires too) is laid out with it where the pointer is.
  const shown = useMemo(() => (moving ? [...moving].reduce((g, [id, at]) => placeStep(g, id, at), graph) : graph), [graph, moving])
  const layout = useMemo(() => wiresLayout(shown, BOARD_RULES), [shown])
  placesRef.current = layout.at
  const byId = useMemo(() => new Map(graph.nodes.map(n => [n.id, n])), [graph])
  const arranged = useMemo(() => isArranged(graph), [graph])

  const routes = useMemo(() => {
    const map = new Map<string, Route & { edge: BpEdge; end: Point }>()
    for (const e of graph.edges) {
      const from = byId.get(e.from)
      const a = layout.at.get(e.from)
      const b = layout.at.get(e.to)
      if (!from || !a || !b || e.from === e.to) continue
      const end = inPoint(b)
      const nextRow = (layout.depth.get(e.to) ?? 0) === (layout.depth.get(e.from) ?? 0) + 1
      map.set(wireKey(e), { ...route(exitPoint(exitsOf(from), a, e.branch), end, nextRow), edge: e, end })
    }
    return map
  }, [graph, byId, layout])

  /** Dashed paths back to an earlier step, from the foot of the step that can send back. */
  const backRoutes = useMemo(() => {
    const out: { key: string; from: string; to: string; d: string; end: Point }[] = []
    for (const n of graph.nodes) {
      if (!isHuman(n.kind) || !Array.isArray(n.config.sendBackTo)) continue
      const a = layout.at.get(n.id)
      if (!a) continue
      ;(n.config.sendBackTo as string[]).forEach((target, i) => {
        const b = layout.at.get(target)
        if (!b || target === n.id) return
        const end = inPoint(b)
        const start: Point = [a.x + 28 + i * 16, a.y + CARD_H]
        out.push({ key: `${n.id}>${target}`, from: n.id, to: target, d: route(start, end, false).d, end })
      })
    }
    return out
  }, [graph, layout])

  const hoveredRoute = hoverWire ? routes.get(hoverWire) : undefined
  const quiet = !readOnly && !dragging && !moving && !wireDrag && !pending && !menu

  const wireOn = (k: string) => { window.clearTimeout(wireTimer.current); setHoverWire(k) }
  const wireOff = () => { window.clearTimeout(wireTimer.current); wireTimer.current = window.setTimeout(() => setHoverWire(null), 200) }

  const boardPoint = (e: { clientX: number; clientY: number }) => {
    const r = content.current?.getBoundingClientRect()
    return r ? { x: e.clientX - r.left, y: e.clientY - r.top } : null
  }
  const stepAt = (x: number, y: number): string | null => {
    for (const n of graph.nodes) {
      const b = layout.at.get(n.id)
      if (b && x >= b.x - 12 && x <= b.x + CARD_W + 12 && y >= b.y - 12 && y <= b.y + CARD_H + 12) return n.id
    }
    return null
  }

  // ---- Adding steps ---------------------------------------------------------------------------

  const kindItems = (onPick: (kind: StepKind) => void): MenuItem[] =>
    STEP_ORDER.map(kind => ({ label: STEP_META[kind].label, onSelect: () => onPick(kind) }))

  const addFromPalette = (kind: StepKind) => {
    if (readOnly) return
    const r = selected ? dropOnStep(graph, selected, kind) : null
    if (r) { commit(r.graph); onSelect(r.id); flash(`Wired in after “${byId.get(selected!)?.label}”.`); return }
    const last = [...graph.nodes].reverse().find(n => exitsOf(n).some(b => !wireAt(graph, n.id, b)))
    const next = last ? dropOnStep(graph, last.id, kind) : null
    if (next) { commit(next.graph); onSelect(next.id); flash(`Wired in after “${last!.label}”.`); return }
    flash('Every step already leads somewhere. Drop the new step onto a wire to put it between two steps.')
  }

  const suggestionAt = (x: number, y: number) => {
    for (const n of graph.nodes) {
      const b = layout.at.get(n.id)
      if (!b || exitsOf(n).length === 0) continue
      if (x >= b.x - 16 && x <= b.x + CARD_W + 16 && y >= b.y - 16 && y <= b.y + CARD_H + 16) return { kind: 'step' as const, id: n.id }
    }
    let best: { edge: BpEdge; d: number } | null = null
    for (const r of routes.values()) {
      const d = distanceTo(r.pts, x, y)
      if (d < 16 && (!best || d < best.d)) best = { edge: r.edge, d }
    }
    return best ? { kind: 'wire' as const, edge: best.edge } : null
  }
  const sameSuggestion = (a: typeof suggest, b: typeof suggest) =>
    a?.kind === b?.kind && (a?.kind === 'step' ? a.id === (b as typeof a).id : a?.kind === 'wire' ? wireKey(a.edge) === wireKey((b as typeof a).edge) : true)

  const onDragOver = (e: DragEvent) => {
    if (readOnly || !dragged.current) return
    e.preventDefault()
    e.dataTransfer.dropEffect = 'move'
    const p = boardPoint(e)
    const next = p ? suggestionAt(p.x, p.y) : null
    if (!sameSuggestion(next, suggest)) setSuggest(next)
  }
  const endDrag = () => { dragged.current = null; setDragging(false); setSuggest(null) }
  const onDrop = (e: DragEvent) => {
    e.preventDefault()
    const kind = dragged.current ?? (e.dataTransfer.getData('application/x-jizza-step') as StepKind)
    const p = boardPoint(e)
    const target = p ? suggestionAt(p.x, p.y) : null
    endDrag()
    if (!kind || !STEP_META[kind] || readOnly) return
    if (target?.kind === 'wire') {
      const r = insertOnEdge(graph, target.edge, kind)
      if (r) { commit(r.graph); onSelect(r.id); flash(`Added between “${byId.get(target.edge.from)?.label}” and “${byId.get(target.edge.to)?.label}”.`) }
      else flash('A Hand back step ends the job, so nothing can come after it.')
      return
    }
    if (target?.kind === 'step') {
      const r = dropOnStep(graph, target.id, kind)
      if (r) { commit(r.graph); onSelect(r.id); flash(`Wired in after “${byId.get(target.id)?.label}”.`); return }
    }
    flash('Drop it onto a step or a wire, or click it to add after the selected step.')
  }

  // ---- Wiring by hand -------------------------------------------------------------------------

  const validTargets = useMemo(() => {
    if (wireDrag) return wireTargets(graph, wireDrag.from, wireDrag.branch, wireDrag.old)
    return pending ? wireTargets(graph, pending.from, pending.branch, wireAt(graph, pending.from, pending.branch)) : null
  }, [graph, pending, wireDrag])

  const connectTo = (id: string) => {
    if (!pending || !validTargets?.has(id)) return
    commit(connect(graph, pending.from, pending.branch, id))
    setPending(null)
    flash('Wired.')
  }

  const startWire = (drag: Omit<WireDrag, 'at' | 'over'>, e: React.PointerEvent) => {
    if (readOnly || e.button !== 0) return
    e.stopPropagation()
    e.preventDefault()
    wireGrab.current = { drag: { ...drag, at: drag.start, over: null }, sx: e.clientX, sy: e.clientY, moved: false }
    const holder = content.current
    try { holder?.setPointerCapture(e.pointerId) } catch { /* not every browser lets a non-target capture */ }
    const done = (ev: { clientX: number; clientY: number } | null) => {
      window.removeEventListener('pointermove', onMove)
      window.removeEventListener('pointerup', onUp)
      window.removeEventListener('mouseup', onUp)
      window.removeEventListener('pointercancel', onCancel)
      window.removeEventListener('blur', onCancel)
      try { holder?.releasePointerCapture(e.pointerId) } catch { /* already released */ }
      const g = wireGrab.current
      wireGrab.current = null
      setWireDrag(null)
      if (!g?.moved) return
      justWired.current = true
      window.setTimeout(() => { justWired.current = false }, 0)
      const p = ev ? boardPoint(ev) : null
      const over = p ? stepAt(p.x, p.y) ?? (Math.hypot(p.x - g.drag.at[0], p.y - g.drag.at[1]) < 24 ? g.drag.over : null) : g.drag.over
      finishRef.current(g.drag, over, ev ? { x: ev.clientX, y: ev.clientY } : { x: g.sx, y: g.sy })
    }
    const onMove = (ev: PointerEvent) => {
      const g = wireGrab.current
      if (!g) return
      if (g.moved && ev.buttons === 0) { done(ev); return }
      if (!g.moved && Math.hypot(ev.clientX - g.sx, ev.clientY - g.sy) < 4) return
      g.moved = true
      const p = boardPoint(ev)
      if (!p) return
      g.drag = { ...g.drag, at: [p.x, p.y], over: stepAt(p.x, p.y) }
      setWireDrag(g.drag)
      setHoverWire(null)
      setPending(null)
    }
    const onUp = (ev: MouseEvent) => { if (wireGrab.current) done(ev) }
    const onCancel = () => { if (wireGrab.current) done(null) }
    window.addEventListener('pointermove', onMove)
    window.addEventListener('pointerup', onUp)
    window.addEventListener('mouseup', onUp)
    window.addEventListener('pointercancel', onCancel)
    window.addEventListener('blur', onCancel)
  }

  /** Where a dragged wire was let go: on a step it is wired there; on empty space its end comes off, or a new step is offered. */
  const finishWire = (d: WireDrag, over: string | null, at: { x: number; y: number }) => {
    const fromLabel = byId.get(d.from)?.label
    if (over) {
      if (over === d.from || (d.old && d.old.to === over)) return
      if (!wireTargets(graph, d.from, d.branch, d.old).has(over)) { flash(whyNot(graph, d.from, over)); return }
      commit(connect(graph, d.from, d.branch, over, d.old))
      flash(d.old ? `Re-wired: “${fromLabel}” now goes to “${byId.get(over)?.label}”.` : `Wired “${fromLabel}” to “${byId.get(over)?.label}”.`)
      return
    }
    if (d.kind === 'end' && d.old) {
      commit(connect(graph, d.from, d.branch, null, d.old))
      flash('Wire taken off.')
      return
    }
    // A wire from an exit let go on empty space asks what comes next.
    setMenu({
      at: { x: at.x + 12, y: at.y - 12 },
      items: kindItems(kind => {
        const r = addAfter(graph, d.from, d.branch, kind)
        if (r) { commit(r.graph); onSelect(r.id) }
      }),
    })
  }
  const finishRef = useRef(finishWire)
  finishRef.current = finishWire

  // ---- Moving, deleting, keys -----------------------------------------------------------------

  const startMove = (id: string, e: React.PointerEvent) => {
    const base = layout.at.get(id)
    if (!base) return
    grab.current = { id, bases: new Map([[id, base]]), sx: e.clientX, sy: e.clientY, moved: false }
    e.currentTarget.setPointerCapture?.(e.pointerId)
  }
  const dragMove = (id: string, e: React.PointerEvent) => {
    const g = grab.current
    if (!g || g.id !== id) return
    const dx = e.clientX - g.sx
    const dy = e.clientY - g.sy
    if (!g.moved && Math.hypot(dx, dy) < 4) return
    g.moved = true
    setMoving(new Map([...g.bases].map(([k, b]) => [k, { x: b.x + dx, y: b.y + dy }])))
  }
  const endMove = (id: string, e: React.PointerEvent): boolean => {
    const g = grab.current
    if (!g || g.id !== id) return false
    grab.current = null
    if (!g.moved) return false
    setMoving(null)
    const dx = e.clientX - g.sx
    const dy = e.clientY - g.sy
    commit([...g.bases].reduce((acc, [k, b]) => placeStep(acc, k, { x: b.x + dx, y: b.y + dy }), graph))
    return true
  }

  const removeStep = (id: string) => {
    const r = deleteStep(graph, id)
    if (r.graph === graph) return
    commit(r.graph)
    if (selected === id) onSelect(null)
    flash(r.joined ? 'Deleted. The steps either side are still joined.' : 'Deleted.')
  }

  const onKeyDown = (e: React.KeyboardEvent) => {
    const t = e.target as HTMLElement
    if (t.closest?.('input, textarea, select, [contenteditable="true"], [role="dialog"]')) return
    const mod = e.metaKey || e.ctrlKey
    const key = e.key.toLowerCase()
    if (e.key === 'Escape') { setPending(null); setMenu(null); return }
    if (readOnly) return
    if (mod && key === 'z' && !e.shiftKey) { e.preventDefault(); history.undo() }
    else if (mod && (key === 'y' || (key === 'z' && e.shiftKey))) { e.preventDefault(); history.redo() }
    else if ((e.key === 'Delete' || e.key === 'Backspace') && selected) { e.preventDefault(); removeStep(selected) }
  }

  const stepMenu = (e: React.MouseEvent, id: string) => {
    e.preventDefault()
    e.stopPropagation()
    const node = byId.get(id)
    if (!node) return
    onSelect(id)
    const items: MenuItem[] = [{ label: 'Show settings', onSelect: () => onSelect(id) }]
    if (!readOnly && node.kind !== 'start') {
      items.push({ label: 'Disconnect', onSelect: () => commit({ ...graph, edges: graph.edges.filter(x => x.from !== id && x.to !== id) }) })
      items.push({ label: 'Delete', shortcut: 'Del', danger: true, divider: true, onSelect: () => removeStep(id) })
    }
    setMenu({ at: { x: e.clientX, y: e.clientY, flipX: e.clientX }, items })
  }

  const boardMenu = (e: React.MouseEvent) => {
    e.preventDefault()
    if (readOnly) return
    setMenu({
      at: { x: e.clientX, y: e.clientY, flipX: e.clientX },
      items: [
        { label: 'Auto align', disabled: !arranged, onSelect: () => { commit(autoAlign(graph), { reflow: true }); flash('Lined up top to bottom again.') } },
        { label: 'Undo', shortcut: 'Ctrl+Z', divider: true, disabled: !history.canUndo, onSelect: history.undo },
        { label: 'Redo', shortcut: 'Ctrl+Shift+Z', disabled: !history.canRedo, onSelect: history.redo },
      ],
    })
  }

  // ---- Drawing --------------------------------------------------------------------------------

  const dragLine = useMemo(() => {
    if (!wireDrag) return null
    const overBox = wireDrag.over && validTargets?.has(wireDrag.over) ? layout.at.get(wireDrag.over) : undefined
    if (overBox) {
      const end = inPoint(overBox)
      const r = route(wireDrag.start, end, (layout.depth.get(wireDrag.over!) ?? 0) === (layout.depth.get(wireDrag.from) ?? 0) + 1)
      return { d: r.d, end, ok: true }
    }
    const [x1, y1] = wireDrag.start
    const [x2, y2] = wireDrag.at
    return { d: `M${x1} ${y1} C${x1} ${y1 + 60} ${x2} ${y2 - 60} ${x2} ${y2}`, end: wireDrag.at, ok: false }
  }, [wireDrag, validTargets, layout])

  let status = toast || (readOnly ? 'Read-only. Click a step to see its settings.' : 'Drag a step to move it, drag from an exit dot or a wire’s end to (re-)wire, or drop a new one onto a step or a wire.')
  if (moving) status = 'Let go to put the step here. Auto align lines everything up again.'
  if (pending) status = 'Click the step this exit should lead to. Esc to cancel.'

  return (
    <div role="group" aria-label="Blueprint board" onKeyDown={onKeyDown}
      className="flex h-[calc(100vh-9rem)] min-h-[560px] overflow-hidden rounded-xl border border-gray-200 dark:border-gray-800">
      {!readOnly && (
        <aside aria-label="Add a step" className="hidden w-48 shrink-0 flex-col gap-1.5 overflow-y-auto border-r border-gray-200 bg-gray-50 p-2.5 dark:border-gray-800 dark:bg-gray-950 sm:flex">
          <p className="px-1 text-xs font-semibold uppercase tracking-wide text-gray-500">Add a step</p>
          <p className="px-1 text-[11px] leading-snug text-gray-400">Drag onto a step or a wire and it wires itself in. Or click to add after the selected step.</p>
          {STEP_ORDER.map(kind => {
            const Icon = STEP_ICON[kind]
            return (
              <button key={kind} type="button" draggable aria-label={`Add ${STEP_META[kind].label}`}
                onDragStart={e => {
                  dragged.current = kind
                  e.dataTransfer.setData('application/x-jizza-step', kind)
                  e.dataTransfer.effectAllowed = 'move'
                  setDragging(true)
                  setHoverWire(null)
                }}
                onDragEnd={endDrag}
                onClick={() => addFromPalette(kind)}
                className="flex cursor-grab items-start gap-2 rounded-lg border border-gray-200 bg-white px-2 py-2 text-left shadow-sm transition-all hover:-translate-y-0.5 hover:border-brand-300 dark:border-gray-800 dark:bg-gray-900 dark:hover:border-brand-700">
                <span className={`grid h-6 w-6 shrink-0 place-items-center rounded-md ${STEP_META[kind].tone}`}><Icon className="h-3.5 w-3.5" /></span>
                <span className="min-w-0">
                  <span className="block text-xs font-medium text-gray-800 dark:text-gray-200">{STEP_META[kind].label}</span>
                  <span className="block text-[11px] leading-snug text-gray-500 dark:text-gray-400">{STEP_META[kind].desc}</span>
                </span>
              </button>
            )
          })}
        </aside>
      )}

      <div className="relative min-w-0 flex-1">
        <div className="absolute inset-x-0 top-0 z-20 flex flex-wrap items-center justify-between gap-2 border-b border-gray-200 bg-white/95 px-3 py-2 backdrop-blur dark:border-gray-800 dark:bg-gray-900/95">
          <span className="min-w-0 truncate text-xs text-gray-600 dark:text-gray-400" role="status" aria-live="polite">{status}</span>
          {!readOnly && (
            <div className="flex shrink-0 items-center gap-1.5">
              <div className="flex items-center gap-0.5 rounded-lg border border-gray-200 bg-white p-0.5 dark:border-gray-700 dark:bg-gray-900">
                <ToolButton label="Undo" disabled={!history.canUndo} onClick={history.undo}><Undo2 className="h-4 w-4" /></ToolButton>
                <ToolButton label="Redo" disabled={!history.canRedo} onClick={history.redo}><Redo2 className="h-4 w-4" /></ToolButton>
              </div>
              <button type="button" disabled={!arranged} onClick={() => { commit(autoAlign(graph), { reflow: true }); flash('Lined up top to bottom again.') }}
                title={arranged ? 'Put every step back in a neat top-to-bottom layout' : 'Every step is already lined up'}
                className="inline-flex shrink-0 items-center gap-1.5 rounded-lg border border-gray-200 bg-white px-2.5 py-1.5 text-xs font-medium text-gray-800 hover:bg-gray-50 disabled:cursor-default disabled:opacity-40 disabled:hover:bg-white dark:border-gray-700 dark:bg-gray-900 dark:text-gray-200 dark:disabled:hover:bg-gray-900">
                <Sparkles className="h-3.5 w-3.5" />Auto align
              </button>
            </div>
          )}
        </div>

        <div role="region" aria-label="Blueprint route" className="absolute inset-0 select-none overflow-auto bg-gray-50 pt-11 dark:bg-gray-950"
          style={{ backgroundImage: 'radial-gradient(rgb(var(--gray-300)) 1px, transparent 1px)', backgroundSize: '18px 18px' }}
          onDragOver={onDragOver} onDrop={onDrop}
          onContextMenu={e => { if (e.target === e.currentTarget || e.target === content.current) boardMenu(e) }}
          onDragLeave={e => { if (!e.currentTarget.contains(e.relatedTarget as globalThis.Node | null)) setSuggest(null) }}
          onClick={e => { if (e.target === e.currentTarget || e.target === content.current) { onSelect(null); setPending(null) } }}>
          <div ref={content} className="relative mx-auto select-none" style={{ width: layout.width, height: layout.height }}>
            <svg width={layout.width} height={layout.height} className="pointer-events-none absolute inset-0 overflow-visible" aria-hidden="true">
              {[...routes.entries()].map(([k, r]) => {
                const tone = WIRE_TONE(r.edge.branch)
                const sugHot = suggest?.kind === 'wire' && wireKey(suggest.edge) === k
                const hot = sugHot || (quiet && hoverWire === k)
                const hotColor = sugHot ? 'rgb(var(--brand-500))' : HOVER_BLUE
                const lifted = !!wireDrag?.old && wireKey(wireDrag.old) === k
                return (
                  <g key={k} style={{ opacity: lifted ? 0.15 : 1 }}>
                    <path d={r.d} fill="none" stroke={tone.line} strokeWidth={1.5} strokeLinecap="round" strokeLinejoin="round" />
                    <polygon points={ARROW_HEAD(r.end)} fill={tone.head} />
                    {hot && <>
                      <path d={r.d} fill="none" stroke={hotColor} strokeWidth={7} strokeOpacity={0.14} strokeLinecap="round" strokeLinejoin="round" />
                      <path d={r.d} fill="none" stroke={hotColor} strokeWidth={2.25} strokeLinecap="round" strokeLinejoin="round" />
                      <polygon points={ARROW_HEAD(r.end)} fill={hotColor} />
                    </>}
                    {!readOnly && (
                      <path d={r.d} fill="none" stroke="transparent" strokeWidth={18} strokeLinecap="round" className="cursor-pointer"
                        data-wire={k} style={{ pointerEvents: quiet ? 'stroke' : 'none' }}
                        onMouseEnter={() => wireOn(k)} onMouseLeave={wireOff} />
                    )}
                  </g>
                )
              })}
              {backRoutes.map(b => (
                <g key={b.key} data-send-back={b.key} opacity={selected && selected !== b.from ? 0.35 : 1}>
                  <path d={b.d} fill="none" stroke={BACK_TONE.line} strokeWidth={1.75} strokeDasharray="6 5" strokeLinecap="round" strokeLinejoin="round" />
                  <polygon points={ARROW_HEAD(b.end)} fill={BACK_TONE.head} />
                </g>
              ))}
              {dragLine && (
                <g data-testid="wire-drag">
                  <path d={dragLine.d} fill="none" stroke={dragLine.ok ? 'rgb(var(--brand-500))' : HOVER_BLUE} strokeWidth={2.25} strokeDasharray={dragLine.ok ? undefined : '6 5'} strokeLinecap="round" strokeLinejoin="round" />
                  {dragLine.ok
                    ? <polygon points={ARROW_HEAD(dragLine.end, true)} fill="rgb(var(--brand-500))" />
                    : <circle cx={dragLine.end[0]} cy={dragLine.end[1]} r={5} fill="#fff" stroke={HOVER_BLUE} strokeWidth={2} />}
                </g>
              )}
            </svg>

            {graph.nodes.map(n => {
              const box = layout.at.get(n.id)
              if (!box) return null
              return (
                <StepCard key={n.id} node={n} box={box} names={names}
                  isSel={selected === n.id}
                  target={(suggest?.kind === 'step' && suggest.id === n.id) || (!!wireDrag && wireDrag.over === n.id && !!validTargets?.has(n.id))}
                  canTarget={!!validTargets?.has(n.id)}
                  busyFrom={(pending ?? wireDrag)?.from}
                  waiting={!!(pending || wireDrag)}
                  moving={!!moving?.has(n.id)}
                  readOnly={readOnly}
                  problems={problems?.get(n.id)}
                  place={trail?.order.get(n.id)}
                  here={trail?.current === n.id}
                  onClick={() => {
                    if (justMoved.current) { justMoved.current = false; return }
                    if (pending) { connectTo(n.id); return }
                    onSelect(selected === n.id ? null : n.id)
                  }}
                  onPointerDown={e => {
                    justMoved.current = false
                    if (readOnly || pending || e.button !== 0) return
                    startMove(n.id, e)
                  }}
                  onPointerMove={e => dragMove(n.id, e)}
                  onPointerUp={e => { if (endMove(n.id, e)) justMoved.current = true }}
                  onPointerCancel={() => { grab.current = null; setMoving(null) }}
                  onContextMenu={e => stepMenu(e, n.id)} />
              )
            })}

            {/* Exit dots: drag one to a step, or click one, then a step, to wire it by hand. */}
            {!readOnly && graph.nodes.flatMap(n => {
              const box = layout.at.get(n.id)
              if (!box) return []
              const exits = exitsOf(n)
              return exits.map(b => {
                const wired = wireAt(graph, n.id, b)
                const [x, y] = exitPoint(exits, box, b)
                const tone = WIRE_TONE(b)
                const picking = pending?.from === n.id && pending.branch === b
                const name = exitLabel(b, n)
                return (
                  <div key={`${n.id}:${b ?? 'out'}`} className="absolute z-[5]" style={{ left: x, top: y }}>
                    <button type="button"
                      title="Drag to a step to wire it, or click, then click the step"
                      aria-label={`${name ? `“${name}” exit` : 'Exit'} of ${n.label}. Drag to the step that comes next, or click, then click it.`}
                      onPointerDown={e => startWire({ kind: 'exit', from: n.id, branch: b, old: wired, start: [x, y] }, e)}
                      onClick={() => { if (justWired.current) return; setPending(picking ? null : { from: n.id, branch: b }); onSelect(null) }}
                      className={`absolute -left-1.5 -top-1.5 h-3 w-3 cursor-crosshair rounded-full border-[1.5px] bg-white transition-transform hover:scale-150 dark:bg-gray-900 ${picking ? 'border-brand-500 bg-brand-500' : ''}`}
                      style={{ ...(picking ? {} : { borderColor: tone.head }), touchAction: 'none' }} />
                    {name && <span className={`pointer-events-none absolute left-2 top-1.5 max-w-[72px] truncate text-[10px] font-bold uppercase tracking-wide ${tone.text}`}>{name}</span>}
                  </div>
                )
              })
            })}

            {hoveredRoute && quiet && (
              <button type="button" aria-label={`Move the end of the wire from ${byId.get(hoveredRoute.edge.from)?.label}`} title="Drag to another step to re-wire"
                className="absolute z-30 h-3.5 w-3.5 -translate-x-1/2 -translate-y-1/2 cursor-grab rounded-full border-2 bg-white shadow active:cursor-grabbing dark:bg-gray-900"
                style={{ left: hoveredRoute.end[0], top: hoveredRoute.end[1] - 5, borderColor: HOVER_BLUE, touchAction: 'none' }}
                onMouseEnter={() => wireOn(hoverWire!)} onMouseLeave={wireOff}
                onPointerDown={e => startWire({ kind: 'end', from: hoveredRoute.edge.from, branch: hoveredRoute.edge.branch, old: hoveredRoute.edge, start: hoveredRoute.pts[0] }, e)} />
            )}
            {hoveredRoute && quiet && (
              <div className="absolute z-30 flex -translate-x-1/2 -translate-y-1/2 items-center gap-2 animate-fade-in" style={{ left: hoveredRoute.mid[0], top: hoveredRoute.mid[1] }}
                onMouseEnter={() => wireOn(hoverWire!)} onMouseLeave={wireOff}>
                <div className="flex items-center gap-0.5 rounded-lg border-[1.5px] border-dashed bg-white p-0.5 shadow-md dark:bg-gray-900" style={{ borderColor: HOVER_BLUE }}>
                  <BarButton label="Delete wire" onClick={() => { commit(connect(graph, hoveredRoute.edge.from, hoveredRoute.edge.branch, null)); setHoverWire(null); flash('Wire deleted.') }}>
                    <Scissors className="h-4 w-4" />
                  </BarButton>
                  <span className="h-4 w-px bg-gray-200 dark:bg-gray-700" />
                  <BarButton label="Re-wire" onClick={() => { setPending({ from: hoveredRoute.edge.from, branch: hoveredRoute.edge.branch }); onSelect(null); setHoverWire(null) }}>
                    <Cable className="h-4 w-4" />
                  </BarButton>
                  <span className="h-4 w-px bg-gray-200 dark:bg-gray-700" />
                  <BarButton label="Add step" tone="blue" onClick={e => {
                    const edge = hoveredRoute.edge
                    setHoverWire(null)
                    setMenu({
                      at: { x: e.clientX + 12, y: e.clientY - 12 },
                      items: kindItems(kind => {
                        const r = insertOnEdge(graph, edge, kind)
                        if (r) { commit(r.graph); onSelect(r.id) }
                      }).filter(i => i.label !== STEP_META.hand_back.label),
                    })
                  }}>
                    <Plus className="h-4 w-4" strokeWidth={2.5} />
                  </BarButton>
                </div>
              </div>
            )}
          </div>
        </div>
        {menu && <ContextMenu at={menu.at} items={menu.items} onClose={() => setMenu(null)} />}
      </div>
    </div>
  )
}

function StepCard({ node, box, names, isSel, target, canTarget, busyFrom, waiting, moving, readOnly, problems, place, here, onClick, onPointerDown, onPointerMove, onPointerUp, onPointerCancel, onContextMenu }: {
  node: BpNode; box: Box; names: OrgNames; isSel: boolean; target: boolean; canTarget: boolean; busyFrom?: string; waiting: boolean
  moving: boolean; readOnly: boolean; problems?: CheckProblem[]; place?: number; here?: boolean
  onClick: () => void
  onPointerDown: (e: React.PointerEvent) => void; onPointerMove: (e: React.PointerEvent) => void
  onPointerUp: (e: React.PointerEvent) => void; onPointerCancel: () => void
  onContextMenu: (e: React.MouseEvent) => void
}) {
  const meta = STEP_META[node.kind]
  const Icon = STEP_ICON[node.kind]
  const errors = problems?.filter(p => p.severity === 'ERROR').length ?? 0
  const gone = needsUnit(node, names)
  return (
    <button type="button" aria-label={`${meta.label}: ${node.label}`} aria-pressed={isSel}
      onClick={onClick} onPointerDown={onPointerDown} onPointerMove={onPointerMove} onPointerUp={onPointerUp} onPointerCancel={onPointerCancel}
      onContextMenu={onContextMenu}
      title={problems?.map(p => p.message).join('\n')}
      className={`absolute flex items-center gap-3 rounded-2xl border bg-white px-3.5 text-left transition-[box-shadow,opacity,transform,border-color] duration-150 dark:bg-gray-900 ${
        here ? 'z-10 scale-[1.03] border-brand-500 shadow-xl ring-[6px] ring-brand-500/30'
        : target ? 'z-10 scale-[1.045] border-brand-500 shadow-2xl ring-[6px] ring-brand-500/20'
        : isSel ? 'border-brand-500 ring-4 ring-brand-500/15 shadow-md'
        : errors ? 'border-red-300 shadow-sm dark:border-red-500/50'
        : 'border-gray-200 shadow-sm hover:shadow-md dark:border-gray-700'}`}
      style={{
        left: box.x, top: box.y, width: CARD_W, height: CARD_H,
        opacity: waiting && !canTarget && busyFrom !== node.id ? 0.45 : 1,
        cursor: waiting ? (canTarget ? 'pointer' : 'not-allowed') : moving ? 'grabbing' : readOnly ? 'pointer' : 'grab',
        zIndex: moving ? 20 : undefined, boxShadow: moving ? '0 18px 40px rgb(0 0 0 / 0.18)' : undefined, touchAction: 'none',
      }}>
      <span className={`grid h-9 w-9 shrink-0 place-items-center rounded-xl ${meta.tone}`}><Icon className="h-[18px] w-[18px]" /></span>
      <span className="min-w-0 flex-1">
        <span className="block text-[10.5px] font-bold uppercase tracking-wider text-gray-500 dark:text-gray-400">{meta.label}</span>
        <span className="block truncate text-sm font-semibold text-gray-900 dark:text-gray-100">{node.label}</span>
        <span className={`block truncate font-mono text-[11px] ${gone ? 'text-red-600 dark:text-red-400' : 'text-gray-500 dark:text-gray-400'}`}>
          {gone ? 'Choose a unit' : stepSummary(node, names)}
        </span>
      </span>
      {place !== undefined && (
        <span aria-label={here ? `Dry run: the pretend job is here, step ${place}` : `Dry run: step ${place}`}
          className={`absolute -left-2 -top-2 grid h-6 min-w-[1.5rem] place-items-center rounded-full border px-1 font-mono text-[11px] font-bold ${here ? 'border-brand-600 bg-brand-600 text-white' : 'border-brand-300 bg-white text-brand-700 dark:border-brand-700 dark:bg-gray-900 dark:text-brand-300'}`}>
          {place}
        </span>
      )}
      {errors > 0 && (
        <span className="absolute right-3 top-2 flex items-center gap-1 font-mono text-[11px] text-red-600 dark:text-red-400">
          <span className="h-2 w-2 rounded-full bg-red-500" />{errors}<span className="sr-only"> {errors === 1 ? 'thing' : 'things'} to fix</span>
        </span>
      )}
    </button>
  )
}

function BarButton({ label, onClick, tone, children }: { label: string; onClick: (e: React.MouseEvent) => void; tone?: 'blue'; children: ReactNode }) {
  return (
    <button type="button" aria-label={label} title={label} onClick={onClick}
      className={`grid h-7 w-7 place-items-center rounded-md ${tone === 'blue' ? 'text-blue-600 hover:bg-blue-50 dark:text-blue-300 dark:hover:bg-blue-500/10' : 'text-gray-600 hover:bg-gray-100 dark:text-gray-300 dark:hover:bg-gray-800'}`}>
      {children}
    </button>
  )
}

function ToolButton({ label, disabled, onClick, children }: { label: string; disabled?: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button type="button" aria-label={label} title={label} disabled={disabled} onClick={onClick}
      className="grid h-7 w-7 place-items-center rounded-md text-gray-600 hover:bg-gray-100 disabled:opacity-35 disabled:hover:bg-transparent dark:text-gray-300 dark:hover:bg-gray-800">
      {children}
    </button>
  )
}
