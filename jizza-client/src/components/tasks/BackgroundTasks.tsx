import { useEffect, useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router-dom'
import { CheckCircle2, Circle, Loader2, Plus, XCircle } from 'lucide-react'
import { Card } from '@/components/ui/Card'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { EmptyState } from '@/components/ui/EmptyState'
import { SlideOver, Field, fieldClass } from '@/components/ui/SlideOver'
import { backgroundTasksApi, type BackgroundStep, type BackgroundTask } from '@/api/backgroundTasks'

const KEY = ['background-tasks']
const STATUS: Record<BackgroundTask['status'], { label: string; variant: 'default' | 'success' | 'warning' | 'danger' | 'info' }> = {
  proposed: { label: 'Waiting for your go-ahead', variant: 'warning' },
  running: { label: 'Working', variant: 'info' },
  paused: { label: 'Paused', variant: 'default' },
  done: { label: 'Done', variant: 'success' },
  stuck: { label: 'Needs you', variant: 'danger' },
  stopped: { label: 'Stopped', variant: 'default' },
  declined: { label: 'Declined', variant: 'default' },
}

/** G18: Tasks › Background. Each task's parts as a checklist, with what each found. */
export function BackgroundTasks() {
  const qc = useQueryClient()
  const { data } = useQuery({
    queryKey: KEY, queryFn: () => backgroundTasksApi.list(),
    refetchInterval: q => (q.state.data ?? []).some(t => t.status === 'running') ? 5000 : false,
  })
  const [adding, setAdding] = useState(false)
  const [params] = useSearchParams()
  const focus = params.get('focus')
  useEffect(() => {
    if (focus && data) document.getElementById(`bg-${focus}`)?.scrollIntoView({ block: 'center' })
  }, [focus, data])
  const done = (t: BackgroundTask) => qc.setQueryData<BackgroundTask[]>(KEY, list => (list ?? []).map(x => x.id === t.id ? t : x))
  const pause = useMutation({ mutationFn: (id: string) => backgroundTasksApi.pause(id), onSuccess: done })
  const resume = useMutation({ mutationFn: (id: string) => backgroundTasksApi.resume(id), onSuccess: done })
  const stop = useMutation({ mutationFn: (id: string) => backgroundTasksApi.stop(id), onSuccess: done })

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-3">
        <p className="min-w-0 flex-1 text-sm text-gray-500 dark:text-gray-400">
          Big asks Jizza works through part by part while you're away. When Jizza suggests one, it asks you first. Each stops at its time or spend limit and tells you when it's done or stuck.
        </p>
        <Button size="sm" onClick={() => setAdding(true)}><Plus className="h-4 w-4" />New background task</Button>
      </div>
      {data && data.length === 0 && (
        <EmptyState icon={Loader2} title="Nothing in the background" description="Ask Jizza something big, like “research ten CRM vendors”, and it can offer to work on it here." />
      )}
      {data?.map(t => (
        <Card key={t.id} padding="lg" id={`bg-${t.id}`} className={focus === t.id ? 'ring-2 ring-brand-400' : undefined}>
          <div className="flex flex-wrap items-start gap-3">
            <div className="min-w-0 flex-1">
              <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{t.title}</h3>
              <p className="text-xs text-gray-500">
                {t.steps.filter(s => s.state === 'done').length} of {t.steps.length} parts done · {Math.round(t.workedMinutes)} of {t.maxMinutes} min · spend {t.spent.toFixed(2)} of {t.spendLimit.toFixed(2)}
              </p>
            </div>
            <Badge variant={STATUS[t.status].variant}>{STATUS[t.status].label}</Badge>
            {t.status === 'running' && <Button size="sm" variant="secondary" onClick={() => pause.mutate(t.id)}>Pause</Button>}
            {(t.status === 'paused' || t.status === 'stuck') && <Button size="sm" onClick={() => resume.mutate(t.id)}>Go on</Button>}
            {['proposed', 'running', 'paused', 'stuck'].includes(t.status) && <Button size="sm" variant="ghost" onClick={() => stop.mutate(t.id)}>Stop</Button>}
          </div>
          {t.lastError && t.status === 'stuck' && <p role="status" className="mt-2 text-sm text-red-700 dark:text-red-300">{t.lastError}</p>}
          <ol className="mt-3 space-y-2">
            {t.steps.map((s, i) => <StepRow key={i} step={s} n={i + 1} />)}
          </ol>
          {t.conversationId && <Link className="mt-3 inline-block text-xs text-brand-700 underline dark:text-brand-300" to={`/chat?conversationId=${t.conversationId}`}>Open the work in chat</Link>}
        </Card>
      ))}
      {adding && <NewTask onClose={() => setAdding(false)} onSaved={() => { setAdding(false); void qc.invalidateQueries({ queryKey: KEY }) }} />}
    </div>
  )
}

function StepRow({ step, n }: { step: BackgroundStep; n: number }) {
  const icon = step.state === 'done' ? <CheckCircle2 className="h-4 w-4 text-emerald-600" aria-label="Done" />
    : step.state === 'failed' ? <XCircle className="h-4 w-4 text-red-600" aria-label="Failed" />
      : step.state === 'running' ? <Loader2 className="h-4 w-4 animate-spin text-brand-600" aria-label="Working" />
        : <Circle className="h-4 w-4 text-gray-300" aria-label="Not started" />
  return (
    <li className="flex gap-2 text-sm">
      <span className="mt-0.5">{icon}</span>
      <div className="min-w-0 flex-1">
        <p className="text-gray-900 dark:text-gray-100">{n}. {step.title}</p>
        {step.result && <p className="whitespace-pre-line text-xs text-gray-600 dark:text-gray-400">{step.result}</p>}
      </div>
    </li>
  )
}

function NewTask({ onClose, onSaved }: { onClose: () => void; onSaved: () => void }) {
  const [title, setTitle] = useState('')
  const [ask, setAsk] = useState('')
  const [parts, setParts] = useState('')
  const [hours, setHours] = useState('2')
  const save = useMutation({
    mutationFn: () => backgroundTasksApi.create({
      title, ask, parts: parts.split('\n').map(p => p.trim()).filter(Boolean), maxMinutes: Math.round(Number(hours) * 60),
    }),
    onSuccess: onSaved,
  })
  const submit = (e: FormEvent) => { e.preventDefault(); save.mutate() }
  return (
    <SlideOver open onClose={onClose} title="New background task" description="Jizza starts on it now and works through the parts in order.">
      <form onSubmit={submit} className="space-y-4">
        <Field label="Title"><input className={fieldClass} value={title} onChange={e => setTitle(e.target.value)} placeholder="Research ten CRM vendors" /></Field>
        <Field label="What you want"><textarea className={fieldClass} rows={3} value={ask} onChange={e => setAsk(e.target.value)} placeholder="Compare price, features and Indian support for each" /></Field>
        <Field label="Parts, one per line" hint="Leave empty to do it in one go."><textarea className={fieldClass} rows={5} value={parts} onChange={e => setParts(e.target.value)} /></Field>
        <Field label="Stop after (hours)"><input className={fieldClass} type="number" min="0.1" max="24" step="0.5" value={hours} onChange={e => setHours(e.target.value)} /></Field>
        {save.error && <p role="alert" className="text-sm text-red-600">{(save.error as Error).message}</p>}
        <Button type="submit" loading={save.isPending}>Start</Button>
      </form>
    </SlideOver>
  )
}
