import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CalendarClock, ListTodo, RefreshCw, Trash2 } from 'lucide-react'
import { catoApi, type ActionItem, type CatoRow, type MeetingPrep } from '@/api/cato'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { SelectField, TextField } from '@/portfolio/components/Fields'
import { LoadFailed, Panel } from '@/portfolio/components/Panel'
import { SkeletonRows } from '@/portfolio/components/SkeletonRows'
import { errorText } from '@/vita/data'
import { choiceLabel } from './form'
import type { WorkView } from './nav'
import { catoKeys } from './queryKeys'
import { RecordList } from './WorkTab'

const TODAY = () => new Date(Date.now() + 330 * 60_000).toISOString().slice(0, 10)

// ── People ────────────────────────────────────────────────────────────────────

/** Work contacts (spec 4.2 item 11), each with the times the user was in touch. */
export function PeopleView({ view }: { view: WorkView }) {
  return <RecordList view={view} path="contacts" detail={c => <ContactDetail contact={c} />} />
}

function ContactDetail({ contact }: { contact: CatoRow }) {
  const qc = useQueryClient()
  const touches = useQuery({ queryKey: catoKeys.list('contact-touches'), queryFn: () => catoApi.list('contact-touches') })
  const [kind, setKind] = useState('meeting')
  const [note, setNote] = useState('')
  const [onDate, setOnDate] = useState(TODAY())
  const add = useMutation({
    mutationFn: () => catoApi.create('contact-touches', { contactId: contact.id, kind, onDate, note: note.trim() || null }),
    onSuccess: () => { setNote(''); qc.invalidateQueries({ queryKey: catoKeys.all }) },
  })
  const mine = (touches.data ?? []).filter(t => t.contactId === contact.id)
    .sort((a, b) => String(b.onDate).localeCompare(String(a.onDate)))
  return (
    <div className="flex flex-col gap-2 text-sm">
      {typeof contact.notes === 'string' && <p className="text-gray-600 dark:text-gray-300">{contact.notes}</p>}
      {mine.length > 0 && (
        <ol aria-label="Times in touch" className="flex flex-col gap-1 border-l-2 border-gray-200 pl-3 dark:border-gray-700">
          {mine.map(t => (
            <li key={t.id}><span className="text-gray-500 dark:text-gray-400">{String(t.onDate)}</span> {choiceLabel(String(t.kind))}{t.note ? `: ${String(t.note)}` : ''}</li>
          ))}
        </ol>
      )}
      <form className="flex flex-wrap items-end gap-2" onSubmit={e => { e.preventDefault(); add.mutate() }}>
        <SelectField label="In touch by" value={kind} onChange={setKind}
          options={['meeting', 'call', 'message', 'email', 'other'].map(k => ({ value: k, label: choiceLabel(k) }))} />
        <TextField label="On" type="date" value={onDate} onChange={setOnDate} />
        <TextField label="Note (optional)" value={note} onChange={setNote} maxLength={2000} />
        <Button size="sm" type="submit" loading={add.isPending}>Log</Button>
      </form>
      {add.error && <p role="alert" className="text-red-600 dark:text-red-400">{errorText(add.error, 'Could not log it.')}</p>}
    </div>
  )
}

// ── Meetings ──────────────────────────────────────────────────────────────────

/** Meetings from the calendar connector or added by hand, with the user's notes and action items. */
export function MeetingsView({ view }: { view: WorkView }) {
  const qc = useQueryClient()
  const sync = useMutation({
    mutationFn: catoApi.syncMeetings,
    onSuccess: () => qc.invalidateQueries({ queryKey: catoKeys.list('meetings') }),
  })
  return (
    <>
      <Panel title="Calendar" action={<Button size="sm" variant="secondary" loading={sync.isPending} onClick={() => sync.mutate()}><RefreshCw className="h-3.5 w-3.5" /> Read my calendar</Button>}>
        <p className="text-xs text-gray-500 dark:text-gray-400">Cato reads this week's meetings from your calendar connector every morning: times, titles and who is invited. It never accepts, declines or changes an event. Notes and action items are yours.</p>
        {sync.data && (
          <p role="status" className="text-sm">
            {sync.data.calendars === 0 ? 'No calendar is connected. Add Google Calendar on Connectors to bring meetings in.'
              : `${sync.data.added} new, ${sync.data.updated} changed.`}
            {sync.data.problems.length > 0 && ` ${sync.data.problems.join(' ')}`}
          </p>
        )}
        {sync.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(sync.error, 'Could not read the calendar.')}</p>}
      </Panel>
      <RecordList view={view} path="meetings" detail={m => <MeetingDetail meeting={m} />} />
    </>
  )
}

function MeetingDetail({ meeting }: { meeting: CatoRow }) {
  const qc = useQueryClient()
  const items = (Array.isArray(meeting.actionItems) ? meeting.actionItems : []) as ActionItem[]
  const [text, setText] = useState('')
  const [due, setDue] = useState('')
  const [showPrep, setShowPrep] = useState(false)
  const refresh = () => qc.invalidateQueries({ queryKey: catoKeys.list('meetings') })
  const add = useMutation({ mutationFn: () => catoApi.addActionItem(meeting.id, { text: text.trim(), due: due || undefined }), onSuccess: () => { setText(''); setDue(''); refresh() } })
  const toggle = useMutation({ mutationFn: (i: ActionItem) => catoApi.updateActionItem(meeting.id, i.id, { done: !i.done }), onSuccess: refresh })
  const remove = useMutation({ mutationFn: (i: ActionItem) => catoApi.removeActionItem(meeting.id, i.id), onSuccess: refresh })
  const task = useMutation({ mutationFn: (i: ActionItem) => catoApi.actionItemTask(meeting.id, i.id), onSuccess: refresh })
  const decisions = Array.isArray(meeting.decisions) ? meeting.decisions.map(String) : []
  const error = add.error ?? toggle.error ?? remove.error ?? task.error
  return (
    <div className="flex flex-col gap-3 text-sm">
      {typeof meeting.agenda === 'string' && <p><span className="font-medium">Agenda:</span> {meeting.agenda}</p>}
      {typeof meeting.notes === 'string' && <p className="whitespace-pre-wrap">{meeting.notes}</p>}
      {decisions.length > 0 && <div><p className="font-medium">Decisions</p><ul className="list-disc pl-5">{decisions.map(d => <li key={d}>{d}</li>)}</ul></div>}
      <div>
        <p className="font-medium">Action items</p>
        {items.length === 0 && <p className="text-gray-500 dark:text-gray-400">None yet.</p>}
        <ul className="flex flex-col gap-1">
          {items.map(i => (
            <li key={i.id} className="flex items-center gap-2">
              <input type="checkbox" checked={i.done} aria-label={`Done: ${i.text}`} onChange={() => toggle.mutate(i)} />
              <span className={i.done ? 'text-gray-400 line-through' : ''}>{i.text}</span>
              {i.due && <span className="text-xs text-gray-500">by {i.due}</span>}
              {i.taskId ? <Badge variant="info">Task</Badge> : !i.done && (
                <button type="button" onClick={() => task.mutate(i)} className="inline-flex items-center gap-1 rounded px-1 text-xs text-[rgb(var(--agent-professional))] hover:underline">
                  <ListTodo className="h-3.5 w-3.5" aria-hidden />Make a task
                </button>
              )}
              <button type="button" aria-label={`Delete ${i.text}`} onClick={() => remove.mutate(i)} className="ml-auto rounded p-1 text-gray-400 hover:text-red-600"><Trash2 className="h-3.5 w-3.5" /></button>
            </li>
          ))}
        </ul>
        <form className="mt-2 flex flex-wrap items-end gap-2" onSubmit={e => { e.preventDefault(); if (text.trim()) add.mutate() }}>
          <TextField label="Add an action item" value={text} onChange={setText} maxLength={300} />
          <TextField label="Due (optional)" type="date" value={due} onChange={setDue} />
          <Button size="sm" type="submit" disabled={!text.trim()} loading={add.isPending}>Add</Button>
        </form>
        <p className="mt-1 text-xs text-gray-500 dark:text-gray-400">A task makes Cato remind you at 9 AM on its due date (tomorrow when it has none).</p>
      </div>
      {error && <p role="alert" className="text-red-600 dark:text-red-400">{errorText(error, 'Could not change the action items.')}</p>}
      <div><Button size="sm" variant="secondary" onClick={() => setShowPrep(!showPrep)}><CalendarClock className="h-3.5 w-3.5" /> {showPrep ? 'Hide prep' : 'Meeting prep'}</Button></div>
      {showPrep && <MeetingPrepPanel id={meeting.id} />}
    </div>
  )
}

function MeetingPrepPanel({ id }: { id: string }) {
  const { data, isLoading, isError, refetch } = useQuery({ queryKey: catoKeys.meetingPrep(id), queryFn: () => catoApi.meetingPrep(id) })
  if (isLoading) return <SkeletonRows rows={2} />
  if (isError || !data) return <LoadFailed text="Couldn't build the prep." onRetry={() => refetch()} />
  return <MeetingPrepView prep={data} />
}

export function MeetingPrepView({ prep }: { prep: MeetingPrep }) {
  return (
    <div className="flex flex-col gap-2 rounded-xl border border-gray-200 p-3 dark:border-gray-700">
      <p className="font-medium">Who is coming</p>
      {prep.people.length === 0 && <p className="text-gray-500 dark:text-gray-400">No attendees listed.</p>}
      <ul className="flex flex-col gap-1">
        {prep.people.map((p, i) => (
          <li key={p.contactId ?? `${p.name}-${i}`}>
            <span className="font-medium">{p.name}</span>
            {p.known ? ` · ${[p.role, p.company, p.relation ? choiceLabel(p.relation) : ''].filter(Boolean).join(' · ')}` : ' · not in your People'}
            {p.lastNote && <span className="block text-xs text-gray-600 dark:text-gray-300">Last note{p.lastNote.on ? ` (${p.lastNote.on})` : ''}: {p.lastNote.note}</span>}
          </li>
        ))}
      </ul>
      {prep.openActionItems.length > 0 && (
        <div>
          <p className="font-medium">Still open with them</p>
          <ul className="list-disc pl-5">{prep.openActionItems.map((a, i) => <li key={i}>{a.text} <span className="text-xs text-gray-500">({a.from}{a.due ? `, by ${a.due}` : ''})</span></li>)}</ul>
        </div>
      )}
      {prep.project && <p><span className="font-medium">Project:</span> {prep.project.name}{prep.project.outcome ? `: ${prep.project.outcome}` : ''}</p>}
    </div>
  )
}
