import { useState, type ReactNode } from 'react'
import { Check, ChevronDown, ChevronRight, ArrowRightLeft, HandHelping, LogOut, MessageSquareText, Play, RotateCcw, Undo2, UserCheck } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import { fieldClass } from '@/components/ui/SlideOver'
import type { JobView, StageApi, StageView } from '@/organization/jobTypes'
import { handoverNoteOf, sendBackTargets, sentBackNote, stageNote } from '@/organization/model/job'
import type { ClockContext } from '@/organization/useOrgClock'
import { Callout, ClockChip, StageBadge, StatusChip } from './parts'
import { ReturnsForm } from './ReturnsForm'
import type { UnitOption } from './FieldInput'

type Run = (fn: (api: StageApi) => Promise<JobView>) => void

export function Disclosure({ label, icon, children, open: initial = false }: { label: string; icon: ReactNode; children: ReactNode; open?: boolean }) {
  const [open, setOpen] = useState(initial)
  return (
    <div className="rounded-lg border border-gray-200 dark:border-gray-700">
      <button type="button" aria-expanded={open} onClick={() => setOpen(o => !o)}
        className="flex w-full items-center gap-2 px-3 py-2 text-left text-sm font-medium text-gray-800 dark:text-gray-200">
        {icon}{label}
        {open ? <ChevronDown className="ml-auto h-4 w-4" aria-hidden="true" /> : <ChevronRight className="ml-auto h-4 w-4" aria-hidden="true" />}
      </button>
      {open && <div className="border-t border-gray-200 p-3 dark:border-gray-700">{children}</div>}
    </div>
  )
}

/** Send back, or decline a gate: a place to go back to, and a reason that has to be typed. */
function SendBackForm({ targets, busy, label, onSend, idPrefix }: {
  targets: { id: string; label: string }[]
  busy: boolean
  label: string
  onSend: (target: string, reason: string) => void
  idPrefix: string
}) {
  const [target, setTarget] = useState(targets.length === 1 ? targets[0].id : '')
  const [reason, setReason] = useState('')
  const ready = target !== '' && reason.trim() !== ''
  return (
    <form className="space-y-2" onSubmit={e => { e.preventDefault(); if (ready) onSend(target, reason.trim()) }}>
      {targets.length > 1 ? (
        <div className="flex flex-col gap-1">
          <label htmlFor={`${idPrefix}-target`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Send back to</label>
          <select id={`${idPrefix}-target`} className={fieldClass} value={target} onChange={e => setTarget(e.target.value)}>
            <option value="">Choose…</option>
            {targets.map(t => <option key={t.id} value={t.id}>{t.label}</option>)}
          </select>
        </div>
      ) : (
        <p className="text-sm text-gray-700 dark:text-gray-300">Goes back to <span className="font-medium">{targets[0]?.label}</span>.</p>
      )}
      <div className="flex flex-col gap-1">
        <label htmlFor={`${idPrefix}-reason`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Reason (required)</label>
        <textarea id={`${idPrefix}-reason`} rows={2} className={fieldClass} value={reason} onChange={e => setReason(e.target.value)} />
      </div>
      <Button type="submit" size="sm" variant="secondary" disabled={!ready} loading={busy}><Undo2 className="h-4 w-4" />{label}</Button>
    </form>
  )
}

/** Ad-hoc jobs: hand the stage to another unit's head, with a note that goes with it. */
function PassOn({ units, busy, onPass, idPrefix }: { units: UnitOption[]; busy: boolean; onPass: (unitId: string, note: string) => void; idPrefix: string }) {
  const [unit, setUnit] = useState('')
  const [note, setNote] = useState('')
  return (
    <form className="space-y-2" onSubmit={e => { e.preventDefault(); if (unit) onPass(unit, note.trim()) }}>
      <div className="flex flex-col gap-1">
        <label htmlFor={`${idPrefix}-unit`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Pass it on to</label>
        <select id={`${idPrefix}-unit`} className={fieldClass} value={unit} onChange={e => setUnit(e.target.value)}>
          <option value="">Choose a team…</option>
          {units.map(u => <option key={u.id} value={u.id}>{u.name}</option>)}
        </select>
      </div>
      <div className="flex flex-col gap-1">
        <label htmlFor={`${idPrefix}-note`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Note for them (optional)</label>
        <input id={`${idPrefix}-note`} className={fieldClass} maxLength={500} value={note} onChange={e => setNote(e.target.value)} />
      </div>
      <Button type="submit" size="sm" variant="secondary" disabled={!unit} loading={busy}><ArrowRightLeft className="h-4 w-4" />Pass it on</Button>
    </form>
  )
}

function AskHelp({ busy, onAsk, idPrefix }: { busy: boolean; onAsk: (message: string) => void; idPrefix: string }) {
  const [message, setMessage] = useState('')
  return (
    <form className="space-y-2" onSubmit={e => { e.preventDefault(); onAsk(message.trim()) }}>
      <div className="flex flex-col gap-1">
        <label htmlFor={`${idPrefix}-help`} className="text-sm font-medium text-gray-700 dark:text-gray-300">What do you need? (optional)</label>
        <input id={`${idPrefix}-help`} className={fieldClass} value={message} onChange={e => setMessage(e.target.value)} />
      </div>
      <p className="text-xs text-gray-500 dark:text-gray-400">This tells the role you report to.</p>
      <Button type="submit" size="sm" variant="secondary" loading={busy}><HandHelping className="h-4 w-4" />Ask for help</Button>
    </form>
  )
}

/**
 * What the holder of a stage can do with it, from the stage's own `actions` list (the server decides). It is the
 * same in the organization's job page and in the side panel of My work. A gate is approved, or sent back with a
 * typed reason; any other stage is started, filled in, handed back, sent back, or helped along.
 */
export function StageActions({ stage, view, busy, run, units, compact, clock }: {
  stage: StageView
  view: JobView
  busy: boolean
  run: Run
  units?: UnitOption[]
  /** Drops the heading, for a panel that already names the stage. */
  compact?: boolean
  /** The account's notice points and zone, where they are known. */
  clock?: Partial<ClockContext>
}) {
  const can = (a: string) => (stage.actions as string[]).includes(a)
  const gate = stage.kind === 'gate'
  const targets = sendBackTargets(stage, view.stages)
  const back = sentBackNote(view.events, stage)
  const note = stageNote(stage, view.events)
  const handover = handoverNoteOf(stage)
  const prefix = `stage-${stage.id}`
  const any = stage.actions.length > 0

  if (!any) return null
  return (
    <section aria-label={`Your step: ${stage.label}`} className="space-y-3 rounded-xl border border-brand-200 bg-brand-50/40 p-4 dark:border-brand-800 dark:bg-brand-900/10">
      {!compact && (
        <div className="flex flex-wrap items-center gap-2">
          <h2 className="font-semibold text-gray-900 dark:text-gray-100">Your stage: {stage.label}</h2>
          <StatusChip status={stage.status} />
          {stage.attempt > 1 && <span className="text-xs text-gray-600 dark:text-gray-400">Attempt {stage.attempt}</span>}
          <StageBadge badge={stage.badge} />
          <ClockChip dueAt={stage.dueAt} enteredAt={stage.enteredAt} status={stage.status} clock={clock} showEmpty />
        </div>
      )}
      {back && (
        <Callout tone="warn" icon={RotateCcw} role="note">
          <span className="font-medium">Sent back to you{back.by ? ` by ${back.by}` : ''}.</span> Reason: {back.reason}
        </Callout>
      )}
      {note && <Callout icon={UserCheck} role="note">{note}</Callout>}
      {handover && <Callout icon={MessageSquareText} role="note"><span className="font-medium">Hand-over note:</span> {handover}</Callout>}

      {can('claim') && (
        <div className="space-y-2">
          <p className="text-sm text-gray-700 dark:text-gray-300">This step is waiting in a shared queue. Claim it to make it yours.</p>
          <Button size="sm" loading={busy} onClick={() => run(a => a.claim(stage.id))}><UserCheck className="h-4 w-4" />Claim</Button>
        </div>
      )}

      {!gate && can('start') && (
        <Button size="sm" loading={busy} onClick={() => run(a => a.start(stage.id))}><Play className="h-4 w-4" />Start</Button>
      )}

      {gate && can('decide') && (
        <div className="space-y-3">
          <p className="text-sm text-gray-700 dark:text-gray-300">This is an approval step. Approve it, or send it back with a typed reason.</p>
          <Button size="sm" loading={busy} onClick={() => run(a => a.decide(stage.id, 'approved', ''))}><Check className="h-4 w-4" />Approve</Button>
          {can('send_back') && targets.length > 0 ? (
            <Disclosure label="Send back with a reason" icon={<Undo2 className="h-4 w-4" aria-hidden="true" />}>
              <SendBackForm targets={targets} busy={busy} label="Send back" idPrefix={`${prefix}-gate`}
                onSend={(target, reason) => run(a => a.decide(stage.id, 'declined', reason, target))} />
            </Disclosure>
          ) : (
            <p className="text-xs text-gray-600 dark:text-gray-400">This approval step has nowhere to send a job back to, so it can only be approved.</p>
          )}
        </div>
      )}

      {!gate && can('hand_back') && (
        <ReturnsForm key={stage.id} fields={stage.returnFields} saved={stage.returns} busy={busy} units={units} idPrefix={`${prefix}-returns`}
          canSaveDraft={can('save_draft')}
          onSaveDraft={returns => run(a => a.saveDraft(stage.id, returns))}
          onHandBack={returns => run(a => a.handBack(stage.id, returns))} />
      )}

      {!gate && can('send_back') && targets.length > 0 && (
        <Disclosure label="Send back" icon={<Undo2 className="h-4 w-4" aria-hidden="true" />}>
          <SendBackForm targets={targets} busy={busy} label="Send back" idPrefix={`${prefix}-back`}
            onSend={(target, reason) => run(a => a.sendBack(stage.id, target, reason))} />
        </Disclosure>
      )}

      {!gate && can('pass_on') && units && units.length > 0 && (
        <Disclosure label="Pass it on" icon={<ArrowRightLeft className="h-4 w-4" aria-hidden="true" />}>
          <PassOn units={units} busy={busy} idPrefix={`${prefix}-pass`} onPass={(unitId, note) => run(a => a.passOn(stage.id, { unitId }, note))} />
        </Disclosure>
      )}

      {!gate && can('ask_help') && (
        <Disclosure label="Ask for help" icon={<HandHelping className="h-4 w-4" aria-hidden="true" />}>
          <AskHelp busy={busy} idPrefix={prefix} onAsk={message => run(a => a.askHelp(stage.id, message))} />
        </Disclosure>
      )}

      {can('release') && (
        <Button size="sm" variant="ghost" loading={busy} onClick={() => run(a => a.release(stage.id))}><LogOut className="h-4 w-4" />Release to queue</Button>
      )}
    </section>
  )
}
