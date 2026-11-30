import { AlertTriangle, CheckCircle2, XCircle } from 'lucide-react'
import type { BpGraph, CheckProblem } from '@/organization/blueprintTypes'
import { errorsOf, settingName, warningsOf, whereOf } from '@/organization/model/checks'
import type { SaveState } from '@/organization/useDraftSaver'

const SAVE_TEXT: Record<SaveState, string> = {
  saved: 'Saved as a draft', dirty: 'Changes not saved yet', saving: 'Saving…', error: 'Couldn’t save the draft',
}

interface Props {
  problems: CheckProblem[]
  /** The route the problems are about, to put names to steps. */
  graph: BpGraph | null
  /** How the draft is saving; left out when it cannot be edited. */
  save?: SaveState
  saveError?: string
  /** The last publish was refused for these errors. */
  refused?: boolean
  /** Whether a check has run at all. */
  checked?: boolean
  onGoTo?: (nodeId: string) => void
}

/**
 * The check strip (spec 7.7): publish errors, live from saving the draft, each naming its step, its field
 * and the path from Start; the health-check warnings under them. An error says "Error" in words, not by colour alone.
 */
export function CheckStrip({ problems, graph, save, saveError, refused, checked = true, onGoTo }: Props) {
  const errors = errorsOf(problems)
  const warnings = warningsOf(problems)
  return (
    <section aria-label="Check" className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <div className="flex flex-wrap items-center gap-2">
        <h2 className="font-semibold text-gray-900 dark:text-gray-100">Check</h2>
        {save && <span role="status" className="text-xs text-gray-500 dark:text-gray-400">{SAVE_TEXT[save]}</span>}
        {refused && (
          <span className="inline-flex items-center gap-1 rounded-full bg-red-100 px-2 py-0.5 text-xs font-medium text-red-700 dark:bg-red-900/30 dark:text-red-300">
            <XCircle className="h-3.5 w-3.5" aria-hidden="true" />Publish blocked by contract errors
          </span>
        )}
      </div>
      <p className="mb-2 text-sm text-gray-500 dark:text-gray-400">Publish errors update as you save. Each names a step, a field and the path from Start.</p>
      {save === 'error' && saveError && <p role="alert" className="mb-2 text-sm text-red-600 dark:text-red-400">{saveError}</p>}

      <ul className="max-h-72 space-y-1.5 overflow-y-auto" aria-label="Check results">
        {checked && errors.length === 0 && (
          <li className="flex items-start gap-2 text-sm text-green-700 dark:text-green-400">
            <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>No publish errors. Every promised field is filled on every path.</span>
          </li>
        )}
        {!checked && <li className="text-sm text-gray-500 dark:text-gray-400">Not checked yet.</li>}
        {errors.map((p, i) => <Item key={`e${i}`} p={p} graph={graph} onGoTo={onGoTo} />)}
        {warnings.map((p, i) => <Item key={`w${i}`} p={p} graph={graph} onGoTo={onGoTo} />)}
      </ul>
    </section>
  )
}

function Item({ p, graph, onGoTo }: { p: CheckProblem; graph: BpGraph | null; onGoTo?: (nodeId: string) => void }) {
  const error = p.severity === 'ERROR'
  const where = whereOf(p, graph)
  const setting = settingName(p)
  return (
    <li data-severity={p.severity} className={`flex items-start gap-2 rounded-lg px-2.5 py-2 text-sm ${error ? 'bg-red-50 text-red-800 dark:bg-red-950/40 dark:text-red-200' : 'bg-amber-50 text-amber-900 dark:bg-amber-950/30 dark:text-amber-200'}`}>
      {error ? <XCircle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" /> : <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />}
      <div className="min-w-0 flex-1">
        <p><b>{error ? 'Error.' : 'Warning.'}</b> {p.message}</p>
        {(where.step || where.field || setting || where.path) && (
          <p className="mt-0.5 text-xs opacity-80">
            {where.step && <span>Step: <b>{where.step}</b>. </span>}
            {(where.field || setting) && <span>{setting ? 'Setting' : 'Field'}: <b className={setting ? '' : 'font-mono'}>{setting ?? where.field}</b>. </span>}
            {where.path && <span>Path: {where.path}.</span>}
          </p>
        )}
      </div>
      {p.node && onGoTo && graph?.nodes.some(n => n.id === p.node) && (
        <button type="button" onClick={() => onGoTo(p.node!)} aria-label={`Go to step ${where.step}`}
          className="shrink-0 rounded-md px-2 py-1 text-xs font-medium underline underline-offset-2 hover:bg-black/5 dark:hover:bg-white/10">
          Go to step
        </button>
      )}
    </li>
  )
}
