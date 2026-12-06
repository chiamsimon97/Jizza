import { useState, type ReactNode } from 'react'
import { Check, Copy } from 'lucide-react'
import { fieldClass } from '@/components/ui/SlideOver'
import { InSection } from './PanelSection'
import { Labelled } from './controls'

type SetConfig = (patch: Record<string, unknown>, key?: string) => void

const obj = (v: unknown): Record<string, unknown> => (v && typeof v === 'object' && !Array.isArray(v) ? v as Record<string, unknown> : {})

/**
 * Tries before giving up and the wait between them: the engine's retry for every step
 * ({@code retry.maxAttempts}, {@code retry.backoffMillis}; 3 tries, 1 second, doubling).
 */
export function TriesFields({ config, setConfig }: { config: Record<string, unknown>; setConfig: SetConfig }) {
  const retry = obj(config.retry)
  const setRetry = (patch: Record<string, unknown>) => {
    const next = { ...retry, ...patch }
    for (const k of Object.keys(next)) if (next[k] === undefined) delete next[k]
    setConfig({ retry: Object.keys(next).length ? next : undefined })
  }
  return (
    <div className="grid grid-cols-2 gap-2">
      <Labelled label="Tries before giving up" hint="1 means it doesn't try again.">
        <input type="number" aria-label="Tries before giving up" min={1} max={10} className={fieldClass}
          value={typeof retry.maxAttempts === 'number' ? retry.maxAttempts : 3}
          onChange={e => setRetry({ maxAttempts: Math.max(1, Math.min(10, Number(e.target.value) || 1)) })} />
      </Labelled>
      <Labelled label="Seconds between tries" hint="Doubles after each try.">
        <input type="number" aria-label="Seconds between tries" min={0} max={600} className={fieldClass}
          value={typeof retry.backoffMillis === 'number' ? retry.backoffMillis / 1000 : 1}
          onChange={e => setRetry({ backoffMillis: Math.round(Math.max(0, Math.min(600, Number(e.target.value) || 0)) * 1000) })} />
      </Labelled>
    </div>
  )
}

/** What happens when the step still fails ({@code onFailure}) and when nobody answers ({@code ifNoAnswer}). */
export function FailureFields({ config, setConfig }: { config: Record<string, unknown>; setConfig: SetConfig }) {
  return <>
    <Labelled label="When it still fails">
      <select aria-label="When it still fails" className={fieldClass} value={config.onFailure === 'dead_letter' ? 'dead_letter' : 'intervene'}
        onChange={e => setConfig({ onFailure: e.target.value === 'dead_letter' ? 'dead_letter' : undefined })}>
        <option value="intervene">Ask me what to do</option>
        <option value="dead_letter">Stop the run</option>
      </select>
    </Labelled>
    {config.onFailure !== 'dead_letter' && (
      <Labelled label="If I don't answer in time" hint="Used when the question in your inbox runs out of time unanswered.">
        <select aria-label="If I don't answer in time" className={fieldClass}
          value={config.ifNoAnswer === 'skip' || config.ifNoAnswer === 'retry' ? config.ifNoAnswer : 'stop'}
          onChange={e => setConfig({ ifNoAnswer: e.target.value === 'stop' ? undefined : e.target.value })}>
          <option value="stop">Stop the run</option>
          <option value="skip">Skip this step</option>
          <option value="retry">Try again</option>
        </select>
      </Labelled>
    )}
  </>
}

/** Timing & reliability and If it fails, for a step the engine retries and asks about. */
export function ReliabilitySections({ config, setConfig, tries = true, timing, failing }: {
  config: Record<string, unknown>; setConfig: SetConfig
  /** False for steps whose failures are permanent (a formula, a condition): trying again can't help. */
  tries?: boolean
  /** The step's own timing settings, shown before the tries. */
  timing?: ReactNode
  /** The step's own failure settings, shown before the common ones. */
  failing?: ReactNode
}) {
  return <>
    {(tries || timing) && (
      <InSection id="timing">
        {timing}
        {tries && <TriesFields config={config} setConfig={setConfig} />}
      </InSection>
    )}
    <InSection id="fail">
      {failing}
      <FailureFields config={config} setConfig={setConfig} />
    </InSection>
  </>
}

/** The step's ID, which formulas use to read its result, with a button to copy it. */
export function StepIdField({ id }: { id: string }) {
  const [copied, setCopied] = useState(false)
  return (
    <div className="flex min-w-0 flex-col gap-1">
      <span className="text-xs font-medium text-gray-700 dark:text-gray-300">Step ID</span>
      <div className="flex min-w-0 items-center gap-2">
        <code className="min-w-0 flex-1 truncate rounded-md bg-gray-100 px-2 py-1 text-[11px] text-gray-700 dark:bg-gray-800 dark:text-gray-300">{id}</code>
        <button type="button" aria-label="Copy step ID"
          onClick={() => { void navigator.clipboard?.writeText(id).then(() => setCopied(true), () => undefined) }}
          className="inline-flex shrink-0 items-center gap-1 rounded-md px-2 py-1 text-[11px] font-medium text-brand-700 ring-1 ring-inset ring-brand-500/30 hover:bg-brand-50 dark:text-brand-300 dark:hover:bg-brand-500/10">
          {copied ? <Check className="h-3 w-3" /> : <Copy className="h-3 w-3" />}{copied ? 'Copied' : 'Copy'}
        </button>
      </div>
      <span className="text-[11px] text-gray-500 dark:text-gray-400">Formulas read this step's result as nodes.{id}.</span>
    </div>
  )
}
