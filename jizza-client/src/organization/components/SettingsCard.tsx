import { type FormEvent, useEffect, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Settings2 } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { Field, fieldClass } from '@/components/ui/SlideOver'
import { Switch } from '@/components/ui/Switch'
import { PERMISSIONS } from '@/lib/permissions'
import { formOf, inputOf, sameForm, settingsProblems, type SettingsForm } from '@/organization/model/settingsForm'
import { orgKeys } from '@/organization/queryKeys'
import type { OrgSettings } from '@/organization/types'
import { errorText } from '@/organization/useOrgActions'
import { useOrgAccess } from '@/organization/useOrgAccess'

const WEEK = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun']

const ErrorLine = ({ text }: { text?: string }) => (text ? <p role="alert" className="text-xs text-red-600 dark:text-red-400">{text}</p> : null)

/**
 * Working days and hours, the four notice points, the two agent switches and the job number prefix (spec 7.11).
 * Anyone may read them; changing them needs org_settings_manage. Each rule is checked here as the server checks it.
 */
export function SettingsCard({ settings }: { settings: OrgSettings }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const qc = useQueryClient()
  const canManage = useOrgAccess().can(PERMISSIONS.ORG_SETTINGS_MANAGE)
  const saved = formOf(settings)
  const [form, setForm] = useState<SettingsForm>(saved)
  const [notice, setNotice] = useState('')
  useEffect(() => { setForm(formOf(settings)) }, [settings])

  const save = useMutation({
    mutationFn: () => organizationApi.updateSettings(inputOf(form)),
    onSuccess: s => { qc.setQueryData(orgKeys.settings(ws), s); setNotice('Saved. Due times of open stages move on.') },
  })
  const problems = settingsProblems(form)
  const dirty = !sameForm(form, saved)
  const set = <K extends keyof SettingsForm>(k: K, v: SettingsForm[K]) => { setNotice(''); setForm(f => ({ ...f, [k]: v })) }
  const toggleDay = (d: number) => set('days', form.days.includes(d) ? form.days.filter(x => x !== d) : [...form.days, d])
  const submit = (e: FormEvent) => { e.preventDefault(); if (Object.keys(problems).length === 0) save.mutate() }
  const ro = !canManage

  return (
    <Card padding="lg" className="max-w-xl">
      <h2 className="flex items-center gap-2 font-semibold text-gray-900 dark:text-gray-100"><Settings2 className="h-4 w-4" aria-hidden="true" />Settings</h2>
      {ro && <p role="note" className="mt-1 text-xs text-gray-600 dark:text-gray-400">You can look at these but not change them. Ask an Admin.</p>}
      <form onSubmit={submit} className="mt-3 space-y-4" aria-label="Blueprints settings">
        <fieldset disabled={ro} className="space-y-1">
          <legend className="text-sm font-medium text-gray-700 dark:text-gray-300">Working days</legend>
          <div className="flex flex-wrap gap-3">
            {WEEK.map((name, i) => (
              <label key={name} className="flex items-center gap-1 text-sm"><input type="checkbox" checked={form.days.includes(i + 1)} onChange={() => toggleDay(i + 1)} />{name}</label>
            ))}
          </div>
          <ErrorLine text={problems.days} />
        </fieldset>
        <div className="grid grid-cols-2 gap-3">
          <Field label="Day starts"><input type="time" className={fieldClass} value={form.start} disabled={ro} onChange={e => set('start', e.target.value)} /></Field>
          <Field label="Day ends"><input type="time" className={fieldClass} value={form.end} disabled={ro} onChange={e => set('end', e.target.value)} /></Field>
        </div>
        <ErrorLine text={problems.hours} />
        <Field label="Time zone" hint="For example Asia/Kolkata or Europe/London.">
          <input className={fieldClass} value={form.tz} disabled={ro} onChange={e => set('tz', e.target.value)} />
        </Field>
        <ErrorLine text={problems.tz} />

        <fieldset disabled={ro} className="space-y-1">
          <legend className="text-sm font-medium text-gray-700 dark:text-gray-300">Notice points, as a percent of the time a stage is given</legend>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            <Field label="Nobody claimed it"><input inputMode="numeric" className={fieldClass} value={form.queueUnclaimedPct} onChange={e => set('queueUnclaimedPct', e.target.value)} /></Field>
            <Field label="Reminder"><input inputMode="numeric" className={fieldClass} value={form.reminderPct} onChange={e => set('reminderPct', e.target.value)} /></Field>
            <Field label="Past due"><input inputMode="numeric" className={fieldClass} value={form.pastDuePct} onChange={e => set('pastDuePct', e.target.value)} /></Field>
            <Field label="Tell the head"><input inputMode="numeric" className={fieldClass} value={form.upPct} onChange={e => set('upPct', e.target.value)} /></Field>
          </div>
          <ErrorLine text={problems.escalation} />
        </fieldset>

        <div className="space-y-2">
          <div className="flex items-center gap-3">
            <Switch checked={form.agentsMayRead} disabled={ro} onChange={v => set('agentsMayRead', v)} label="Members’ agents may read this organization’s work" />
            <span className="text-sm text-gray-800 dark:text-gray-200">Members’ agents may read the work they can already see</span>
          </div>
          <div className="flex items-center gap-3">
            <Switch checked={form.agentsMayRemember} disabled={ro} onChange={v => set('agentsMayRemember', v)} label="Members’ agents may remember this organization’s work" />
            <span className="text-sm text-gray-800 dark:text-gray-200">Members’ agents may remember what they read from it</span>
          </div>
          <p className="text-xs text-gray-600 dark:text-gray-400">Each person’s memory stays in their own account either way.</p>
        </div>

        <Field label="Job number prefix" hint="2 to 8 capital letters or digits, starting with a letter. Jobs already numbered keep their number.">
          <input className={`${fieldClass} font-mono`} value={form.jobPrefix} disabled={ro} onChange={e => set('jobPrefix', e.target.value.toUpperCase())} />
        </Field>
        <ErrorLine text={problems.jobPrefix} />

        {save.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(save.error)}</p>}
        {notice && <p role="status" className="text-sm text-green-700 dark:text-green-400">{notice}</p>}
        {canManage && (
          <div className="flex gap-2">
            <Button type="submit" size="sm" loading={save.isPending} disabled={!dirty || Object.keys(problems).length > 0}>Save settings</Button>
            {dirty && <Button type="button" size="sm" variant="ghost" onClick={() => { setForm(saved); setNotice('') }}>Undo</Button>}
          </div>
        )}
      </form>
    </Card>
  )
}
