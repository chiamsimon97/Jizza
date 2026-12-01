import type { ReplayJob, ReplayStage } from '@/organization/panelTypes'

/** "2 h", "30 min": the time a stage's clock allows, or took; a dash without one. */
export function hoursText(hours: number | null | undefined): string {
  if (hours == null || !Number.isFinite(hours) || hours < 0) return '—'
  const minutes = Math.round(hours * 60)
  if (minutes < 60) return minutes === 0 ? '0 min' : `${minutes} min`
  const h = Math.floor(minutes / 60)
  return minutes % 60 ? `${h} h ${minutes % 60} min` : `${h} h`
}

/** One row of the comparison: a stage, what really happened and what the draft would do. */
export interface ReplayRow { stage: string; then: ReplayStage | null; now: ReplayStage | null; changed: boolean }

/** Pairs the real stages with the replayed ones by name, in the order they happened and then any the draft adds. */
export function replayRows(job: Pick<ReplayJob, 'actual' | 'replayed'>): ReplayRow[] {
  const now = new Map<string, ReplayStage>()
  for (const s of job.replayed) if (!now.has(s.stage)) now.set(s.stage, s)
  const seen = new Set<string>()
  const rows: ReplayRow[] = []
  for (const s of job.actual) {
    if (seen.has(s.stage)) continue
    seen.add(s.stage)
    const n = now.get(s.stage) ?? null
    rows.push({ stage: s.stage, then: s, now: n, changed: n === null || (!!s.who && !!n.who && s.who !== n.who) })
  }
  for (const [stage, n] of now) if (!seen.has(stage)) rows.push({ stage, then: null, now: n, changed: true })
  return rows
}

/** The line over the list: how many of the replayed jobs would have gone differently. */
export function replaySummary(differing: number, jobs: number): string {
  if (jobs === 0) return 'There are no finished jobs to replay yet.'
  if (differing === 0) return `All ${jobs} recent ${jobs === 1 ? 'job' : 'jobs'} would have gone the same way.`
  return `${differing} of ${jobs} recent ${jobs === 1 ? 'job' : 'jobs'} would have gone differently.`
}
