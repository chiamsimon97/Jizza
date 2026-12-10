import { useState, type Dispatch } from 'react'
import { GripVertical, Layers, Plus, Search } from 'lucide-react'
import { FAMILIES, KINDS, KIND } from '../catalogue'
import type { PageDef } from '../types'
import type { BuilderAction } from './state'
import { DRAG_KIND } from './Canvas'

/** The parts to add (click or drag onto the page) and the page's parts in order. */
export function Palette({ def, selected, dispatch }: { def: PageDef; selected: string | null; dispatch: Dispatch<BuilderAction> }) {
  const [tab, setTab] = useState<'add' | 'layers'>('add')
  const [q, setQ] = useState('')
  const [drag, setDrag] = useState<number | null>(null)
  const at = selected ? def.components.findIndex(c => c.id === selected) + 1 : undefined
  const match = (k: (typeof KINDS)[number]) => !q || `${k.label} ${k.about}`.toLowerCase().includes(q.toLowerCase())
  return (
    <div className="flex h-full flex-col">
      <div role="tablist" aria-label="Parts" className="flex border-b border-gray-200 px-2 dark:border-gray-800">
        {(['add', 'layers'] as const).map(t => (
          <button key={t} role="tab" aria-selected={tab === t} type="button" onClick={() => setTab(t)}
            className={`-mb-px flex items-center gap-1.5 border-b-2 px-3 py-2.5 text-sm font-medium ${tab === t ? 'border-brand-500 text-brand-700 dark:text-brand-300' : 'border-transparent text-gray-500 hover:text-gray-800'}`}>
            {t === 'add' ? <><Plus className="h-4 w-4" />Add</> : <><Layers className="h-4 w-4" />On this page <span className="rounded-full bg-gray-100 px-1.5 text-[10px] dark:bg-gray-800">{def.components.length}</span></>}
          </button>
        ))}
      </div>
      {tab === 'add' ? (
        <div className="min-h-0 flex-1 overflow-y-auto p-3">
          <label className="relative mb-3 block">
            <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-gray-400" />
            <input value={q} onChange={e => setQ(e.target.value)} placeholder="Find a part" aria-label="Find a part"
              className="w-full rounded-lg border-gray-200 py-1.5 pl-8 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white pr-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20" />
          </label>
          {FAMILIES.map(f => {
            const kinds = KINDS.filter(k => k.family === f.id && match(k))
            if (!kinds.length) return null
            return (
              <section key={f.id} className="mb-4">
                <h3 className="mb-1.5 text-[11px] font-semibold uppercase tracking-wide text-gray-400" title={f.about}>{f.label}</h3>
                <div className="grid grid-cols-2 gap-1.5">
                  {kinds.map(k => {
                    const Icon = k.icon
                    return (
                      <button key={k.kind} type="button" draggable title={k.about}
                        onDragStart={e => { e.dataTransfer.setData(DRAG_KIND, k.kind); e.dataTransfer.effectAllowed = 'copy' }}
                        onClick={() => dispatch({ type: 'add', kind: k.kind, index: at })}
                        className="group flex cursor-grab flex-col items-start gap-1 rounded-lg border border-gray-200 bg-white p-2 text-left transition hover:-translate-y-0.5 hover:border-brand-300 hover:shadow-md active:cursor-grabbing dark:border-gray-700 dark:bg-gray-900">
                        <span className="grid h-7 w-7 place-items-center rounded-md bg-brand-50 text-brand-600 transition group-hover:bg-brand-500 group-hover:text-white dark:bg-brand-900/30 dark:text-brand-300"><Icon className="h-4 w-4" /></span>
                        <span className="text-xs font-medium text-gray-800 dark:text-gray-200">{k.label}</span>
                        <span className="line-clamp-2 text-[10px] leading-tight text-gray-500">{k.about}</span>
                      </button>
                    )
                  })}
                </div>
              </section>
            )
          })}
        </div>
      ) : (
        <ul className="min-h-0 flex-1 space-y-1 overflow-y-auto p-2">
          {def.components.map((c, i) => {
            const Icon = KIND[c.kind]?.icon
            return (
              <li key={c.id} draggable onDragStart={() => setDrag(i)} onDragEnd={() => setDrag(null)}
                onDragOver={e => { e.preventDefault() }}
                onDrop={() => { if (drag != null && drag !== i) dispatch({ type: 'move', id: def.components[drag].id, to: i > drag ? i + 1 : i }); setDrag(null) }}
                className={drag === i ? 'opacity-40' : ''}>
                <button type="button" onClick={() => dispatch({ type: 'select', id: c.id })}
                  className={`flex w-full items-center gap-2 rounded-lg px-2 py-1.5 text-left text-sm transition ${selected === c.id ? 'bg-brand-50 text-brand-700 dark:bg-brand-900/30 dark:text-brand-200' : 'hover:bg-gray-50 dark:hover:bg-gray-800'}`}>
                  <GripVertical className="h-3.5 w-3.5 cursor-grab text-gray-300" />
                  {Icon && <Icon className="h-4 w-4 shrink-0 text-gray-400" />}
                  <span className="flex-1 truncate">{c.title || KIND[c.kind].label}</span>
                  <span className="text-[10px] text-gray-400">{c.width}/12</span>
                </button>
              </li>
            )
          })}
          {!def.components.length && <p className="p-3 text-sm text-gray-400">Nothing on the page yet.</p>}
        </ul>
      )}
    </div>
  )
}
