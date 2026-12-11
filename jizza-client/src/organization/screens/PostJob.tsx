import { useEffect, useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Lock, Plus, Send, Workflow } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { FileValueInput } from '@/components/ui/FileValueInput'
import { PageHeader } from '@/components/ui/PageHeader'
import { fieldClass } from '@/components/ui/SlideOver'
import { Spinner } from '@/components/ui/Spinner'
import { PERMISSIONS } from '@/lib/permissions'
import { FieldInput } from '@/organization/components/job/FieldInput'
import { Callout, SectionCard } from '@/organization/components/job/parts'
import { askAnAdmin, NoPermission, ViewingAs } from '@/organization/components/StatePanels'
import type { Priority } from '@/organization/jobTypes'
import { decodeGraph, isHuman, routeRows, STEP_META, stepSummary } from '@/organization/model/blueprint'
import { PRIORITIES } from '@/organization/model/job'
import { emptyPost, hasErrors, postErrors, postPayload, seatToPostFrom, startable, startFormOf, today, type PostForm } from '@/organization/model/post'
import { orgKeys } from '@/organization/queryKeys'
import { errorText } from '@/organization/useOrgActions'
import { usePostJob } from '@/organization/useJobMutations'
import { useOrgAccess } from '@/organization/useOrgAccess'
import { useOrgChoices } from '@/organization/useOrgChoices'

/** The route the job will follow: each step in order, and who gets the first stage. */
function RoutePreview({ blueprintId }: { blueprintId: string }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const { names } = useOrgChoices()
  const detail = useQuery({ queryKey: orgKeys.blueprint(ws, blueprintId), queryFn: () => organizationApi.blueprint(blueprintId), retry: false })
  const rows = useMemo(() => (detail.data?.published ? routeRows(decodeGraph(detail.data.published.graph)) : []), [detail.data])
  const first = rows.find(r => isHuman(r.node.kind))
  if (detail.isError) return <LoadError what="the route" onRetry={() => void detail.refetch()} />
  if (detail.isPending) return <div className="py-4" role="status"><Spinner /><span className="sr-only">Loading the route</span></div>
  const published = detail.data.published
  return (
    <SectionCard title="Route preview" hint={published ? `${detail.data.summary.name}: the steps this job will go through` : undefined}>
      {first && <p className="mb-3 rounded-lg bg-brand-50 px-3 py-2 text-sm font-medium text-brand-800 dark:bg-brand-500/15 dark:text-brand-200">First step: {first.node.label}, {stepSummary(first.node, names)}</p>}
      <ol className="relative space-y-3 before:absolute before:bottom-3 before:left-[11px] before:top-3 before:w-px before:bg-gray-200 dark:before:bg-gray-700">
        {rows.map((r, i) => (
          <li key={r.node.id} className="relative flex gap-3 text-sm">
            <span className="z-10 grid h-6 w-6 shrink-0 place-items-center rounded-full bg-brand-600 text-xs font-bold text-white">{i + 1}</span>
            <span className="min-w-0">
              <span className="block font-semibold text-gray-900 dark:text-gray-100">{r.node.label}</span>
              <span className="block text-xs text-gray-500 dark:text-gray-400">{STEP_META[r.node.kind].label} · {stepSummary(r.node, names)}</span>
            </span>
          </li>
        ))}
      </ol>
      <p className="mt-3 text-xs text-gray-500 dark:text-gray-400">Who exactly gets a step is decided when the job reaches it.</p>
    </SectionCard>
  )
}

const label = 'text-sm font-medium text-gray-700 dark:text-gray-300'
const optional = <span className="text-xs font-normal text-gray-500 dark:text-gray-400">(optional)</span>

/** One numbered part of the form, so a first-time user sees three short steps instead of one long form. */
function Part({ n, title, children }: { n: number; title: string; children: React.ReactNode }) {
  return (
    <section aria-label={title} className="space-y-3 border-t border-gray-100 pt-5 first:border-t-0 first:pt-0 dark:border-gray-800">
      <h2 className="flex items-center gap-2 text-base font-semibold text-gray-900 dark:text-gray-100">
        <span className="grid h-6 w-6 place-items-center rounded-full bg-gray-900 text-xs font-bold text-white dark:bg-gray-100 dark:text-gray-900">{n}</span>{title}
      </h2>
      {children}
    </section>
  )
}

/** Start a job (spec 7.5): a blueprint you may start, the role you start it as, its start form, priority, wanted-by, confidential and files. */
export function PostJob() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const navigate = useNavigate()
  const access = useOrgAccess()
  const list = useQuery({ queryKey: orgKeys.blueprintList(ws, false), queryFn: () => organizationApi.blueprints(false), retry: false })
  const choices = startable(list.data)
  // "Start a job with this" on a blueprint opens this page with that blueprint already picked.
  const [params] = useSearchParams()
  const asked = params.get('blueprint')
  const [form, setForm] = useState<PostForm>(() => ({ ...emptyPost(), blueprintId: asked ?? '' }))
  const [attempted, setAttempted] = useState(false)
  const post = usePostJob()

  const blueprintId = (choices.some(b => b.id === form.blueprintId) ? form.blueprintId : '') || choices[0]?.id || ''
  const chosen = choices.find(b => b.id === blueprintId)
  const detail = useQuery({
    queryKey: orgKeys.blueprint(ws, blueprintId), queryFn: () => organizationApi.blueprint(blueprintId), enabled: !!blueprintId, retry: false,
  })
  const fields = useMemo(() => startFormOf(detail.data), [detail.data])
  const seats = useMemo(() => access.data?.seats ?? [], [access.data])
  const seat = seatToPostFrom(seats, form.fromSeatId)
  const { org } = useOrgChoices()
  const units = org.units.filter(u => u.status === 'active').map(u => ({ id: u.id, name: u.name }))

  // One seat is chosen for the person; the form never holds a blueprint that is no longer on offer.
  useEffect(() => {
    if (!form.blueprintId && choices[0]) setForm(f => ({ ...f, blueprintId: choices[0].id }))
  }, [choices, form.blueprintId])
  const set = <K extends keyof PostForm>(key: K, value: PostForm[K]) => setForm(f => ({ ...f, [key]: value }))

  if (list.isError) return <div className="page"><LoadError what="blueprints" onRetry={() => void list.refetch()} /></div>
  if (list.isPending || access.isPending) return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading</span></div>
  if (!access.can(PERMISSIONS.JOB_POST)) return <div className="page"><NoPermission orgName={orgName} what="start a job" /></div>
  if (choices.length === 0) {
    return (
      <div className="page">
        <PageHeader icon={Send} title="Start a job" />
        {list.data.length === 0
          ? <EmptyState icon={Workflow} title="No blueprints yet" description={`Jobs follow a blueprint. Install a template or draw the first one. ${askAnAdmin(orgName)}`} />
          : <EmptyState icon={Lock} title="No blueprint is open to you" description={`Nothing here is set up for your role to start. ${askAnAdmin(orgName)}`} />}
      </div>
    )
  }

  const errors = postErrors({ ...form, blueprintId }, fields, seats)
  const shown = attempted ? errors : { fields: {} as Record<string, string> }
  const submit = () => {
    setAttempted(true)
    if (hasErrors(errors) || !chosen) return
    post.mutate({ input: postPayload({ ...form, blueprintId }, fields, seats, chosen.allowConfidential), fileIds: form.fileIds }, {
      onSuccess: ({ view, failedFiles }) => navigate(`/work/jobs/${view.id}`, { state: failedFiles ? { filesFailed: failedFiles } : undefined }),
    })
  }

  const seatText = (x: { title: string; unitName?: string | null }) => `${x.title}${x.unitName ? `, ${x.unitName}` : ''}`

  return (
    <div className="page">
      <PageHeader icon={Send} title="Start a job" description="Pick the kind of work, say what it is, and Jizza sends it to the right people."
        badges={<ViewingAs access={access.data} />} />
      <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,1fr)_400px]">
        <form className="min-w-0 space-y-5 rounded-2xl border border-gray-200 bg-white p-5 sm:p-6 dark:border-gray-800 dark:bg-gray-900" noValidate onSubmit={e => { e.preventDefault(); submit() }}>
          <Part n={1} title="What kind of work">
            <div role="radiogroup" aria-label="Blueprint" className="grid gap-2 sm:grid-cols-2 2xl:grid-cols-3">
              {choices.map(b => {
                const on = b.id === blueprintId
                return (
                  <label key={b.id} className={`flex cursor-pointer flex-col gap-1 rounded-xl border-[1.5px] px-3.5 py-3 transition-colors ${on
                    ? 'border-brand-500 bg-brand-50/60 dark:border-brand-400 dark:bg-brand-500/10'
                    : 'border-gray-200 hover:border-brand-300 dark:border-gray-700 dark:hover:border-brand-700'}`}>
                    <input type="radio" name="post-blueprint" value={b.id} checked={on} className="sr-only"
                      onChange={() => setForm(f => ({ ...f, blueprintId: b.id, values: {}, confidential: false }))} />
                    <span className="text-sm font-semibold text-gray-900 dark:text-gray-100">{b.name}</span>
                    {b.description && <span className="line-clamp-2 text-xs text-gray-500 dark:text-gray-400">{b.description}</span>}
                  </label>
                )
              })}
            </div>
            {seats.length > 1 ? (
              <div className="flex flex-col gap-1">
                <label htmlFor="post-seat" className={label}>Start as</label>
                <select id="post-seat" className={fieldClass} aria-invalid={!!shown.seat || undefined} value={seat.seatId ?? ''} onChange={e => set('fromSeatId', e.target.value)}>
                  <option value="">Choose a role…</option>
                  {seats.map(x => <option key={x.id} value={x.id}>{seatText(x)}</option>)}
                </select>
                {shown.seat && <p role="alert" className="text-xs text-red-600 dark:text-red-400">{shown.seat}</p>}
                <p className="text-xs text-gray-500 dark:text-gray-400">What comes back goes to the person in this role.</p>
              </div>
            ) : (
              <p className="text-sm text-gray-600 dark:text-gray-400">
                Starting as <span className="font-medium text-gray-900 dark:text-gray-100">{seats[0] ? seatText(seats[0]) : 'the Owner (you have no role yet)'}</span>
              </p>
            )}
          </Part>

          <Part n={2} title="About the job">
            <div className="flex flex-col gap-1">
              <label htmlFor="post-title" className={label}>Title</label>
              <input id="post-title" className={fieldClass} placeholder="For example: Set up a laptop for Meera" value={form.title} aria-invalid={!!shown.title || undefined} onChange={e => set('title', e.target.value)} />
              {shown.title && <p role="alert" className="text-xs text-red-600 dark:text-red-400">{shown.title}</p>}
            </div>
            <div className="flex flex-col gap-1">
              <label htmlFor="post-brief" className={label}>Brief {optional}</label>
              <textarea id="post-brief" rows={3} className={fieldClass} placeholder="Anything the people on it should know" value={form.brief} onChange={e => set('brief', e.target.value)} />
              {shown.brief && <p role="alert" className="text-xs text-red-600 dark:text-red-400">{shown.brief}</p>}
            </div>
            {detail.isError ? <LoadError what="the start form" onRetry={() => void detail.refetch()} />
              : detail.isPending ? <div role="status"><Spinner /><span className="sr-only">Loading the start form</span></div>
                : <div className="grid gap-3 lg:grid-cols-2">{fields.map(f => (
                  <FieldInput key={`${blueprintId}-${f.key}`} field={f} idPrefix="start" value={form.values[f.key] ?? ''} error={shown.fields[f.key]} units={units}
                    onChange={v => setForm(prev => ({ ...prev, values: { ...prev.values, [f.key]: v } }))} />
                ))}</div>}
          </Part>

          <Part n={3} title="When, and who sees it">
            <div className="grid gap-3 lg:grid-cols-2">
              <div className="flex flex-col gap-1">
                <span id="post-priority" className={label}>Priority</span>
                <div role="radiogroup" aria-labelledby="post-priority" className="inline-flex w-fit rounded-xl bg-gray-100 p-1 dark:bg-gray-800">
                  {PRIORITIES.map(p => (
                    <label key={p.value} className={`cursor-pointer rounded-lg px-3 py-1.5 text-sm font-medium ${form.priority === p.value
                      ? 'bg-white text-gray-900 shadow-sm dark:bg-gray-900 dark:text-gray-100' : 'text-gray-600 hover:text-gray-900 dark:text-gray-400'}`}>
                      <input type="radio" name="post-priority" value={p.value} checked={form.priority === p.value} className="sr-only" onChange={() => set('priority', p.value as Priority)} />
                      {p.label}
                    </label>
                  ))}
                </div>
              </div>
              <div className="flex flex-col gap-1">
                <label htmlFor="post-wanted" className={label}>Wanted by {optional}</label>
                <input id="post-wanted" type="date" min={today()} className={fieldClass} value={form.wantedBy} aria-invalid={!!shown.wantedBy || undefined} onChange={e => set('wantedBy', e.target.value)} />
                {shown.wantedBy && <p role="alert" className="text-xs text-red-600 dark:text-red-400">{shown.wantedBy}</p>}
              </div>
            </div>
            {chosen?.allowConfidential ? (
              <label className="flex items-start gap-2 text-sm text-gray-700 dark:text-gray-300">
                <input type="checkbox" className="mt-0.5 h-4 w-4 rounded border-gray-300 text-brand-600" checked={form.confidential} onChange={e => set('confidential', e.target.checked)} />
                <span><Lock className="mr-1 inline h-3.5 w-3.5" aria-hidden="true" />Confidential: only the people on the job and the Owner see it</span>
              </label>
            ) : (
              <p className="text-xs text-gray-500 dark:text-gray-400">This blueprint does not allow confidential jobs.</p>
            )}
            <fieldset className="space-y-2">
              <legend className={label}>Files {optional}</legend>
              {[...form.fileIds, ''].map((id, i) => (
                <FileValueInput key={id || `new-${form.fileIds.length}`} label={`File ${i + 1}`} value={id}
                  onChange={next => setForm(f => ({ ...f, fileIds: next ? [...f.fileIds.slice(0, i), next, ...f.fileIds.slice(i + 1)] : f.fileIds.filter((_, j) => j !== i) }))} />
              ))}
            </fieldset>
          </Part>

          {attempted && hasErrors(errors) && <Callout tone="bad" role="alert">Some answers need a look before this job can start.</Callout>}
          {post.error && <Callout tone="bad" role="alert">{errorText(post.error)}</Callout>}

          <div className="flex flex-wrap gap-2 border-t border-gray-100 pt-5 dark:border-gray-800">
            <Button type="submit" loading={post.isPending}><Plus className="h-4 w-4" />Start job</Button>
            <Link to="/work/jobs" className="inline-flex items-center rounded-lg px-4 py-2 text-sm font-medium text-gray-600 hover:bg-gray-100 dark:text-gray-300 dark:hover:bg-gray-800">Cancel</Link>
          </div>
        </form>
        <aside className="xl:sticky xl:top-4" aria-label="Where it goes">{blueprintId && <RoutePreview blueprintId={blueprintId} />}</aside>
      </div>
    </div>
  )
}
