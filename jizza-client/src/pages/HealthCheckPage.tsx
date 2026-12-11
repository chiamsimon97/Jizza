import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { AlarmClockOff, CalendarX2, CheckCircle2, HeartPulse, PlugZap, Workflow } from 'lucide-react'
import { healthApi, type HealthSection } from '@/api/activity'
import { MonitorTabs } from '@/components/history/MonitorTabs'
import { PageHeader } from '@/components/ui/PageHeader'
import { Card } from '@/components/ui/Card'
import { Spinner } from '@/components/ui/Spinner'
import { relativeTime } from '@/lib/timeRange'

const WINDOWS = [1, 7, 30] as const

const SECTIONS: { key: 'schedules' | 'runs' | 'tools' | 'waiting'; title: string; empty: string; icon: typeof Workflow }[] = [
  { key: 'schedules', title: 'Scheduled jobs failing', empty: 'Every scheduled job ran fine.', icon: CalendarX2 },
  { key: 'runs', title: 'Routine runs that failed', empty: 'No routine run failed.', icon: Workflow },
  { key: 'tools', title: 'Apps and tools that gave errors', empty: 'No app or tool gave an error.', icon: PlugZap },
  { key: 'waiting', title: 'Questions nobody answered', empty: 'Nothing is stuck waiting for you.', icon: AlarmClockOff },
]

/** Activity > Health check: what went wrong lately, each with a way to look into it. */
export function HealthCheckPage() {
  const [days, setDays] = useState<(typeof WINDOWS)[number]>(7)
  const { data, isLoading, isError } = useQuery({ queryKey: ['activity-health', days], queryFn: () => healthApi.report(days) })

  return (
    <div className="page max-w-5xl">
      <MonitorTabs />
      <PageHeader icon={HeartPulse} title="Health check" description="What went wrong lately, and where to fix it." />
      <div role="group" aria-label="Time window" className="mb-4 inline-flex rounded-lg border border-gray-200 p-0.5 dark:border-gray-800">
        {WINDOWS.map(d => (
          <button key={d} type="button" aria-pressed={days === d} onClick={() => setDays(d)}
            className={`rounded-md px-3 py-1 text-sm ${days === d ? 'bg-gray-900 text-white dark:bg-gray-100 dark:text-gray-900' : 'text-gray-600 dark:text-gray-300'}`}>
            {d === 1 ? 'Today' : `${d} days`}
          </button>
        ))}
      </div>

      {isLoading && <div className="flex justify-center py-16"><Spinner /></div>}
      {isError && <p role="alert" className="text-sm text-red-600">Couldn’t load the health check. Try again in a moment.</p>}
      {data && (
        <>
          <p aria-live="polite" className={`mb-4 flex items-center gap-2 text-sm ${data.total ? 'text-amber-700 dark:text-amber-300' : 'text-emerald-700 dark:text-emerald-300'}`}>
            {data.total ? null : <CheckCircle2 className="h-4 w-4" />}
            {data.total ? `${data.total} ${data.total === 1 ? 'problem' : 'problems'} in this window.` : 'All good: nothing went wrong in this window.'}
          </p>
          <div className="grid gap-4 md:grid-cols-2">
            {SECTIONS.map(({ key, ...s }) => <SectionCard key={key} section={data[key]} {...s} />)}
          </div>
        </>
      )}
    </div>
  )
}

function SectionCard({ title, empty, icon: Icon, section }: { title: string; empty: string; icon: typeof Workflow; section: HealthSection }) {
  return (
    <Card>
      <h2 className="flex items-center gap-2 text-sm font-semibold text-gray-900 dark:text-gray-100">
        <Icon className={`h-4 w-4 ${section.total ? 'text-amber-500' : 'text-gray-400'}`} />
        {title}
        <span className="ml-auto rounded-full bg-gray-100 px-2 text-xs tabular-nums text-gray-600 dark:bg-gray-800 dark:text-gray-300">{section.total}</span>
      </h2>
      {section.items.length === 0 ? (
        <p className="mt-3 text-sm text-gray-500">{empty}</p>
      ) : (
        <ul className="mt-3 divide-y divide-gray-100 dark:divide-gray-800">
          {section.items.map((p, i) => {
            const body = (
              <>
                <span className="flex items-baseline gap-2">
                  <span className="truncate text-sm font-medium text-gray-900 dark:text-gray-100">{p.title}</span>
                  {p.times > 1 && <span className="shrink-0 text-xs text-amber-600">{p.times}×</span>}
                  {p.lastAt && <time dateTime={p.lastAt} className="ml-auto shrink-0 text-xs text-gray-400">{relativeTime(p.lastAt)}</time>}
                </span>
                {p.detail && <span className="mt-0.5 block truncate text-xs text-gray-500">{p.detail}</span>}
              </>
            )
            return (
              <li key={i} className="py-2">
                {p.link ? <Link to={p.link} className="block rounded hover:bg-gray-50 dark:hover:bg-gray-800/50">{body}</Link> : body}
              </li>
            )
          })}
        </ul>
      )}
    </Card>
  )
}
