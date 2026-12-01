import { Link } from 'react-router-dom'
import { CheckCircle2, FileText } from 'lucide-react'
import type { JobView } from '@/organization/jobTypes'
import { display } from '@/organization/model/returns'
import { durationText, filledText, runsText } from '@/organization/model/report'
import { SectionCard } from './parts'

/**
 * What came back from a finished job: each field and who filled it, the gate decisions, the time each stage took,
 * and how often it was reworked. Everything is the viewer's own view of the job: a field they may not see is not here.
 */
export function ReportSection({ view }: { view: JobView }) {
  const r = view.report
  if (!r) return null
  return (
    <SectionCard title="Report" hint={`${filledText(r)} · took ${durationText(r.totalSeconds)} · ${r.reworkCount === 0 ? 'no rework' : `sent back ${r.reworkCount} time${r.reworkCount === 1 ? '' : 's'}`}`}>
      <div className="space-y-4">
        {r.summary && (
          <p className="rounded-lg bg-gray-50 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800/60 dark:text-gray-300">
            {r.summary.text} <span className="text-xs text-gray-500 dark:text-gray-400">(written from the job’s numbers, not saved)</span>
          </p>
        )}
        <ul className="space-y-1">
          {r.fields.map(f => {
            const filled = f.value !== null && f.value !== undefined && f.value !== ''
            return (
              <li key={f.key} className="flex flex-wrap items-baseline gap-x-2 text-sm">
                <CheckCircle2 className={`h-4 w-4 self-center ${filled ? 'text-green-600 dark:text-green-400' : 'text-gray-300 dark:text-gray-600'}`} aria-hidden="true" />
                <span className="font-medium text-gray-900 dark:text-gray-100">{f.label}</span>
                <span className="text-gray-800 dark:text-gray-200">{filled ? display(f, f.value) : 'Not filled'}</span>
                {filled && f.filledBy && <span className="text-gray-500 dark:text-gray-400">by {f.filledBy}</span>}
              </li>
            )
          })}
        </ul>
        {r.stages.length > 0 && (
          <table className="w-full text-sm">
            <caption className="sr-only">Time spent in each stage</caption>
            <thead><tr className="text-left text-xs text-gray-500 dark:text-gray-400">
              <th scope="col" className="pb-1 font-medium">Stage</th><th scope="col" className="pb-1 font-medium">Time</th><th scope="col" className="pb-1 font-medium">Done by</th>
            </tr></thead>
            <tbody>
              {r.stages.map(s => (
                <tr key={s.stage} className="border-t border-gray-100 dark:border-gray-800">
                  <th scope="row" className="py-1 pr-3 text-left font-medium text-gray-900 dark:text-gray-100">{s.stage}{runsText(s.attempts) && <span className="ml-1 text-xs font-normal text-gray-500 dark:text-gray-400">{runsText(s.attempts)}</span>}</th>
                  <td className="py-1 pr-3 text-gray-700 dark:text-gray-300">{durationText(s.seconds)}</td>
                  <td className="py-1 text-gray-700 dark:text-gray-300">{s.doneBy.join(', ') || '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {r.gates.length > 0 && (
          <ul className="space-y-1 text-sm text-gray-700 dark:text-gray-300">
            {r.gates.map((g, i) => <li key={i}><span className="font-medium">{g.stage}:</span> {g.decision}{g.by ? ` by ${g.by}` : ''}{g.comment ? ` · “${g.comment}”` : ''}</li>)}
          </ul>
        )}
        {r.files.length > 0 && (
          <p className="flex items-center gap-1 text-sm text-gray-700 dark:text-gray-300"><FileText className="h-4 w-4" aria-hidden="true" />{r.files.length} file{r.files.length === 1 ? '' : 's'} on this job.</p>
        )}
        {view.parent && <p className="text-xs text-gray-500 dark:text-gray-400">Part of <Link to={`/work/jobs/${view.parent.id}`} className="text-brand-600 hover:underline dark:text-brand-400">{view.parent.number}</Link>.</p>}
      </div>
    </SectionCard>
  )
}
