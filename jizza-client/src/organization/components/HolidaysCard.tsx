import { type FormEvent, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CalendarDays, Trash2 } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { LoadError } from '@/components/ui/EmptyState'
import { Field, fieldClass } from '@/components/ui/SlideOver'
import { Spinner } from '@/components/ui/Spinner'
import { PERMISSIONS } from '@/lib/permissions'
import { calendarText, escalationText, holidayProblem, sortHolidays } from '@/organization/model/calendar'
import { dateText } from '@/organization/model/job'
import { orgKeys } from '@/organization/queryKeys'
import type { OrgSettings } from '@/organization/types'
import { errorText } from '@/organization/useOrgActions'
import { useOrgAccess } from '@/organization/useOrgAccess'

/**
 * The working calendar and the holiday list (spec 2.9, 7.11). The list starts empty: Jizza ships none. Adding or
 * removing one is for people with org_settings_manage, and moves the due times of open stages on the server.
 */
export function CalendarCard({ settings }: { settings: OrgSettings | undefined }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const qc = useQueryClient()
  const access = useOrgAccess()
  const canManage = access.can(PERMISSIONS.ORG_SETTINGS_MANAGE)
  const list = useQuery({ queryKey: orgKeys.holidays(ws), queryFn: organizationApi.holidays, retry: false })
  const [day, setDay] = useState('')
  const [name, setName] = useState('')
  const [notice, setNotice] = useState('')
  const refresh = () => qc.invalidateQueries({ queryKey: orgKeys.holidays(ws) })
  const add = useMutation({ mutationFn: () => organizationApi.addHoliday({ day, name: name.trim() }), onSuccess: refresh })
  const remove = useMutation({ mutationFn: (id: string) => organizationApi.removeHoliday(id), onSuccess: refresh })

  const holidays = sortHolidays(list.data ?? [])
  const problem = day || name ? holidayProblem(day, name, holidays) : null
  const submit = (e: FormEvent) => {
    e.preventDefault()
    setNotice('')
    add.mutate(undefined, { onSuccess: () => { setNotice(`${name.trim()} on ${dateText(day)} added. Due times move on.`); setDay(''); setName('') } })
  }

  return (
    <Card padding="lg" className="max-w-xl">
      <h2 className="flex items-center gap-2 font-semibold text-gray-900 dark:text-gray-100"><CalendarDays className="h-4 w-4" aria-hidden="true" />Working calendar</h2>
      {settings?.calendar && (
        <>
          <p className="mt-1 text-sm text-gray-700 dark:text-gray-300">Working time: {calendarText(settings.calendar)}.</p>
          <p className="text-xs text-gray-600 dark:text-gray-400">One calendar for everyone. Times are shown in your own zone, with the organization’s beside them when they differ.</p>
        </>
      )}
      {settings?.escalation && (
        <ul aria-label="Notice points" className="mt-2 list-disc pl-5 text-xs text-gray-700 dark:text-gray-300">
          {escalationText(settings.escalation).map(t => <li key={t}>{t}</li>)}
        </ul>
      )}

      <h3 className="mt-4 text-sm font-semibold text-gray-900 dark:text-gray-100">Holidays</h3>
      <p className="text-xs text-gray-600 dark:text-gray-400">Days nobody works. The list starts empty; Jizza does not know your holidays. Stages do not count a holiday as working time.</p>
      {list.isPending ? <div className="py-3" role="status"><Spinner /><span className="sr-only">Loading holidays</span></div>
        : list.isError ? <div className="mt-2"><LoadError what="the holidays" onRetry={() => void list.refetch()} /></div>
          : holidays.length === 0 ? <p className="mt-2 text-sm text-gray-600 dark:text-gray-400">No holidays yet.</p> : (
            <ul aria-label="Holidays" className="mt-2 divide-y divide-gray-100 dark:divide-gray-800">
              {holidays.map(h => (
                <li key={h.id} className="flex items-center gap-3 py-1.5 text-sm">
                  <span className="w-28 shrink-0 font-mono text-gray-800 dark:text-gray-200">{dateText(h.day)}</span>
                  <span className="min-w-0 flex-1 truncate text-gray-800 dark:text-gray-200">{h.name}</span>
                  {canManage && (
                    <Button size="sm" variant="ghost" aria-label={`Remove ${h.name}`} loading={remove.isPending && remove.variables === h.id} onClick={() => remove.mutate(h.id)}>
                      <Trash2 className="h-4 w-4" />Remove
                    </Button>
                  )}
                </li>
              ))}
            </ul>
          )}
      {remove.error && <p role="alert" className="mt-2 text-sm text-red-600 dark:text-red-400">{errorText(remove.error)}</p>}

      {canManage ? (
        <form onSubmit={submit} className="mt-3 space-y-2" aria-label="Add a holiday">
          <div className="grid gap-3 sm:grid-cols-[10rem_1fr]">
            <Field label="Day"><input type="date" className={fieldClass} value={day} onChange={e => setDay(e.target.value)} /></Field>
            <Field label="Name"><input className={fieldClass} value={name} onChange={e => setName(e.target.value)} maxLength={80} placeholder="Republic Day" /></Field>
          </div>
          {problem && <p role="note" className="text-xs text-gray-600 dark:text-gray-400">{problem}</p>}
          {add.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(add.error)}</p>}
          {notice && <p role="status" className="text-sm text-green-700 dark:text-green-400">{notice}</p>}
          <Button type="submit" size="sm" loading={add.isPending} disabled={!!holidayProblem(day, name, holidays)}>Add holiday</Button>
        </form>
      ) : access.data && <p className="mt-3 text-xs text-gray-600 dark:text-gray-400">Only people who manage the organization’s settings can change the holidays.</p>}
    </Card>
  )
}
