import { useMemo, useRef, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Copy, ExternalLink, Printer, Trash2, Upload } from 'lucide-react'
import { catoApi, type CatoRow, type CvContent, type InterviewPrep, type JobMatch } from '@/api/cato'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { confirmAction } from '@/components/ui/confirm'
import { fieldClass } from '@/components/ui/SlideOver'
import { SelectField, TextField } from '@/portfolio/components/Fields'
import { LoadFailed, Panel } from '@/portfolio/components/Panel'
import { SkeletonRows } from '@/portfolio/components/SkeletonRows'
import { errorText } from '@/vita/data'
import { choiceLabel, rupees } from './form'
import type { WorkView } from './nav'
import { catoKeys } from './queryKeys'
import { RecordList } from './WorkTab'

const STAGES = ['saved', 'applied', 'screening', 'interviewing', 'offer', 'accepted', 'rejected', 'withdrawn'] as const
const OPEN = new Set(['saved', 'applied', 'screening', 'interviewing', 'offer'])

// ── Job search ────────────────────────────────────────────────────────────────

/** Applications by stage (spec 4.4), each with its rounds, offer and interview prep. */
export function JobsView({ view }: { view: WorkView }) {
  const apps = useQuery({ queryKey: catoKeys.list('applications'), queryFn: () => catoApi.list('applications') })
  const counts = useMemo(() => {
    const c: Record<string, number> = {}
    for (const a of apps.data ?? []) c[String(a.stage ?? 'applied')] = (c[String(a.stage ?? 'applied')] ?? 0) + 1
    return c
  }, [apps.data])
  return (
    <>
      {(apps.data?.length ?? 0) > 0 && (
        <Panel title="Pipeline">
          <ol aria-label="Applications by stage" className="flex flex-wrap gap-2">
            {STAGES.filter(s => counts[s]).map(s => (
              <li key={s} className={`rounded-lg border px-3 py-1.5 text-sm ${OPEN.has(s) ? 'border-[rgb(var(--agent-professional)/0.4)]' : 'border-gray-200 text-gray-500 dark:border-gray-700'}`}>
                {choiceLabel(s)} <strong className="tabular-nums">{counts[s]}</strong>
              </li>
            ))}
          </ol>
        </Panel>
      )}
      <RecordList view={view} path="applications" detail={a => <ApplicationDetail app={a} />} />
    </>
  )
}

function ApplicationDetail({ app }: { app: CatoRow }) {
  const qc = useQueryClient()
  const events = useQuery({ queryKey: catoKeys.list('application-events'), queryFn: () => catoApi.list('application-events') })
  const pay = useQuery({ queryKey: catoKeys.list('compensation'), queryFn: () => catoApi.list('compensation') })
  const [showPrep, setShowPrep] = useState(false)
  const [round, setRound] = useState({ roundName: '', onDate: '', outcome: '' })
  const add = useMutation({
    mutationFn: () => catoApi.create('application-events', { applicationId: app.id, kind: 'interview', roundName: round.roundName, onDate: round.onDate || null, outcome: round.outcome || null }),
    onSuccess: () => { setRound({ roundName: '', onDate: '', outcome: '' }); qc.invalidateQueries({ queryKey: catoKeys.all }) },
  })
  const mine = (events.data ?? []).filter(e => e.applicationId === app.id)
  const offers = (pay.data ?? []).filter(p => p.applicationId === app.id)
  return (
    <div className="flex flex-col gap-3 text-sm">
      {mine.length > 0 && (
        <ol aria-label="Rounds and updates" className="flex flex-col gap-1 border-l-2 border-gray-200 pl-3 dark:border-gray-700">
          {mine.map(e => (
            <li key={e.id}>
              <span className="text-gray-500 dark:text-gray-400">{String(e.onDate ?? String(e.createdAt ?? '').slice(0, 10))}</span>{' '}
              {e.kind === 'stage_change' ? <>Moved to <strong>{choiceLabel(String(e.stage))}</strong></>
                : <>{choiceLabel(String(e.kind))}{e.roundName ? `: ${String(e.roundName)}` : ''}{e.outcome ? ` (${String(e.outcome)})` : ''}</>}
            </li>
          ))}
        </ol>
      )}
      {offers.map(o => <p key={o.id}><Badge variant="info">Offer</Badge> {rupees(o.amount)} {o.note ? `· ${String(o.note)}` : ''}</p>)}
      <form className="flex flex-wrap items-end gap-2" onSubmit={e => { e.preventDefault(); if (round.roundName.trim()) add.mutate() }}>
        <TextField label="Add a round" value={round.roundName} onChange={v => setRound({ ...round, roundName: v })} placeholder="System design" />
        <TextField label="On (optional)" type="date" value={round.onDate} onChange={v => setRound({ ...round, onDate: v })} />
        <TextField label="Outcome (optional)" value={round.outcome} onChange={v => setRound({ ...round, outcome: v })} />
        <Button size="sm" type="submit" disabled={!round.roundName.trim()} loading={add.isPending}>Add</Button>
      </form>
      {add.error && <p role="alert" className="text-red-600 dark:text-red-400">{errorText(add.error, 'Could not add the round.')}</p>}
      <div><Button size="sm" variant="secondary" onClick={() => setShowPrep(!showPrep)}>{showPrep ? 'Hide interview prep' : 'Interview prep'}</Button></div>
      {showPrep && <PrepPanel applicationId={app.id} />}
    </div>
  )
}

function PrepPanel({ applicationId }: { applicationId: string }) {
  const { data, isLoading, isError, refetch } = useQuery({ queryKey: catoKeys.prep(applicationId), queryFn: () => catoApi.prep(applicationId) })
  if (isLoading) return <SkeletonRows rows={3} />
  if (isError || !data) return <LoadFailed text="Couldn't build the prep." onRetry={() => refetch()} />
  return <PrepView prep={data} />
}

export function PrepView({ prep }: { prep: InterviewPrep }) {
  return (
    <div className="flex flex-col gap-3 rounded-xl border border-gray-200 p-3 dark:border-gray-700">
      {prep.match ? <MatchList match={prep.match} /> : <p className="text-gray-500 dark:text-gray-400">{prep.noDescription}</p>}
      <div>
        <h4 className="font-medium">Stories to tell (STAR)</h4>
        {prep.stories.length === 0 && <p className="text-gray-500 dark:text-gray-400">Add projects or wins to your record to get stories here.</p>}
        <ul className="mt-1 flex flex-col gap-2">
          {prep.stories.map(s => (
            <li key={s.id} className="rounded-lg bg-gray-50 p-2 dark:bg-gray-800/60">
              <p className="font-medium">{s.title} <Badge>{s.from === 'project' ? 'Project' : 'Win'}</Badge></p>
              <dl className="grid grid-cols-[5.5rem_1fr] gap-x-2 text-xs">
                {(['situation', 'task', 'action', 'result'] as const).map(k => (
                  <div key={k} className="contents">
                    <dt className="text-gray-500 dark:text-gray-400">{choiceLabel(k)}</dt>
                    <dd className={s[k].startsWith('Add:') ? 'italic text-amber-700 dark:text-amber-400' : ''}>{s[k]}</dd>
                  </div>
                ))}
              </dl>
            </li>
          ))}
        </ul>
      </div>
      {prep.people.length > 0 && (
        <p>People you know there: {prep.people.map(p => `${p.name}${p.role ? ` (${p.role})` : ''}`).join(', ')}</p>
      )}
      <p className="text-xs text-gray-500 dark:text-gray-400">{prep.rule}</p>
    </div>
  )
}

export function MatchList({ match }: { match: JobMatch }) {
  return (
    <div className="grid gap-3 sm:grid-cols-2">
      <div>
        <h4 className="font-medium text-green-700 dark:text-green-400">Backed by your record ({match.backed.length})</h4>
        <ul className="mt-1 list-disc pl-5 text-sm">{match.backed.map(b => <li key={b.item}>{b.item} <span className="text-xs text-gray-500">({b.by.join(', ')})</span></li>)}</ul>
      </div>
      <div>
        <h4 className="font-medium text-amber-700 dark:text-amber-400">Not backed by your record ({match.notBacked.length})</h4>
        <ul className="mt-1 list-disc pl-5 text-sm">{match.notBacked.map(n => <li key={n}>{n}</li>)}</ul>
      </div>
      <p className="text-xs text-gray-500 dark:text-gray-400 sm:col-span-2">{match.rule}</p>
    </div>
  )
}

// ── CVs ───────────────────────────────────────────────────────────────────────

/** CV versions built from the record (spec 5.3); the user edits and prints them. */
export function CvView({ view }: { view: WorkView }) {
  const qc = useQueryClient()
  const [target, setTarget] = useState('')
  const [description, setDescription] = useState('')
  const build = useMutation({
    mutationFn: () => catoApi.buildCv({ target: target.trim() || undefined, description: description.trim() || undefined }),
    onSuccess: () => { setTarget(''); setDescription(''); qc.invalidateQueries({ queryKey: catoKeys.list('cv-versions') }) },
  })
  return (
    <>
      <Panel title="Build a CV">
        <p className="text-xs text-gray-500 dark:text-gray-400">Cato uses only what is in your Work record. Paste a job description to order it for that job and see which lines your record backs.</p>
        <TextField label="For (optional)" value={target} onChange={setTarget} placeholder="SDE-3 at Freshworks" maxLength={200} />
        <label htmlFor="cv-jd" className="text-sm font-medium text-gray-700 dark:text-gray-300">Job description (optional)</label>
        <textarea id="cv-jd" rows={5} className={fieldClass} value={description} onChange={e => setDescription(e.target.value)} />
        <div><Button size="sm" loading={build.isPending} onClick={() => build.mutate()}>Build CV</Button></div>
        {build.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(build.error, 'Could not build the CV.')}</p>}
      </Panel>
      <RecordList view={{ ...view, label: 'CV versions', example: 'Build me a CV for a staff engineer role.' }} path="cv-versions" detail={r => <CvEditor row={r} />} />
    </>
  )
}

const lines = (s: string) => s.split('\n').map(x => x.trim()).filter(Boolean)

function CvEditor({ row }: { row: CatoRow }) {
  const qc = useQueryClient()
  const start = (row.content ?? {}) as CvContent
  const [cv, setCv] = useState<CvContent>(start)
  const [copied, setCopied] = useState(false)
  const changed = JSON.stringify(cv) !== JSON.stringify(start)
  const save = useMutation({
    mutationFn: () => catoApi.saveCv(row.id, cv),
    onSuccess: () => qc.invalidateQueries({ queryKey: catoKeys.list('cv-versions') }),
  })
  const textOf = async () => {
    if (changed) await save.mutateAsync()
    return (await catoApi.cvText(row.id)).text
  }
  const copy = async () => {
    await navigator.clipboard?.writeText(await textOf())
    setCopied(true)
  }
  const print = async () => {
    const text = await textOf()
    const w = window.open('', '_blank')
    if (!w) return
    const pre = w.document.createElement('pre')
    pre.style.cssText = 'font: 12pt/1.45 system-ui, sans-serif; white-space: pre-wrap; margin: 2cm'
    pre.textContent = text
    w.document.title = String(row.name)
    w.document.body.appendChild(pre)
    w.print()
  }
  return (
    <div className="flex flex-col gap-3 text-sm">
      <label className="flex flex-col gap-1">
        <span className="font-medium">Summary</span>
        <textarea rows={3} className={fieldClass} value={cv.summary ?? ''} onChange={e => setCv({ ...cv, summary: e.target.value })} />
      </label>
      {(cv.experience ?? []).map((j, i) => (
        <label key={`${j.positionId ?? i}`} className="flex flex-col gap-1">
          <span className="font-medium">{j.title}, {j.employer} <span className="font-normal text-gray-500">({j.from ?? ''} – {j.to ?? 'now'})</span></span>
          <textarea rows={Math.max(2, j.bullets.length)} className={fieldClass} value={j.bullets.join('\n')} aria-label={`Bullets for ${j.title} at ${j.employer}`}
            onChange={e => setCv({ ...cv, experience: (cv.experience ?? []).map((x, k) => k === i ? { ...x, bullets: lines(e.target.value) } : x) })} />
        </label>
      ))}
      <label className="flex flex-col gap-1">
        <span className="font-medium">Skills</span>
        <textarea rows={2} className={fieldClass} value={(cv.skills ?? []).join(', ')}
          onChange={e => setCv({ ...cv, skills: e.target.value.split(',').map(x => x.trim()).filter(Boolean) })} />
      </label>
      {(cv.projects?.length ?? 0) > 0 && <p><span className="font-medium">Projects:</span> {cv.projects!.map(p => p.name).join(', ')}</p>}
      {(cv.achievements?.length ?? 0) > 0 && <p><span className="font-medium">Achievements:</span> {cv.achievements!.map(a => a.title).join('; ')}</p>}
      {cv.match && <MatchList match={cv.match} />}
      <div className="flex flex-wrap items-center gap-2">
        <Button size="sm" disabled={!changed} loading={save.isPending} onClick={() => save.mutate()}>Save changes</Button>
        <Button size="sm" variant="secondary" onClick={copy}><Copy className="h-3.5 w-3.5" /> {copied ? 'Copied' : 'Copy as text'}</Button>
        <Button size="sm" variant="secondary" onClick={print}><Printer className="h-3.5 w-3.5" /> Print or save as PDF</Button>
      </div>
      {save.error && <p role="alert" className="text-red-600 dark:text-red-400">{errorText(save.error, 'Could not save the CV.')}</p>}
    </div>
  )
}

// ── Documents ─────────────────────────────────────────────────────────────────

const DOC_KINDS = ['cv', 'offer_letter', 'relieving_letter', 'experience_letter', 'certificate', 'appraisal_letter', 'other'] as const

/** Offer letters, relieving letters and certificates, kept encrypted in the user's files. */
export function DocumentsView() {
  const qc = useQueryClient()
  const docs = useQuery({ queryKey: catoKeys.list('documents'), queryFn: () => catoApi.list('documents') })
  const fileRef = useRef<HTMLInputElement>(null)
  const [file, setFile] = useState<File | null>(null)
  const [title, setTitle] = useState('')
  const [kind, setKind] = useState<string>('other')
  const refresh = () => qc.invalidateQueries({ queryKey: catoKeys.list('documents') })
  const upload = useMutation({
    mutationFn: () => catoApi.uploadDocument(file!, { title: title.trim() || file!.name, kind }),
    onSuccess: () => { setFile(null); setTitle(''); if (fileRef.current) fileRef.current.value = ''; refresh() },
  })
  const remove = useMutation({ mutationFn: (id: string) => catoApi.remove('documents', id), onSuccess: refresh })
  if (docs.isLoading) return <SkeletonRows rows={3} />
  if (docs.isError || !docs.data) return <LoadFailed text="Couldn't load your documents." onRetry={() => docs.refetch()} />
  return (
    <Panel title="Documents">
      <form className="flex flex-wrap items-end gap-2" onSubmit={e => { e.preventDefault(); if (file) upload.mutate() }}>
        <label className="flex flex-col gap-1 text-sm font-medium text-gray-700 dark:text-gray-300">
          File (PDF, image or Word, up to 10 MB)
          <input ref={fileRef} type="file" accept=".pdf,.png,.jpg,.jpeg,.docx" onChange={e => setFile(e.target.files?.[0] ?? null)} className="text-sm" />
        </label>
        <TextField label="Title (optional)" value={title} onChange={setTitle} maxLength={200} />
        <SelectField label="Kind" value={kind} onChange={setKind} options={DOC_KINDS.map(k => ({ value: k, label: choiceLabel(k) }))} />
        <Button size="sm" type="submit" disabled={!file} loading={upload.isPending}><Upload className="h-3.5 w-3.5" /> Upload</Button>
      </form>
      {upload.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(upload.error, 'Could not upload the file.')}</p>}
      {docs.data.length === 0 ? (
        <p className="text-sm text-gray-500 dark:text-gray-400">No documents yet.</p>
      ) : (
        <ul className="divide-y divide-gray-100 dark:divide-gray-800">
          {docs.data.map(d => (
            <li key={d.id} className="flex items-center gap-2 py-2 text-sm">
              <div className="min-w-0 flex-1">
                <p className="font-medium">{String(d.title)}</p>
                <p className="text-xs text-gray-500 dark:text-gray-400">{[choiceLabel(String(d.kind ?? 'other')), d.onDate, `${Math.max(1, Math.round(Number(d.sizeBytes ?? 0) / 1024))} KB`].filter(Boolean).join(' · ')}</p>
              </div>
              <a href={catoApi.documentUrl(d.id)} target="_blank" rel="noreferrer" aria-label={`Open ${String(d.title)}`} className="rounded p-1 text-gray-400 hover:text-gray-700 dark:hover:text-gray-200">
                <ExternalLink className="h-4 w-4" />
              </a>
              <button type="button" aria-label={`Delete ${String(d.title)}`} className="rounded p-1 text-gray-400 hover:text-red-600"
                onClick={async () => { if (await confirmAction(`Delete ${String(d.title)}? The file is removed too.`, { danger: true, confirmLabel: 'Delete' })) remove.mutate(d.id) }}>
                <Trash2 className="h-4 w-4" />
              </button>
            </li>
          ))}
        </ul>
      )}
    </Panel>
  )
}
