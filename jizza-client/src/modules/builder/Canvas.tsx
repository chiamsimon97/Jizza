import { useRef, useState, type Dispatch, type DragEvent, type PointerEvent as ReactPointerEvent, type ReactNode } from 'react'
import { ArrowLeft, ArrowRight, Copy, GripVertical, MousePointerClick, Trash2 } from 'lucide-react'
import type { ComponentKind, PageDef } from '../types'
import { KIND } from '../catalogue'
import { usePage } from '../render/context'
import { ComponentBody, Frame, span } from '../render/PageRenderer'
import type { BuilderAction } from './state'

export const DRAG_KIND = 'application/x-jizza-part'
export const DRAG_MOVE = 'application/x-jizza-move'

/**
 * The page as it will look, with every part live on real data. Click a part to change it; drag
 * parts from the left or by their handle to place them; drag a part's right edge to make it wider.
 */
export function Canvas({ def, selected, dispatch }: { def: PageDef; selected: string | null; dispatch: Dispatch<BuilderAction> }) {
  const { narrow } = usePage()
  const grid = useRef<HTMLDivElement>(null)
  const [drop, setDrop] = useState<{ index: number; side: 'before' | 'after'; id?: string } | null>(null)
  const [dragging, setDragging] = useState<string | null>(null)
  const [resizing, setResizing] = useState<{ id: string; width: number } | null>(null)

  const accepts = (e: DragEvent) => e.dataTransfer.types.includes(DRAG_KIND) || e.dataTransfer.types.includes(DRAG_MOVE)
  const onDrop = (e: DragEvent, index: number) => {
    e.preventDefault()
    e.stopPropagation()
    const kind = e.dataTransfer.getData(DRAG_KIND)
    const move = e.dataTransfer.getData(DRAG_MOVE)
    if (kind) dispatch({ type: 'add', kind: kind as ComponentKind, index })
    else if (move) dispatch({ type: 'move', id: move, to: index })
    setDrop(null)
    setDragging(null)
  }

  const startResize = (e: ReactPointerEvent, id: string, start: number) => {
    e.preventDefault()
    e.stopPropagation()
    const el = grid.current
    if (!el) return
    const block = (e.currentTarget as HTMLElement).parentElement!
    const left = block.getBoundingClientRect().left
    const col = el.getBoundingClientRect().width / 12
    let width = start
    const move = (ev: PointerEvent) => {
      width = Math.max(1, Math.min(12, Math.round((ev.clientX - left) / col)))
      setResizing({ id, width })
    }
    const up = () => {
      window.removeEventListener('pointermove', move)
      window.removeEventListener('pointerup', up)
      setResizing(null)
      if (width !== start) dispatch({ type: 'update', id, patch: { width } })
    }
    window.addEventListener('pointermove', move)
    window.addEventListener('pointerup', up)
  }

  if (!def.components.length) {
    return (
      <div onDragOver={e => { if (accepts(e)) { e.preventDefault(); setDrop({ index: 0, side: 'before' }) } }} onDragLeave={() => setDrop(null)}
        onDrop={e => onDrop(e, 0)}
        className={`grid min-h-[22rem] place-items-center rounded-2xl border-2 border-dashed text-center transition ${drop ? 'border-[rgb(var(--mb-accent))] bg-[rgb(var(--mb-accent)/0.06)]' : 'border-gray-300 dark:border-gray-700'}`}>
        <div className="max-w-xs text-sm text-gray-500">
          <MousePointerClick className="mx-auto mb-2 h-8 w-8 text-gray-300" />
          <p className="font-medium text-gray-700 dark:text-gray-300">Drag a part here</p>
          <p>or click one on the left. Tables, cards, numbers, charts, forms and buttons.</p>
        </div>
      </div>
    )
  }

  return (
    <div ref={grid} className="grid grid-cols-12 gap-[var(--mb-gap)] pb-24"
      onDragOver={e => { if (accepts(e)) { e.preventDefault(); if (!drop) setDrop({ index: def.components.length, side: 'after' }) } }}
      onDrop={e => onDrop(e, drop?.index ?? def.components.length)}
      onClick={e => { if (e.target === e.currentTarget) dispatch({ type: 'select', id: null }) }}>
      {def.components.map((c, i) => {
        const on = selected === c.id
        const width = resizing?.id === c.id ? resizing.width : c.width
        const info = KIND[c.kind]
        const Icon = info?.icon
        const showDrop = drop?.id === c.id
        return (
          <div key={c.id} style={{ gridColumn: span(width, narrow) }}
            onClickCapture={() => { if (!on) dispatch({ type: 'select', id: c.id }) }}
            onDragOver={e => {
              if (!accepts(e)) return
              e.preventDefault()
              e.stopPropagation()
              const r = e.currentTarget.getBoundingClientRect()
              const wide = r.width > r.height * 1.6
              const before = wide ? e.clientY < r.top + r.height / 2 : e.clientX < r.left + r.width / 2
              setDrop({ index: before ? i : i + 1, side: before ? 'before' : 'after', id: c.id })
            }}
            onDrop={e => onDrop(e, drop?.index ?? i)}
            className={`group/block relative min-w-0 rounded-[calc(var(--mb-radius)+4px)] transition-all duration-150 ${dragging === c.id ? 'scale-[0.98] opacity-40' : ''} ${
              on ? 'ring-2 ring-[rgb(var(--mb-accent))] ring-offset-2 ring-offset-gray-50 dark:ring-offset-gray-950' : 'hover:ring-1 hover:ring-[rgb(var(--mb-accent)/0.5)] hover:ring-offset-2 hover:ring-offset-gray-50 dark:hover:ring-offset-gray-950'}`}>
            {showDrop && (
              <span className={`pointer-events-none absolute z-20 rounded-full bg-[rgb(var(--mb-accent))] shadow-[0_0_0_3px_rgb(var(--mb-accent)/0.25)] ${
                drop!.side === 'before' ? '-left-2 top-0 h-full w-1' : '-right-2 top-0 h-full w-1'}`} />
            )}
            <div className={`absolute -top-3 left-2 z-10 flex items-center gap-1 rounded-full bg-[rgb(var(--mb-accent))] py-0.5 pl-1 pr-2 text-[11px] font-medium text-white shadow transition ${on ? 'opacity-100' : 'opacity-0 group-hover/block:opacity-100'}`}>
              <span draggable onDragStart={e => { e.dataTransfer.setData(DRAG_MOVE, c.id); e.dataTransfer.effectAllowed = 'move'; setDragging(c.id) }}
                onDragEnd={() => { setDragging(null); setDrop(null) }} title="Drag to move" className="cursor-grab rounded-full p-0.5 hover:bg-white/20 active:cursor-grabbing">
                <GripVertical className="h-3 w-3" />
              </span>
              {Icon && <Icon className="h-3 w-3" />}{info?.label}
              <span className="opacity-70">· {width}/12</span>
            </div>
            <div className={`absolute -top-3 right-2 z-10 flex items-center gap-0.5 rounded-full bg-white px-1 py-0.5 shadow ring-1 ring-gray-200 transition dark:bg-gray-900 dark:ring-gray-700 ${on ? 'opacity-100' : 'opacity-0 group-hover/block:opacity-100'}`}>
              <Tool label="Move earlier" onClick={() => dispatch({ type: 'move', id: c.id, to: i - 1 })} disabled={i === 0}><ArrowLeft className="h-3 w-3" /></Tool>
              <Tool label="Move later" onClick={() => dispatch({ type: 'move', id: c.id, to: i + 2 })} disabled={i === def.components.length - 1}><ArrowRight className="h-3 w-3" /></Tool>
              <Tool label="Duplicate" onClick={() => dispatch({ type: 'duplicate', id: c.id })}><Copy className="h-3 w-3" /></Tool>
              <Tool label="Remove" onClick={() => dispatch({ type: 'remove', id: c.id })} danger><Trash2 className="h-3 w-3" /></Tool>
            </div>
            <Frame c={c} className="min-h-[4rem]"><ComponentBody c={c} def={def} editing /></Frame>
            {!narrow && (
              <span role="separator" aria-label="Drag to change the width" title="Drag to change the width"
                onPointerDown={e => startResize(e, c.id, c.width)}
                className={`absolute -right-1.5 top-1/2 z-10 h-10 w-3 -translate-y-1/2 cursor-ew-resize rounded-full border-2 border-white bg-[rgb(var(--mb-accent))] shadow transition dark:border-gray-900 ${on || resizing?.id === c.id ? 'opacity-100' : 'opacity-0 group-hover/block:opacity-70'}`} />
            )}
          </div>
        )
      })}
    </div>
  )
}

function Tool({ label, onClick, disabled, danger, children }: { label: string; onClick: () => void; disabled?: boolean; danger?: boolean; children: ReactNode }) {
  return (
    <button type="button" aria-label={label} title={label} disabled={disabled} onClick={e => { e.stopPropagation(); onClick() }}
      className={`rounded-full p-1 text-gray-500 transition hover:bg-gray-100 disabled:opacity-30 dark:hover:bg-gray-800 ${danger ? 'hover:text-red-600' : 'hover:text-gray-900 dark:hover:text-gray-100'}`}>
      {children}
    </button>
  )
}
