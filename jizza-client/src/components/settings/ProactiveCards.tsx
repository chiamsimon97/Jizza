import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Card } from '@/components/ui/Card'
import { Button } from '@/components/ui/Button'
import { Switch } from '@/components/ui/Switch'
import { proactiveApi, type CheckInResult, type ProactiveChange, type ProactiveSettings } from '@/api/proactive'

const KEY = ['proactive']
const hhmm = (t: string) => t.slice(0, 5)
const input = 'rounded-md border border-gray-300 bg-white px-2 py-1 text-sm dark:border-gray-700 dark:bg-gray-900'

/** Settings › General: the morning brief (G33) and check-ins (G26). */
export function ProactiveCards() {
  const qc = useQueryClient()
  const { data } = useQuery({ queryKey: KEY, queryFn: () => proactiveApi.get() })
  const save = useMutation({ mutationFn: (c: ProactiveChange) => proactiveApi.update(c), onSuccess: s => qc.setQueryData(KEY, s) })
  const [sent, setSent] = useState<string | null>(null)
  const [checked, setChecked] = useState<CheckInResult | null>(null)
  const brief = useMutation({ mutationFn: () => proactiveApi.sendBrief(), onSuccess: r => { setSent(r.notificationId ? 'Sent. It’s in your notifications.' : 'Nothing to put in a brief right now.'); void qc.invalidateQueries({ queryKey: KEY }) } })
  const checkIn = useMutation({ mutationFn: () => proactiveApi.checkIn(), onSuccess: r => { setChecked(r); void qc.invalidateQueries({ queryKey: KEY }) } })
  if (!data) return null
  const s: ProactiveSettings = data
  return (
    <>
      <Card padding="lg">
        <div className="flex items-start gap-3">
          <div className="min-w-0 flex-1">
            <h2 className="text-sm font-semibold text-gray-900 dark:text-gray-100">Morning brief</h2>
            <p className="text-sm text-gray-500 dark:text-gray-400">Updates that can wait are kept quietly and sent together once a day, each with a link. Nothing urgent and no question waits for it.</p>
          </div>
          <Switch checked={s.briefEnabled} label={s.briefEnabled ? 'Turn the morning brief off' : 'Turn the morning brief on'} onChange={on => save.mutate({ briefEnabled: on })} />
        </div>
        {s.briefEnabled && (
          <div className="mt-3 space-y-2 text-sm text-gray-700 dark:text-gray-300">
            <label className="flex items-center gap-2">Send it at
              <input type="time" aria-label="Brief time" className={input} defaultValue={hhmm(s.briefAt)} onBlur={e => e.target.value && e.target.value !== hhmm(s.briefAt) && save.mutate({ briefAt: e.target.value })} />
              <span className="text-xs text-gray-500">({s.timeZone})</span>
            </label>
            <label className="flex items-center gap-2">
              <input type="checkbox" checked={s.routineToBrief} onChange={e => save.mutate({ routineToBrief: e.target.checked })} />
              Also keep everyday updates for the brief, not only the ones marked as able to wait
            </label>
            <div className="flex flex-wrap items-center gap-3">
              <span className="text-xs text-gray-500">{s.heldForBrief} {s.heldForBrief === 1 ? 'update is' : 'updates are'} waiting for the next brief.</span>
              <Button size="sm" variant="secondary" loading={brief.isPending} onClick={() => brief.mutate()}>Send it now</Button>
              {sent && <span role="status" className="text-xs text-gray-500">{sent}</span>}
            </div>
          </div>
        )}
      </Card>
      <Card padding="lg">
        <div className="flex items-start gap-3">
          <div className="min-w-0 flex-1">
            <h2 className="text-sm font-semibold text-gray-900 dark:text-gray-100">Check-ins</h2>
            <p className="text-sm text-gray-500 dark:text-gray-400">During your hours, Jizza looks over waiting questions, jobs about to run, failing jobs and your standing instructions, and tells you only when something needs you. It uses the cheapest model and never runs anything.</p>
          </div>
          <Switch checked={s.checkInsEnabled} label={s.checkInsEnabled ? 'Turn check-ins off' : 'Turn check-ins on'} onChange={on => save.mutate({ checkInsEnabled: on })} />
        </div>
        {s.checkInsEnabled && (
          <div className="mt-3 flex flex-wrap items-center gap-x-4 gap-y-2 text-sm text-gray-700 dark:text-gray-300">
            <label className="flex items-center gap-2">Every
              <select aria-label="How often" className={input} value={s.checkInEveryMinutes} onChange={e => save.mutate({ checkInEveryMinutes: Number(e.target.value) })}>
                {[15, 30, 60, 120, 240].map(m => <option key={m} value={m}>{m < 60 ? `${m} minutes` : `${m / 60} ${m === 60 ? 'hour' : 'hours'}`}</option>)}
              </select>
            </label>
            <label className="flex items-center gap-2">from
              <input type="time" aria-label="Check-ins from" className={input} defaultValue={hhmm(s.checkInFrom)} onBlur={e => e.target.value && e.target.value !== hhmm(s.checkInFrom) && save.mutate({ checkInFrom: e.target.value })} />
            </label>
            <label className="flex items-center gap-2">until
              <input type="time" aria-label="Check-ins until" className={input} defaultValue={hhmm(s.checkInUntil)} onBlur={e => e.target.value && e.target.value !== hhmm(s.checkInUntil) && save.mutate({ checkInUntil: e.target.value })} />
            </label>
            <label className="flex items-center gap-2">Monthly limit
              <input type="number" min={0} step={0.5} aria-label="Monthly limit" className={`${input} w-24`} defaultValue={s.checkInMonthlyLimit} onBlur={e => Number(e.target.value) !== s.checkInMonthlyLimit && save.mutate({ checkInMonthlyLimit: Number(e.target.value) })} />
              <span className="text-xs text-gray-500">{s.checkInSpentThisMonth.toFixed(2)} used this month</span>
            </label>
            <Button size="sm" variant="secondary" loading={checkIn.isPending} onClick={() => checkIn.mutate()}>Check in now</Button>
          </div>
        )}
        {checked && (
          <p role="status" className="mt-2 text-xs text-gray-600 dark:text-gray-300">
            {checked.spoke ? `Jizza said: “${checked.message}” (${checked.level === 'brief' ? 'kept for your brief' : 'sent now'}). Why: ${checked.why}`
              : `Nothing to tell you. ${checked.why ?? ''}`}
          </p>
        )}
        {save.error && <p role="alert" className="mt-2 text-sm text-red-600">{(save.error as Error).message}</p>}
      </Card>
    </>
  )
}
