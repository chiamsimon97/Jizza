import type { WaitRow } from '@/organization/panelTypes'

/** Working minutes in plain words: "40 min", "2 h 30 min", "5 h"; a dash when no stage finished in the window. */
export function medianText(minutes: number | null | undefined): string {
  if (minutes == null || !Number.isFinite(minutes) || minutes < 0) return '—'
  const m = Math.round(minutes)
  if (m < 60) return m === 0 ? 'under a minute' : `${m} min`
  const h = Math.floor(m / 60)
  return m % 60 ? `${h} h ${m % 60} min` : `${h} h`
}

/** Whether a row has anything to say: a stage nothing ever happened at is not a row worth a line. */
export const hasActivity = (r: WaitRow) => r.open > 0 || r.finished > 0 || r.pastDue > 0 || r.sentBack > 0

/** The table's totals, for the line under it. */
export function totals(rows: WaitRow[]): { open: number; pastDue: number; sentBack: number } {
  return rows.reduce((t, r) => ({ open: t.open + r.open, pastDue: t.pastDue + r.pastDue, sentBack: t.sentBack + r.sentBack }), { open: 0, pastDue: 0, sentBack: 0 })
}

/** The most-waiting stage, for a sentence that opens the table; null when nothing waits. */
export function busiest(rows: WaitRow[]): WaitRow | null {
  return rows.filter(r => r.open > 0).sort((a, b) => b.open - a.open || b.pastDue - a.pastDue)[0] ?? null
}
