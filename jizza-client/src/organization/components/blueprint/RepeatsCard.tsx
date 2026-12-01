import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Plus, Repeat, Trash2 } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { Dialog } from '@/components/ui/Dialog'
import { LoadError } from '@/components/ui/EmptyState'
import { Field, fieldClass } from '@/components/ui/SlideOver'
import { Spinner } from '@/components/ui/Spinner'
import { Switch } from '@/components/ui/Switch'
import type { BlueprintField } from '@/organization/blueprintTypes'
import { dateText } from '@/organization/model/job'
import { emptyRepeat, EVERY_LABEL, formOfRepeat, relativeText, repeatInput, repeatProblem, scheduleText, type RepeatForm } from '@/organization/model/repeats'
import { orgKeys } from '@/organization/queryKeys'
import type { BlueprintRepeat, RepeatEvery } from '@/organization/templateTypes'
import { errorText } from '@/organization/useOrgActions'
import { useOrgAccess } from '@/organization/useOrgAccess'

const WEEKDAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']

/**
 * Jobs a blueprint posts by itself on a schedule (spec 2.11). Each is posted as the person who holds the "from" seat;
 * the seat choices are the caller's own. A repeat that came from a template starts off and needs its values first.
 */
export function RepeatsCard({ blueprintId, startForm, published }: { blueprintId: string; startForm: BlueprintField[]; published: boolean }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const qc = useQueryClient()
  const [editing, setEditing] = useState<{ id: string | null; form: RepeatForm } | null>(null)
  const list = useQuery({ queryKey: orgKeys.repeats(ws, blueprintId), queryFn: () => organizationApi.repeats(blueprintId), retry: false })
  const refresh = () => qc.invalidateQueries({ queryKey: orgKeys.repeats(ws, blueprintId) })
  const toggle = useMutation({
    mutationFn: (r: BlueprintRepeat) => organizationApi.updateRepeat(blueprintId, r.id, { ...repeatInput(formOfRepeat(r)), on: !r.on }),
    onSuccess: refresh,
  })
  const remove = useMutation({ mutationFn: (id: string) => organizationApi.deleteRepeat(blueprintId, id), onSuccess: refresh })
  const mySeats = useOrgAccess().data?.seats ?? []

  return (
    <section aria-label="Repeats" className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <div className="flex items-center gap-2">
        <h2 className="flex items-center gap-2 font-semibold text-gray-900 dark:text-gray-100"><Repeat className="h-4 w-4" aria-hidden="true" />Repeats</h2>
        <div className="flex-1" />
        {published && mySeats.length > 0 && (
          <Button size="sm" variant="secondary" onClick={() => setEditing({ id: null, form: emptyRepeat(mySeats[0].id) })}><Plus className="h-4 w-4" />New repeat</Button>
        )}
      </div>
      <p className="mb-2 text-sm text-gray-500 dark:text-gray-400">A job is posted for you on a schedule, as the holder of the seat you choose. If that seat is empty on the day, nothing is posted.</p>
      {!published && <p className="mb-2 text-xs text-gray-600 dark:text-gray-400">Publish the blueprint before adding a repeat.</p>}
      {list.isPending && <div role="status" className="py-3"><Spinner /><span className="sr-only">Loading repeats</span></div>}
      {list.isError && <LoadError what="the repeats" onRetry={() => void list.refetch()} />}
      {list.data && list.data.length === 0 && <p className="text-sm text-gray-500 dark:text-gray-400">No repeats yet.</p>}
      {list.data && list.data.length > 0 && (
        <ul aria-label="Repeats of this blueprint" className="divide-y divide-gray-100 dark:divide-gray-800">
          {list.data.map(r => (
            <li key={r.id} className="flex flex-wrap items-center gap-3 py-2 text-sm">
              <div className="min-w-0 flex-1">
                <p className="truncate font-medium text-gray-900 dark:text-gray-100">{r.title} {r.templateOrigin && <Badge variant="info">From a template</Badge>}</p>
                <p className="text-xs text-gray-600 dark:text-gray-400">
                  {scheduleText(r.schedule)}, from {r.fromSeatTitle ?? 'a seat'}{r.fromHolder ? ` (${r.fromHolder})` : ' (empty)'}.
                  {r.on && r.nextAt ? ` Next: ${dateText(r.nextAt.slice(0, 10))}.` : ' Off.'}
                  {r.lastPostedAt ? ` Last posted ${dateText(r.lastPostedAt.slice(0, 10))}.` : ''}
                </p>
              </div>
              <Switch checked={r.on} label={`${r.title} on`} disabled={toggle.isPending} onChange={() => toggle.mutate(r)} />
              <Button size="sm" variant="ghost" onClick={() => setEditing({ id: r.id, form: formOfRepeat(r) })}>Edit</Button>
              <Button size="sm" variant="ghost" aria-label={`Delete ${r.title}`} loading={remove.isPending && remove.variables === r.id} onClick={() => remove.mutate(r.id)}><Trash2 className="h-4 w-4" /></Button>
            </li>
          ))}
        </ul>
      )}
      {(toggle.error || remove.error) && <p role="alert" className="mt-2 text-sm text-red-600 dark:text-red-400">{errorText(toggle.error ?? remove.error)}</p>}
      {editing && (
        <RepeatDialog blueprintId={blueprintId} id={editing.id} initial={editing.form} startForm={startForm}
          seats={mySeats.map(s => ({ id: s.id, label: s.unitName ? `${s.title} in ${s.unitName}` : s.title }))}
          currentSeat={list.data?.find(r => r.id === editing.id)}
          onClose={() => setEditing(null)} onSaved={() => { setEditing(null); void refresh() }} />
      )}
    </section>
  )
}

function RepeatDialog({ blueprintId, id, initial, startForm, seats, currentSeat, onClose, onSaved }: {
  blueprintId: string; id: string | null; initial: RepeatForm; startForm: BlueprintField[]
  seats: { id: string; label: string }[]; currentSeat: BlueprintRepeat | undefined; onClose: () => void; onSaved: () => void
}) {
  const [form, setForm] = useState(initial)
  const set = (patch: Partial<RepeatForm>) => setForm(f => ({ ...f, ...patch }))
  const save = useMutation({
    mutationFn: () => (id ? organizationApi.updateRepeat(blueprintId, id, repeatInput(form)) : organizationApi.createRepeat(blueprintId, repeatInput(form))),
    onSuccess: onSaved,
  })
  const required = startForm.filter(f => f.required).map(f => f.label)
  const requiredKeys = startForm.filter(f => f.required).map(f => f.key)
  const problem = repeatProblem(form, requiredKeys)
  const hasSeat = seats.some(s => s.id === form.fromSeatId)
  const seatChoices = hasSeat || !currentSeat ? seats : [{ id: form.fromSeatId, label: currentSeat.fromSeatTitle ?? 'Another seat' }, ...seats]

  return (
    <Dialog open size="lg" title={id ? 'Edit repeat' : 'New repeat'} onClose={onClose}
      description={required.length ? `Needed before it can be switched on: ${required.join(', ')}.` : undefined}>
      <form className="space-y-3" onSubmit={e => { e.preventDefault(); if (!problem) save.mutate() }}>
        <Field label="Title of each job"><input className={fieldClass} value={form.title} onChange={e => set({ title: e.target.value })} /></Field>
        <div className="grid grid-cols-2 gap-3">
          <Field label="How often">
            <select className={fieldClass} value={form.every} onChange={e => set({ every: e.target.value as RepeatEvery, day: 1 })}>
              {(Object.keys(EVERY_LABEL) as RepeatEvery[]).map(k => <option key={k} value={k}>{EVERY_LABEL[k]}</option>)}
            </select>
          </Field>
          {form.every === 'weekly' && (
            <Field label="On"><select className={fieldClass} value={form.day} onChange={e => set({ day: Number(e.target.value) })}>
              {WEEKDAYS.map((d, i) => <option key={d} value={i + 1}>{d}</option>)}</select></Field>
          )}
          {form.every === 'monthly' && (
            <Field label="Day of the month"><input type="number" min={1} max={31} className={fieldClass} value={form.day} onChange={e => set({ day: Number(e.target.value) })} /></Field>
          )}
        </div>
        <Field label="Post it from" hint="Only your own seats.">
          <select className={fieldClass} value={form.fromSeatId} onChange={e => set({ fromSeatId: e.target.value })}>
            {seatChoices.map(s => <option key={s.id} value={s.id}>{s.label}</option>)}
          </select>
        </Field>
        {startForm.length > 0 && (
          <fieldset className="space-y-2">
            <legend className="text-sm font-medium text-gray-700 dark:text-gray-300">Start form</legend>
            {startForm.map(f => {
              const v = form.startValues[f.key]
              const rel = relativeText(v)
              const setValue = (nv: RepeatForm['startValues'][string]) => set({ startValues: { ...form.startValues, [f.key]: nv } })
              return (
                <div key={f.key}>
                  <Field label={`${f.label}${f.required ? ' *' : ''}`}>
                    {f.type === 'date' && rel !== null
                      ? <input type="number" min={0} className={fieldClass} aria-label={`${f.label}, days after posting`} value={(v as { daysAfterPosting: number }).daysAfterPosting} onChange={e => setValue({ daysAfterPosting: Number(e.target.value) })} />
                      : f.type === 'date'
                        ? <input type="date" className={fieldClass} value={typeof v === 'string' ? v : ''} onChange={e => setValue(e.target.value)} />
                        : <input className={fieldClass} value={typeof v === 'string' ? v : ''} onChange={e => setValue(e.target.value)} />}
                  </Field>
                  {f.type === 'date' && (
                    <label className="mt-1 flex items-center gap-2 text-xs text-gray-600 dark:text-gray-400">
                      <input type="checkbox" checked={rel !== null} onChange={e => setValue(e.target.checked ? { daysAfterPosting: 7 } : '')} />
                      A number of days after the job is posted{rel ? ` (${rel})` : ''}
                    </label>
                  )}
                </div>
              )
            })}
          </fieldset>
        )}
        <div className="flex items-center gap-3">
          <Switch checked={form.on} label="Switched on" onChange={v => set({ on: v })} />
          <span className="text-sm text-gray-800 dark:text-gray-200">{form.on ? 'On' : 'Off'}</span>
        </div>
        {form.on && problem && <p role="note" className="text-sm text-amber-700 dark:text-amber-400">{problem}</p>}
        {!form.on && problem && form.title.trim() === '' && <p role="note" className="text-sm text-amber-700 dark:text-amber-400">{problem}</p>}
        {save.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(save.error)}</p>}
        <div className="flex justify-end gap-2">
          <Button type="button" variant="secondary" onClick={onClose}>Cancel</Button>
          <Button type="submit" loading={save.isPending} disabled={problem !== null}>Save</Button>
        </div>
      </form>
    </Dialog>
  )
}
