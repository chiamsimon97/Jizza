import type { JobReport } from '@/organization/jobTypes'

/** Seconds as plain words: "under an hour", "5 hours", "3 days". */
export function durationText(seconds: number): string {
  const s = Math.max(0, Math.round(seconds))
  if (s < 3600) return 'under an hour'
  const hours = Math.floor(s / 3600)
  if (hours < 48) return `${hours} hour${hours === 1 ? '' : 's'}`
  const days = Math.floor(hours / 24)
  return `${days} days`
}

/** "7 of 8 fields filled", the line shown on top of a report. */
export const filledText = (r: Pick<JobReport, 'filled' | 'total'>) => `${r.filled} of ${r.total} field${r.total === 1 ? '' : 's'} filled`

/** How often a stage ran, when it ran more than once ("ran 3 times"); empty for a single pass. */
export const runsText = (runs: number) => (runs > 1 ? `ran ${runs} times` : '')
