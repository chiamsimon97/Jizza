import { useEffect, useRef, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { ChevronLeft, ChevronRight, FlaskConical, Pause, Play } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { Button } from '@/components/ui/Button'
import { fieldClass } from '@/components/ui/SlideOver'
import type { DryRunPriority, DryRunResult } from '@/organization/blueprintTypes'
import { DRY_PRIORITIES, tally } from '@/organization/model/dryrun'
import { errorText } from '@/organization/useOrgActions'
import { DryRunList } from './DryRunList'

interface Props {
  blueprintId: string
  /** Saves the draft first, so the run is of what is on the board. False when saving failed. */
  beforeRun?: () => Promise<boolean>
  /** Changes whenever the route does; a result older than this is said to be from an earlier draft. */
  version: unknown
  /** The step the pretend job is at, so the board can light it; null for none. Must be a stable function. */
  onCurrent: (result: DryRunResult | null, index: number | null) => void
}

/**
 * The Dry run button (spec 7.7): a pretend job goes along the draft and the page lists who would get each stage
 * and why. It sends nothing and writes nothing. The pretend job can be played along the board, or stepped.
 */
export function DryRunSection({ blueprintId, beforeRun, version, onCurrent }: Props) {
  const [priority, setPriority] = useState<DryRunPriority>('normal')
  const [result, setResult] = useState<DryRunResult | null>(null)
  const [ranOn, setRanOn] = useState<unknown>(null)
  const [index, setIndex] = useState<number | null>(null)
  const [playing, setPlaying] = useState(false)
  const [blocked, setBlocked] = useState('')
  const timer = useRef<number>()

  const run = useMutation({ mutationFn: () => organizationApi.dryRun(blueprintId, { version: 'draft', priority }) })

  const move = (next: number | null, r: DryRunResult | null = result) => {
    setIndex(next)
    onCurrent(r, next)
  }

  const start = async () => {
    setBlocked('')
    setPlaying(false)
    if (beforeRun && !(await beforeRun())) { setBlocked('The draft could not be saved, so it was not run. Fix that and try again.'); return }
    run.mutate(undefined, {
      onSuccess: r => { setResult(r); setRanOn(version); move(r.steps.length > 0 ? 0 : null, r); setPlaying(r.steps.length > 1) },
    })
  }

  useEffect(() => {
    if (!playing || !result) return
    timer.current = window.setTimeout(() => {
      if (index !== null && index + 1 < result.steps.length) move(index + 1)
      else setPlaying(false)
    }, 900)
    return () => window.clearTimeout(timer.current)
    // `move` only reads the result and index of this render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [playing, index, result])

  useEffect(() => () => onCurrent(null, null), [onCurrent])

  const last = (result?.steps.length ?? 0) - 1
  const t = result ? tally(result) : null
  const stale = result !== null && ranOn !== version

  return (
    <section aria-label="Dry run" className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <div className="flex flex-wrap items-end gap-3">
        <div className="min-w-0 flex-1">
          <h2 className="font-semibold text-gray-900 dark:text-gray-100">Dry run</h2>
          <p className="text-sm text-gray-600 dark:text-gray-400">
            A pretend job goes along this route with sample answers. It shows who would get each stage and why. Nobody is told and nothing is saved.
          </p>
        </div>
        <div className="flex flex-col gap-1">
          <label htmlFor="dry-priority" className="text-xs font-medium text-gray-600 dark:text-gray-400">Priority of the pretend job</label>
          <select id="dry-priority" className={fieldClass} value={priority} onChange={e => setPriority(e.target.value as DryRunPriority)}>
            {DRY_PRIORITIES.map(p => <option key={p.value} value={p.value}>{p.label}</option>)}
          </select>
        </div>
        <Button size="sm" onClick={() => void start()} loading={run.isPending}><FlaskConical className="h-4 w-4" />{result ? 'Run again' : 'Dry run'}</Button>
      </div>

      {run.isPending && <p role="status" className="mt-3 text-sm text-gray-600 dark:text-gray-400">Running the pretend job…</p>}
      {blocked && <p role="alert" className="mt-3 text-sm text-red-700 dark:text-red-400">{blocked}</p>}
      {run.isError && <p role="alert" className="mt-3 rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700 dark:bg-red-950/40 dark:text-red-300"><b>The dry run could not finish.</b> {errorText(run.error)}</p>}

      {result && t && (
        <div className="mt-4 space-y-3">
          <p className="text-sm text-gray-700 dark:text-gray-300">
            {result.blueprint}, {result.version}: {t.steps} {t.steps === 1 ? 'step' : 'steps'}, {t.people} to a person{t.queues > 0 ? `, ${t.queues} to a shared queue` : ''}
            {t.nobody > 0 ? `, ${t.nobody} with nobody to take ${t.nobody === 1 ? 'it' : 'them'}` : ''}.
          </p>
          {stale && <p role="note" className="text-sm text-amber-800 dark:text-amber-300">The draft has changed since this run. Run again to see the new route.</p>}
          <div className="flex flex-wrap items-center gap-2" role="group" aria-label="Move the pretend job">
            <Button size="sm" variant="secondary" disabled={index === null || index <= 0} onClick={() => { setPlaying(false); move((index ?? 1) - 1) }}>
              <ChevronLeft className="h-4 w-4" />Back
            </Button>
            {playing
              ? <Button size="sm" variant="secondary" onClick={() => setPlaying(false)}><Pause className="h-4 w-4" />Pause</Button>
              : <Button size="sm" variant="secondary" disabled={last < 1} onClick={() => { if (index === null || index >= last) move(0); setPlaying(true) }}><Play className="h-4 w-4" />Play along the route</Button>}
            <Button size="sm" variant="secondary" disabled={index !== null && index >= last} onClick={() => { setPlaying(false); move(index === null ? 0 : index + 1) }}>
              Next<ChevronRight className="h-4 w-4" />
            </Button>
            <Button size="sm" variant="ghost" disabled={index === null} onClick={() => { setPlaying(false); move(null) }}>Show all</Button>
            {index !== null && <span role="status" className="text-xs text-gray-600 dark:text-gray-400">Step {index + 1} of {result.steps.length}</span>}
          </div>
          <DryRunList result={result} current={index} />
        </div>
      )}
    </section>
  )
}
