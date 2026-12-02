import { useEffect, useRef, useState } from 'react'
import { Check, ChevronLeft, ChevronRight, ListFilter, Plus, RotateCcw } from 'lucide-react'
import {
  ACTIVITY_OPTIONS, DEFAULT_FILTERS, GROUP_OPTIONS, SCHEDULED_OPTIONS, SORT_OPTIONS, STATE_OPTIONS, STATUS_OPTIONS,
  changedCount, type RailFilters,
} from './railFilters'

type Option = { value: string; label: string }
interface Row { key: keyof RailFilters; label: string; options: Option[] }

/**
 * The filter button beside the list's section name and the menu it opens: each row names a
 * choice and shows its current value; pointing at one (or clicking it) opens its options beside
 * the menu. In the narrow drawer the options replace the menu instead, with a way back.
 * "New section" saves the current choices as a section of their own.
 */
export function RailFilterMenu({ filters, onChange, onNewSection, leads, compact }: {
  filters: RailFilters
  onChange: (next: RailFilters) => void
  onNewSection: (name: string) => void
  /** The specialists a thread can be led by, for "Led by". */
  leads: { key: string; name: string }[]
  /** Open sub-menus in place rather than beside the menu. */
  compact?: boolean
}) {
  const [open, setOpen] = useState(false)
  const [sub, setSub] = useState<keyof RailFilters | null>(null)
  const [naming, setNaming] = useState(false)
  const [name, setName] = useState('')
  const ref = useRef<HTMLDivElement>(null)

  const close = () => { setOpen(false); setSub(null); setNaming(false); setName('') }

  useEffect(() => {
    if (!open) return
    const onDown = (e: MouseEvent) => { if (!ref.current?.contains(e.target as Node)) close() }
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return
      if (sub) setSub(null)
      else close()
    }
    document.addEventListener('mousedown', onDown)
    document.addEventListener('keydown', onKey)
    return () => { document.removeEventListener('mousedown', onDown); document.removeEventListener('keydown', onKey) }
  }, [open, sub])

  const top: Row[] = [
    { key: 'status', label: 'Status', options: STATUS_OPTIONS },
    { key: 'state', label: 'State', options: STATE_OPTIONS },
    { key: 'activity', label: 'Last activity', options: ACTIVITY_OPTIONS },
    {
      key: 'ledBy', label: 'Led by', options: [
        { value: 'jizza', label: 'Jizza' },
        { value: 'anyone', label: 'Anyone' },
        ...leads.map(l => ({ value: l.key, label: l.name })),
      ],
    },
    { key: 'scheduled', label: 'Scheduled', options: SCHEDULED_OPTIONS },
  ]
  const bottom: Row[] = [
    { key: 'groupBy', label: 'Group by', options: GROUP_OPTIONS },
    { key: 'sortBy', label: 'Sort by', options: SORT_OPTIONS },
  ]
  const all = [...top, ...bottom]
  const current = (r: Row) => r.options.find(o => o.value === filters[r.key])?.label ?? String(filters[r.key])
  const changed = changedCount(filters)
  const pick = (key: keyof RailFilters, value: string) => {
    onChange({ ...filters, [key]: value })
    setSub(null)
  }

  const subRow = all.find(r => r.key === sub)

  const options = (r: Row) => (
    <div role="menu" aria-label={r.label} className="py-1">
      {r.options.map(o => {
        const on = filters[r.key] === o.value
        return (
          <button key={o.value} type="button" role="menuitemradio" aria-checked={on}
            onClick={() => pick(r.key, o.value)}
            className="flex w-full items-center justify-between gap-4 rounded-md px-3 py-1.5 text-left text-sm text-gray-800 hover:bg-gray-100 dark:text-gray-100 dark:hover:bg-gray-800">
            {o.label}
            {on && <Check className="h-4 w-4 text-brand-600 dark:text-brand-400" />}
          </button>
        )
      })}
    </div>
  )

  const row = (r: Row) => (
    <div key={r.key} className="relative" onMouseEnter={compact ? undefined : () => setSub(r.key)}>
      <button type="button" role="menuitem" aria-haspopup="menu" aria-expanded={sub === r.key}
        onClick={() => setSub(sub === r.key && !compact ? null : r.key)}
        className={`flex w-full items-center gap-3 rounded-md px-3 py-1.5 text-left text-sm text-gray-800 dark:text-gray-100 ${
          sub === r.key ? 'bg-gray-100 dark:bg-gray-800' : 'hover:bg-gray-100 dark:hover:bg-gray-800'}`}>
        <span className="flex-1">{r.label}</span>
        <span className={`truncate text-xs ${filters[r.key] !== DEFAULT_FILTERS[r.key] ? 'font-medium text-brand-700 dark:text-brand-300' : 'text-gray-500 dark:text-gray-400'}`}>
          {current(r)}
        </span>
        <ChevronRight className="h-3.5 w-3.5 shrink-0 text-gray-400" />
      </button>
      {!compact && sub === r.key && (
        <div className="absolute left-full top-0 z-50 ml-1.5 min-w-40 rounded-xl border border-gray-200 bg-white px-1 shadow-lg dark:border-gray-700 dark:bg-gray-900">
          {options(r)}
        </div>
      )}
    </div>
  )

  return (
    <div ref={ref} className="relative">
      <button type="button" onClick={() => (open ? close() : setOpen(true))}
        aria-label={changed ? `Filter conversations (${changed} on)` : 'Filter conversations'}
        aria-haspopup="menu" aria-expanded={open}
        className={`relative grid h-7 w-7 place-items-center rounded-md transition-colors ${
          open ? 'bg-gray-200 text-gray-900 dark:bg-gray-800 dark:text-gray-100'
            : 'text-gray-500 hover:bg-gray-200 hover:text-gray-900 dark:text-gray-400 dark:hover:bg-gray-800 dark:hover:text-gray-100'}`}>
        <ListFilter className="h-4 w-4" />
        {changed > 0 && <span className="absolute right-1 top-1 h-1.5 w-1.5 rounded-full bg-brand-500" />}
      </button>

      {open && (
        <div role="menu" aria-label="Filter conversations"
          className={`absolute z-40 w-64 rounded-xl border border-gray-200 bg-white p-1 shadow-xl dark:border-gray-700 dark:bg-gray-900 ${
            compact ? 'right-0 top-full mt-1' : 'left-full top-0 ml-2'}`}
          onMouseLeave={compact ? undefined : () => setSub(null)}>
          {compact && subRow ? (
            <>
              <button type="button" onClick={() => setSub(null)}
                className="flex w-full items-center gap-1.5 rounded-md px-2 py-1.5 text-xs font-medium text-gray-500 hover:bg-gray-100 dark:text-gray-400 dark:hover:bg-gray-800">
                <ChevronLeft className="h-3.5 w-3.5" /> {subRow.label}
              </button>
              {options(subRow)}
            </>
          ) : (
            <>
              {top.map(row)}
              <hr className="mx-2 my-1 border-gray-200 dark:border-gray-700" />
              {bottom.map(row)}
              <hr className="mx-2 my-1 border-gray-200 dark:border-gray-700" />
              {changed > 0 && (
                <button type="button" role="menuitem" onMouseEnter={() => setSub(null)}
                  onClick={() => { onChange({ ...DEFAULT_FILTERS }); close() }}
                  className="flex w-full items-center gap-2 rounded-md px-3 py-1.5 text-left text-sm text-gray-800 hover:bg-gray-100 dark:text-gray-100 dark:hover:bg-gray-800">
                  <RotateCcw className="h-3.5 w-3.5 text-gray-400" /> Reset filters
                </button>
              )}
              {naming ? (
                <form className="px-2 py-1.5" onSubmit={e => {
                  e.preventDefault()
                  if (!name.trim()) return
                  onNewSection(name.trim())
                  close()
                }}>
                  <input autoFocus value={name} onChange={e => setName(e.target.value)} maxLength={40}
                    placeholder="Section name" aria-label="Section name"
                    onKeyDown={e => { if (e.key === 'Escape') { e.stopPropagation(); setNaming(false) } }}
                    className="w-full rounded-md border border-brand-400 bg-white px-2 py-1 text-sm text-gray-900 focus:outline-none dark:bg-gray-950 dark:text-gray-100" />
                  <p className="mt-1 text-[11px] text-gray-400">Saves these filters as a section. Enter to save.</p>
                </form>
              ) : (
                <button type="button" role="menuitem" onMouseEnter={() => setSub(null)} onClick={() => setNaming(true)}
                  className="flex w-full items-center gap-2 rounded-md px-3 py-1.5 text-left text-sm text-gray-800 hover:bg-gray-100 dark:text-gray-100 dark:hover:bg-gray-800">
                  <Plus className="h-3.5 w-3.5 text-gray-400" /> New section
                </button>
              )}
            </>
          )}
        </div>
      )}
    </div>
  )
}

/** The section name above the list ("Recents ▾"); it switches between saved sections and removes them. */
export function RailSectionPicker({ sections, activeId, onPick, onRemove }: {
  sections: { id: string; name: string }[]
  activeId: string
  onPick: (id: string) => void
  onRemove: (id: string) => void
}) {
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  const active = sections.find(s => s.id === activeId) ?? sections[0]

  useEffect(() => {
    if (!open) return
    const onDown = (e: MouseEvent) => { if (!ref.current?.contains(e.target as Node)) setOpen(false) }
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') setOpen(false) }
    document.addEventListener('mousedown', onDown)
    document.addEventListener('keydown', onKey)
    return () => { document.removeEventListener('mousedown', onDown); document.removeEventListener('keydown', onKey) }
  }, [open])

  if (sections.length < 2) {
    return <span className="px-2 text-sm font-semibold text-gray-800 dark:text-gray-100">{active.name}</span>
  }
  return (
    <div ref={ref} className="relative min-w-0">
      <button type="button" onClick={() => setOpen(!open)} aria-haspopup="menu" aria-expanded={open}
        aria-label={`Section: ${active.name}`}
        className="flex min-w-0 items-center gap-1 rounded-md px-2 py-1 text-sm font-semibold text-gray-800 hover:bg-gray-200 dark:text-gray-100 dark:hover:bg-gray-800">
        <span className="truncate">{active.name}</span>
        <ChevronRight className={`h-3.5 w-3.5 shrink-0 text-gray-400 transition-transform ${open ? '-rotate-90' : 'rotate-90'}`} />
      </button>
      {open && (
        <div role="menu" aria-label="Sections" className="absolute left-0 top-full z-40 mt-1 w-56 rounded-xl border border-gray-200 bg-white p-1 shadow-xl dark:border-gray-700 dark:bg-gray-900">
          {sections.map(s => (
            <div key={s.id} className="group flex items-center rounded-md hover:bg-gray-100 dark:hover:bg-gray-800">
              <button type="button" role="menuitemradio" aria-checked={s.id === active.id}
                onClick={() => { onPick(s.id); setOpen(false) }}
                className="flex min-w-0 flex-1 items-center justify-between gap-2 px-3 py-1.5 text-left text-sm text-gray-800 dark:text-gray-100">
                <span className="truncate">{s.name}</span>
                {s.id === active.id && <Check className="h-4 w-4 shrink-0 text-brand-600 dark:text-brand-400" />}
              </button>
              {s.id !== 'recents' && (
                <button type="button" onClick={() => onRemove(s.id)} aria-label={`Remove section ${s.name}`}
                  className="mr-1 rounded px-1.5 py-0.5 text-xs text-gray-400 opacity-0 hover:text-red-600 group-hover:opacity-100 focus:opacity-100">
                  Remove
                </button>
              )}
            </div>
          ))}
        </div>
      )}
    </div>
  )
}
