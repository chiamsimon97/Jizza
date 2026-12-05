import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, Copy } from 'lucide-react'
import { catoApi, type CatoConfigItem, type CatoRow } from '@/api/cato'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { fieldClass } from '@/components/ui/SlideOver'
import { CheckField, SelectField, TextField } from '@/portfolio/components/Fields'
import { LoadFailed, Panel } from '@/portfolio/components/Panel'
import { SkeletonRows } from '@/portfolio/components/SkeletonRows'
import { errorText } from '@/vita/data'
import { choiceLabel, durationLabel } from './form'
import { catoKeys } from './queryKeys'

// ── Skills map ────────────────────────────────────────────────────────────────

/** Years per skill from the jobs and projects that list it (spec 5.1); the numbers are the server's. */
export function SkillsMapPanel() {
  const { data, isLoading, isError, refetch } = useQuery({ queryKey: catoKeys.skillsMap, queryFn: catoApi.skillsMap })
  if (isLoading) return <SkeletonRows rows={3} />
  if (isError || !data) return <LoadFailed text="Couldn't work out your skills map." onRetry={() => refetch()} />
  if (data.skills.length === 0) return null
  const longest = Math.max(1, ...data.skills.map(s => s.months))
  return (
    <Panel title="Skills map">
      <p className="text-xs text-gray-500 dark:text-gray-400">Time counted from the jobs and projects that list each skill. Overlapping jobs count once.</p>
      <ul className="flex flex-col gap-2">
        {data.skills.map(s => (
          <li key={s.name} className="grid grid-cols-[minmax(0,10rem)_1fr_auto] items-center gap-3 text-sm">
            <span className="truncate font-medium text-gray-900 dark:text-gray-100" title={s.name}>{s.name}</span>
            {s.noEvidence ? (
              <span className="text-xs text-gray-500 dark:text-gray-400">No evidence yet: add it to a job or project where you used it.</span>
            ) : (
              <span className="h-2 rounded-full bg-gray-100 dark:bg-gray-800" aria-hidden>
                <span className="block h-2 rounded-full bg-[rgb(var(--agent-professional))]" style={{ width: `${Math.max(4, (s.months / longest) * 100)}%` }} />
              </span>
            )}
            <span className="whitespace-nowrap text-xs tabular-nums text-gray-600 dark:text-gray-300">
              {s.months > 0 ? durationLabel(s.months) : ''}{s.lastUsed ? ` · ${s.lastUsed === 'now' ? 'using now' : `last ${s.lastUsed}`}` : ''}
            </span>
          </li>
        ))}
      </ul>
    </Panel>
  )
}

// ── Goal detail ──────────────────────────────────────────────────────────────

const STATE_WORDS = { have: 'Have', partial: 'Partly', missing: 'Missing' } as const
const STATE_TONE = { have: 'success', partial: 'warning', missing: 'danger' } as const

/** One goal opened: its gap, milestones and check-ins. */
export function GoalDetail({ goal }: { goal: CatoRow }) {
  const qc = useQueryClient()
  const gap = useQuery({ queryKey: catoKeys.gap(goal.id), queryFn: () => catoApi.gap(goal.id) })
  const milestones = useQuery({ queryKey: catoKeys.list('goal-milestones'), queryFn: () => catoApi.list('goal-milestones') })
  const checkins = useQuery({ queryKey: catoKeys.list('goal-checkins'), queryFn: () => catoApi.list('goal-checkins') })
  const [milestone, setMilestone] = useState('')
  const [note, setNote] = useState('')
  const [pct, setPct] = useState('')
  const refresh = () => qc.invalidateQueries({ queryKey: ['cato'] })
  const addMilestone = useMutation({
    mutationFn: () => catoApi.create('goal-milestones', { goalId: goal.id, title: milestone.trim() }),
    onSuccess: () => { setMilestone(''); refresh() },
  })
  const tick = useMutation({
    mutationFn: (m: CatoRow) => catoApi.update('goal-milestones', m.id, { doneOn: m.doneOn ? null : new Date().toISOString().slice(0, 10) }),
    onSuccess: refresh,
  })
  const checkIn = useMutation({
    mutationFn: () => catoApi.create('goal-checkins', { goalId: goal.id, note: note.trim() || null, progressPct: pct ? Number(pct) : null }),
    onSuccess: () => { setNote(''); setPct(''); refresh() },
  })
  const mine = (rows: CatoRow[] | undefined) => (rows ?? []).filter(r => r.goalId === goal.id)
  const last = mine(checkins.data).sort((a, b) => String(b.onDate).localeCompare(String(a.onDate)))[0]

  return (
    <div className="mt-1 flex flex-col gap-3 rounded-xl bg-gray-50 p-3 dark:bg-gray-800/40">
      <section aria-label="Skills it needs">
        <h4 className="mb-1 text-xs font-semibold uppercase tracking-wide text-gray-500">Skills it needs{gap.data ? ` · ${gap.data.have} of ${gap.data.total} at ${gap.data.needLevel} or above` : ''}</h4>
        {gap.isLoading ? <SkeletonRows rows={2} /> : gap.data && gap.data.skills.length > 0 ? (
          <ul className="flex flex-col gap-1 text-sm">
            {gap.data.skills.map(s => (
              <li key={s.name} className="flex flex-wrap items-center gap-2">
                <Badge variant={STATE_TONE[s.state]}>{STATE_WORDS[s.state]}</Badge>
                <span className="font-medium">{s.name}</span>
                <span className="text-xs text-gray-500">{[s.level ? choiceLabel(s.level) : 'no level set', s.months ? durationLabel(s.months) : ''].filter(Boolean).join(' · ')}</span>
                {s.learning.map(l => <Badge key={l.id}>{l.title} ({l.status})</Badge>)}
              </li>
            ))}
          </ul>
        ) : <p className="text-sm text-gray-500 dark:text-gray-400">Add the skills this goal needs (edit the goal) to see what you have and what is missing.</p>}
      </section>
      <section aria-label="Milestones">
        <h4 className="mb-1 text-xs font-semibold uppercase tracking-wide text-gray-500">Milestones</h4>
        <ul className="flex flex-col gap-1 text-sm">
          {mine(milestones.data).map(m => (
            <li key={m.id}>
              <CheckField label={`${String(m.title)}${m.dueOn ? ` (due ${String(m.dueOn)})` : ''}`} checked={!!m.doneOn} onChange={() => tick.mutate(m)} />
            </li>
          ))}
        </ul>
        <form className="mt-1 flex gap-2" onSubmit={e => { e.preventDefault(); if (milestone.trim()) addMilestone.mutate() }}>
          <input aria-label="New milestone" className={`${fieldClass} !py-1.5`} placeholder="A step on the way" value={milestone} onChange={e => setMilestone(e.target.value)} />
          <Button size="sm" variant="secondary" type="submit" loading={addMilestone.isPending}>Add</Button>
        </form>
      </section>
      <section aria-label="Check-ins">
        <h4 className="mb-1 text-xs font-semibold uppercase tracking-wide text-gray-500">Check-ins</h4>
        {last && <p className="text-sm text-gray-600 dark:text-gray-300">Last: {String(last.onDate)}{last.progressPct != null ? ` · ${String(last.progressPct)}%` : ''}{last.note ? ` · ${String(last.note)}` : ''}</p>}
        <form className="mt-1 flex flex-wrap gap-2" onSubmit={e => { e.preventDefault(); checkIn.mutate() }}>
          <input aria-label="How it is going" className={`${fieldClass} !w-auto flex-1 !py-1.5`} placeholder="How is it going?" value={note} onChange={e => setNote(e.target.value)} />
          <input aria-label="Progress percent" inputMode="numeric" className={`${fieldClass} !w-20 !py-1.5`} placeholder="%" value={pct} onChange={e => setPct(e.target.value.replace(/\D/g, '').slice(0, 3))} />
          <Button size="sm" variant="secondary" type="submit" loading={checkIn.isPending}>Check in</Button>
        </form>
        {(checkIn.error || addMilestone.error) && <p role="alert" className="text-sm text-red-600">{errorText(checkIn.error ?? addMilestone.error, 'Could not save it.')}</p>}
      </section>
    </div>
  )
}

// ── Appraisal pack ───────────────────────────────────────────────────────────

/** India's usual appraisal year: April to March, the one that ended most recently or is running. */
export function defaultPeriod(today = new Date()): { from: string; to: string } {
  const y = today.getMonth() >= 3 ? today.getFullYear() : today.getFullYear() - 1
  return { from: `${y}-04-01`, to: `${y + 1}-03-31` }
}

export function AppraisalView() {
  const [period, setPeriod] = useState(defaultPeriod)
  const [copied, setCopied] = useState(false)
  const valid = /^\d{4}-\d{2}-\d{2}$/.test(period.from) && /^\d{4}-\d{2}-\d{2}$/.test(period.to)
  const pack = useQuery({ queryKey: catoKeys.appraisal(period.from, period.to), queryFn: () => catoApi.appraisal(period.from, period.to), enabled: valid })
  const copy = async () => {
    if (!pack.data) return
    try { await navigator.clipboard.writeText(pack.data.text); setCopied(true) } catch { setCopied(false) }
  }
  const section = (title: string, rows: CatoRow[], line: (r: CatoRow) => string) => rows.length > 0 && (
    <section key={title}>
      <h4 className="mb-1 text-sm font-semibold">{title}</h4>
      <ul className="list-disc pl-5 text-sm text-gray-700 dark:text-gray-300">{rows.map(r => <li key={r.id}>{line(r)}</li>)}</ul>
    </section>
  )
  const d = pack.data
  const empty = d && [d.achievements, d.projects, d.certifications, d.learning, d.feedback, d.goalsMet].every(x => x.length === 0)
  return (
    <Panel title="Appraisal pack" action={d && !empty ? <Button size="sm" variant="secondary" onClick={copy}>{copied ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />} {copied ? 'Copied' : 'Copy'}</Button> : undefined}>
      <p className="text-xs text-gray-500 dark:text-gray-400">Everything from your record for one period, ready for a self-review. Only what is in your record appears here.</p>
      <div className="grid gap-3 sm:grid-cols-2">
        <TextField label="From" type="date" value={period.from} onChange={v => { setCopied(false); setPeriod(p => ({ ...p, from: v })) }} />
        <TextField label="To" type="date" value={period.to} onChange={v => { setCopied(false); setPeriod(p => ({ ...p, to: v })) }} />
      </div>
      {pack.isLoading && valid && <SkeletonRows rows={3} />}
      {pack.error && <p role="alert" className="text-sm text-red-600">{errorText(pack.error, 'Could not build the pack.')}</p>}
      {empty && <p className="text-sm text-gray-500 dark:text-gray-400">Nothing in this period yet. Log wins as they happen: tell Cato “Today I…”.</p>}
      {d && !empty && (
        <div className="flex flex-col gap-3">
          {section('Achievements', d.achievements, r => `${String(r.onDate)}: ${String(r.title)}${r.metricText ? ` (${String(r.metricText)})` : ''}${r.fromWhom ? `, praised by ${String(r.fromWhom)}` : ''}`)}
          {section('Projects', d.projects, r => `${String(r.name)}${r.role ? `, ${String(r.role)}` : ''}${r.outcome ? `: ${String(r.outcome)}` : ''}`)}
          {section('Certifications', d.certifications, r => `${String(r.name)}${r.issuer ? ` (${String(r.issuer)})` : ''}`)}
          {section('Learning finished', d.learning, r => `${String(r.title)}${r.provider ? ` (${String(r.provider)})` : ''}`)}
          {section('Feedback', d.feedback, r => `${String(r.onDate)}${r.personName ? ` · ${String(r.personName)}` : ''}: ${[r.strengths, r.notes].filter(Boolean).join(' ')}`)}
          {section('Goals met', d.goalsMet, r => `${String(r.title)} (${String(r.metOn)})`)}
        </div>
      )}
    </Panel>
  )
}

// ── Settings ──────────────────────────────────────────────────────────────────

export function SettingsView() {
  const qc = useQueryClient()
  const { data, isLoading, isError, refetch } = useQuery({ queryKey: catoKeys.config, queryFn: catoApi.config })
  const put = useMutation({
    mutationFn: ({ key, value }: { key: string; value: number | boolean | string }) => catoApi.putConfig(key, value),
    onSuccess: () => qc.invalidateQueries({ queryKey: catoKeys.config }),
  })
  const reset = useMutation({ mutationFn: (key: string) => catoApi.resetConfig(key), onSuccess: () => qc.invalidateQueries({ queryKey: catoKeys.config }) })
  if (isLoading) return <SkeletonRows rows={3} />
  if (isError || !data) return <LoadFailed text="Couldn't load Cato's settings." onRetry={() => refetch()} />
  const isChat = (item: CatoConfigItem) => item.key.startsWith(CONFIRM_PREFIX)
  const row = (item: CatoConfigItem) => <SettingRow key={item.key} item={item} onSave={value => put.mutate({ key: item.key, value })} onReset={() => reset.mutate(item.key)} />
  const chat = data.filter(isChat)
  return (
    <div className="flex flex-col gap-4">
      <Panel title="Reminders">
        <ul className="flex flex-col gap-3">{data.filter(item => !isChat(item)).map(row)}</ul>
      </Panel>
      {chat.length > 0 && (
        <Panel title="Facts you mention in chat">
          <p className="mb-3 text-sm text-gray-600 dark:text-gray-400">
            When you mention something that belongs in your Work record, Cato can save it straight away (you can undo it from the chat) or show you a form to check first.
          </p>
          <ul className="grid gap-3 sm:grid-cols-2">{chat.map(row)}</ul>
        </Panel>
      )}
      {(put.error || reset.error) && <p role="alert" className="text-sm text-red-600">{errorText(put.error ?? reset.error, 'Could not save the setting.')}</p>}
    </div>
  )
}

const CONFIRM_PREFIX = 'structures.confirm.'
const CONFIRM_OPTIONS = [
  { value: 'auto', label: 'Save it, show Undo' },
  { value: 'ask', label: 'Ask me first' },
]

function SettingRow({ item, onSave, onReset }: { item: CatoConfigItem; onSave: (v: number | boolean | string) => void; onReset: () => void }) {
  const [text, setText] = useState(String(item.value))
  if (typeof item.defaultValue === 'string') {
    return (
      <li>
        <SelectField label={item.label} value={String(item.value)} options={CONFIRM_OPTIONS} onChange={v => onSave(v)}
          hint={item.changed ? undefined : "Cato's default"} />
      </li>
    )
  }
  if (typeof item.defaultValue === 'boolean') {
    return (
      <li className="flex items-center justify-between gap-2">
        <CheckField label={item.label} checked={item.value === true} onChange={v => onSave(v)} />
      </li>
    )
  }
  return (
    <li className="flex flex-wrap items-end gap-2">
      <TextField className="flex-1" label={item.label} value={text} onChange={v => setText(v.replace(/\D/g, '').slice(0, 3))}
        hint={`Cato's default: ${String(item.defaultValue)}`} />
      <Button size="sm" variant="secondary" disabled={!text || Number(text) === item.value} onClick={() => onSave(Number(text))}>Save</Button>
      {item.changed && <Button size="sm" variant="ghost" onClick={() => { setText(String(item.defaultValue)); onReset() }}>Reset</Button>}
    </li>
  )
}
