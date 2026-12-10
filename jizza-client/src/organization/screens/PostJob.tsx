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
    <SectionCard title="Route preview" hint={published ? `${detail.data.summary.name} v${published.version}, numbers start with ${detail.data.summary.numberPrefix}` : undefined}>
      {first && <p className="mb-2 text-sm font-medium text-gray-900 dark:text-gray-100">First step: {first.node.label}, {stepSummary(first.node, names)}</p>}
      <ol className="space-y-1.5">
        {rows.map((r, i) => (
          <li key={r.node.id} className="text-sm text-gray-800 dark:text-gray-200">
            <span className="font-mono text-xs text-gray-500 dark:text-gray-400">{i + 1}.</span>{' '}
            <span className="font-medium">{r.node.label}</span>{' '}
            <span className="text-xs text-gray-500 dark:text-gray-400">({STEP_META[r.node.kind].label}) · {stepSummary(r.node, names)}</span>
          </li>
        ))}
      </ol>
      <p className="mt-2 text-xs text-gray-500 dark:text-gray-400">Who exactly gets a step is decided when the job reaches it.</p>
    </SectionCard>
  )
}

/** Post a job (spec 7.5): a blueprint you may start, the seat you post from, its start form, priority, wanted-by, confidential and files. */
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
  if (!access.can(PERMISSIONS.JOB_POST)) return <div className="page"><NoPermission orgName={orgName} what="post a job" /></div>
  if (choices.length === 0) {
    return (
      <div className="page">
        <PageHeader icon={Send} title="Start a job" />
        {list.data.length === 0
          ? <EmptyState icon={Workflow} title="No blueprints yet" description={`Jobs follow a blueprint. Install a template or draw the first one. ${askAnAdmin(orgName)}`} />
          : <EmptyState icon={Lock} title="No blueprint is open to you" description={`Nothing here is set up for your seat to start. ${askAnAdmin(orgName)}`} />}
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

  return (
    <div className="page max-w-3xl">
      <PageHeader icon={Send} title="Start a job" description="Pick the blueprint it follows and fill in what the first team needs. Jizza sends it on from there." />
      <ViewingAs access={access.data} />
      <form className="space-y-4" noValidate onSubmit={e => { e.preventDefault(); submit() }}>
        <div className="flex flex-col gap-1">
          <label htmlFor="post-blueprint" className="text-sm font-medium text-gray-700 dark:text-gray-300">Blueprint</label>
          <select id="post-blueprint" className={fieldClass} value={blueprintId} onChange={e => setForm(f => ({ ...f, blueprintId: e.target.value, values: {}, confidential: false }))}>
            {choices.map(b => <option key={b.id} value={b.id}>{b.name} v{b.currentVersion}</option>)}
          </select>
          {chosen?.description && <p className="text-xs text-gray-500 dark:text-gray-400">{chosen.description}</p>}
        </div>

        {seats.length > 1 ? (
          <div className="flex flex-col gap-1">
            <label htmlFor="post-seat" className="text-sm font-medium text-gray-700 dark:text-gray-300">Post from seat</label>
            <select id="post-seat" className={fieldClass} aria-invalid={!!shown.seat || undefined} value={seat.seatId ?? ''} onChange={e => set('fromSeatId', e.target.value)}>
              <option value="">Choose a seat…</option>
              {seats.map(s => <option key={s.id} value={s.id}>{s.title}{s.unitName ? `, ${s.unitName}` : ''}</option>)}
            </select>
            {shown.seat && <p role="alert" className="text-xs text-red-600 dark:text-red-400">{shown.seat}</p>}
            <p className="text-xs text-gray-500 dark:text-gray-400">What comes back goes to the person in this seat.</p>
          </div>
        ) : (
          <p className="text-sm text-gray-700 dark:text-gray-300">
            Post from seat: <span className="font-medium">{seats[0] ? `${seats[0].title}${seats[0].unitName ? `, ${seats[0].unitName}` : ''}` : 'no seat (you are the Owner)'}</span>
          </p>
        )}

        <div className="flex flex-col gap-1">
          <label htmlFor="post-title" className="text-sm font-medium text-gray-700 dark:text-gray-300">Title</label>
          <input id="post-title" className={fieldClass} value={form.title} aria-invalid={!!shown.title || undefined} onChange={e => set('title', e.target.value)} />
          {shown.title && <p role="alert" className="text-xs text-red-600 dark:text-red-400">{shown.title}</p>}
        </div>
        <div className="flex flex-col gap-1">
          <label htmlFor="post-brief" className="text-sm font-medium text-gray-700 dark:text-gray-300">Brief <span className="text-xs font-normal text-gray-500 dark:text-gray-400">(optional)</span></label>
          <textarea id="post-brief" rows={3} className={fieldClass} value={form.brief} onChange={e => set('brief', e.target.value)} />
          {shown.brief && <p role="alert" className="text-xs text-red-600 dark:text-red-400">{shown.brief}</p>}
        </div>

        {detail.isError ? <LoadError what="the start form" onRetry={() => void detail.refetch()} />
          : detail.isPending ? <div role="status"><Spinner /><span className="sr-only">Loading the start form</span></div>
            : fields.map(f => (
              <FieldInput key={`${blueprintId}-${f.key}`} field={f} idPrefix="start" value={form.values[f.key] ?? ''} error={shown.fields[f.key]} units={units}
                onChange={v => setForm(prev => ({ ...prev, values: { ...prev.values, [f.key]: v } }))} />
            ))}

        <div className="grid gap-3 sm:grid-cols-2">
          <div className="flex flex-col gap-1">
            <label htmlFor="post-priority" className="text-sm font-medium text-gray-700 dark:text-gray-300">Priority</label>
            <select id="post-priority" className={fieldClass} value={form.priority} onChange={e => set('priority', e.target.value as Priority)}>
              {PRIORITIES.map(p => <option key={p.value} value={p.value}>{p.label}</option>)}
            </select>
          </div>
          <div className="flex flex-col gap-1">
            <label htmlFor="post-wanted" className="text-sm font-medium text-gray-700 dark:text-gray-300">Wanted by <span className="text-xs font-normal text-gray-500 dark:text-gray-400">(optional)</span></label>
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
          <legend className="text-sm font-medium text-gray-700 dark:text-gray-300">Files <span className="text-xs font-normal text-gray-500 dark:text-gray-400">(optional)</span></legend>
          {[...form.fileIds, ''].map((id, i) => (
            <FileValueInput key={id || `new-${form.fileIds.length}`} label={`File ${i + 1}`} value={id}
              onChange={next => setForm(f => ({ ...f, fileIds: next ? [...f.fileIds.slice(0, i), next, ...f.fileIds.slice(i + 1)] : f.fileIds.filter((_, j) => j !== i) }))} />
          ))}
        </fieldset>

        {attempted && hasErrors(errors) && <Callout tone="bad" role="alert">Some answers need a look before this can be posted.</Callout>}
        {post.error && <Callout tone="bad" role="alert">{errorText(post.error)}</Callout>}

        <div className="flex flex-wrap gap-2">
          <Button type="submit" loading={post.isPending}><Plus className="h-4 w-4" />Post job</Button>
          <Link to="/work/jobs" className="inline-flex items-center rounded-lg px-4 py-2 text-sm font-medium text-gray-600 hover:bg-gray-100 dark:text-gray-300 dark:hover:bg-gray-800">Cancel</Link>
        </div>
      </form>

      <div className="mt-6">{blueprintId && <RoutePreview blueprintId={blueprintId} />}</div>
    </div>
  )
}
