import { AlertTriangle, ArrowRightCircle, CheckCircle2, CircleDashed, Clock, Info, Users, UserRound, Bell } from 'lucide-react'
import type { DryRunResult, DryRunStep } from '@/organization/blueprintTypes'
import { workingDays } from '@/organization/model/clock'
import { coverageGaps, hoursText, stepKindText, whoText } from '@/organization/model/dryrun'
import { StageBadge } from '@/organization/components/job/parts'

const WHO_ICON = { person: UserRound, queue: Users, none: AlertTriangle, notice: Bell } as const

function Step({ step, n, depth, current, upcoming }: { step: DryRunStep; n: string; depth: number; current: boolean; upcoming: boolean }) {
  const who = whoText(step)
  const Icon = WHO_ICON[who.kind]
  const hours = hoursText(step.workingHours)
  return (
    <li aria-current={current ? 'step' : undefined} aria-label={`${n} ${step.name}`}
      className={`rounded-lg border p-3 text-sm ${current ? 'border-brand-500 bg-brand-50/50 ring-2 ring-brand-500/20 dark:bg-brand-900/10' : 'border-gray-200 dark:border-gray-700'} ${upcoming ? 'opacity-70' : ''}`}
      style={depth > 0 ? { marginLeft: `${Math.min(depth, 3) * 1.25}rem` } : undefined}>
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <span className="font-mono text-xs text-gray-600 dark:text-gray-400">{n}</span>
        <span className="font-semibold text-gray-900 dark:text-gray-100">{step.name}</span>
        <span className="text-xs text-gray-600 dark:text-gray-400">{stepKindText(step.kind)}</span>
        {step.attempt > 1 && <span className="font-mono text-xs text-gray-600 dark:text-gray-400">Attempt {step.attempt}</span>}
        {current && <span className="inline-flex items-center gap-1 rounded-full bg-brand-100 px-2 py-0.5 text-xs font-medium text-brand-700 dark:bg-brand-900/40 dark:text-brand-200"><ArrowRightCircle className="h-3.5 w-3.5" aria-hidden="true" />The pretend job is here</span>}
      </div>
      <p className={`mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 ${who.kind === 'none' ? 'text-amber-800 dark:text-amber-300' : 'text-gray-800 dark:text-gray-200'}`}>
        <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
        <span className="font-medium">{who.text}</span>
        {who.kind === 'person' && step.unit && <span className="text-gray-600 dark:text-gray-400">· {step.unit}</span>}
        <StageBadge badge={step.badge} />
        {hours && <span className="inline-flex items-center gap-1 text-xs text-gray-600 dark:text-gray-400"><Clock className="h-3.5 w-3.5" aria-hidden="true" />{hours}</span>}
      </p>
      {step.why && <p className="mt-1 text-xs text-gray-700 dark:text-gray-300">{step.why}</p>}
      {(step.needsMet.length > 0 || step.needsMissing.length > 0) && (
        <ul className="mt-1.5 space-y-0.5 text-xs" aria-label="What it needs">
          {step.needsMet.length > 0 && (
            <li className="flex items-start gap-1.5 text-green-800 dark:text-green-300">
              <CheckCircle2 className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              <span>Needs, and has: <span className="font-mono">{step.needsMet.join(', ')}</span></span>
            </li>
          )}
          {step.needsMissing.length > 0 && (
            <li className="flex items-start gap-1.5 text-red-800 dark:text-red-300">
              <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              <span><b>Missing:</b> <span className="font-mono">{step.needsMissing.join(', ')}</span>. No earlier step returns {step.needsMissing.length === 1 ? 'it' : 'them'}.</span>
            </li>
          )}
        </ul>
      )}
      {step.returns.length > 0 && <p className="mt-1 text-xs text-gray-600 dark:text-gray-400">Hands back: <span className="font-mono">{step.returns.join(', ')}</span></p>}
      {step.teamBlueprint && (
        <p className="mt-1.5 text-xs font-medium text-gray-700 dark:text-gray-300">Opens the team blueprint “{step.teamBlueprint}”{step.childSteps?.length ? ':' : '.'}</p>
      )}
      {step.childSteps && step.childSteps.length > 0 && (
        <ol className="mt-2 space-y-2" aria-label={`Steps of ${step.teamBlueprint ?? 'the team blueprint'}`}>
          {step.childSteps.map((c, i) => <Step key={`${c.nodeId}-${i}`} step={c} n={`${n.replace(/\.$/, '')}.${i + 1}`} depth={1} current={false} upcoming={upcoming} />)}
        </ol>
      )}
    </li>
  )
}

/**
 * The result of a dry run (spec 7.7): who gets each stage and why, the steps of a team blueprint indented under
 * its stage, the hand-back coverage and the route estimate. `current` marks the step the pretend job is at; steps
 * after it are shown fainter. Nothing here was written or sent.
 */
export function DryRunList({ result, current = null }: { result: DryRunResult; current?: number | null }) {
  const gaps = coverageGaps(result.coverage)
  return (
    <div className="space-y-4">
      {!result.complete && (
        <p role="note" className="flex items-start gap-2 rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-900 dark:bg-amber-950/30 dark:text-amber-200">
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span><b>The pretend job did not reach the end.</b> A step may be stuck, or the route may loop.</span>
        </p>
      )}
      <ol className="space-y-2" aria-label="Who gets each stage">
        {result.steps.map((s, i) => (
          <Step key={`${s.nodeId}-${i}`} step={s} n={`${i + 1}.`} depth={0} current={current === i} upcoming={current !== null && i > current} />
        ))}
        {result.steps.length === 0 && <li className="text-sm text-gray-600 dark:text-gray-400">The pretend job found no step to run.</li>}
      </ol>

      <section aria-label="Hand-back coverage">
        <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">What comes back to the poster</h3>
        {result.coverage.length === 0 ? <p className="text-sm text-gray-600 dark:text-gray-400">This blueprint hands nothing back.</p> : (
          <ul className="mt-1 space-y-1">
            {result.coverage.map(c => (
              <li key={c.key} className="flex items-start gap-2 text-sm">
                {c.covered
                  ? <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-green-700 dark:text-green-400" aria-hidden="true" />
                  : c.required ? <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-red-700 dark:text-red-400" aria-hidden="true" />
                    : <CircleDashed className="mt-0.5 h-4 w-4 shrink-0 text-gray-500" aria-hidden="true" />}
                <span className="text-gray-800 dark:text-gray-200">
                  <span className="font-medium">{c.label}</span>
                  {!c.required && <span className="text-xs text-gray-600 dark:text-gray-400"> (optional)</span>}
                  {c.covered ? <span className="text-gray-600 dark:text-gray-400"> · filled by {c.by ?? 'an earlier step'}</span>
                    : <span className={c.required ? 'font-medium text-red-800 dark:text-red-300' : 'text-gray-600 dark:text-gray-400'}> · {c.required ? 'nothing fills this' : 'left empty'}</span>}
                </span>
              </li>
            ))}
          </ul>
        )}
        {gaps.length > 0 && <p className="mt-1 text-xs text-red-800 dark:text-red-300">{gaps.length} required {gaps.length === 1 ? 'field is' : 'fields are'} not filled on this run.</p>}
      </section>

      <section aria-label="Route estimate" className="text-sm text-gray-800 dark:text-gray-200">
        <h3 className="font-semibold text-gray-900 dark:text-gray-100">Route estimate</h3>
        {result.estimateWorkingDays == null || result.estimateWorkingDays <= 0
          ? <p className="text-gray-600 dark:text-gray-400">No clock is set on this route yet, so there is nothing to estimate.</p>
          : (
            <p>
              About <b>{workingDays(result.estimateWorkingDays)}</b> from start to hand back, along the longest path
              {result.estimatePath.length > 0 && <>: <span className="text-gray-700 dark:text-gray-300">{result.estimatePath.join(' → ')}</span></>}.
            </p>
          )}
      </section>

      {result.notes.length > 0 && (
        <ul aria-label="Notes" className="space-y-1 text-xs text-gray-700 dark:text-gray-300">
          {result.notes.map((n, i) => <li key={i} className="flex items-start gap-1.5"><Info className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />{n}</li>)}
        </ul>
      )}
    </div>
  )
}
