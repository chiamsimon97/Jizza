import { useState } from 'react'
import { Link, NavLink, useNavigate, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Building2, Check, Clock, Pencil, Share2, Sparkles, Trash2, X } from 'lucide-react'
import { modulesApi, type ModuleView } from '@/api/modules'
import { ApiError } from '@/lib/api'
import { Button } from '@/components/ui/Button'
import { Dialog } from '@/components/ui/Dialog'
import { EmptyState } from '@/components/ui/EmptyState'
import { confirmAction } from '@/components/ui/confirm'
import { useAuthorization } from '@/auth/useAuthorization'
import { PageRenderer } from '../render/PageRenderer'
import { builderLink, moduleKeys, pageLink, useModulesEnabled } from '../hooks'
import { emptyPage } from '../types'

export function agentAreaLink(m: Pick<ModuleView, 'agentKey' | 'agentId'>): string {
  switch (m.agentKey) {
    case 'finance': return '/money'
    case 'health': return '/health'
    case 'professional': return '/career'
    default: return `/agents/${m.agentId}`
  }
}

/** A page as people use it, at /pages/:moduleId/:slug. */
export function ModulePage() {
  const { moduleId = '', slug } = useParams()
  const on = useModulesEnabled()
  const nav = useNavigate()
  const qc = useQueryClient()
  const mod = useQuery({ queryKey: [...moduleKeys.all, 'one', moduleId], queryFn: () => modulesApi.get(moduleId), enabled: on && !!moduleId, retry: false })
  const current = slug ?? mod.data?.pages[0]?.slug
  const page = useQuery({ queryKey: moduleKeys.page(moduleId, current ?? ''), queryFn: () => modulesApi.page(moduleId, current!), enabled: on && !!current, retry: false })
  const [sharing, setSharing] = useState(false)

  const keep = useMutation({
    mutationFn: () => modulesApi.publish(moduleId, current!),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: moduleKeys.all }) },
  })
  const discard = useMutation({
    mutationFn: () => modulesApi.remove(moduleId),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: moduleKeys.all }); nav(mod.data ? agentAreaLink(mod.data) : '/pages') },
  })

  if (!on) return <div className="page"><EmptyState icon={Sparkles} title="Pages aren't turned on here" description="This Jizza server hasn't switched on pages yet." /></div>
  if (mod.isError || page.isError) return <div className="page"><EmptyState icon={X} title="This page can't be found" description="It may have been deleted, or it isn't shared with you." action={{ label: 'All pages', onClick: () => nav('/pages') }} /></div>
  const m = mod.data
  const p = page.data
  if (!m || !p) return <div className="page"><div className="h-8 w-48 animate-pulse rounded bg-gray-100 dark:bg-gray-800" /><div className="mt-6 grid grid-cols-3 gap-4">{[0, 1, 2].map(i => <div key={i} className="h-28 animate-pulse rounded-xl bg-gray-100 dark:bg-gray-800" />)}</div></div>
  const summary = m.pages.find(x => x.slug === p.slug)
  const def = p.published ?? p.draft ?? emptyPage()
  const showingDraft = !p.published
  const fromJizza = m.builtBy === 'jizza' && showingDraft && m.mine

  return (
    <div className="page max-w-7xl">
      <div className="mb-4 flex flex-wrap items-start gap-3">
        <div className="min-w-0 flex-1">
          <p className="text-xs text-gray-500">
            <Link to={agentAreaLink(m)} className="hover:underline">{m.agentName}</Link>
            {m.pages.length > 1 && <> · {m.name}</>}
            {!m.mine && m.ownerName && <> · shared by {m.ownerName}{m.orgName ? ` in ${m.orgName}` : ''}</>}
          </p>
          <h1 className="flex flex-wrap items-center gap-2 text-xl font-semibold tracking-tight text-gray-900 dark:text-gray-100">
            {p.title}
            {showingDraft && <span className="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-medium text-amber-800 dark:bg-amber-900/40 dark:text-amber-200">Draft</span>}
            {m.orgStatus === 'approved' && <span className="inline-flex items-center gap-1 rounded-full bg-emerald-100 px-2 py-0.5 text-xs font-medium text-emerald-800 dark:bg-emerald-900/40 dark:text-emerald-200"><Building2 className="h-3 w-3" />Shared with {m.orgName}</span>}
            {m.orgStatus === 'pending' && <span className="inline-flex items-center gap-1 rounded-full bg-sky-100 px-2 py-0.5 text-xs font-medium text-sky-800 dark:bg-sky-900/40 dark:text-sky-200"><Clock className="h-3 w-3" />Waiting for {m.orgName}'s admin</span>}
          </h1>
        </div>
        {p.canEdit && (
          <div className="flex gap-2">
            <Button variant="secondary" size="sm" onClick={() => setSharing(true)}><Share2 className="h-4 w-4" />Share</Button>
            <Button size="sm" onClick={() => nav(builderLink(m.id, p.slug))}><Pencil className="h-4 w-4" />Edit page</Button>
          </div>
        )}
      </div>

      {m.pages.length > 1 && (
        <nav aria-label={m.name} className="mb-4 flex gap-1 overflow-x-auto border-b border-gray-200 dark:border-gray-800">
          {m.pages.map(x => (
            <NavLink key={x.slug} to={pageLink(m.id, x.slug)}
              className={`-mb-px shrink-0 border-b-2 px-3 py-2 text-sm font-medium transition ${x.slug === p.slug ? 'border-brand-500 text-brand-700 dark:text-brand-300' : 'border-transparent text-gray-500 hover:text-gray-900 dark:hover:text-gray-100'}`}>
              {x.title}
            </NavLink>
          ))}
        </nav>
      )}

      {fromJizza && (
        <div className="mb-4 flex flex-wrap items-center gap-3 rounded-xl border border-brand-200 bg-gradient-to-r from-brand-50 to-white px-4 py-3 animate-fade-in-up dark:border-brand-800 dark:from-brand-950/40 dark:to-gray-900">
          <Sparkles className="h-5 w-5 text-brand-500" />
          <div className="min-w-0 flex-1 text-sm">
            <p className="font-medium text-gray-900 dark:text-gray-100">Jizza built this page for you</p>
            <p className="text-gray-600 dark:text-gray-400">It's a draft only you see. Press its buttons to try them (each asks first), keep it, change it, or throw it away.</p>
            {keep.error && <p className="mt-1 text-red-600">{keep.error instanceof ApiError ? keep.error.message : 'Could not keep it'}</p>}
          </div>
          <div className="flex gap-2">
            <Button size="sm" onClick={() => keep.mutate()} loading={keep.isPending}><Check className="h-4 w-4" />Keep</Button>
            <Button size="sm" variant="secondary" onClick={() => nav(builderLink(m.id, p.slug))}><Pencil className="h-4 w-4" />Change</Button>
            <Button size="sm" variant="secondary" onClick={() => nav(`${builderLink(m.id, p.slug)}?view=map`)}><Share2 className="h-4 w-4" />How it's wired</Button>
            <Button size="sm" variant="ghost" onClick={async () => { if (await confirmAction('Throw this page away?', { danger: true, confirmLabel: 'Discard' })) discard.mutate() }}><Trash2 className="h-4 w-4" />Discard</Button>
          </div>
        </div>
      )}
      {!fromJizza && p.canEdit && summary?.published && summary.draftChanged && (
        <p className="mb-4 rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-800 dark:bg-amber-950/40 dark:text-amber-200">
          You have changes that aren't published yet. <Link to={builderLink(m.id, p.slug)} className="font-medium underline">Open the builder</Link> to publish them.
        </p>
      )}
      {!fromJizza && showingDraft && p.canEdit && (
        <p className="mb-4 rounded-lg bg-gray-50 px-3 py-2 text-sm text-gray-600 dark:bg-gray-800/60 dark:text-gray-300">
          Only you see this draft. Publish it in the builder when it's ready.
        </p>
      )}

      <PageRenderer key={`${p.slug}:${p.publishedVersion}`} moduleId={m.id} slug={p.slug} def={def} theme={m.theme ?? {}} mode={showingDraft ? 'preview' : 'live'} />
      {sharing && <ShareDialog m={m} onClose={() => setSharing(false)} />}
    </div>
  )
}

/** Decision D3: pages live on the person's own account; the organization sees one only after its admin says yes. */
export function ShareDialog({ m, onClose }: { m: ModuleView; onClose: () => void }) {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const orgs = (snapshot?.workspaces ?? []).filter(w => w.type === 'ORGANIZATION')
  const [orgId, setOrgId] = useState(m.orgId ?? orgs[0]?.id ?? '')
  const [note, setNote] = useState('')
  const done = () => { void qc.invalidateQueries({ queryKey: moduleKeys.all }); onClose() }
  const ask = useMutation({ mutationFn: () => modulesApi.requestOrg(m.id, orgId, note || undefined), onSuccess: done })
  const stop = useMutation({ mutationFn: () => modulesApi.leaveOrg(m.id), onSuccess: done })
  const err = ask.error ?? stop.error
  return (
    <Dialog open title="Share with your organization" onClose={onClose} size="sm"
      description="Your pages are yours. To share one with an organization, its owner or an admin approves it first. Members then see the published pages, with their own connections.">
      {m.orgId ? (
        <div className="space-y-3 text-sm">
          <p>{m.orgStatus === 'approved' ? <>Shared with <b>{m.orgName}</b>.</> : m.orgStatus === 'pending' ? <>Waiting for <b>{m.orgName}</b>'s admin to approve.</> : <><b>{m.orgName}</b> said no{m.orgNote ? `: "${m.orgNote}"` : '.'}</>}</p>
          <div className="flex justify-end gap-2">
            {m.orgStatus === 'rejected' && <Button size="sm" variant="secondary" onClick={() => ask.mutate()} loading={ask.isPending}>Ask again</Button>}
            <Button size="sm" variant="danger" onClick={() => stop.mutate()} loading={stop.isPending}>{m.orgStatus === 'approved' ? 'Stop sharing' : 'Withdraw'}</Button>
          </div>
        </div>
      ) : orgs.length ? (
        <form className="space-y-3" onSubmit={e => { e.preventDefault(); ask.mutate() }}>
          <select value={orgId} onChange={e => setOrgId(e.target.value)} className="w-full rounded-lg border-gray-300 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 py-2">
            {orgs.map(o => <option key={o.id} value={o.id}>{o.name}</option>)}
          </select>
          <textarea value={note} onChange={e => setNote(e.target.value)} rows={2} placeholder="A note for the admin (optional)"
            className="w-full rounded-lg border-gray-300 text-sm dark:border-gray-700 dark:bg-gray-900 border bg-white px-2.5 outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 py-2" />
          <div className="flex justify-end"><Button type="submit" loading={ask.isPending}>Ask to share</Button></div>
        </form>
      ) : <p className="text-sm text-gray-500">You aren't a member of any organization.</p>}
      {err && <p className="mt-2 text-sm text-red-600">{err instanceof ApiError ? err.message : 'That did not work'}</p>}
    </Dialog>
  )
}
