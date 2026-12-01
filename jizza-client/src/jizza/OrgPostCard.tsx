import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Briefcase, Check } from 'lucide-react'
import { orgWorkApi } from '@/api/orgWork'
import { Button } from '@/components/ui/Button'
import { fieldClass } from '@/components/ui/SlideOver'
import { FieldInput } from '@/organization/components/job/FieldInput'
import type { Priority } from '@/organization/jobTypes'
import { PRIORITIES } from '@/organization/model/job'
import { initialValues, toPayload, validate, type FormValues } from '@/organization/model/returns'
import { TITLE_MAX, today } from '@/organization/model/post'
import { errorText } from '@/organization/useOrgActions'
import type { OrgPostDraft } from '@/types'

const read = (key: string): boolean => {
  try { return localStorage.getItem(key) === '1' } catch { return false }
}

/**
 * A job Jizza filled in for the person to check. Nothing exists until they press Post, which posts as them through
 * their own session; Jizza never posts. "Not now" only closes the card.
 */
export function OrgPostCard({ card }: { card: OrgPostDraft }) {
  const key = `jizza.orgpost.${card.id}`
  const [done, setDone] = useState<string | null>(() => (read(key) ? '' : null))
  const [dismissed, setDismissed] = useState(false)
  const [title, setTitle] = useState(card.title)
  const [brief, setBrief] = useState(card.brief ?? '')
  const [priority, setPriority] = useState<Priority>((card.priority as Priority) || 'normal')
  const [wantedBy, setWantedBy] = useState(card.wantedBy ?? '')
  const [seat, setSeat] = useState(card.seats.length === 1 ? card.seats[0].id : '')
  const [values, setValues] = useState<FormValues>(() => initialValues(card.startForm, card.startValues))
  const [confidential, setConfidential] = useState(false)

  const fieldErrors = validate(card.startForm, values, true)
  const mustChoose = card.seats.length > 1 && !seat
  const titleOk = title.trim() !== '' && title.trim().length <= TITLE_MAX
  const dateOk = !wantedBy || wantedBy >= today()
  const ready = titleOk && dateOk && !mustChoose && Object.keys(fieldErrors).length === 0

  const post = useMutation({
    mutationFn: () => orgWorkApi.postJob(card.organizationId, {
      blueprintId: card.blueprintId, title: title.trim(), brief: brief.trim(), priority,
      wantedBy: wantedBy || null, confidential: !!card.allowConfidential && confidential,
      startValues: toPayload(card.startForm, values), fromSeatId: seat || null,
    }),
    onSuccess: view => {
      try { localStorage.setItem(key, '1') } catch { /* the card just won't remember after a reload */ }
      setDone(view.number)
    },
  })

  if (dismissed) return null
  return (
    <section aria-label={`Post a job on ${card.blueprint}`}
      className="mt-2 flex flex-col gap-3 rounded-xl border border-gray-200 bg-white p-3 dark:border-gray-700 dark:bg-gray-900">
      <header className="flex items-center gap-2">
        <Briefcase className="h-4 w-4 text-brand-600 dark:text-brand-300" aria-hidden />
        <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">Post “{card.blueprint}” at {card.organization}</h3>
      </header>
      {done !== null ? (
        <p role="status" className="flex items-center gap-1.5 text-sm font-medium text-green-700 dark:text-green-400">
          <Check className="h-4 w-4" aria-hidden />{done ? `Posted as ${done}.` : 'Posted.'} Follow it in {card.organization}.
        </p>
      ) : (
        <>
          <p className="text-sm text-gray-600 dark:text-gray-300">Check it. Nothing is posted until you press Post.</p>
          {card.leftOut.length > 0 && (
            <p role="note" className="text-xs text-yellow-700 dark:text-yellow-300">Left out: {card.leftOut.join('; ')}</p>
          )}
          <div className="grid gap-3 sm:grid-cols-2">
            <div className="flex flex-col gap-1 sm:col-span-2">
              <label htmlFor={`${key}-title`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Title</label>
              <input id={`${key}-title`} className={fieldClass} value={title} onChange={e => setTitle(e.target.value)} />
            </div>
            <div className="flex flex-col gap-1 sm:col-span-2">
              <label htmlFor={`${key}-brief`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Brief (optional)</label>
              <textarea id={`${key}-brief`} rows={2} className={fieldClass} value={brief} onChange={e => setBrief(e.target.value)} />
            </div>
            <div className="flex flex-col gap-1">
              <label htmlFor={`${key}-priority`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Priority</label>
              <select id={`${key}-priority`} className={fieldClass} value={priority} onChange={e => setPriority(e.target.value as Priority)}>
                {PRIORITIES.map(p => <option key={p.value} value={p.value}>{p.label}</option>)}
              </select>
            </div>
            <div className="flex flex-col gap-1">
              <label htmlFor={`${key}-wanted`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Wanted by (optional)</label>
              <input id={`${key}-wanted`} type="date" className={fieldClass} value={wantedBy} onChange={e => setWantedBy(e.target.value)} />
            </div>
            {card.seats.length > 1 && (
              <div className="flex flex-col gap-1 sm:col-span-2">
                <label htmlFor={`${key}-seat`} className="text-sm font-medium text-gray-700 dark:text-gray-300">Post from</label>
                <select id={`${key}-seat`} className={fieldClass} value={seat} onChange={e => setSeat(e.target.value)}>
                  <option value="">Choose a seat…</option>
                  {card.seats.map(s => <option key={s.id} value={s.id}>{s.label}</option>)}
                </select>
              </div>
            )}
            {card.startForm.map(f => (
              <div key={f.key} className="sm:col-span-2">
                <FieldInput field={f} idPrefix={key} units={card.units} value={values[f.key] ?? ''}
                  onChange={v => setValues(prev => ({ ...prev, [f.key]: v }))} />
              </div>
            ))}
            {card.allowConfidential && (
              <label className="flex items-center gap-2 text-sm text-gray-700 dark:text-gray-300 sm:col-span-2">
                <input type="checkbox" checked={confidential} onChange={e => setConfidential(e.target.checked)} />
                Confidential: only the people on it can see it
              </label>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Button size="sm" loading={post.isPending} disabled={!ready} onClick={() => post.mutate()}>Post</Button>
            <Button size="sm" variant="ghost" onClick={() => setDismissed(true)}>Not now</Button>
            {!ready && <span className="text-xs text-gray-500 dark:text-gray-400">Fill in the required fields to post.</span>}
          </div>
          {post.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(post.error)}</p>}
        </>
      )}
    </section>
  )
}
