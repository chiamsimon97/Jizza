import { Link } from 'react-router-dom'
import { CheckCircle2, Clock, GitBranch, Link2, Lock, MessageSquareText, RotateCcw } from 'lucide-react'
import type { HandBackField, JobField, JobView, StageView } from '@/organization/jobTypes'
import { childProgress, handoverNoteOf, holderText, routeItems, stageNote, takenText, type RouteStep } from '@/organization/model/job'
import { isOpenStage } from '@/organization/model/clock'
import { display } from '@/organization/model/returns'
import { ReadOnlyValue } from './FieldInput'
import { useOrgClock } from '@/organization/useOrgClock'
import { Callout, ClockChip, SectionCard, StageBadge, StatusChip } from './parts'

/** Title, brief, start form and poster: what every level of view shows. */
export function BriefSection({ view, teamName }: { view: JobView; teamName?: (id: string) => string | undefined }) {
  const fields = view.startForm.filter(f => view.startValues[f.key] !== undefined)
  // A team picked on the start form is stored by id; show its name (or "a team" while names load).
  const valueOf = (f: JobField) => {
    const v = view.startValues[f.key]
    return f.type.toLowerCase() === 'unit' && typeof v === 'string' ? (teamName?.(v) ?? 'a team') : v
  }
  return (
    <SectionCard title="Brief and start form">
      {view.brief ? <p className="whitespace-pre-wrap text-sm text-gray-800 dark:text-gray-200">{view.brief}</p> : <p className="text-sm text-gray-500 dark:text-gray-400">No brief was written.</p>}
      {fields.length > 0 && (
        <dl className="mt-3 grid gap-3 sm:grid-cols-2">
          {fields.map(f => <ReadOnlyValue key={f.key} field={f.type.toLowerCase() === 'unit' ? { ...f, type: 'text' } : f} value={valueOf(f)} />)}
        </dl>
      )}
      <p className="mt-3 text-xs text-gray-500 dark:text-gray-400">Posted by {view.poster.name}.</p>
    </SectionCard>
  )
}

function Returns({ stage, full }: { stage: StageView; full: boolean }) {
  if (!full || !stage.returns || Object.keys(stage.returns).length === 0) return null
  const byKey = new Map<string, JobField>(stage.returnFields.map(f => [f.key, f]))
  const draft = stage.returnsDraft && stage.status !== 'done'
  return (
    <div className="mt-2">
      <p className="text-xs font-medium text-gray-600 dark:text-gray-400">{draft ? 'Saved draft, not handed back yet (read only)' : 'Returns'}</p>
      <dl className="mt-1 grid gap-2 sm:grid-cols-2">
        {Object.entries(stage.returns).map(([key, value]) => (
          <ReadOnlyValue key={key} field={byKey.get(key) ?? { label: key, type: 'text' }} value={value} />
        ))}
      </dl>
    </div>
  )
}

/** A parent stage's child job: where it is, and how often it came back, with a link to it. */
export function ChildProgress({ stage, linkTo }: { stage: StageView; linkTo?: (jobId: string) => string }) {
  const child = stage.child
  const progress = childProgress(stage)
  if (!child || !progress) return null
  return (
    <div className="mt-2 rounded-lg bg-gray-50 px-3 py-2 text-sm dark:bg-gray-800/60" aria-label={`Child job of ${stage.label}`}>
      <p className="flex flex-wrap items-center gap-x-2 gap-y-1 text-gray-800 dark:text-gray-200">
        <Link2 className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
        <span>Child job</span>
        {linkTo
          ? <Link to={linkTo(child.id)} className="font-mono text-brand-600 hover:underline dark:text-brand-400">{child.number}</Link>
          : <span className="font-mono">{child.number}</span>}
        <span className="text-gray-600 dark:text-gray-400">{child.title}</span>
      </p>
      <p className="mt-1 flex flex-wrap items-center gap-x-3 text-xs text-gray-700 dark:text-gray-300">
        <span className="inline-flex items-center gap-1">
          {child.status === 'done' ? <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> : <Clock className="h-3.5 w-3.5" aria-hidden="true" />}{progress.status}
        </span>
        {progress.rework && <span className="inline-flex items-center gap-1"><RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />{progress.rework}</span>}
      </p>
    </div>
  )
}

/** The note left when a seat was handed over, on a stage that moved with it. */
export function HandoverNote({ stage }: { stage: StageView }) {
  const note = handoverNoteOf(stage)
  if (!note) return null
  return (
    <p className="mt-1 flex items-start gap-1.5 text-xs text-gray-700 dark:text-gray-300">
      <MessageSquareText className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
      <span><span className="font-medium">Hand-over note:</span> {note}</span>
    </p>
  )
}

function StepCard({ step, view, full, me, linkTo }: { step: RouteStep; view: JobView; full: boolean; me: string; linkTo: (jobId: string) => string }) {
  const clock = useOrgClock()
  const s = step.current
  const earlier = step.attempts.slice(0, -1)
  const note = stageNote(s, view.events)
  const taken = takenText(s)
  const mine = s.assigneeUserId === me
  return (
    <li className="rounded-lg border border-gray-200 p-3 dark:border-gray-700" aria-label={step.label}>
      <div className="flex flex-wrap items-center gap-2">
        <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{step.label}</h3>
        {step.kind === 'gate' && <span className="text-xs text-gray-600 dark:text-gray-400">Approval step</span>}
        <StatusChip status={s.status} />
        {step.attempts.length > 1 && <span className="font-mono text-xs text-gray-600 dark:text-gray-400">Attempt {s.attempt}</span>}
        <StageBadge badge={s.badge} />
        <ClockChip dueAt={s.dueAt} enteredAt={s.enteredAt} status={s.status} clock={clock} showEmpty={isOpenStage(s.status)} />
      </div>
      <p className="mt-1 text-sm text-gray-700 dark:text-gray-300">
        {holderText(s)}{mine && ' (you)'}
        {s.unitName && s.assigneeName && <span className="text-gray-500 dark:text-gray-400"> · {s.unitName}</span>}
      </p>
      {note && <p className="mt-1 text-xs text-gray-600 dark:text-gray-400">{note}</p>}
      <HandoverNote stage={s} />
      <ChildProgress stage={s} linkTo={linkTo} />
      {taken && <p className="mt-1 text-xs text-gray-600 dark:text-gray-400">Took {taken}.</p>}
      <Returns stage={s} full={full} />
      {earlier.length > 0 && (
        <p className="mt-2 flex items-center gap-1 text-xs text-gray-600 dark:text-gray-400">
          <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
          {earlier.length === 1 ? '1 earlier attempt' : `${earlier.length} earlier attempts`}
          {earlier.map(a => ` · ${a.attempt}: ${a.status === 'sent_back' ? 'sent back' : a.status.replace('_', ' ')}`).join('')}
        </p>
      )}
    </li>
  )
}

/**
 * The route: stages in the order the job met them. Stages opened together are grouped as "Side by side"; a stage
 * that was sent back shows each attempt. A person who may see only the brief sees no route at all.
 */
export function RouteSection({ view, me, linkTo }: { view: JobView; me: string; linkTo: (jobId: string) => string }) {
  const full = view.level === 'full'
  const items = routeItems(view.stages)
  return (
    <SectionCard title="Route" hint={`Steps in order. Side-by-side steps are grouped. Sent back: ${view.reworkCount} time${view.reworkCount === 1 ? '' : 's'}.`}>
      {items.length === 0 ? <p className="text-sm text-gray-500 dark:text-gray-400">No step has opened yet.</p> : (
        <ol className="space-y-2">
          {items.map(item => item.kind === 'step'
            ? <StepCard key={item.step.nodeId} step={item.step} view={view} full={full} me={me} linkTo={linkTo} />
            : (
              <li key={item.steps.map(s => s.nodeId).join('+')} aria-label={`Side by side: ${item.steps.map(s => s.label).join(' and ')}`}
                className="rounded-xl border border-dashed border-gray-300 p-2 dark:border-gray-600">
                <p className="mb-2 flex items-center gap-1 px-1 text-[11px] font-bold uppercase tracking-wider text-gray-600 dark:text-gray-400">
                  <GitBranch className="h-3.5 w-3.5" aria-hidden="true" />Side by side
                </p>
                <ol className="grid gap-2 md:grid-cols-2">
                  {item.steps.map(s => <StepCard key={s.nodeId} step={s} view={view} full={full} me={me} linkTo={linkTo} />)}
                </ol>
              </li>
            ))}
        </ol>
      )}
      {(view.parent || view.children.length > 0) && (
        <div className="mt-3 space-y-1">
          {view.parent && (
            <p className="text-sm text-gray-700 dark:text-gray-300">
              <Link2 className="mr-1 inline h-3.5 w-3.5" aria-hidden="true" />Child of{' '}
              <Link to={linkTo(view.parent.id)} className="font-mono text-brand-600 hover:underline dark:text-brand-400">{view.parent.number}</Link> · {view.parent.title}
            </p>
          )}
          {view.children.map(c => (
            <p key={c.id} className="text-sm text-gray-700 dark:text-gray-300">
              <Link2 className="mr-1 inline h-3.5 w-3.5" aria-hidden="true" />Child job{' '}
              <Link to={linkTo(c.id)} className="font-mono text-brand-600 hover:underline dark:text-brand-400">{c.number}</Link> · {c.title} · {c.status === 'open' ? 'in progress' : c.status === 'done' ? 'done' : 'cancelled'}
            </p>
          ))}
        </div>
      )}
    </SectionCard>
  )
}

function ContractRow({ f }: { f: HandBackField }) {
  const filled = f.value !== null && f.value !== undefined && f.value !== ''
  return (
    <tr className="border-t border-gray-100 align-top dark:border-gray-800">
      <th scope="row" className="py-2 pr-3 text-left text-sm font-medium text-gray-900 dark:text-gray-100">{f.label}{!f.required && <span className="ml-1 text-xs font-normal text-gray-500 dark:text-gray-400">(optional)</span>}</th>
      <td className="py-2 pr-3 text-sm">
        {filled
          ? <span className="inline-flex items-center gap-1 text-green-700 dark:text-green-400"><CheckCircle2 className="h-4 w-4" aria-hidden="true" />Filled</span>
          : f.required
            ? <span className="inline-flex items-center gap-1 text-gray-700 dark:text-gray-300"><Clock className="h-4 w-4" aria-hidden="true" />Waiting</span>
            : <span className="text-gray-500 dark:text-gray-400">Optional, empty</span>}
      </td>
      <td className="py-2 pr-3 text-sm text-gray-800 dark:text-gray-200">{filled ? display(f, f.value) : '—'}</td>
      <td className="py-2 text-sm text-gray-600 dark:text-gray-400">{filled ? f.filledBy ?? '—' : 'Not yet'}</td>
    </tr>
  )
}

/** The hand-back contract, with each field's state and who filled it. */
export function WhatComesBack({ view }: { view: JobView }) {
  const required = view.handBack.filter(f => f.required).length
  return (
    <SectionCard title="What comes back" hint={`The hand-back contract: ${view.handBack.length} field${view.handBack.length === 1 ? '' : 's'}${view.handBack.length ? ` (${required} required)` : ''}.`}>
      {view.handBack.length === 0 ? <p className="text-sm text-gray-500 dark:text-gray-400">This blueprint hands nothing back to the poster, or you may not see its fields.</p> : (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[28rem]">
            <caption className="sr-only">What comes back to the poster</caption>
            <thead>
              <tr className="text-left text-xs text-gray-500 dark:text-gray-400">
                <th scope="col" className="pb-1 pr-3 font-medium">Field</th>
                <th scope="col" className="pb-1 pr-3 font-medium">State</th>
                <th scope="col" className="pb-1 pr-3 font-medium">Value</th>
                <th scope="col" className="pb-1 font-medium">Filled by</th>
              </tr>
            </thead>
            <tbody>{view.handBack.map(f => <ContractRow key={f.key} f={f} />)}</tbody>
          </table>
        </div>
      )}
    </SectionCard>
  )
}

/** The lock and the people on a confidential job (spec 7.12). */
export function ConfidentialNote({ view, canSee }: { view: JobView; canSee: boolean }) {
  if (!view.confidential) return null
  return (
    <Callout icon={Lock} role="note">
      <p className="font-medium">Confidential: only the people on this job and the Owner can see it.</p>
      {canSee && view.participants.length > 0 && <p className="mt-0.5">On the job: {view.participants.map(p => p.name).join(', ')}.</p>}
      <p className="mt-0.5 text-xs">View access given by teams does not reach it. Every view and change is recorded. Its notifications carry no title.</p>
    </Callout>
  )
}
