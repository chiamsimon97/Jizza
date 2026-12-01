import { type FormEvent, useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, Plane, UserCheck } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { Dialog } from '@/components/ui/Dialog'
import { Field, fieldClass } from '@/components/ui/SlideOver'
import { formOf, leaveBody, leaveProblem, type LeaveForm } from '@/organization/model/away'
import { orgKeys } from '@/organization/queryKeys'
import type { AwayPreview, AwayView, OrgMember } from '@/organization/types'
import { errorText } from '@/organization/useOrgActions'
import { Problem } from './DialogParts'

interface Props {
  /** The person going away: the viewer for their own leave. */
  person: { userId: string; name: string }
  self: boolean
  members: OrgMember[]
  onClose: () => void
  onDone: (message: string) => void
}

/** What the leave would do, in the words of spec 2.3: new stages, stages that could move, stages that stay, gates that come back. */
export function LeavePreview({ preview, moveUnstarted }: { preview: AwayPreview; moveUnstarted: boolean }) {
  return (
    <section aria-label="What this leave will do" className="space-y-2 rounded-lg border border-gray-200 p-3 text-sm dark:border-gray-700">
      <h3 className="font-semibold text-gray-900 dark:text-gray-100">What will happen</h3>
      {preview.newStagesGoTo.length === 0
        ? <p className="text-gray-700 dark:text-gray-300">{preview.person} holds no seat, so no new stage is affected.</p>
        : (
          <div>
            <p className="text-gray-700 dark:text-gray-300">New stages for {preview.person}’s seats will go to:</p>
            <ul className="mt-1 space-y-0.5">
              {preview.newStagesGoTo.map(s => (
                <li key={s.seatId} className="flex items-start gap-1.5 text-gray-900 dark:text-gray-100">
                  <UserCheck className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                  <span>{s.seat} <span className="text-gray-600 dark:text-gray-400">→</span> <b>{s.goesTo}</b>{preview.standIn && s.goesTo === preview.standIn ? ', marked “acting for ' + preview.person + '”' : ''}</span>
                </li>
              ))}
            </ul>
          </div>
        )}
      <p className="text-gray-700 dark:text-gray-300">
        {preview.couldMove === 0 ? 'No open stage is waiting to be started.' : moveUnstarted
          ? <><b>{preview.couldMove}</b> open {preview.couldMove === 1 ? 'stage' : 'stages'} not started yet will move{preview.standIn ? ` to ${preview.standIn}` : ' to the head of the unit'}.</>
          : <><b>{preview.couldMove}</b> open {preview.couldMove === 1 ? 'stage' : 'stages'} not started yet could move. They stay unless you choose to move them below.</>}
      </p>
      <p className="text-gray-700 dark:text-gray-300">
        {preview.startedStay === 0 ? 'No stage has been started.' : <><b>{preview.startedStay}</b> started {preview.startedStay === 1 ? 'stage stays' : 'stages stay'} where {preview.startedStay === 1 ? 'it is' : 'they are'}.</>}
      </p>
      {preview.gatesReturning.length > 0 && (
        <div>
          <p className="text-gray-700 dark:text-gray-300">A gate would come back to the person who posted it, so it goes elsewhere:</p>
          <ul className="mt-1 list-disc pl-5">
            {preview.gatesReturning.map(g => <li key={`${g.jobId}-${g.stage}`}><span className="font-mono">{g.number}</span> {g.stage} → {g.movesTo}</li>)}
          </ul>
        </div>
      )}
      {preview.warnings.length > 0 && (
        <ul aria-label="Warnings" className="space-y-1">
          {preview.warnings.map((w, i) => (
            <li key={i} className="flex items-start gap-1.5 rounded-md bg-amber-50 px-2 py-1 text-amber-900 dark:bg-amber-950/30 dark:text-amber-200">
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" /><span><b>Warning.</b> {w}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

/**
 * Out of office with a stand-in (spec 2.3, 7.2). The dates and the stand-in are previewed before anything is saved:
 * Save stays off until the preview of exactly these dates has come back. "Also move stages I have not started" is a
 * choice, off until ticked. A leave that is set can be cleared.
 */
export function AwayDialog({ person, self, members, onClose, onDone }: Props) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id ?? ''
  const qc = useQueryClient()
  const current = useQuery({
    queryKey: orgKeys.away(ws, person.userId),
    queryFn: () => (self ? organizationApi.myAway(ws) : organizationApi.memberAway(person.userId)),
    retry: false,
  })
  const [form, setForm] = useState<LeaveForm>({ from: '', to: '', standIn: '', moveUnstarted: false })
  const [filled, setFilled] = useState(false)
  useEffect(() => {
    if (current.data && !filled) { setForm(formOf(current.data)); setFilled(true) }
  }, [current.data, filled])

  const problem = leaveProblem(form, person.userId)
  const body = useMemo(() => leaveBody(form), [form])
  const preview = useQuery({
    queryKey: [...orgKeys.workspace(ws), 'away-preview', person.userId, body.awayFrom, body.awayTo, body.standInUserId],
    queryFn: () => organizationApi.awayPreview({
      ...(self ? {} : { userId: person.userId }), awayFrom: body.awayFrom, awayTo: body.awayTo, standInUserId: body.standInUserId,
    }),
    enabled: filled && !problem,
    retry: false, gcTime: 0, staleTime: 0,
  })

  const done = (view: AwayView) => { void qc.invalidateQueries({ queryKey: orgKeys.workspace(ws) }); void qc.invalidateQueries({ queryKey: ['org-work'] }); return view }
  const save = useMutation({
    mutationFn: (b: ReturnType<typeof leaveBody>) => (self ? organizationApi.setMyAway(ws, b) : organizationApi.setMemberAway(person.userId, b)).then(done),
  })

  const who = self ? 'you' : person.name
  const standInName = members.find(m => m.userId === form.standIn)?.displayName ?? members.find(m => m.userId === form.standIn)?.email
  const onSave = (e: FormEvent) => {
    e.preventDefault()
    save.mutate(body, {
      onSuccess: () => {
        onDone(`${self ? 'Your' : `${person.name}’s`} leave is set from ${form.from}${form.to ? ` to ${form.to}` : ''}${standInName ? `. ${standInName} stands in` : ''}.`)
        onClose()
      },
    })
  }
  const clear = () => save.mutate(leaveBody({ from: '', to: '', standIn: '', moveUnstarted: false }), {
    onSuccess: () => { onDone(`${self ? 'Your' : `${person.name}’s`} leave is cleared. Stages a stand-in had not started come back.`); onClose() },
  })
  const hasLeave = !!current.data?.awayFrom
  const choices = members.filter(m => m.userId !== person.userId)
  const previewReady = !!preview.data && !preview.isFetching && !problem
  const set = (patch: Partial<LeaveForm>) => setForm(f => ({ ...f, ...patch }))

  return (
    <Dialog open size="lg" title={self ? 'Out of office' : `Out of office for ${person.name}`} onClose={onClose}
      description="Days are in the organization’s time zone. New stages for the seat go to the stand-in, marked “acting for” you. They get the stages and nothing else.">
      {current.isPending ? <p role="status" className="text-sm text-gray-600 dark:text-gray-400">Loading…</p> : current.isError ? (
        <p role="alert" className="text-sm text-red-600 dark:text-red-400">Couldn’t load the current leave. {errorText(current.error)}</p>
      ) : (
        <form onSubmit={onSave} className="space-y-3">
          <div className="grid gap-3 sm:grid-cols-2">
            <Field label="From"><input type="date" className={fieldClass} value={form.from} onChange={e => set({ from: e.target.value })} /></Field>
            <Field label="To (last day away)" hint="Leave empty if you do not know yet."><input type="date" className={fieldClass} value={form.to} min={form.from || undefined} onChange={e => set({ to: e.target.value })} /></Field>
          </div>
          <Field label="Stand-in" hint="Another member of the account. They are added to those jobs as a participant.">
            <select className={fieldClass} value={form.standIn} onChange={e => set({ standIn: e.target.value })}>
              <option value="">Nobody: stages go to the head of the unit</option>
              {choices.map(m => <option key={m.userId} value={m.userId}>{m.displayName ?? m.email}</option>)}
            </select>
          </Field>
          <label className="flex items-start gap-2 text-sm text-gray-800 dark:text-gray-200">
            <input type="checkbox" className="mt-0.5 h-4 w-4 rounded border-gray-300 text-brand-600" checked={form.moveUnstarted}
              onChange={e => set({ moveUnstarted: e.target.checked })} />
            <span>Also move stages {self ? 'I have' : 'they have'} not started<span className="block text-xs text-gray-600 dark:text-gray-400">Stages already started stay with {who}. The due time of a moved stage does not change.</span></span>
          </label>

          {problem && form.from + form.to !== '' && <p role="alert" className="text-sm text-red-700 dark:text-red-400">{problem}</p>}
          {!problem && preview.isFetching && <p role="status" className="text-sm text-gray-600 dark:text-gray-400">Working out what this leave will do…</p>}
          {preview.isError && <p role="alert" className="text-sm text-red-700 dark:text-red-400"><b>Couldn’t preview this leave.</b> {errorText(preview.error)}</p>}
          {previewReady && preview.data && <LeavePreview preview={preview.data} moveUnstarted={form.moveUnstarted} />}
          {!form.from && <p className="text-xs text-gray-600 dark:text-gray-400">Choose the first day to see what the leave will do before it is saved.</p>}

          <Problem error={save.error} />
          <div className="mt-5 flex flex-wrap justify-end gap-2">
            {hasLeave && <Button type="button" variant="secondary" size="sm" loading={save.isPending} onClick={clear} className="mr-auto">Clear the leave</Button>}
            <Button type="button" variant="ghost" size="sm" onClick={onClose}>Cancel</Button>
            <Button type="submit" size="sm" loading={save.isPending} disabled={!previewReady}
              title={previewReady ? undefined : 'Save is possible once the preview is shown'}><Plane className="h-4 w-4" />Save the leave</Button>
          </div>
        </form>
      )}
    </Dialog>
  )
}
