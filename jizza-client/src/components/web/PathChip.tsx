import type { RecordedStep } from '@/api/web'
import { pathChip } from './jizzaReview'

/** The chip a recorded step on a branch path shows: amber for a side path, teal for a choice. */
export function PathChip({ step, steps }: { step: RecordedStep; steps: RecordedStep[] }) {
  const chip = pathChip(step, steps)
  if (!chip) return null
  return (
    <span data-testid="path-chip" className={`inline-flex max-w-full items-center truncate rounded-full px-2 py-0.5 text-[11px] font-semibold ${chip.kind === 'side'
      ? 'border border-dashed border-amber-400 bg-amber-50 text-amber-700 dark:bg-amber-500/10 dark:text-amber-300'
      : 'border border-teal-300 bg-teal-50 text-teal-700 dark:bg-teal-500/10 dark:text-teal-300'}`}>
      {chip.text}
    </span>
  )
}
