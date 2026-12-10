import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Database, GripVertical, KeyRound, Lock, Plus, Trash2 } from 'lucide-react'
import { agentsApi } from '@/api/agents'
import { recordTypesApi, type FieldKind, type RecordField, type RecordType } from '@/api/modules'
import { ApiError } from '@/lib/api'
import { Button } from '@/components/ui/Button'
import { EmptyState } from '@/components/ui/EmptyState'
import { confirmAction } from '@/components/ui/confirm'
import { formatValue, labelOf } from '../logic'
import type { Format, Row } from '../types'
import { moduleKeys } from '../hooks'

export const FIELD_KINDS: { kind: FieldKind; label: string }[] = [
  { kind: 'text', label: 'Text' }, { kind: 'longtext', label: 'Long text' }, { kind: 'number', label: 'Number' },
  { kind: 'money', label: 'Money' }, { kind: 'percent', label: 'Percent' }, { kind: 'date', label: 'Date' },
  { kind: 'datetime', label: 'Date and time' }, { kind: 'boolean', label: 'Yes or no' }, { kind: 'choice', label: 'Pick one' },
  { kind: 'email', label: 'Email' }, { kind: 'url', label: 'Web address' }, { kind: 'phone', label: 'Phone' },
]

const CLASS_WORDS: Record<RecordType['classification'], string> = {
  PUBLIC: 'Anyone may see', INTERNAL: 'Me and people I share with', CONFIDENTIAL: 'Sensitive', RESTRICTED: 'Very sensitive',
}

export function kindFormat(kind: string): Format {
  switch (kind) {
    case 'number': return 'number'
    case 'money': return 'money'
    case 'percent': return 'percent'
    case 'date': return 'date'
    case 'datetime': return 'datetime'
    case 'boolean': return 'boolean'
    case 'email': return 'email'
    case 'url': return 'url'
    case 'choice': return 'badge'
    default: return 'text'
  }
}

/**
 * Lists Jizza keeps (decision D5): a record type is the shape of one kind of thing (a Lead, a Book);
 * Jizza stores its rows when no tool has them. Agents read and add rows through their tools too.
 */
export function RecordTypesPanel() {
  const qc = useQueryClient()
  const types = useQuery({ queryKey: moduleKeys.recordTypes, queryFn: recordTypesApi.list })
  const agents = useQuery({ queryKey: ['agents'], queryFn: () => agentsApi.list() })
  const [open, setOpen] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const jizza = agents.data?.find(a => a.orchestrator)
  const create = useMutation({
    mutationFn: () => recordTypesApi.create({
      agentId: jizza?.id, name: 'New list', fields: [{ name: 'name', label: 'Name', kind: 'text', required: true }], storesRows: true,
    }),
    onSuccess: t => { void qc.invalidateQueries({ queryKey: moduleKeys.recordTypes }); setOpen(t.id) },
    onError: e => setError(e instanceof ApiError ? e.message : 'Could not make the list'),
  })
  const current = types.data?.find(t => t.id === open) ?? types.data?.[0]
  if (types.isLoading) return <div className="h-40 animate-pulse rounded-xl bg-gray-100 dark:bg-gray-800" />
  if (!types.data?.length) {
    return <EmptyState icon={Database} title="No lists yet"
      description="A list is for things no tool keeps for you: leads, books to read, gifts to buy. Jizza stores the rows; your pages and agents use them."
      action={{ label: 'New list', onClick: () => create.mutate() }} />
  }
  return (
    <div className="grid gap-5 lg:grid-cols-[14rem_1fr]">
      <aside className="space-y-1">
        {types.data.map(t => (
          <button key={t.id} type="button" onClick={() => setOpen(t.id)}
            className={`flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-sm transition ${current?.id === t.id ? 'bg-brand-50 font-medium text-brand-700 dark:bg-brand-900/30 dark:text-brand-200' : 'hover:bg-gray-50 dark:hover:bg-gray-800'}`}>
            <Database className="h-4 w-4 shrink-0" /><span className="flex-1 truncate">{t.name}</span>
            <span className="text-xs text-gray-400">{t.rows}</span>
          </button>
        ))}
        <button type="button" onClick={() => create.mutate()} className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-sm text-gray-500 hover:bg-gray-50 hover:text-brand-700 dark:hover:bg-gray-800"><Plus className="h-4 w-4" />New list</button>
        {error && <p className="px-3 text-xs text-red-600">{error}</p>}
      </aside>
      {current && <TypeEditor key={current.id} t={current} />}
    </div>
  )
}

function TypeEditor({ t }: { t: RecordType }) {
  const qc = useQueryClient()
  const [name, setName] = useState(t.name)
  const [description, setDescription] = useState(t.description ?? '')
  const [fields, setFields] = useState<RecordField[]>(t.fields)
  const [keys, setKeys] = useState<string[]>(t.keyFields)
  const [cls, setCls] = useState(t.classification)
  const [drag, setDrag] = useState<number | null>(null)
  const dirty = name !== t.name || description !== (t.description ?? '') || JSON.stringify(fields) !== JSON.stringify(t.fields)
    || JSON.stringify(keys) !== JSON.stringify(t.keyFields) || cls !== t.classification
  const save = useMutation({
    mutationFn: () => recordTypesApi.update(t.id, { name, description, fields, keyFields: keys, classification: cls }),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: moduleKeys.recordTypes }); void qc.invalidateQueries({ queryKey: moduleKeys.rows(t.id) }) },
  })
  const remove = useMutation({
    mutationFn: () => recordTypesApi.remove(t.id),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: moduleKeys.recordTypes }) },
  })
  const setField = (i: number, patch: Partial<RecordField>) => setFields(fs => fs.map((f, j) => (j === i ? { ...f, ...patch } : f)))
  return (
    <div className="space-y-5">
      <div className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
        <div className="flex flex-wrap items-start gap-3">
          <div className="min-w-0 flex-1 space-y-2">
            <input value={name} onChange={e => setName(e.target.value)} aria-label="List name"
              className="w-full border-0 bg-transparent p-0 text-lg font-semibold focus:ring-0" />
            <input value={description} onChange={e => setDescription(e.target.value)} placeholder="What this list is for (helps Jizza understand it)"
              className="w-full border-0 bg-transparent p-0 text-sm text-gray-500 focus:ring-0" />
            <p className="text-xs text-gray-400">Kept by {t.agentName}</p>
          </div>
          <label className="flex items-center gap-1.5 text-xs text-gray-500">
            <Lock className="h-3.5 w-3.5" />
            <select value={cls} onChange={e => setCls(e.target.value as RecordType['classification'])} className="rounded-md border-gray-200 py-1 text-xs dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20">
              {Object.entries(CLASS_WORDS).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </label>
        </div>
        <ul className="mt-4 space-y-1.5">
          {fields.map((f, i) => (
            <li key={i} draggable onDragStart={() => setDrag(i)} onDragEnd={() => setDrag(null)}
              onDragOver={e => { e.preventDefault(); if (drag != null && drag !== i) { setFields(fs => { const n = [...fs]; const [x] = n.splice(drag, 1); n.splice(i, 0, x); return n }); setDrag(i) } }}
              className={`flex flex-wrap items-center gap-2 rounded-lg border border-gray-100 bg-gray-50/60 px-2 py-1.5 transition dark:border-gray-800 dark:bg-gray-800/40 ${drag === i ? 'opacity-50' : ''}`}>
              <GripVertical className="h-4 w-4 cursor-grab text-gray-300" />
              <input value={f.label} onChange={e => setField(i, { label: e.target.value })} aria-label="Field label" className="min-w-[8rem] flex-1 rounded-md border-gray-200 py-1 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20" />
              <select value={f.kind} onChange={e => setField(i, { kind: e.target.value as FieldKind })} aria-label="Kind" className="rounded-md border-gray-200 py-1 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20">
                {FIELD_KINDS.map(k => <option key={k.kind} value={k.kind}>{k.label}</option>)}
              </select>
              {f.kind === 'choice' && (
                <input value={(f.options ?? []).join(', ')} onChange={e => setField(i, { options: e.target.value.split(',').map(s => s.trim()).filter(Boolean) })}
                  placeholder="new, won, lost" aria-label="Choices" className="w-40 rounded-md border-gray-200 py-1 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20" />
              )}
              <label className="flex items-center gap-1 text-xs text-gray-500"><input type="checkbox" checked={!!f.required} onChange={e => setField(i, { required: e.target.checked })} className="rounded" />Needed</label>
              <button type="button" title="Rows with the same value here are the same row" onClick={() => setKeys(k => (k.includes(f.name) ? k.filter(x => x !== f.name) : [...k, f.name]))}
                className={`rounded p-1 ${keys.includes(f.name) ? 'text-amber-600' : 'text-gray-300 hover:text-gray-500'}`} aria-pressed={keys.includes(f.name)} aria-label="Use as the key"><KeyRound className="h-4 w-4" /></button>
              <button type="button" aria-label="Remove field" onClick={() => setFields(fs => fs.filter((_, j) => j !== i))} className="rounded p-1 text-gray-300 hover:text-red-500"><Trash2 className="h-4 w-4" /></button>
            </li>
          ))}
        </ul>
        <div className="mt-3 flex flex-wrap items-center gap-2">
          <Button size="sm" variant="ghost" onClick={() => {
            const n = fields.length + 1
            setFields(fs => [...fs, { name: `field${n}`, label: `Field ${n}`, kind: 'text' }])
          }}><Plus className="h-4 w-4" />Add a field</Button>
          <div className="ml-auto flex gap-2">
            <Button size="sm" variant="ghost" onClick={async () => { if (await confirmAction(`Delete ${t.name} and its ${t.rows} rows?`, { danger: true, confirmLabel: 'Delete' })) remove.mutate() }}><Trash2 className="h-4 w-4" />Delete list</Button>
            <Button size="sm" disabled={!dirty} loading={save.isPending} onClick={() => save.mutate()}>Save</Button>
          </div>
        </div>
        {save.error && <p className="mt-2 text-sm text-red-600">{save.error instanceof ApiError ? save.error.message : 'Could not save'}</p>}
      </div>
      {t.storesRows && <RowsGrid t={t} />}
    </div>
  )
}

/** The rows, editable in place: click a cell to change it; the last line adds a row. */
function RowsGrid({ t }: { t: RecordType }) {
  const qc = useQueryClient()
  const rows = useQuery({ queryKey: moduleKeys.rows(t.id), queryFn: () => recordTypesApi.rows(t.id) })
  const [editing, setEditing] = useState<{ id: string; field: string } | null>(null)
  const [draft, setDraft] = useState<Row>({})
  const [error, setError] = useState<string | null>(null)
  const done = () => { void qc.invalidateQueries({ queryKey: moduleKeys.rows(t.id) }); void qc.invalidateQueries({ queryKey: moduleKeys.recordTypes }); setError(null) }
  const fail = (e: unknown) => setError(e instanceof ApiError ? e.message : 'That did not work')
  const update = useMutation({ mutationFn: ({ id, row }: { id: string; row: Row }) => recordTypesApi.updateRow(t.id, id, row), onSuccess: done, onError: fail })
  const add = useMutation({ mutationFn: () => recordTypesApi.addRow(t.id, draft), onSuccess: () => { setDraft({}); done() }, onError: fail })
  const del = useMutation({ mutationFn: (id: string) => recordTypesApi.removeRow(t.id, id), onSuccess: done, onError: fail })
  return (
    <div className="overflow-x-auto rounded-xl border border-gray-200 bg-white dark:border-gray-800 dark:bg-gray-900">
      <table className="w-full text-sm">
        <thead><tr className="border-b border-gray-100 text-left text-xs text-gray-500 dark:border-gray-800">
          {t.fields.map(f => <th key={f.name} className="px-3 py-2 font-medium">{f.label}</th>)}<th className="w-10" />
        </tr></thead>
        <tbody>
          {(rows.data ?? []).map(r => {
            const id = String(r._id)
            return (
              <tr key={id} className="group border-b border-gray-50 hover:bg-gray-50/60 dark:border-gray-800 dark:hover:bg-gray-800/40">
                {t.fields.map(f => (
                  <td key={f.name} className="px-3 py-1.5" onClick={() => setEditing({ id, field: f.name })}>
                    {editing?.id === id && editing.field === f.name
                      ? <CellInput f={f} value={r[f.name]} onDone={v => { setEditing(null); if (v !== r[f.name]) update.mutate({ id, row: { [f.name]: v } }) }} />
                      : <span className="block min-h-[1.25rem] cursor-text rounded px-1 hover:ring-1 hover:ring-gray-200 dark:hover:ring-gray-700">{formatValue(r[f.name], kindFormat(f.kind))}</span>}
                  </td>
                ))}
                <td className="px-2"><button type="button" aria-label="Delete row" onClick={() => del.mutate(id)} className="rounded p-1 text-gray-300 opacity-0 transition hover:text-red-500 group-hover:opacity-100"><Trash2 className="h-3.5 w-3.5" /></button></td>
              </tr>
            )
          })}
          <tr className="bg-gray-50/50 dark:bg-gray-800/30">
            {t.fields.map(f => (
              <td key={f.name} className="px-2 py-1.5">
                <input value={String(draft[f.name] ?? '')} placeholder={labelOf(f.label)}
                  onChange={e => setDraft(d => ({ ...d, [f.name]: e.target.value }))}
                  onKeyDown={e => { if (e.key === 'Enter') add.mutate() }}
                  type={['number', 'money', 'percent'].includes(f.kind) ? 'number' : f.kind === 'date' ? 'date' : 'text'}
                  className="w-full rounded-md border-gray-200 py-1 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20" />
              </td>
            ))}
            <td className="px-2"><button type="button" aria-label="Add row" onClick={() => add.mutate()} className="rounded-md bg-brand-500 p-1 text-white hover:bg-brand-600"><Plus className="h-4 w-4" /></button></td>
          </tr>
        </tbody>
      </table>
      {error && <p className="px-3 py-2 text-sm text-red-600">{error}</p>}
    </div>
  )
}

function CellInput({ f, value, onDone }: { f: RecordField; value: unknown; onDone: (v: unknown) => void }) {
  const [v, setV] = useState(String(value ?? ''))
  useEffect(() => setV(String(value ?? '')), [value])
  if (f.kind === 'choice' && f.options?.length) {
    return <select autoFocus value={v} onChange={e => onDone(e.target.value)} onBlur={() => onDone(v)} className="w-full rounded-md border-gray-200 py-0.5 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20">
      <option value="" />{f.options.map(o => <option key={o}>{o}</option>)}</select>
  }
  if (f.kind === 'boolean') return <input autoFocus type="checkbox" checked={value === true} onChange={e => onDone(e.target.checked)} onBlur={() => onDone(value)} />
  return <input autoFocus value={v} onChange={e => setV(e.target.value)} onBlur={() => onDone(v)}
    onKeyDown={e => { if (e.key === 'Enter') onDone(v); if (e.key === 'Escape') onDone(value) }}
    type={['number', 'money', 'percent'].includes(f.kind) ? 'number' : f.kind === 'date' ? 'date' : 'text'}
    className="w-full rounded-md border-brand-300 py-0.5 text-sm ring-2 ring-brand-500/20 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20" />
}
