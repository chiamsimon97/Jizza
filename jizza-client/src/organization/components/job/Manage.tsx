import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ban, Flag, Repeat, Send, UserPlus, UserRoundCog } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { fieldClass } from '@/components/ui/SlideOver'
import type { CloseReason, JobView, Priority } from '@/organization/jobTypes'
import { CLOSE_REASONS, PRIORITIES, sentBackToStart } from '@/organization/model/job'
import { initialValues, toPayload, validate, type FormValues } from '@/organization/model/returns'
import { orgKeys } from '@/organization/queryKeys'
import { errorText } from '@/organization/useOrgActions'
import type { useJobMutations } from '@/organization/useJobMutations'
import type { OrgMember, OrgSeat } from '@/organization/types'
import { FieldInput } from './FieldInput'
import { Disclosure } from './StageActions'
import { Callout, SectionCard } from './parts'

type Mutations = ReturnType<typeof useJobMutations>

const err = (e: unknown) => (e ? <p role="alert" className="mt-1 text-sm text-red-600 dark:text-red-400">{errorText(e)}</p> : null)

function PriorityForm({ view, m }: { view: JobView; m: Mutations }) {
  const [priority, setPriority] = useState<Priority>(view.priority)
  const [wantedBy, setWantedBy] = useState(view.wantedBy ?? '')
  const changed = priority !== view.priority || wantedBy !== (view.wantedBy ?? '')
  return (
    <form className="space-y-2" onSubmit={e => {
      e.preventDefault()
      m.update.mutate({ ...(priority !== view.priority ? { priority } : {}), ...(wantedBy && wantedBy !== (view.wantedBy ?? '') ? { wantedBy } : {}) })
    }}>
      <div className="grid gap-2 sm:grid-cols-2">
        <div className="flex flex-col gap-1">
          <label htmlFor="job-priority" className="text-sm font-medium text-gray-700 dark:text-gray-300">Priority</label>
          <select id="job-priority" className={fieldClass} value={priority} onChange={e => setPriority(e.target.value as Priority)}>
            {PRIORITIES.map(p => <option key={p.value} value={p.value}>{p.label}</option>)}
          </select>
        </div>
        <div className="flex flex-col gap-1">
          <label htmlFor="job-wanted" className="text-sm font-medium text-gray-700 dark:text-gray-300">Wanted by</label>
          <input id="job-wanted" type="date" className={fieldClass} value={wantedBy} onChange={e => setWantedBy(e.target.value)} />
        </div>
      </div>
      <Button type="submit" size="sm" variant="secondary" disabled={!changed} loading={m.update.isPending}>Save changes</Button>
      {err(m.update.error)}
    </form>
  )
}

function CancelForm({ view, m, withdrawOnly }: { view: JobView; m: Mutations; withdrawOnly: boolean }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const [reason, setReason] = useState<CloseReason | ''>(withdrawOnly ? 'withdrawn' : '')
  const [note, setNote] = useState('')
  const [duplicateOf, setDuplicateOf] = useState('')
  const others = useQuery({
    queryKey: orgKeys.jobList(ws, { status: 'all', picker: true }),
    queryFn: () => organizationApi.jobs({ status: 'all', limit: 100 }),
    enabled: reason === 'duplicate',
    retry: false,
  })
  const ready = reason !== '' && (reason !== 'duplicate' || duplicateOf !== '')
  const choices = withdrawOnly ? CLOSE_REASONS.filter(r => r.value === 'withdrawn') : CLOSE_REASONS
  return (
    <form className="space-y-2" onSubmit={e => {
      e.preventDefault()
      if (ready) m.update.mutate({ cancel: { reason: reason as CloseReason, note: note.trim() || undefined, duplicateOf: reason === 'duplicate' ? duplicateOf : undefined } })
    }}>
      <div className="flex flex-col gap-1">
        <label htmlFor="cancel-reason" className="text-sm font-medium text-gray-700 dark:text-gray-300">Reason (required)</label>
        <select id="cancel-reason" className={fieldClass} value={reason} onChange={e => setReason(e.target.value as CloseReason | '')}>
          <option value="">Choose…</option>
          {choices.map(r => <option key={r.value} value={r.value}>{r.label}</option>)}
        </select>
      </div>
      {reason === 'duplicate' && (
        <div className="flex flex-col gap-1">
          <label htmlFor="cancel-dup" className="text-sm font-medium text-gray-700 dark:text-gray-300">Duplicate of</label>
          <select id="cancel-dup" className={fieldClass} value={duplicateOf} onChange={e => setDuplicateOf(e.target.value)}>
            <option value="">Choose a job…</option>
            {others.data?.items.filter(j => j.id !== view.id).map(j => <option key={j.id} value={j.id}>{j.number} · {j.title}</option>)}
          </select>
          {others.isError && <p role="alert" className="text-xs text-red-600 dark:text-red-400">Couldn’t load the other jobs.</p>}
        </div>
      )}
      <div className="flex flex-col gap-1">
        <label htmlFor="cancel-note" className="text-sm font-medium text-gray-700 dark:text-gray-300">Note (optional)</label>
        <textarea id="cancel-note" rows={2} className={fieldClass} value={note} onChange={e => setNote(e.target.value)} />
      </div>
      <p className="text-xs text-gray-600 dark:text-gray-400">Cancelling also cancels its open child jobs. This can’t be undone.</p>
      <Button type="submit" size="sm" variant="danger" disabled={!ready} loading={m.update.isPending}><Ban className="h-4 w-4" />{withdrawOnly ? 'Withdraw this job' : 'Cancel this job'}</Button>
      {err(m.update.error)}
    </form>
  )
}

function ReassignForm({ view, m, seats }: { view: JobView; m: Mutations; seats: OrgSeat[] }) {
  const open = view.stages.filter(s => s.status === 'waiting' || s.status === 'active' || s.status === 'queued')
  const [runId, setRunId] = useState(open.length === 1 ? open[0].id : '')
  const [seatId, setSeatId] = useState('')
  const held = seats.filter(s => !s.vacant)
  if (open.length === 0) return <p className="text-sm text-gray-600 dark:text-gray-400">No stage is open to reassign.</p>
  return (
    <form className="space-y-2" onSubmit={e => { e.preventDefault(); if (runId && seatId) m.reassign.mutate({ runId, seatId }) }}>
      <div className="flex flex-col gap-1">
        <label htmlFor="reassign-stage" className="text-sm font-medium text-gray-700 dark:text-gray-300">Stage</label>
        <select id="reassign-stage" className={fieldClass} value={runId} onChange={e => setRunId(e.target.value)}>
          <option value="">Choose…</option>
          {open.map(s => <option key={s.id} value={s.id}>{s.label}{s.assigneeName ? ` (now ${s.assigneeName})` : ''}</option>)}
        </select>
      </div>
      <div className="flex flex-col gap-1">
        <label htmlFor="reassign-seat" className="text-sm font-medium text-gray-700 dark:text-gray-300">Give it to the holder of</label>
        <select id="reassign-seat" className={fieldClass} value={seatId} onChange={e => setSeatId(e.target.value)}>
          <option value="">Choose a seat…</option>
          {held.map(s => <option key={s.id} value={s.id}>{s.title} · {s.holderName}</option>)}
        </select>
      </div>
      {held.length === 0 && <p className="text-xs text-gray-600 dark:text-gray-400">No seat with someone in it is listed. Reading the org chart needs its own permission.</p>}
      <Button type="submit" size="sm" variant="secondary" disabled={!runId || !seatId} loading={m.reassign.isPending}><UserRoundCog className="h-4 w-4" />Reassign</Button>
      {err(m.reassign.error)}
    </form>
  )
}

function Participants({ view, m, members }: { view: JobView; m: Mutations; members: OrgMember[] }) {
  const [userId, setUserId] = useState('')
  const on = new Set(view.participants.map(p => p.userId))
  const candidates = members.filter(x => !on.has(x.userId))
  return (
    <div className="space-y-2">
      <ul className="space-y-1 text-sm text-gray-800 dark:text-gray-200">
        {view.participants.map(p => (
          <li key={p.userId} className="flex items-center gap-2">
            {p.name} <span className="text-xs text-gray-500 dark:text-gray-400">· {p.reason}</span>
            {p.reason === 'added' && (
              <button type="button" className="ml-auto text-xs text-red-600 hover:underline dark:text-red-400" aria-label={`Remove ${p.name}`} onClick={() => m.removeParticipant.mutate(p.userId)}>Remove</button>
            )}
          </li>
        ))}
      </ul>
      {candidates.length > 0 && (
        <form className="flex gap-2" onSubmit={e => { e.preventDefault(); if (userId) m.addParticipant.mutate(userId, { onSuccess: () => setUserId('') }) }}>
          <label htmlFor="participant-add" className="sr-only">Add a participant</label>
          <select id="participant-add" className={fieldClass} value={userId} onChange={e => setUserId(e.target.value)}>
            <option value="">Add a person…</option>
            {candidates.map(c => <option key={c.userId} value={c.userId}>{c.displayName ?? c.email}</option>)}
          </select>
          <Button type="submit" size="sm" variant="secondary" disabled={!userId} loading={m.addParticipant.isPending}><UserPlus className="h-4 w-4" />Add</Button>
        </form>
      )}
      {err(m.addParticipant.error ?? m.removeParticipant.error)}
    </div>
  )
}

/**
 * What the poster and the managers in scope can do to the job itself: change priority and the wanted-by date,
 * move an open stage to another seat, who is on a confidential job, and cancel with a reason. The poster who is
 * not a manager may only withdraw. The server checks each of these again.
 */
export function ManageSection({ view, m, isPoster, canManage, seats, members }: {
  view: JobView
  m: Mutations
  isPoster: boolean
  /** The person holds `job_manage_scope` (the Owner holds every permission). */
  canManage: boolean
  seats: OrgSeat[]
  members: OrgMember[]
}) {
  if (view.status !== 'open' || !view.jobActions.includes('cancel')) return null
  return (
    <SectionCard title={canManage ? 'As a manager in scope' : 'As the poster'}>
      <div className="space-y-2">
        <Disclosure label="Priority and wanted-by" icon={<Flag className="h-4 w-4" aria-hidden="true" />}><PriorityForm view={view} m={m} /></Disclosure>
        {canManage && <Disclosure label="Reassign a stage" icon={<UserRoundCog className="h-4 w-4" aria-hidden="true" />}><ReassignForm view={view} m={m} seats={seats} /></Disclosure>}
        {view.confidential && <Disclosure label="Who is on this job" icon={<UserPlus className="h-4 w-4" aria-hidden="true" />}><Participants view={view} m={m} members={members} /></Disclosure>}
        <Disclosure label={canManage ? 'Cancel this job' : 'Withdraw this job'} icon={<Ban className="h-4 w-4" aria-hidden="true" />}>
          <CancelForm view={view} m={m} withdrawOnly={isPoster && !canManage} />
        </Disclosure>
      </div>
    </SectionCard>
  )
}

/** A job sent back to Start: the poster amends the form and sends it on again (spec 2.6). */
export function ResendSection({ view, m }: { view: JobView; m: Mutations }) {
  const [title, setTitle] = useState(view.title)
  const [brief, setBrief] = useState(view.brief)
  const [values, setValues] = useState<FormValues>(() => initialValues(view.startForm, view.startValues))
  const why = sentBackToStart(view.events)
  const errors = validate(view.startForm, values, true)
  const ready = title.trim() !== '' && Object.keys(errors).length === 0
  return (
    <SectionCard title="Sent back to you">
      <div className="space-y-3">
        <Callout tone="warn" role="note">
          <p className="font-medium">This job was sent back to Start. Amend the form and send it on again.</p>
          {why && <p className="mt-0.5">{why.by ? `${why.by}: ` : ''}{why.reason}</p>}
        </Callout>
        <form className="space-y-3" onSubmit={e => { e.preventDefault(); if (ready) m.resend.mutate({ title: title.trim(), brief: brief.trim(), startValues: toPayload(view.startForm, values, view.startValues) }) }}>
          <div className="flex flex-col gap-1">
            <label htmlFor="resend-title" className="text-sm font-medium text-gray-700 dark:text-gray-300">Title</label>
            <input id="resend-title" className={fieldClass} value={title} onChange={e => setTitle(e.target.value)} />
          </div>
          <div className="flex flex-col gap-1">
            <label htmlFor="resend-brief" className="text-sm font-medium text-gray-700 dark:text-gray-300">Brief</label>
            <textarea id="resend-brief" rows={3} className={fieldClass} value={brief} onChange={e => setBrief(e.target.value)} />
          </div>
          {view.startForm.map(f => (
            <FieldInput key={f.key} field={f} idPrefix="resend" value={values[f.key] ?? ''} error={values[f.key] ? errors[f.key] : undefined}
              onChange={v => setValues(prev => ({ ...prev, [f.key]: v }))} />
          ))}
          <Button type="submit" size="sm" disabled={!ready} loading={m.resend.isPending}><Repeat className="h-4 w-4" /><Send className="h-4 w-4" />Send it on again</Button>
          {err(m.resend.error)}
        </form>
      </div>
    </SectionCard>
  )
}
