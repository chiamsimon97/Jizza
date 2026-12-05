import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowDown, ArrowUp, Check, CornerDownRight, Crosshair, Merge, Pencil, Play, RefreshCw, Sparkles, Trash2, Unlink, Video } from 'lucide-react'
import {
  recordWithJizzaApi, webApi, type EditOp, type PickResult, type RecordWithJizzaMedia, type RecordWithJizzaSuggestion,
  type RecordedPath, type RecordedStep, type Recording,
} from '@/api/web'
import { useWebSocket } from '@/hooks/useWebSocket'
import { PageHeader } from '@/components/ui/PageHeader'
import { Button } from '@/components/ui/Button'
import { Badge } from '@/components/ui/Badge'
import { Card } from '@/components/ui/Card'
import { Spinner } from '@/components/ui/Spinner'
import { LoadError } from '@/components/ui/EmptyState'
import { confirmAction } from '@/components/ui/confirm'
import { RecordFlow } from '@/components/web/RecordFlow'
import {
  ORIGIN_LABEL, canApprove, canRecordPath, clock, counts, frameFor, isDone, megabytes, nextOpen, pathChip, pathChoices, pathDepths, pathFields, pathOf,
  remaining, segmentAt, shownInputs, statusText, stepState, targetName, waysOf, type StepState,
} from '@/components/web/jizzaReview'
import { PathChip } from '@/components/web/PathChip'

/**
 * Record with Jizza, after the browser sent the video: the workflows the AI suggested, then a
 * walkthrough of one of them, step by step, and its approval. Approving saves an ordinary recorded
 * workflow; nothing the AI wrote runs until then, and nothing at run time asks the AI.
 */
export function RecordWithJizzaPage() {
  const { id = '' } = useParams()
  const [params, setParams] = useSearchParams()
  const reviewing = params.get('s')
  const client = useQueryClient()
  const media = useQuery({
    queryKey: ['rwj-media', id], queryFn: () => recordWithJizzaApi.media(id), enabled: !!id,
    refetchInterval: q => (['waiting', 'received', 'analysing'].includes(q.state.data?.status ?? '') ? 3000 : false),
  })
  const base = useQuery({ queryKey: ['web-recording', id], queryFn: () => webApi.getRecording(id), enabled: !!id })
  useWebSocket({ onWebRecording: e => { if (e.recordingId === id) void media.refetch() } })
  const open = (s: RecordWithJizzaSuggestion | null) =>
    setParams(p => { if (s) p.set('s', s.id); else p.delete('s'); return p })

  if (media.isLoading || base.isLoading) return <div className="page grid place-items-center py-16"><Spinner /></div>
  if (media.isError || !media.data) return <div className="page"><LoadError what="this recording" onRetry={() => void media.refetch()} /></div>
  const m = media.data
  const chosen = m.suggestions.find(s => s.id === reviewing)
  const title = base.data?.name ?? 'Record with Jizza'
  return (
    <div className="page">
      <nav className="mb-2 text-xs text-gray-500"><Link to="/recordings" className="hover:underline">Recordings</Link> › Record with Jizza{chosen ? <> › {chosen.name}</> : null}</nav>
      {chosen && chosen.draftId
        ? <Walkthrough media={m} suggestion={chosen} recordingId={id} onBack={() => open(null)}
            onDone={() => { void client.invalidateQueries({ queryKey: ['rwj-media', id] }) }} openNext={open} />
        : <Overview media={m} title={title} recording={base.data} onReview={open}
            onChanged={next => client.setQueryData(['rwj-media', id], next)} />}
    </div>
  )
}

function Overview({ media, title, recording, onReview, onChanged }: {
  media: RecordWithJizzaMedia
  title: string
  recording?: Recording
  onReview: (s: RecordWithJizzaSuggestion) => void
  onChanged: (m: RecordWithJizzaMedia) => void
}) {
  const [error, setError] = useState<string | null>(null)
  const [asOne, setAsOne] = useState(false)
  const navigate = useNavigate()
  const analyse = useMutation({ mutationFn: () => recordWithJizzaApi.analyse(media.recordingId), onSuccess: onChanged,
    onError: e => setError(e instanceof Error ? e.message : 'Try again') })
  const dismiss = useMutation({ mutationFn: (s: RecordWithJizzaSuggestion) => recordWithJizzaApi.dismiss(media.recordingId, s.id),
    onSuccess: onChanged, onError: e => setError(e instanceof Error ? e.message : 'Try again') })
  const open = media.suggestions.filter(s => s.status === 'open')
  const decided = media.suggestions.filter(s => s.status !== 'open')
  const canReviewSteps = recording?.status === 'review'
  const duration = media.durationMs ?? 0

  return (
    <>
      <RecordFlow key={media.recordingId} open={asOne} mode="module" recordingId={media.recordingId}
        onClose={() => setAsOne(false)} onSaved={wid => navigate(`/workflows?open=${wid}`)} />
      <PageHeader icon={Sparkles} title={media.status === 'ready' ? `Jizza found ${open.length} workflow${open.length === 1 ? '' : 's'}` : title}
        description={statusText(media.status)}
        actions={canReviewSteps ? <Button size="sm" variant="secondary" onClick={() => setAsOne(true)}>Review as one recording</Button> : undefined} />
      {error && <p role="alert" className="mb-3 rounded-lg bg-bad-soft px-3 py-2 text-xs text-bad">{error}</p>}

      {(media.status === 'waiting' || media.status === 'received' || media.status === 'analysing') && (
        <Card className="space-y-3 p-4" aria-live="polite">
          <Progress done={media.status !== 'waiting'} label={media.status === 'waiting' ? 'Waiting for the video from Chrome. It is sent after you press Send to Jizza there.' : `Video received, ${megabytes(media.videoBytes)}, ${clock(duration)}`} />
          <Progress done={media.status === 'analysing' ? false : media.status !== 'waiting' && media.status !== 'received'} busy={media.status === 'analysing' || media.status === 'received'} label="Suggesting workflows from your steps and the video" />
          <p className="text-xs text-gray-500">You can leave this page. The suggestions are kept for you here.</p>
        </Card>
      )}

      {media.status === 'failed' && (
        <Card className="space-y-3 p-4">
          <p className="text-sm font-medium text-bad">Suggestions failed</p>
          <p className="text-sm">{media.errorMessage}</p>
          <div className="flex flex-wrap gap-2">
            {canReviewSteps && <Button size="sm" variant="secondary" onClick={() => setAsOne(true)}>Review as a normal recording</Button>}
            {media.segments.length > 0 && <Button size="sm" loading={analyse.isPending} onClick={() => analyse.mutate()}><RefreshCw className="h-4 w-4" />Try again</Button>}
          </div>
        </Card>
      )}

      {media.status === 'empty' && (
        <Card className="space-y-3 p-4">
          <p className="text-sm font-medium">Jizza didn't find a task to repeat</p>
          <p className="text-sm text-gray-600 dark:text-gray-400">That reads like looking around rather than a task. Record again and do the task from start to finish, or keep the steps as a normal recording.</p>
          {media.leftOut.length > 0 && <LeftOut items={media.leftOut} />}
          <div className="flex flex-wrap gap-2">
            {canReviewSteps && <Button size="sm" variant="secondary" onClick={() => setAsOne(true)}>Keep as a normal recording</Button>}
            <Link to="/recordings" className="text-sm font-medium text-brand-600 hover:underline">Record again</Link>
          </div>
        </Card>
      )}

      {(media.status === 'steps_only' || media.status === 'discarded') && (
        <Card className="p-4 text-sm">{media.status === 'steps_only' ? 'No video was sent, so there are no suggestions. Review the steps as a normal recording.' : 'This recording was discarded.'}</Card>
      )}

      {media.suggestions.length > 0 && (
        <div className="space-y-4">
          <p className="rounded-lg bg-brand-50 px-3 py-2 text-sm text-gray-800 dark:bg-brand-950 dark:text-gray-200">Suggested by AI from your steps and video. Every step uses an action Jizza already has. Nothing runs until you approve it.</p>
          <div className="grid gap-3 sm:grid-cols-2">
            {open.map(s => (
              <Card key={s.id} className="flex flex-col gap-3 p-4">
                <div className="flex flex-wrap gap-1.5"><Badge variant="info">Suggested</Badge>{s.flagCount > 0 ? <Badge variant="warning">{s.flagCount} need you</Badge> : <Badge variant="success">No flags</Badge>}{s.addedCount > 0 && <Badge>{s.addedCount} added by Jizza</Badge>}</div>
                <div><h2 className="text-sm font-semibold">{s.name}</h2>{s.purpose && <p className="text-xs text-gray-500">{s.purpose}</p>}</div>
                <p className="text-xs text-gray-500">{s.stepCount} steps{s.inputs.length ? ` · inputs: ${s.inputs.join(', ')}` : ''}</p>
                {duration > 0 && s.fromMs != null && (
                  <div className="relative h-1.5 rounded bg-gray-100 dark:bg-gray-800" title={`From ${clock(s.fromMs)} to ${clock(s.toMs)}`}>
                    <i className="absolute inset-y-0 rounded bg-brand-500/70" style={{ left: `${(s.fromMs / duration) * 100}%`, width: `${Math.max(2, (((s.toMs ?? s.fromMs) - s.fromMs) / duration) * 100)}%` }} />
                  </div>
                )}
                <div className="flex gap-2"><Button size="sm" onClick={() => onReview(s)}>Review step by step</Button>
                  <Button size="sm" variant="ghost" loading={dismiss.isPending && dismiss.variables?.id === s.id}
                    onClick={() => { void confirmAction(`Dismiss "${s.name}"? Nothing is saved.`, { confirmLabel: 'Dismiss' }).then(ok => { if (ok) dismiss.mutate(s) }) }}>Dismiss</Button></div>
              </Card>
            ))}
          </div>
          {decided.length > 0 && (
            <Card className="space-y-1 p-4"><p className="text-xs font-semibold uppercase tracking-wide text-gray-500">Decided</p>
              {decided.map(s => <p key={s.id} className="text-sm">{s.name}: {s.status === 'approved' ? <Link className="text-brand-600 hover:underline" to={`/workflows?open=${s.workflowId}`}>saved</Link> : 'dismissed'}</p>)}
            </Card>
          )}
          {media.leftOut.length > 0 && <Card className="p-4"><p className="mb-1 text-xs font-semibold uppercase tracking-wide text-gray-500">Left out</p><LeftOut items={media.leftOut} /></Card>}
        </div>
      )}
      {media.expiresAt && media.status !== 'deleted' && media.segments.length > 0 && (
        <p className="mt-4 text-xs text-gray-500">The video is deleted when every suggestion is approved or dismissed, or on {new Date(media.expiresAt).toLocaleDateString()}, whichever comes first.</p>
      )}
    </>
  )
}

function Progress({ done, busy, label }: { done: boolean; busy?: boolean; label: string }) {
  return (
    <div className="flex items-center gap-2 text-sm">
      {done ? <span className="grid h-4 w-4 place-items-center rounded-full bg-ok text-[10px] text-white">✓</span>
        : busy ? <Spinner /> : <span className="h-4 w-4 rounded-full border-2 border-gray-300" />}
      <span>{label}</span>
    </div>
  )
}

function LeftOut({ items }: { items: { when: string; what: string }[] }) {
  return <ul className="list-disc space-y-0.5 pl-5 text-sm text-gray-600 dark:text-gray-400">{items.map((l, i) => <li key={i}>{l.when && <span className="font-mono text-xs">{l.when} </span>}{l.what}</li>)}</ul>
}

const STATE_BADGE: Record<StepState, { label: string; variant: 'default' | 'success' | 'warning' | 'danger' | 'info' } | null> = {
  pending: null,
  accepted: { label: 'Accepted', variant: 'success' },
  edited: { label: 'Edited', variant: 'success' },
  deleted: { label: 'Deleted', variant: 'danger' },
  unmapped: { label: 'Needs you', variant: 'warning' },
  pick: { label: 'Needs a pick', variant: 'warning' },
}

function Walkthrough({ media, suggestion, recordingId, onBack, onDone, openNext }: {
  media: RecordWithJizzaMedia
  suggestion: RecordWithJizzaSuggestion
  recordingId: string
  onBack: () => void
  onDone: () => void
  openNext: (s: RecordWithJizzaSuggestion | null) => void
}) {
  const draftId = suggestion.draftId!
  const client = useQueryClient()
  const navigate = useNavigate()
  const draft = useQuery({ queryKey: ['web-recording', draftId], queryFn: () => webApi.getRecording(draftId) })
  const [index, setIndex] = useState(0)
  const [error, setError] = useState<string | null>(null)
  const [note, setNote] = useState<string | null>(null)
  const [renaming, setRenaming] = useState<string | null>(null)
  const [stage, setStage] = useState<'review' | 'approve' | 'saved'>('review')
  const [savedId, setSavedId] = useState<string | null>(null)
  const [name, setName] = useState(suggestion.name)
  const [picking, setPicking] = useState<string>()
  const [fullEdit, setFullEdit] = useState(false)
  /** Record a path: the path being chosen for a step, then recorded in Chrome onto it. */
  const [pathFor, setPathFor] = useState<number | null>(null)
  const [recordPath, setRecordPath] = useState<{ seq: number; label: string; url?: string; path: Omit<RecordedPath, 'parent' | 'id'> } | null>(null)
  const steps = useMemo(() => draft.data?.steps ?? [], [draft.data])
  const depths = useMemo(() => pathDepths(steps), [steps])
  const step = steps[Math.min(index, Math.max(0, steps.length - 1))]
  const fail = (e: unknown) => setError(e instanceof Error ? e.message : 'Something went wrong')
  const set = (r: Recording) => client.setQueryData(['web-recording', draftId], r)

  const edit = useMutation({ mutationFn: (ops: EditOp[]) => webApi.editRecording(draftId, ops),
    onSuccess: (r, ops) => {
      setError(null); set(r)
      const moved = ops.find(o => o.op === 'move')
      if (moved) { setIndex(moved.toIndex ?? index); return }
      if (ops.some(o => o.op === 'accept' || o.op === 'delete')) {
        const next = nextOpen(r.steps ?? [], index)
        if (next >= 0) setIndex(next)
      }
    }, onError: fail })
  const tryStep = useMutation({
    mutationFn: (s: RecordedStep) => webApi.testStep({ deviceId: draft.data!.deviceId!, action: s.step.action, version: s.step.version ?? 1, inputs: (s.step.input ?? {}) as Record<string, unknown> }),
    onSuccess: res => setNote(res.status === 'succeeded' ? 'Ran in Chrome: it worked.' : `Ran in Chrome: ${res.error?.detail ?? res.message ?? 'it did not work'}.`),
    onError: fail })
  const save = useMutation({ mutationFn: () => webApi.saveRecording(draftId, { name: name.trim() || suggestion.name }),
    onSuccess: res => {
      setSavedId(res.workflowId); setStage('saved'); onDone()
      void client.invalidateQueries({ queryKey: ['workflows'] }); void client.invalidateQueries({ queryKey: ['web-recordings'] })
    }, onError: fail })

  // Pick on page: the person clicks the element in Chrome; it becomes this step's element.
  useEffect(() => {
    if (!picking || !step) return
    let stop = false
    const seq = step.seq
    const timer = setInterval(async () => {
      try {
        const r: PickResult = await webApi.pickResult(picking)
        if (stop || r.status === 'waiting') return
        setPicking(undefined)
        if (r.status === 'done' && r.element) edit.mutate([{ op: 'update', seq, patch: { element: r.element } } as EditOp])
        else if (r.error?.kind !== 'cancelled_by_person') setError(r.error?.detail ?? 'Picking did not finish.')
      } catch (e) {
        if (!stop) { setPicking(undefined); fail(e) }
      }
    }, 1000)
    return () => { stop = true; clearInterval(timer) }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [picking])
  const pick = async () => {
    if (!draft.data?.deviceId || !step) return
    setError(null)
    try {
      const started = await webApi.pick({ deviceId: draft.data.deviceId, url: step.step.meta?.url, prompt: `Click "${step.step.label ?? 'the element'}"` })
      setPicking(started.commandId)
    } catch (e) { fail(e) }
  }

  const act = useCallback((what: string) => {
    if (!step || edit.isPending) return
    setNote(null)
    const seq = step.seq
    if (what === 'accept') edit.mutate([{ op: 'accept', seq }])
    if (what === 'delete') edit.mutate([{ op: 'delete', seq }])
    if (what === 'restore') edit.mutate([{ op: 'restore', seq }])
    if (what === 'merge') edit.mutate([{ op: 'merge', seq }])
    if (what === 'up' && index > 0) edit.mutate([{ op: 'move', seq, toIndex: index - 1 }])
    if (what === 'down' && index < steps.length - 1) edit.mutate([{ op: 'move', seq, toIndex: index + 1 }])
    if (what === 'note') {
      // Keep what Jizza could not map as a note on the step before, then leave it out.
      const before = steps.slice(0, index).reverse().find(s => !s.deleted)
      const text = (step.step.label ?? '').replace(/^Not mapped: /, '')
      edit.mutate(before ? [{ op: 'note', seq: before.seq, note: `Also: ${text}`.slice(0, 500) }, { op: 'delete', seq }] : [{ op: 'delete', seq }])
    }
  }, [step, edit, index, steps])

  useEffect(() => {
    if (stage !== 'review') return
    const onKey = (e: KeyboardEvent) => {
      if (/INPUT|SELECT|TEXTAREA/.test((e.target as HTMLElement)?.tagName ?? '')) return
      if (e.key === 'ArrowRight') setIndex(i => Math.min(steps.length - 1, i + 1))
      else if (e.key === 'ArrowLeft') setIndex(i => Math.max(0, i - 1))
      else if (e.key === 'a' || e.key === 'A') act('accept')
      else if (e.key === 'e' || e.key === 'E') setRenaming(step?.step.label ?? '')
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [stage, steps.length, act, step])

  if (draft.isLoading) return <div className="grid place-items-center py-16"><Spinner /></div>
  if (draft.isError || !draft.data) return <LoadError what="the suggestion" onRetry={() => void draft.refetch()} />
  if (draft.data.status === 'saved' && stage === 'review') {
    return <Card className="p-4 text-sm">This suggestion is already saved. <button className="text-brand-600 hover:underline" onClick={onBack}>Back to the suggestions</button></Card>
  }
  const left = remaining(steps)
  const c = counts(steps)
  const nextSuggestion = media.suggestions.find(s => s.status === 'open' && s.id !== suggestion.id)

  if (stage === 'saved') {
    return (
      <div className="space-y-4">
        <p className="rounded-lg bg-ok-soft px-3 py-2 text-sm"><b>Saved "{name}".</b> It's in your recordings and runs like any other. Activity keeps what Jizza suggested and what you approved.</p>
        <div className="flex flex-wrap gap-2">
          <Button onClick={() => navigate(`/workflows?open=${savedId}`)}>Open the workflow</Button>
          <Link to="/recordings" className="self-center text-sm font-medium text-brand-600 hover:underline">Back to recordings</Link>
        </div>
        {nextSuggestion && (
          <Card className="flex flex-wrap items-center gap-3 p-3"><Badge variant="info">Suggested</Badge><b className="text-sm">{nextSuggestion.name}</b><span className="text-xs text-gray-500">from the same recording</span>
            <Button size="sm" className="ml-auto" onClick={() => openNext(nextSuggestion)}>Review step by step</Button></Card>
        )}
      </div>
    )
  }

  if (stage === 'approve') {
    const kept = steps.filter(s => !s.deleted)
    return (
      <Card className="space-y-4 p-4">
        <h2 className="text-base font-semibold">Approve "{name}"?</h2>
        <label className="block text-xs font-semibold uppercase tracking-wide text-gray-500" htmlFor="rwj-name">Workflow name</label>
        <input id="rwj-name" className="w-full rounded-lg border border-gray-300 bg-white px-3 py-2 text-sm dark:border-gray-700 dark:bg-gray-900" value={name} onChange={e => setName(e.target.value)} maxLength={120} />
        <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
          <dt className="text-gray-500">Steps</dt><dd>{c.kept}</dd>
          <dt className="text-gray-500">Run inputs</dt><dd>{suggestion.inputs.join(', ') || 'none'}</dd>
          <dt className="text-gray-500">From the AI</dt><dd>{c.accepted} accepted as suggested, {c.edited} changed by you, {c.deleted} deleted, {c.addedKept} added by Jizza and kept</dd>
          <dt className="text-gray-500">Cannot be undone</dt><dd>{kept.filter(s => s.step.meta?.irreversible).map(s => s.step.label).join(', ') || 'none'}</dd>
        </dl>
        <ol className="list-decimal space-y-0.5 pl-5 text-sm">{kept.map(s => (
          <li key={s.seq} style={pathOf(s) ? { marginLeft: `${pathDepths(kept)[kept.indexOf(s)] * 1.25}rem` } : undefined}>
            {s.step.label}{pathOf(s) && <> <PathChip step={s} steps={steps} /></>}
          </li>
        ))}</ol>
        <p className="rounded-lg bg-ok-soft px-3 py-2 text-sm"><b>Runs exactly as reviewed.</b> Every step uses an action Jizza already has. When it runs, no AI decides anything. If a page changes, the run stops and asks you.</p>
        {error && <p role="alert" className="text-sm text-bad">{error}</p>}
        <div className="flex gap-2"><Button variant="secondary" onClick={() => setStage('review')}>Back to review</Button><Button loading={save.isPending} onClick={() => save.mutate()}>Approve and save</Button></div>
      </Card>
    )
  }

  if (!step) return <Card className="p-4 text-sm">This suggestion has no steps. <button className="text-brand-600 hover:underline" onClick={onBack}>Back</button></Card>
  const state = stepState(step)
  const ai = step.step.meta?.ai
  const origin = ai?.origin ?? 'recorded'
  const target = targetName(step)
  const ways = waysOf(step)
  const inputs = shownInputs(step)
  const online = !!draft.data.deviceId

  return (
    <div className="space-y-4">
      <RecordFlow key={draftId} open={fullEdit} mode="module" recordingId={draftId} onClose={() => { setFullEdit(false); void draft.refetch() }}
        onSaved={wid => { setSavedId(wid); setStage('saved'); onDone() }} />
      {recordPath && (
        <RecordFlow key={`path-${recordPath.seq}`} open mode="insert" attachLabel="Add steps to the path"
          defaults={{ deviceId: draft.data.deviceId, url: recordPath.url, name: `Path for ${recordPath.label}`.slice(0, 120) }}
          onClose={() => setRecordPath(null)}
          onAttach={rid => edit.mutate([{ op: 'attachRecording', seq: recordPath.seq, recordingId: rid, path: recordPath.path }])} />
      )}
      <div className="flex flex-wrap items-center gap-2">
        <h1 className="text-lg font-semibold">{suggestion.name}</h1><Badge variant="info">Preview</Badge>
        <div className="ml-auto flex gap-2"><Button size="sm" variant="ghost" onClick={onBack}>All suggestions</Button><Button size="sm" variant="secondary" onClick={() => setFullEdit(true)} title="Inputs, saved logins, notes and conditions, in the full recording review">Open full editor</Button></div>
      </div>
      <div className="flex flex-wrap items-center gap-1" role="group" aria-label="Steps">
        {steps.map((s, i) => {
          const st = stepState(s)
          const chip = pathChip(s, steps)
          return (
            <button key={s.seq} aria-label={`Step ${i + 1}: ${s.step.label ?? ''}${chip ? ` (${chip.text})` : ''}`} aria-current={i === index}
              onClick={() => setIndex(i)} title={chip?.text}
              className={`h-6 min-w-[26px] rounded-md border px-1.5 font-mono text-[11px] ${chip ? `border-dashed ${chip.kind === 'side' ? 'ring-1 ring-amber-400' : 'ring-1 ring-teal-400'}` : ''} ${i === index ? 'outline outline-2 outline-offset-1 outline-brand-500' : ''} ${st === 'deleted' ? 'border-gray-200 text-gray-400 line-through dark:border-gray-700' : isDone(st) ? 'border-ok bg-ok-soft text-ok' : st === 'unmapped' || st === 'pick' ? 'border-warn bg-warn-soft text-warn' : 'border-gray-200 dark:border-gray-700'}`}>{chip ? '↳' : ''}{i + 1}</button>
          )
        })}
        <span className="ml-2 text-xs text-gray-500"><kbd>A</kbd> accept · <kbd>E</kbd> rename · <kbd>←</kbd><kbd>→</kbd> steps</span>
      </div>

      <div className="grid gap-4 lg:grid-cols-[minmax(0,1.25fr)_minmax(0,1fr)]">
        <Moment media={media} recordingId={recordingId} step={step} />
        <Card className="flex flex-col">
          <div className="space-y-1.5 border-b border-gray-200 p-4 dark:border-gray-800">
            <div className="flex flex-wrap items-center gap-1.5 text-xs">
              <span className="text-gray-500">Step {index + 1} of {steps.length}</span>
              <Badge variant={origin === 'unmapped' ? 'danger' : origin === 'recorded' ? 'default' : 'info'}>{ORIGIN_LABEL[origin] ?? 'Recorded'}</Badge>
              {step.step.action === 'flow.each' && <Badge>Starts a loop</Badge>}
              {step.step.meta?.irreversible && <Badge variant="warning">Cannot be undone</Badge>}
              {STATE_BADGE[state] && <Badge variant={STATE_BADGE[state]!.variant}>{STATE_BADGE[state]!.label}</Badge>}
              <PathChip step={step} steps={steps} />
            </div>
            {pathOf(step) && (() => {
              const parent = steps.findIndex(x => x.seq === pathOf(step)!.parent)
              return <p className="text-xs text-gray-500">On a path of step {parent + 1}{parent >= 0 ? `: ${steps[parent].step.label ?? ''}` : ''}. {pathChip(step, steps)?.kind === 'side' ? 'It runs when the popup shows, then that step carries on.' : 'It runs when that step makes this choice.'}</p>
            })()}
            {renaming != null ? (
              <form className="flex gap-2" onSubmit={e => { e.preventDefault(); if (renaming.trim()) edit.mutate([{ op: 'relabel', seq: step.seq, label: renaming.trim() }]); setRenaming(null) }}>
                <input autoFocus aria-label="Step name" className="min-w-0 flex-1 rounded-lg border border-gray-300 bg-white px-2 py-1 text-sm dark:border-gray-700 dark:bg-gray-900" value={renaming} maxLength={200} onChange={e => setRenaming(e.target.value)} />
                <Button size="sm" type="submit">Save</Button><Button size="sm" variant="ghost" type="button" onClick={() => setRenaming(null)}>Cancel</Button>
              </form>
            ) : <p className="text-base font-semibold">{step.step.label}</p>}
            {ai?.does && <p className="text-sm text-gray-600 dark:text-gray-400">{ai.does}</p>}
          </div>
          <div className="flex-1 space-y-3 p-4 text-sm">
            {picking && <p className="rounded-lg bg-brand-50 px-3 py-2 dark:bg-brand-950"><b>Click it on the page in Chrome.</b> Press Esc there to cancel.</p>}
            {(state === 'unmapped' || state === 'pick') && ai?.flag && <p className="rounded-lg bg-warn-soft px-3 py-2"><b>Needs you.</b> {ai.flag}</p>}
            {note && <p className="rounded-lg bg-gray-100 px-3 py-2 dark:bg-gray-800" role="status">{note}</p>}
            {error && <p role="alert" className="rounded-lg bg-bad-soft px-3 py-2 text-bad">{error}</p>}
            <Field label="Action"><span className="font-medium">{origin === 'unmapped' ? 'None: no Jizza action does this' : step.step.action}</span>{origin !== 'unmapped' && <span className="ml-2 font-mono text-xs text-gray-500">{step.step.action}@{step.step.version ?? 1}</span>}</Field>
            {(target || ways.length > 0) && (
              <Field label="Target"><p className="font-medium">{target ?? 'Element'}</p>
                <div className="mt-1 space-y-0.5">{ways.map((w, i) => <div key={i} className="overflow-x-auto whitespace-nowrap rounded bg-gray-100 px-1.5 py-0.5 font-mono text-[11px] dark:bg-gray-800">{w}</div>)}</div></Field>
            )}
            {state === 'pick' && <Field label="Target"><span className="text-warn">Not picked yet</span></Field>}
            {inputs.length > 0 && (
              <Field label="Inputs">{inputs.map(x => (
                <div key={x.field} className="mt-1 flex flex-wrap items-center gap-2 rounded-md border border-gray-200 px-2 py-1 dark:border-gray-700">
                  <span className="font-mono text-[11px] text-gray-500">{x.field}</span>
                  {x.input ? <><Badge variant="info">Run input: {x.input}</Badge><span className="text-xs text-gray-500">recorded {x.value}</span></> : <span>{x.value}</span>}
                </div>
              ))}</Field>
            )}
            {(ai?.why || ai?.confidence) && <p className="rounded-lg bg-brand-50 px-3 py-2 text-xs dark:bg-brand-950"><b>Why Jizza suggests this</b>{ai?.confidence ? ` · confidence ${ai.confidence}` : ''}<br />{ai?.why}</p>}
            {steps.some(x => pathOf(x)?.parent === step.seq) && (
              <Field label="Paths">
                <ul className="space-y-1" aria-label="Path steps">
                  {steps.map((x, i) => (pathOf(x)?.parent === step.seq ? (
                    <li key={x.seq} className="flex flex-wrap items-center gap-1.5" style={{ marginLeft: `${Math.max(0, depths[i] - depths[index] - 1) * 1}rem` }}>
                      <CornerDownRight className="h-3.5 w-3.5 text-gray-400" />
                      <button type="button" className="text-left text-sm hover:underline" onClick={() => setIndex(i)}>{i + 1}. {x.step.label ?? x.step.action}</button>
                      <PathChip step={x} steps={steps} />
                    </li>
                  ) : null))}
                </ul>
              </Field>
            )}
            {pathFor === step.seq && (
              <RecordPathForm step={step} onCancel={() => setPathFor(null)}
                onRecord={path => { setPathFor(null); setRecordPath({ seq: step.seq, label: step.step.label ?? step.step.action, url: step.step.meta?.url, path }) }} />
            )}
          </div>
          <div className="flex flex-wrap gap-1.5 border-t border-gray-200 p-3 dark:border-gray-800">
            {state === 'deleted' ? <Button size="sm" variant="secondary" onClick={() => act('restore')}>Undo delete</Button>
              : origin === 'unmapped' ? <>
                <Button size="sm" onClick={() => act('delete')}>Leave it out</Button>
                <Button size="sm" variant="secondary" onClick={() => act('note')}>Keep as a note</Button>
              </> : <>
                <Button size="sm" disabled={state === 'pick'} loading={edit.isPending && edit.variables?.[0]?.op === 'accept'} onClick={() => act('accept')}><Check className="h-4 w-4" />Accept</Button>
                <Button size="sm" variant="secondary" onClick={() => setRenaming(step.step.label ?? '')}><Pencil className="h-4 w-4" />Rename</Button>
                {step.step.action.startsWith('browser.') && <Button size="sm" variant="secondary" disabled={!online || !!picking} onClick={() => void pick()} title={online ? undefined : 'The browser that recorded this is not here'}><Crosshair className="h-4 w-4" />Pick on page</Button>}
                {step.step.action.startsWith('browser.') && state !== 'pick' && <Button size="sm" variant="secondary" disabled={!online} loading={tryStep.isPending} onClick={() => tryStep.mutate(step)}><Play className="h-4 w-4" />Try in Chrome</Button>}
                <Button size="sm" variant="secondary" onClick={() => act('merge')}><Merge className="h-4 w-4" />Merge with next</Button>
                {canRecordPath(step) && <Button size="sm" variant="secondary" disabled={!online || pathFor === step.seq} title={online ? 'Record steps in Chrome that run on a path of this step' : 'The browser that recorded this is not here'}
                  onClick={() => setPathFor(step.seq)}><span className="h-2 w-2 rounded-full bg-red-500" />Record a path</Button>}
                {pathOf(step) && <Button size="sm" variant="secondary" loading={edit.isPending && edit.variables?.[0]?.op === 'path'}
                  onClick={() => edit.mutate([{ op: 'path', seq: step.seq, path: null }])}><Unlink className="h-4 w-4" />Take off the path</Button>}
                <Button size="sm" variant="ghost" aria-label="Move up" onClick={() => act('up')} disabled={index === 0}><ArrowUp className="h-4 w-4" /></Button>
                <Button size="sm" variant="ghost" aria-label="Move down" onClick={() => act('down')} disabled={index === steps.length - 1}><ArrowDown className="h-4 w-4" /></Button>
                <Button size="sm" variant="ghost" className="text-bad" onClick={() => act('delete')}><Trash2 className="h-4 w-4" />Delete</Button>
              </>}
          </div>
        </Card>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex gap-2"><Button variant="secondary" disabled={index === 0} onClick={() => setIndex(i => i - 1)}>‹ Previous step</Button><Button variant="secondary" disabled={index >= steps.length - 1} onClick={() => setIndex(i => i + 1)}>Next step ›</Button></div>
        <div className="flex items-center gap-3"><span className="text-sm text-gray-500">{left ? `${left} step${left === 1 ? '' : 's'} left to review` : 'All steps reviewed'}</span>
          <Button disabled={!canApprove(steps)} onClick={() => setStage('approve')}>Approve workflow</Button></div>
      </div>
    </div>
  )
}

/** What a path recorded for a step is for: one of its fields (a side path, maybe for one value) or one of its choices. */
function RecordPathForm({ step, onRecord, onCancel }: {
  step: RecordedStep
  onRecord: (path: Omit<RecordedPath, 'parent' | 'id'>) => void
  onCancel: () => void
}) {
  const fields = pathFields(step)
  const choices = pathChoices(step)
  const targets = [
    ...choices.map(c => ({ id: `choice:${c}`, label: c })),
    ...fields.map(f => ({ id: `field:${f.key}`, label: `${f.label} (a popup after it)` })),
    ...(choices.length ? [] : [{ id: 'step', label: 'The whole step (a popup after it)' }]),
  ]
  const [target, setTarget] = useState(targets[0]?.id ?? 'step')
  const [value, setValue] = useState('')
  const [on, setOn] = useState<'popup' | 'always'>('popup')
  const field = target.startsWith('field:') ? fields.find(f => `field:${f.key}` === target) : undefined
  const side = !target.startsWith('choice:')
  const submit = () => {
    if (target.startsWith('choice:')) { onRecord({ choice: target.slice(7) }); return }
    onRecord({ ...(field ? { field: field.key } : {}), ...(value.trim() ? { value: value.trim() } : {}), on })
  }
  return (
    <form role="group" aria-label="Record a path" className="space-y-2 rounded-lg border border-gray-200 p-3 dark:border-gray-700" onSubmit={e => { e.preventDefault(); submit() }}>
      <p className="text-xs text-gray-600 dark:text-gray-400">Do the steps of the path in Chrome. A side path comes back to this step; a choice path goes on from the choice.</p>
      <label className="block text-xs font-medium">Path for
        <select aria-label="Path for" className="mt-1 w-full rounded-lg border border-gray-300 bg-white px-2 py-1.5 text-sm dark:border-gray-700 dark:bg-gray-900" value={target} onChange={e => setTarget(e.target.value)}>
          {targets.map(t => <option key={t.id} value={t.id}>{t.label}</option>)}
        </select>
      </label>
      {side && <>
        <label className="block text-xs font-medium">Only for the value (optional)
          <input aria-label="Path value" list={`path-values-${step.seq}`} className="mt-1 w-full rounded-lg border border-gray-300 bg-white px-2 py-1.5 text-sm dark:border-gray-700 dark:bg-gray-900" value={value} maxLength={200} onChange={e => setValue(e.target.value)} />
          <datalist id={`path-values-${step.seq}`}>{(field?.options ?? []).map(o => <option key={o} value={o} />)}</datalist>
        </label>
        <label className="block text-xs font-medium">Runs when
          <select aria-label="Runs when" className="mt-1 w-full rounded-lg border border-gray-300 bg-white px-2 py-1.5 text-sm dark:border-gray-700 dark:bg-gray-900" value={on} onChange={e => setOn(e.target.value as 'popup' | 'always')}>
            <option value="popup">A popup shows</option>
            <option value="always">Always{field ? ' (for the value)' : ''}</option>
          </select>
        </label>
      </>}
      <div className="flex gap-2">
        <Button size="sm" type="submit" disabled={side && on === 'always' && !!field && !value.trim()}>Record in Chrome</Button>
        <Button size="sm" type="button" variant="ghost" onClick={onCancel}>Cancel</Button>
      </div>
    </form>
  )
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return <div><p className="mb-0.5 text-[11px] font-semibold uppercase tracking-wide text-gray-500">{label}</p>{children}</div>
}

/** The video moment of a step: its picture before or after, or three seconds of video around it. */
function Moment({ media, recordingId, step }: { media: RecordWithJizzaMedia; recordingId: string; step: RecordedStep }) {
  const [kind, setKind] = useState<'before' | 'after' | 'video'>('after')
  const [src, setSrc] = useState<string>()
  const [failed, setFailed] = useState(false)
  const ms = step.step.meta?.videoMs ?? null
  const frame = kind === 'video' ? undefined : frameFor(media, step, kind)
  const seg = kind === 'video' && ms != null ? segmentAt(media, Math.max(0, ms - 1500)) : undefined
  useEffect(() => {
    let url: string | undefined
    let stop = false
    setFailed(false)
    setSrc(undefined)
    const load = frame != null ? recordWithJizzaApi.frame(recordingId, frame)
      : seg ? recordWithJizzaApi.segment(recordingId, seg.idx) : null
    if (!load) return
    load.then(blob => { if (stop) return; url = URL.createObjectURL(blob); setSrc(url) }).catch(() => { if (!stop) setFailed(true) })
    return () => { stop = true; if (url) URL.revokeObjectURL(url) }
  }, [recordingId, frame, seg?.idx, kind])
  const duration = media.durationMs ?? 0
  const gone = media.status === 'deleted'
  return (
    <Card className="flex flex-col overflow-hidden" padding="none">
      <div className="relative grid aspect-[16/10] max-w-full place-items-center bg-gray-100 dark:bg-gray-900">
        {gone && kind === 'video' ? <p className="text-sm text-gray-500">The video has been deleted.</p>
          : failed ? <p className="text-sm text-gray-500">No picture for this step.</p>
          : !src ? (frame == null && !seg ? <p className="text-sm text-gray-500">{kind === 'video' ? 'No video for this moment.' : 'No picture for this step.'}</p> : <Spinner />)
          : kind === 'video' ? <video key={src} src={src} controls autoPlay muted className="h-full w-full object-contain"
              onLoadedMetadata={e => { if (seg) e.currentTarget.currentTime = seg.offsetMs / 1000 }} />
          : <img src={src} alt={`The page ${kind} "${step.step.label ?? 'this step'}"`} className="h-full w-full object-contain" />}
        <span className="absolute bottom-2 left-2 rounded bg-gray-900/80 px-1.5 py-0.5 font-mono text-[11px] text-white">{clock(ms)} / {clock(duration)}</span>
      </div>
      {duration > 0 && (
        <div className="relative mx-3 mt-3 h-1 rounded bg-gray-200 dark:bg-gray-800">
          {(media.cut ?? []).map(([a, b], i) => <i key={i} className="absolute inset-y-[-3px] rounded bg-gray-400/40" style={{ left: `${(a / duration) * 100}%`, width: `${((b - a) / duration) * 100}%` }} title="Cut before sending" />)}
          {ms != null && <i className="absolute -top-1.5 h-4 w-1.5 -translate-x-1/2 rounded bg-brand-500" style={{ left: `${Math.min(100, (ms / duration) * 100)}%` }} />}
        </div>
      )}
      <div className="flex flex-wrap gap-1.5 p-3">
        {(['before', 'after', 'video'] as const).map(k => (
          <Button key={k} size="sm" variant={kind === k ? 'primary' : 'secondary'} onClick={() => setKind(k)}>
            {k === 'video' ? <><Video className="h-4 w-4" />Play around this step</> : k === 'before' ? 'Before' : 'After'}
          </Button>
        ))}
      </div>
    </Card>
  )
}
