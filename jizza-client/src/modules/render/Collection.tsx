import { useMemo, useState, type ReactNode } from 'react'
import {
  ArrowDown, ArrowUp, ArrowUpDown, Check, ChevronDown, ChevronRight, Columns3, Filter, LayoutGrid, List as ListIcon,
  CalendarDays, RefreshCw, Rows3, Search, Table2, X,
} from 'lucide-react'
import { SlideOver } from '@/components/ui/SlideOver'
import { Button } from '@/components/ui/Button'
import type { Action, Component, FieldRef, Row } from '../types'
import {
  distinct, formatValue, group, initialView, labelOf, narrow, read, relative, rowKey, shownFields, slot, tone, type ViewState,
} from '../logic'
import { usePage, useRows } from './context'
import { seriesColours } from '../theme'

const VIEW_ICONS: Record<string, typeof Table2> = { table: Table2, cards: LayoutGrid, list: ListIcon, kanban: Columns3, calendar: CalendarDays, tree: Rows3 }
const VIEW_LABELS: Record<string, string> = { table: 'Table', cards: 'Cards', list: 'List', kanban: 'Board', calendar: 'Calendar', tree: 'Tree' }

/** One shown value, coloured when it is a gain or a loss, a link when it is a link. */
export function Value({ row, f, strong }: { row: Row; f: FieldRef; strong?: boolean }) {
  const v = read(row, f.field)
  if (f.format === 'badge') return <Badge text={formatValue(v)} />
  if (f.format === 'image' && typeof v === 'string' && /^https?:\/\//.test(v)) {
    return <img src={v} alt="" className="h-8 w-8 rounded object-cover" loading="lazy" />
  }
  if (f.format === 'url' && typeof v === 'string' && /^https?:\/\//.test(v)) {
    return <a href={v} target="_blank" rel="noreferrer noopener" className="text-[rgb(var(--mb-accent))] hover:underline" onClick={e => e.stopPropagation()}>{v.replace(/^https?:\/\//, '').slice(0, 40)}</a>
  }
  const t = tone(v, f.format)
  return <span className={`${strong ? 'font-semibold text-gray-900 dark:text-gray-100' : ''} ${t === 'good' ? 'text-emerald-600 dark:text-emerald-400' : t === 'bad' ? 'text-red-600 dark:text-red-400' : ''} ${['number', 'money', 'percent'].includes(f.format) ? 'tabular-nums' : ''}`}>
    {formatValue(v, f.format, f.currency)}
  </span>
}

const BADGE_TONES = ['bg-violet-100 text-violet-800 dark:bg-violet-900/40 dark:text-violet-200', 'bg-sky-100 text-sky-800 dark:bg-sky-900/40 dark:text-sky-200',
  'bg-emerald-100 text-emerald-800 dark:bg-emerald-900/40 dark:text-emerald-200', 'bg-amber-100 text-amber-800 dark:bg-amber-900/40 dark:text-amber-200',
  'bg-rose-100 text-rose-800 dark:bg-rose-900/40 dark:text-rose-200', 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300']

export function Badge({ text }: { text: string }) {
  // A number in a badge is good or bad by its sign, not a colour picked from its digits.
  const n = /^[+-]?\d+(\.\d+)?%?$/.test(text.trim()) ? Number.parseFloat(text) : null
  if (n != null) {
    const cls = n > 0 ? 'bg-emerald-50 text-emerald-700 dark:bg-emerald-900/30 dark:text-emerald-300'
      : n < 0 ? 'bg-red-50 text-red-700 dark:bg-red-900/30 dark:text-red-300' : 'bg-gray-100 text-gray-600 dark:bg-gray-800 dark:text-gray-300'
    return <span className={`inline-flex max-w-full items-center truncate rounded-full px-2 py-0.5 text-xs font-medium tabular-nums ${cls}`}>{n > 0 && !text.startsWith('+') ? '+' : ''}{text}</span>
  }
  let h = 0
  for (const ch of text) h = (h * 31 + ch.charCodeAt(0)) >>> 0
  return <span className={`inline-flex max-w-full items-center truncate rounded-full px-2 py-0.5 text-xs font-medium ${BADGE_TONES[h % BADGE_TONES.length]}`}>{text}</span>
}

function ActionButtons({ c, actions, row, size = 'sm' }: { c: Component; actions: Action[]; row?: Row | null; size?: 'sm' | 'xs' }) {
  const { run } = usePage()
  const [busy, setBusy] = useState<string | null>(null)
  if (!actions.length) return null
  return (
    <div className="flex flex-wrap items-center gap-1.5" onClick={e => e.stopPropagation()}>
      {actions.map(a => (
        <button key={a.id} type="button" disabled={busy === a.id}
          onClick={async () => { setBusy(a.id); try { await run(c, a, { row }) } finally { setBusy(null) } }}
          className={`inline-flex items-center gap-1 rounded-[min(8px,var(--mb-radius))] font-medium transition active:scale-95 disabled:opacity-50 ${
            size === 'xs' ? 'px-2 py-0.5 text-xs' : 'px-2.5 py-1 text-xs'} ${
            a.style === 'danger' ? 'bg-red-50 text-red-700 hover:bg-red-100 dark:bg-red-950/50 dark:text-red-300'
              : a.style === 'secondary' ? 'border border-gray-200 text-gray-700 hover:bg-gray-50 dark:border-gray-700 dark:text-gray-200 dark:hover:bg-gray-800'
                : 'bg-[rgb(var(--mb-accent))] text-white hover:brightness-110'}`}>
          {busy === a.id && <RefreshCw className="h-3 w-3 animate-spin" />}{a.label}
        </button>
      ))}
    </div>
  )
}

/** A chip that opens a list of a field's values with counts; pick several. */
function ChipFilter({ rows, field, chosen, onChange }: { rows: Row[]; field: string; chosen: string[]; onChange: (v: string[]) => void }) {
  const [open, setOpen] = useState(false)
  const values = useMemo(() => distinct(rows, field, 30), [rows, field])
  const label = labelOf(field)
  return (
    <div className="relative">
      <button type="button" onClick={() => setOpen(o => !o)} aria-expanded={open}
        className={`inline-flex items-center gap-1 rounded-full border px-2.5 py-1 text-xs font-medium transition ${
          chosen.length ? 'border-[rgb(var(--mb-accent))] bg-[rgb(var(--mb-accent)/0.1)] text-[rgb(var(--mb-accent))]'
            : 'border-gray-200 text-gray-600 hover:border-gray-300 dark:border-gray-700 dark:text-gray-300'}`}>
        {label}{chosen.length ? `: ${chosen.length === 1 ? chosen[0] : `${chosen.length} picked`}` : ''}
        <ChevronDown className={`h-3 w-3 transition-transform ${open ? 'rotate-180' : ''}`} />
      </button>
      {open && (
        <>
          <div className="fixed inset-0 z-20" onClick={() => setOpen(false)} />
          <div className="absolute left-0 z-30 mt-1 max-h-64 w-56 overflow-y-auto rounded-xl border border-gray-200 bg-white p-1 shadow-xl animate-fade-in dark:border-gray-700 dark:bg-gray-900">
            {values.map(v => {
              const on = chosen.includes(v.value)
              return (
                <button key={v.value} type="button" onClick={() => onChange(on ? chosen.filter(x => x !== v.value) : [...chosen, v.value])}
                  className="flex w-full items-center gap-2 rounded-lg px-2 py-1.5 text-left text-sm hover:bg-gray-50 dark:hover:bg-gray-800">
                  <span className={`grid h-4 w-4 place-items-center rounded border ${on ? 'border-[rgb(var(--mb-accent))] bg-[rgb(var(--mb-accent))] text-white' : 'border-gray-300 dark:border-gray-600'}`}>
                    {on && <Check className="h-3 w-3" />}
                  </span>
                  <span className="flex-1 truncate">{v.value}</span>
                  <span className="text-xs tabular-nums text-gray-400">{v.count}</span>
                </button>
              )
            })}
            {chosen.length > 0 && (
              <button type="button" onClick={() => onChange([])} className="mt-1 w-full rounded-lg px-2 py-1.5 text-left text-xs text-gray-500 hover:bg-gray-50 dark:hover:bg-gray-800">Clear</button>
            )}
          </div>
        </>
      )}
    </div>
  )
}

/**
 * Lists, tables, cards, boards, calendars and trees: one part, with the search, chips, grouping,
 * sorting and design switch its builder turned on. Clicking a row opens it; a Detail part elsewhere
 * on the page can follow the picked row.
 */
export function Collection({ c }: { c: Component }) {
  const page = usePage()
  const data = useRows(c)
  const h = c.helpers ?? {}
  const [view, setView] = useState<ViewState>(() => initialView(h))
  const [design, setDesign] = useState<string>(c.kind)
  const [open, setOpen] = useState<Row | null>(null)
  const [picked, setPicked] = useState<Set<string>>(new Set())
  const [limit, setLimit] = useState(h.pageSize ?? 50)
  const fields = shownFields(c, data.rows)
  const rows = useMemo(() => narrow(data.rows, fields, view, page.filters), [data.rows, fields, view, page.filters])
  // The board's drag action is used by dragging cards, so it is not offered as a row button too.
  const moveId = c.kind === 'kanban' ? (c.options?.moveActionId as string | undefined) ?? c.actions.find(a => a.on === 'row' && Object.values(a.inputs).some(v => v.includes('form.to')))?.id : undefined
  const rowActions = c.actions.filter(a => a.on === 'row' && a.id !== moveId)
  const headerActions = c.actions.filter(a => a.on === 'header')
  const bulkActions = c.actions.filter(a => a.on === 'bulk')
  const views = (h.views?.length ? h.views : [c.kind]).filter(v => VIEW_ICONS[v])
  const kind = views.includes(design) ? design : c.kind
  const sortable = fields.map(f => f.field)

  const pick = (row: Row) => {
    page.select(c.id, row)
    setOpen(row)
  }
  const toggleSort = (field: string) => setView(v => ({
    ...v, sort: v.sort.field !== field ? { field, dir: 'asc' } : v.sort.dir === 'asc' ? { field, dir: 'desc' } : { field: null, dir: 'asc' },
  }))

  const groups = group(rows.slice(0, limit), kind === 'kanban' ? null : view.groupBy)
  const body: ReactNode = data.loading ? <Skeleton kind={kind} />
    : data.error ? <p className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300">{data.error}</p>
      : !data.hasSource ? <NoSource />
        : !rows.length ? <p className="py-8 text-center text-sm text-gray-500">{data.rows.length ? 'Nothing matches. Try clearing the search or chips.' : 'No rows yet.'}</p>
          : kind === 'kanban' ? <Kanban c={c} rows={rows} fields={fields} onOpen={pick} />
            : kind === 'calendar' ? <Calendar c={c} rows={rows} fields={fields} onOpen={pick} />
              : kind === 'tree' ? <Tree c={c} rows={rows} fields={fields} onOpen={pick} />
                : groups.map(g => (
                  <Group key={g.key} name={g.key} count={g.rows.length} grouped={!!view.groupBy}>
                    {kind === 'table' ? <Table c={c} rows={g.rows} fields={fields} view={view} onSort={toggleSort} onOpen={pick}
                      rowActions={rowActions} picked={bulkActions.length ? picked : null} onPick={setPicked} />
                      : kind === 'cards' ? <Cards c={c} rows={g.rows} fields={fields} onOpen={pick} rowActions={rowActions} />
                        : <ListRows c={c} rows={g.rows} fields={fields} onOpen={pick} rowActions={rowActions} />}
                  </Group>
                ))

  const chipFields = h.filters ?? []
  const anyChips = Object.values(view.chips).some(v => v.length)
  return (
    <div>
      {(h.search || chipFields.length > 0 || views.length > 1 || headerActions.length > 0 || h.groupBy !== undefined) && (
        <div className="mb-3 flex flex-wrap items-center gap-2">
          {h.search && (
            <label className="relative min-w-[10rem] flex-1 sm:max-w-xs">
              <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-gray-400" />
              <input value={view.search} onChange={e => setView(v => ({ ...v, search: e.target.value }))} placeholder="Search"
                aria-label={`Search ${c.title || 'rows'}`}
                className="w-full rounded-[min(10px,var(--mb-radius))] border border-gray-200 bg-white py-1.5 pl-8 pr-7 text-sm outline-none transition focus:border-[rgb(var(--mb-accent))] focus:ring-2 focus:ring-[rgb(var(--mb-accent)/0.2)] dark:border-gray-700 dark:bg-gray-900" />
              {view.search && <button type="button" aria-label="Clear search" onClick={() => setView(v => ({ ...v, search: '' }))} className="absolute right-2 top-1/2 -translate-y-1/2 text-gray-400 hover:text-gray-600"><X className="h-3.5 w-3.5" /></button>}
            </label>
          )}
          {chipFields.map(f => (
            <ChipFilter key={f} rows={data.rows} field={f} chosen={view.chips[f] ?? []}
              onChange={vals => setView(v => ({ ...v, chips: { ...v.chips, [f]: vals } }))} />
          ))}
          {anyChips && <button type="button" onClick={() => setView(v => ({ ...v, chips: {} }))} className="text-xs text-gray-500 hover:text-gray-800 dark:hover:text-gray-200">Clear all</button>}
          <div className="ml-auto flex items-center gap-2">
            {kind !== 'kanban' && kind !== 'calendar' && sortable.length > 0 && (
              <label className="flex items-center gap-1 text-xs text-gray-500">
                <Filter className="h-3.5 w-3.5" />
                <select aria-label="Group by" value={view.groupBy ?? ''} onChange={e => setView(v => ({ ...v, groupBy: e.target.value || null }))}
                  className="rounded-md border-0 bg-transparent py-0.5 pr-6 text-xs text-gray-700 focus:ring-1 focus:ring-[rgb(var(--mb-accent))] dark:text-gray-300">
                  <option value="">No groups</option>
                  {sortable.map(f => <option key={f} value={f}>Group by {fields.find(x => x.field === f)?.label ?? labelOf(f)}</option>)}
                </select>
              </label>
            )}
            {kind !== 'table' && sortable.length > 0 && (
              <div className="flex items-center text-xs text-gray-500">
                <select aria-label="Sort by" value={view.sort.field ?? ''} onChange={e => setView(v => ({ ...v, sort: { field: e.target.value || null, dir: v.sort.dir } }))}
                  className="rounded-md border-0 bg-transparent py-0.5 pr-6 text-xs text-gray-700 focus:ring-1 focus:ring-[rgb(var(--mb-accent))] dark:text-gray-300">
                  <option value="">As they come</option>
                  {sortable.map(f => <option key={f} value={f}>Sort by {fields.find(x => x.field === f)?.label ?? labelOf(f)}</option>)}
                </select>
                {view.sort.field && (
                  <button type="button" aria-label="Flip the order" onClick={() => setView(v => ({ ...v, sort: { ...v.sort, dir: v.sort.dir === 'asc' ? 'desc' : 'asc' } }))}
                    className="rounded p-1 hover:bg-gray-100 dark:hover:bg-gray-800">
                    {view.sort.dir === 'asc' ? <ArrowUp className="h-3.5 w-3.5" /> : <ArrowDown className="h-3.5 w-3.5" />}
                  </button>
                )}
              </div>
            )}
            {views.length > 1 && (
              <div role="group" aria-label="Design" className="inline-flex rounded-lg bg-gray-100 p-0.5 dark:bg-gray-800">
                {views.map(v => {
                  const Icon = VIEW_ICONS[v]
                  return (
                    <button key={v} type="button" title={VIEW_LABELS[v]} aria-label={VIEW_LABELS[v]} aria-pressed={kind === v} onClick={() => setDesign(v)}
                      className={`rounded-md p-1.5 transition ${kind === v ? 'bg-white text-[rgb(var(--mb-accent))] shadow-sm dark:bg-gray-900' : 'text-gray-500 hover:text-gray-800 dark:hover:text-gray-200'}`}>
                      <Icon className="h-3.5 w-3.5" />
                    </button>
                  )
                })}
              </div>
            )}
            <ActionButtons c={c} actions={headerActions} />
          </div>
        </div>
      )}
      {bulkActions.length > 0 && picked.size > 0 && (
        <div className="mb-2 flex items-center gap-3 rounded-lg bg-[rgb(var(--mb-accent)/0.08)] px-3 py-2 text-sm animate-fade-in">
          <span className="font-medium text-[rgb(var(--mb-accent))]">{picked.size} picked</span>
          <BulkButtons c={c} actions={bulkActions} rows={rows.filter((r, i) => picked.has(rowKey(r, i)))} onDone={() => setPicked(new Set())} />
          <button type="button" onClick={() => setPicked(new Set())} className="ml-auto text-xs text-gray-500 hover:text-gray-800">Clear</button>
        </div>
      )}
      <div className={`transition-opacity ${data.fetching && !data.loading ? 'opacity-60' : ''}`}>{body}</div>
      {rows.length > limit && (
        <div className="mt-3 text-center">
          <Button variant="ghost" size="sm" onClick={() => setLimit(l => l + (h.pageSize ?? 50))}>Show {Math.min(h.pageSize ?? 50, rows.length - limit)} more</Button>
        </div>
      )}
      <div className="mt-2 flex items-center justify-between text-[11px] text-gray-400">
        <span>{data.rows.length ? `${Math.min(rows.length, limit)} of ${data.rows.length}${rows.length !== data.rows.length ? ` (${rows.length} match)` : ''}` : ''}</span>
        {data.hasSource && (
          <button type="button" onClick={data.reload} className="inline-flex items-center gap-1 hover:text-gray-700 dark:hover:text-gray-200" title="Fetch again">
            <RefreshCw className={`h-3 w-3 ${data.fetching ? 'animate-spin' : ''}`} />
            {data.fetchedAt ? `Updated ${relative(new Date(data.fetchedAt))}` : 'Refresh'}
          </button>
        )}
      </div>
      <SlideOver open={!!open} title={open ? formatValue(read(open, fields[0]?.field ?? '')) : ''} onClose={() => setOpen(null)}
        footer={open && rowActions.length ? <ActionButtons c={c} actions={rowActions} row={open} /> : undefined}>
        {open && (
          <dl className="divide-y divide-gray-100 dark:divide-gray-800">
            {fields.map(f => (
              <div key={f.field} className="flex items-start justify-between gap-4 py-2.5 text-sm">
                <dt className="text-gray-500">{f.label}</dt>
                <dd className="text-right"><Value row={open} f={f} strong /></dd>
              </div>
            ))}
          </dl>
        )}
      </SlideOver>
    </div>
  )
}

function BulkButtons({ c, actions, rows, onDone }: { c: Component; actions: Action[]; rows: Row[]; onDone: () => void }) {
  const { run } = usePage()
  return (
    <div className="flex gap-1.5">
      {actions.map(a => (
        <button key={a.id} type="button" onClick={async () => { if (await run(c, a, { rows })) onDone() }}
          className="rounded-md bg-[rgb(var(--mb-accent))] px-2.5 py-1 text-xs font-medium text-white hover:brightness-110">{a.label}</button>
      ))}
    </div>
  )
}

function NoSource() {
  return <p className="rounded-lg border border-dashed border-gray-300 px-3 py-6 text-center text-sm text-gray-500 dark:border-gray-700">
    Pick where the rows come from: one of your tools, or a list Jizza keeps.</p>
}

function Skeleton({ kind }: { kind: string }) {
  return (
    <div className={kind === 'cards' ? 'grid grid-cols-2 gap-3 sm:grid-cols-3' : 'space-y-2'}>
      {Array.from({ length: kind === 'cards' ? 6 : 5 }).map((_, i) => (
        <div key={i} className={`animate-pulse rounded-lg bg-gray-100 dark:bg-gray-800 ${kind === 'cards' ? 'h-24' : 'h-9'}`} style={{ animationDelay: `${i * 80}ms` }} />
      ))}
    </div>
  )
}

function Group({ name, count, grouped, children }: { name: string; count: number; grouped: boolean; children: ReactNode }) {
  const [shut, setShut] = useState(false)
  if (!grouped) return <>{children}</>
  return (
    <section className="mb-3">
      <button type="button" onClick={() => setShut(s => !s)} aria-expanded={!shut}
        className="mb-1.5 flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-gray-500 hover:text-gray-800 dark:hover:text-gray-200">
        <ChevronRight className={`h-3.5 w-3.5 transition-transform ${shut ? '' : 'rotate-90'}`} />
        {name}<span className="rounded-full bg-gray-100 px-1.5 text-[10px] font-medium text-gray-600 dark:bg-gray-800 dark:text-gray-300">{count}</span>
      </button>
      {!shut && <div className="animate-fade-in">{children}</div>}
    </section>
  )
}

const TABLE_STYLES: Record<string, { row: string; cell: string }> = {
  compact: { row: 'border-b border-gray-100 dark:border-gray-800', cell: 'px-2.5 py-1.5' },
  comfortable: { row: 'border-b border-gray-100 dark:border-gray-800', cell: 'px-3 py-3' },
  striped: { row: 'odd:bg-gray-50/70 dark:odd:bg-gray-800/40', cell: 'px-3 py-2' },
  borderless: { row: '', cell: 'px-3 py-2' },
}

function Table({ c, rows, fields, view, onSort, onOpen, rowActions, picked, onPick }: {
  c: Component; rows: Row[]; fields: FieldRef[]; view: ViewState; onSort: (f: string) => void; onOpen: (r: Row) => void
  rowActions: Action[]; picked: Set<string> | null; onPick: (s: Set<string>) => void
}) {
  const style = TABLE_STYLES[c.variant] ?? TABLE_STYLES.compact
  const keys = rows.map(rowKey)
  const all = picked != null && keys.length > 0 && keys.every(k => picked.has(k))
  return (
    <div className="-mx-1 overflow-x-auto">
      <table className="w-full text-sm">
        <thead>
          <tr className="text-left text-xs text-gray-500 dark:text-gray-400">
            {picked && (
              <th className="w-8 px-2"><input type="checkbox" aria-label="Pick all" checked={all}
                onChange={() => onPick(all ? new Set() : new Set(keys))} className="rounded accent-[rgb(var(--mb-accent))]" /></th>
            )}
            {fields.map(f => {
              const on = view.sort.field === f.field
              const numeric = ['number', 'money', 'percent'].includes(f.format)
              return (
                <th key={f.field} className={`${style.cell} font-medium ${numeric ? 'text-right' : ''}`}>
                  <button type="button" onClick={() => onSort(f.field)} className={`group inline-flex items-center gap-1 hover:text-gray-900 dark:hover:text-gray-100 ${on ? 'text-[rgb(var(--mb-accent))]' : ''}`}>
                    {f.label}
                    {on ? (view.sort.dir === 'asc' ? <ArrowUp className="h-3 w-3" /> : <ArrowDown className="h-3 w-3" />)
                      : <ArrowUpDown className="h-3 w-3 opacity-0 transition group-hover:opacity-60" />}
                  </button>
                </th>
              )
            })}
            {rowActions.length > 0 && <th className={style.cell} />}
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => {
            const k = keys[i]
            return (
              <tr key={k} onClick={() => onOpen(r)}
                className={`group cursor-pointer transition-colors hover:bg-[rgb(var(--mb-accent)/0.05)] ${style.row} ${picked?.has(k) ? 'bg-[rgb(var(--mb-accent)/0.08)]' : ''}`}>
                {picked && (
                  <td className="px-2" onClick={e => e.stopPropagation()}>
                    <input type="checkbox" aria-label="Pick" checked={picked.has(k)} className="rounded accent-[rgb(var(--mb-accent))]"
                      onChange={() => { const s = new Set(picked); if (s.has(k)) s.delete(k); else s.add(k); onPick(s) }} />
                  </td>
                )}
                {fields.map((f, j) => (
                  <td key={f.field} className={`${style.cell} ${['number', 'money', 'percent'].includes(f.format) ? 'text-right' : ''}`}>
                    <Value row={r} f={f} strong={j === 0} />
                  </td>
                ))}
                {rowActions.length > 0 && (
                  <td className={`${style.cell} text-right`}>
                    <div className="flex justify-end opacity-60 transition group-hover:opacity-100"><ActionButtons c={c} actions={rowActions} row={r} size="xs" /></div>
                  </td>
                )}
              </tr>
            )
          })}
        </tbody>
      </table>
    </div>
  )
}

function Cards({ c, rows, fields, onOpen, rowActions }: { c: Component; rows: Row[]; fields: FieldRef[]; onOpen: (r: Row) => void; rowActions: Action[] }) {
  const title = slot(fields, 'title', 0)
  const subtitle = slot(fields, 'subtitle', 1)
  const value = slot(fields, 'value', 2)
  const badge = slot(fields, 'badge', -1)
  const image = slot(fields, 'image', -1) ?? fields.find(f => f.format === 'image')
  const used = new Set([title, subtitle, value, badge, image].filter(Boolean).map(f => f!.field))
  const rest = fields.filter(f => !used.has(f.field)).slice(0, c.variant === 'compact' ? 0 : 3)
  const cols = c.variant === 'compact' ? 'grid-cols-2 sm:grid-cols-3 lg:grid-cols-4' : 'grid-cols-1 sm:grid-cols-2 lg:grid-cols-3'
  return (
    <div className={`grid gap-[var(--mb-gap)] ${cols}`}>
      {rows.map((r, i) => (
        <button key={rowKey(r, i)} type="button" onClick={() => onOpen(r)} style={{ animationDelay: `${Math.min(i, 12) * 30}ms` }}
          className="group relative flex flex-col overflow-hidden rounded-[var(--mb-radius)] border border-gray-200 bg-white text-left shadow-sm transition-all duration-200 animate-fade-in-up hover:-translate-y-0.5 hover:border-[rgb(var(--mb-accent)/0.5)] hover:shadow-md dark:border-gray-800 dark:bg-gray-900">
          {c.variant === 'media' && image && typeof read(r, image.field) === 'string' && (
            <img src={String(read(r, image.field))} alt="" className="h-28 w-full object-cover" loading="lazy" />
          )}
          <div className="flex flex-1 flex-col gap-1 p-[var(--mb-pad)]">
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0">
                {title && <p className="truncate font-semibold text-gray-900 dark:text-gray-100"><Value row={r} f={title} /></p>}
                {subtitle && <p className="truncate text-xs text-gray-500"><Value row={r} f={subtitle} /></p>}
              </div>
              {badge && <Value row={r} f={{ ...badge, format: 'badge' }} />}
            </div>
            {value && (
              <p className={`${c.variant === 'stat' ? 'mt-2 text-2xl' : 'mt-1 text-lg'} font-semibold`}><Value row={r} f={value} /></p>
            )}
            {rest.length > 0 && (
              <dl className="mt-1 grid grid-cols-2 gap-x-3 gap-y-0.5 text-xs">
                {rest.map(f => (
                  <div key={f.field} className="min-w-0"><dt className="truncate text-gray-400">{f.label}</dt><dd className="truncate text-gray-700 dark:text-gray-300"><Value row={r} f={f} /></dd></div>
                ))}
              </dl>
            )}
            {rowActions.length > 0 && <div className="mt-auto pt-2 opacity-80 transition group-hover:opacity-100"><ActionButtons c={c} actions={rowActions} row={r} size="xs" /></div>}
          </div>
        </button>
      ))}
    </div>
  )
}

function initials(s: string) {
  return s.split(/\s+/).filter(Boolean).slice(0, 2).map(w => w[0]?.toUpperCase()).join('') || '?'
}

function ListRows({ c, rows, fields, onOpen, rowActions }: { c: Component; rows: Row[]; fields: FieldRef[]; onOpen: (r: Row) => void; rowActions: Action[] }) {
  const { theme } = usePage()
  const colours = seriesColours(theme)
  const title = slot(fields, 'title', 0)
  const subtitle = slot(fields, 'subtitle', 1)
  const meta = slot(fields, 'meta', 2) ?? slot(fields, 'value', 2)
  const badge = slot(fields, 'badge', 3)
  const timeline = c.variant === 'timeline'
  return (
    <ul className={timeline ? 'relative ml-2 border-l-2 border-gray-200 pl-4 dark:border-gray-800' : 'divide-y divide-gray-100 dark:divide-gray-800'}>
      {rows.map((r, i) => {
        const name = title ? formatValue(read(r, title.field)) : ''
        return (
          <li key={rowKey(r, i)} className={timeline ? 'relative pb-4' : ''}>
            {timeline && <span className="absolute -left-[1.4rem] top-1.5 h-3 w-3 rounded-full border-2 border-white bg-[rgb(var(--mb-accent))] dark:border-gray-900" />}
            <button type="button" onClick={() => onOpen(r)}
              className="group flex w-full items-center gap-3 rounded-lg px-1.5 py-2 text-left transition hover:bg-[rgb(var(--mb-accent)/0.05)]">
              {c.variant === 'avatar' && (
                <span className="grid h-8 w-8 shrink-0 place-items-center rounded-full text-xs font-semibold text-white" style={{ background: colours[i % colours.length] }}>{initials(name)}</span>
              )}
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-medium text-gray-900 dark:text-gray-100">{title ? <Value row={r} f={title} /> : `Row ${i + 1}`}</p>
                {(c.variant === 'two-line' || c.variant === 'avatar' || timeline) && subtitle && (
                  <p className="truncate text-xs text-gray-500"><Value row={r} f={subtitle} /></p>
                )}
              </div>
              {c.variant === 'badge' && badge && <Value row={r} f={{ ...badge, format: 'badge' }} />}
              {meta && <span className="shrink-0 text-sm"><Value row={r} f={meta} /></span>}
              {rowActions.length > 0 && <span className="opacity-0 transition group-hover:opacity-100"><ActionButtons c={c} actions={rowActions} row={r} size="xs" /></span>}
            </button>
          </li>
        )
      })}
    </ul>
  )
}

/** Columns by a status field. Dragging a card to another column runs the part's move button, if it has one. */
function Kanban({ c, rows, fields, onOpen }: { c: Component; rows: Row[]; fields: FieldRef[]; onOpen: (r: Row) => void }) {
  const { run, theme } = usePage()
  const colours = seriesColours(theme)
  const statusField = String(c.options?.statusField ?? fields.find(f => f.format === 'badge')?.field ?? fields[1]?.field ?? '')
  const fixed = Array.isArray(c.options?.columns) ? (c.options!.columns as unknown[]).map(String) : null
  const cols = fixed ?? distinct(rows, statusField, 12).map(d => d.value)
  const move = c.actions.find(a => a.id === c.options?.moveActionId) ?? c.actions.find(a => a.on === 'row' && Object.values(a.inputs).some(v => v.includes('form.to')))
  const [dragging, setDragging] = useState<Row | null>(null)
  const [over, setOver] = useState<string | null>(null)
  const [moved, setMoved] = useState<Record<string, string>>({})
  const title = fields.find(f => f.field !== statusField) ?? fields[0]
  const rest = fields.filter(f => f.field !== statusField && f !== title).slice(0, 2)
  const statusOf = (r: Row, i: number) => moved[rowKey(r, i)] ?? String(read(r, statusField) ?? '—')
  return (
    <div className="flex gap-3 overflow-x-auto pb-2">
      {cols.map((col, ci) => {
        const items = rows.map((r, i) => ({ r, i })).filter(x => statusOf(x.r, x.i) === col)
        return (
          <div key={col}
            onDragOver={e => { if (move) { e.preventDefault(); setOver(col) } }}
            onDragLeave={() => setOver(o => (o === col ? null : o))}
            onDrop={async e => {
              e.preventDefault()
              setOver(null)
              if (!dragging || !move) return
              const idx = rows.indexOf(dragging)
              const key = rowKey(dragging, idx)
              const before = moved[key]
              setMoved(m => ({ ...m, [key]: col }))
              const ok = await run(c, move, { row: dragging, form: { to: col } })
              if (!ok) setMoved(m => { const n = { ...m }; if (before) n[key] = before; else delete n[key]; return n })
              setDragging(null)
            }}
            className={`min-w-[14rem] flex-1 shrink-0 rounded-[var(--mb-radius)] p-2 transition-colors ${over === col ? 'bg-[rgb(var(--mb-accent)/0.12)] ring-2 ring-[rgb(var(--mb-accent)/0.4)]' : 'bg-gray-50 dark:bg-gray-800/50'}`}>
            <p className="mb-2 flex items-center gap-1.5 px-1 text-xs font-semibold text-gray-600 dark:text-gray-300">
              <span className="h-2 w-2 rounded-full" style={{ background: colours[ci % colours.length] }} />{col}
              {c.variant === 'counts' && <span className="ml-auto rounded-full bg-white px-1.5 text-[10px] dark:bg-gray-900">{items.length}</span>}
            </p>
            <div className="space-y-2">
              {items.map(({ r, i }) => (
                <button key={rowKey(r, i)} type="button" draggable={!!move} onDragStart={() => setDragging(r)} onDragEnd={() => setDragging(null)}
                  onClick={() => onOpen(r)}
                  className={`block w-full rounded-[min(10px,var(--mb-radius))] border border-gray-200 bg-white p-2.5 text-left text-sm shadow-sm transition hover:shadow-md dark:border-gray-700 dark:bg-gray-900 ${move ? 'cursor-grab active:cursor-grabbing' : ''} ${dragging === r ? 'opacity-40' : ''}`}>
                  {title && <p className="font-medium text-gray-900 dark:text-gray-100"><Value row={r} f={title} /></p>}
                  {rest.map(f => <p key={f.field} className="mt-0.5 text-xs text-gray-500"><span className="text-gray-400">{f.label}: </span><Value row={r} f={f} /></p>)}
                </button>
              ))}
              {!items.length && <p className="px-1 py-3 text-center text-xs text-gray-400">{move ? 'Drop here' : 'Nothing here'}</p>}
            </div>
          </div>
        )
      })}
    </div>
  )
}

function Calendar({ c, rows, fields, onOpen }: { c: Component; rows: Row[]; fields: FieldRef[]; onOpen: (r: Row) => void }) {
  const dateField = String(c.options?.dateField ?? fields.find(f => f.format === 'date' || f.format === 'datetime')?.field ?? '')
  const title = fields.find(f => f.field !== dateField) ?? fields[0]
  const dated = rows.map(r => ({ r, d: new Date(String(read(r, dateField) ?? '')) })).filter(x => !Number.isNaN(x.d.getTime()))
  const [month, setMonth] = useState(() => {
    const first = dated.map(x => x.d).sort((a, b) => a.getTime() - b.getTime()).find(d => d >= new Date(new Date().toDateString())) ?? dated[0]?.d ?? new Date()
    return new Date(first.getFullYear(), first.getMonth(), 1)
  })
  if (!dateField) return <p className="text-sm text-gray-500">Pick the date field for this calendar.</p>
  if (c.variant !== 'month') {
    const byDay = group(dated.sort((a, b) => a.d.getTime() - b.d.getTime()).map(x => ({ ...x.r, __day: x.d.toDateString() })), '__day')
    return (
      <div className="space-y-3">
        {byDay.map(g => {
          const d = new Date(g.key)
          return (
            <div key={g.key} className="flex gap-3">
              <div className="w-12 shrink-0 text-center">
                <p className="text-[10px] uppercase text-gray-400">{d.toLocaleDateString('en-IN', { month: 'short' })}</p>
                <p className="text-xl font-semibold text-[rgb(var(--mb-accent))]">{d.getDate()}</p>
              </div>
              <div className="flex-1 space-y-1">
                {g.rows.map((r, i) => (
                  <button key={rowKey(r, i)} type="button" onClick={() => onOpen(r)}
                    className="block w-full rounded-lg border-l-4 border-[rgb(var(--mb-accent))] bg-gray-50 px-3 py-1.5 text-left text-sm transition hover:bg-[rgb(var(--mb-accent)/0.08)] dark:bg-gray-800/60">
                    {title ? <Value row={r} f={title} /> : null}
                  </button>
                ))}
              </div>
            </div>
          )
        })}
      </div>
    )
  }
  const start = new Date(month)
  start.setDate(1 - ((month.getDay() + 6) % 7))
  const days = Array.from({ length: 42 }, (_, i) => new Date(start.getFullYear(), start.getMonth(), start.getDate() + i))
  const today = new Date().toDateString()
  return (
    <div>
      <div className="mb-2 flex items-center justify-between">
        <button type="button" aria-label="Previous month" onClick={() => setMonth(m => new Date(m.getFullYear(), m.getMonth() - 1, 1))} className="rounded p-1 hover:bg-gray-100 dark:hover:bg-gray-800"><ChevronRight className="h-4 w-4 rotate-180" /></button>
        <p className="text-sm font-semibold">{month.toLocaleDateString('en-IN', { month: 'long', year: 'numeric' })}</p>
        <button type="button" aria-label="Next month" onClick={() => setMonth(m => new Date(m.getFullYear(), m.getMonth() + 1, 1))} className="rounded p-1 hover:bg-gray-100 dark:hover:bg-gray-800"><ChevronRight className="h-4 w-4" /></button>
      </div>
      <div className="grid grid-cols-7 gap-px overflow-hidden rounded-lg bg-gray-200 text-xs dark:bg-gray-800">
        {['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'].map(d => <div key={d} className="bg-gray-50 py-1 text-center font-medium text-gray-500 dark:bg-gray-900">{d}</div>)}
        {days.map(d => {
          const items = dated.filter(x => x.d.toDateString() === d.toDateString())
          return (
            <div key={d.toISOString()} className={`min-h-[4.5rem] bg-white p-1 dark:bg-gray-900 ${d.getMonth() !== month.getMonth() ? 'opacity-40' : ''}`}>
              <p className={`mb-0.5 text-right ${d.toDateString() === today ? 'font-bold text-[rgb(var(--mb-accent))]' : 'text-gray-500'}`}>{d.getDate()}</p>
              {items.slice(0, 3).map((x, i) => (
                <button key={i} type="button" onClick={() => onOpen(x.r)}
                  className="mb-0.5 block w-full truncate rounded bg-[rgb(var(--mb-accent)/0.12)] px-1 text-left text-[10px] text-[rgb(var(--mb-accent))] hover:bg-[rgb(var(--mb-accent)/0.22)]">
                  {title ? formatValue(read(x.r, title.field)) : '•'}
                </button>
              ))}
              {items.length > 3 && <p className="text-[10px] text-gray-400">+{items.length - 3} more</p>}
            </div>
          )
        })}
      </div>
    </div>
  )
}

function Tree({ c, rows, fields, onOpen }: { c: Component; rows: Row[]; fields: FieldRef[]; onOpen: (r: Row) => void }) {
  const idField = String(c.options?.idField ?? 'id')
  const parentField = String(c.options?.parentField ?? 'parentId')
  const title = fields[0]
  const children = useMemo(() => {
    const m = new Map<string, Row[]>()
    for (const r of rows) {
      const p = String(read(r, parentField) ?? '')
      m.set(p, [...(m.get(p) ?? []), r])
    }
    return m
  }, [rows, parentField])
  const ids = new Set(rows.map(r => String(read(r, idField) ?? '')))
  const roots = rows.filter(r => !ids.has(String(read(r, parentField) ?? '')))
  const [shut, setShut] = useState<Set<string>>(new Set())
  const Node = ({ r, depth }: { r: Row; depth: number }) => {
    const id = String(read(r, idField) ?? '')
    const kids = children.get(id) ?? []
    const isShut = shut.has(id)
    return (
      <li>
        <div className={`flex items-center gap-1 rounded-md py-1 pr-2 hover:bg-[rgb(var(--mb-accent)/0.05)] ${c.variant === 'outline' ? 'border-l border-gray-200 dark:border-gray-800' : ''}`} style={{ paddingLeft: depth * 16 + 4 }}>
          {kids.length ? (
            <button type="button" aria-label={isShut ? 'Open' : 'Close'} onClick={() => setShut(s => { const n = new Set(s); if (n.has(id)) n.delete(id); else n.add(id); return n })}
              className="rounded p-0.5 text-gray-400 hover:text-gray-700"><ChevronRight className={`h-3.5 w-3.5 transition-transform ${isShut ? '' : 'rotate-90'}`} /></button>
          ) : <span className="w-4.5 inline-block w-[18px]" />}
          <button type="button" onClick={() => onOpen(r)} className="flex-1 truncate text-left text-sm">{title ? <Value row={r} f={title} /> : id}</button>
          {kids.length > 0 && <span className="text-[10px] text-gray-400">{kids.length}</span>}
        </div>
        {!isShut && kids.length > 0 && <ul>{kids.map((k, i) => <Node key={rowKey(k, i)} r={k} depth={depth + 1} />)}</ul>}
      </li>
    )
  }
  return <ul>{roots.map((r, i) => <Node key={rowKey(r, i)} r={r} depth={0} />)}</ul>
}
