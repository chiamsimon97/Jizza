import { createContext, useCallback, useContext, useMemo, useRef, useState, type ReactNode } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, CheckCircle2, Loader2, ShieldAlert, X, XCircle } from 'lucide-react'
import { modulesApi, type ActionResult } from '@/api/modules'
import { ApiError } from '@/lib/api'
import { Dialog } from '@/components/ui/Dialog'
import { Button } from '@/components/ui/Button'
import type { Action, Component, Row, Theme } from '../types'
import { formatValue, labelOf } from '../logic'

/**
 * How a page is being shown:
 *  - live: the published page (or the owner's unpublished draft), buttons really run;
 *  - preview: the builder's draft as a visitor sees it, buttons really run;
 *  - edit: inside the builder; parts can be picked, data comes from a quick look at the source and
 *    buttons explain themselves instead of running.
 */
export type Mode = 'live' | 'preview' | 'edit'

interface Toast { id: number; kind: 'good' | 'bad' | 'info'; text: string }

interface PageCtx {
  moduleId: string
  slug: string
  mode: Mode
  theme: Theme
  /** Page-wide filters: field → value; set by filter bars and by clicking chart bars. */
  filters: Record<string, unknown>
  setFilter: (field: string, value: unknown) => void
  clearFilters: () => void
  /** The row last picked in each collection, so a Detail part can follow it. */
  selected: Record<string, Row | null>
  select: (componentId: string, row: Row | null) => void
  run: (c: Component, a: Action, input: { row?: Row | null; form?: Record<string, unknown>; rows?: Row[] }) => Promise<boolean>
  toast: (kind: Toast['kind'], text: string) => void
  /** Ask every part of the page to fetch again. */
  refreshAll: () => void
  narrow: boolean
}

const Ctx = createContext<PageCtx | null>(null)

export function usePage(): PageCtx {
  const c = useContext(Ctx)
  if (!c) throw new Error('usePage outside a PageProvider')
  return c
}

const RISK_WORDS: Record<string, { label: string; tone: string }> = {
  READ: { label: 'Only reads', tone: 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300' },
  DRAFT: { label: 'Changes your Jizza data', tone: 'bg-sky-100 text-sky-800 dark:bg-sky-900/40 dark:text-sky-200' },
  CREATE: { label: 'Creates something', tone: 'bg-amber-100 text-amber-800 dark:bg-amber-900/40 dark:text-amber-200' },
  UPDATE: { label: 'Changes something', tone: 'bg-amber-100 text-amber-800 dark:bg-amber-900/40 dark:text-amber-200' },
  DELETE: { label: 'Deletes something', tone: 'bg-red-100 text-red-800 dark:bg-red-900/40 dark:text-red-200' },
  SEND: { label: 'Sends something', tone: 'bg-amber-100 text-amber-800 dark:bg-amber-900/40 dark:text-amber-200' },
  MONEY: { label: 'Moves money', tone: 'bg-red-100 text-red-800 dark:bg-red-900/40 dark:text-red-200' },
}

export function RiskBadge({ risk }: { risk: string }) {
  const r = RISK_WORDS[risk] ?? RISK_WORDS.UPDATE
  return <span className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-medium ${r.tone}`}>
    {risk === 'MONEY' || risk === 'DELETE' ? <ShieldAlert className="h-3 w-3" /> : null}{r.label}</span>
}

interface Pending { c: Component; a: Action; input: Parameters<PageCtx['run']>[2]; result: ActionResult; resolve: (ok: boolean) => void }

export function PageProvider({ moduleId, slug, mode, theme, narrow = false, children }: {
  moduleId: string; slug: string; mode: Mode; theme: Theme; narrow?: boolean; children: ReactNode
}) {
  const qc = useQueryClient()
  const [filters, setFilters] = useState<Record<string, unknown>>({})
  const [selected, setSelected] = useState<Record<string, Row | null>>({})
  const [toasts, setToasts] = useState<Toast[]>([])
  const [pending, setPending] = useState<Pending | null>(null)
  const [busy, setBusy] = useState(false)
  const seq = useRef(0)

  const toast = useCallback((kind: Toast['kind'], text: string) => {
    const id = ++seq.current
    setToasts(t => [...t.slice(-3), { id, kind, text }])
    window.setTimeout(() => setToasts(t => t.filter(x => x.id !== id)), kind === 'bad' ? 7000 : 4000)
  }, [])

  const refreshAll = useCallback(() => {
    void qc.invalidateQueries({ queryKey: ['module-data', moduleId] })
  }, [qc, moduleId])

  const send = useCallback(async (c: Component, a: Action, input: Parameters<PageCtx['run']>[2], confirmed: boolean) => {
    return modulesApi.act(moduleId, slug, {
      componentId: c.id, actionId: a.id, row: input.row ?? null, form: input.form ?? null, rows: input.rows ?? null,
      filters, draft: mode !== 'live', confirmed,
    })
  }, [moduleId, slug, filters, mode])

  const finish = useCallback((a: Action, r: ActionResult) => {
    if (r.status === 'blocked') { toast('bad', r.message); return false }
    toast('good', r.message || `${a.label}: done`)
    if (a.after.includes('refresh') || a.target.kind === 'record') refreshAll()
    return true
  }, [toast, refreshAll])

  const run = useCallback<PageCtx['run']>(async (c, a, input) => {
    if (mode === 'edit') {
      toast('info', `"${a.label}" runs on the live page. Switch to Try it to press it.`)
      return false
    }
    try {
      const r = await send(c, a, input, false)
      if (r.status === 'confirm') return await new Promise<boolean>(resolve => setPending({ c, a, input, result: r, resolve }))
      return finish(a, r)
    } catch (e) {
      toast('bad', e instanceof ApiError ? e.message : 'That did not work. Try again.')
      return false
    }
  }, [mode, send, finish, toast])

  const confirmPending = async () => {
    if (!pending) return
    setBusy(true)
    try {
      const r = await send(pending.c, pending.a, pending.input, true)
      pending.resolve(finish(pending.a, r))
    } catch (e) {
      toast('bad', e instanceof ApiError ? e.message : 'That did not work. Try again.')
      pending.resolve(false)
    } finally {
      setBusy(false)
      setPending(null)
    }
  }
  const cancelPending = () => { pending?.resolve(false); setPending(null) }

  const value = useMemo<PageCtx>(() => ({
    moduleId, slug, mode, theme, filters, narrow,
    setFilter: (field, v) => setFilters(f => {
      const next = { ...f }
      if (v == null || v === '' || (Array.isArray(v) && !v.length) || f[field] === v) delete next[field]
      else next[field] = v
      return next
    }),
    clearFilters: () => setFilters({}),
    selected,
    select: (id, row) => setSelected(s => ({ ...s, [id]: row })),
    run, toast, refreshAll,
  }), [moduleId, slug, mode, theme, filters, narrow, selected, run, toast, refreshAll])

  return (
    <Ctx.Provider value={value}>
      {children}
      <ConfirmSend pending={pending} busy={busy} onYes={confirmPending} onNo={cancelPending} />
      <div aria-live="polite" className="pointer-events-none fixed bottom-4 right-4 z-50 flex w-80 flex-col gap-2">
        {toasts.map(t => (
          <div key={t.id} role="status"
            className={`pointer-events-auto flex items-start gap-2 rounded-xl px-3.5 py-2.5 text-sm shadow-lg ring-1 animate-fade-in-up ${
              t.kind === 'good' ? 'bg-emerald-600 text-white ring-emerald-700'
                : t.kind === 'bad' ? 'bg-red-600 text-white ring-red-700' : 'bg-gray-900 text-white ring-gray-800'}`}>
            {t.kind === 'good' ? <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" /> : t.kind === 'bad' ? <XCircle className="mt-0.5 h-4 w-4 shrink-0" /> : <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />}
            <span className="flex-1">{t.text}</span>
            <button aria-label="Close" onClick={() => setToasts(x => x.filter(y => y.id !== t.id))} className="opacity-70 hover:opacity-100"><X className="h-3.5 w-3.5" /></button>
          </div>
        ))}
      </div>
    </Ctx.Provider>
  )
}

/** "Sell 10 INFY?" with exactly what will be sent, and how risky it is. */
function ConfirmSend({ pending, busy, onYes, onNo }: { pending: Pending | null; busy: boolean; onYes: () => void; onNo: () => void }) {
  if (!pending) return null
  const { a, result } = pending
  const sent = Object.entries(result.sent ?? {})
  const danger = result.risk === 'MONEY' || result.risk === 'DELETE' || a.style === 'danger'
  return (
    <Dialog open title={result.message || `${a.label}?`} onClose={onNo} size="sm" bare>
      <div className="p-5">
        <div className="flex items-start justify-between gap-3">
          <h2 className="text-base font-semibold text-gray-900 dark:text-gray-100">{result.message || `${a.label}?`}</h2>
          <RiskBadge risk={result.risk} />
        </div>
        {sent.length > 0 && (
          <div className="mt-4 overflow-hidden rounded-lg border border-gray-200 dark:border-gray-800">
            <p className="bg-gray-50 px-3 py-1.5 text-xs font-medium uppercase tracking-wide text-gray-500 dark:bg-gray-800/60 dark:text-gray-400">What will be sent</p>
            <dl className="divide-y divide-gray-100 text-sm dark:divide-gray-800">
              {sent.map(([k, v]) => (
                <div key={k} className="flex justify-between gap-4 px-3 py-2">
                  <dt className="text-gray-500 dark:text-gray-400">{labelOf(k)}</dt>
                  <dd className="text-right font-medium text-gray-900 dark:text-gray-100">{formatValue(v)}</dd>
                </div>
              ))}
            </dl>
          </div>
        )}
        {result.risk === 'MONEY' && (
          <p className="mt-3 rounded-lg bg-red-50 px-3 py-2 text-xs text-red-700 dark:bg-red-950/40 dark:text-red-300">
            This moves money. Jizza never does this on its own; you may be asked for your password.
          </p>
        )}
        <div className="mt-5 flex justify-end gap-2">
          <Button variant="secondary" onClick={onNo} disabled={busy}>Cancel</Button>
          <Button variant={danger ? 'danger' : 'primary'} onClick={onYes} loading={busy} autoFocus>{a.label}</Button>
        </div>
      </div>
    </Dialog>
  )
}

/** One part's rows. In the builder they come from a quick look at the source, so unsaved changes show at once. */
export function useRows(c: Component) {
  const { moduleId, slug, mode, filters } = usePage()
  const source = c.source
  const enabled = !!source && source.kind !== 'none'
  const fresh = useRef(false)
  const q = useQuery({
    queryKey: ['module-data', moduleId, slug, mode, c.id, source, mode === 'edit' ? null : filters],
    enabled,
    staleTime: (source?.refreshSeconds ?? 60) * 1000,
    queryFn: async () => {
      if (source?.kind === 'sample') return { rows: (source.rows ?? []) as Row[], fetchedAt: new Date().toISOString(), cached: false, error: null }
      if (mode === 'edit') {
        const p = await modulesApi.preview(source!)
        return { rows: p.rows, fetchedAt: p.fetchedAt, cached: false, error: null }
      }
      const d = await modulesApi.data(moduleId, slug, { componentId: c.id, draft: mode === 'preview', filters, fresh: fresh.current })
      fresh.current = false
      return { rows: d.rows, fetchedAt: d.fetchedAt, cached: d.cached, error: d.error }
    },
  })
  return {
    rows: (q.data?.rows ?? []) as Row[],
    loading: enabled && q.isLoading,
    fetching: q.isFetching,
    error: q.error instanceof Error ? q.error.message : q.data?.error ?? null,
    fetchedAt: q.data?.fetchedAt ?? null,
    /** Fetch again, skipping the server's short-term copy. */
    reload: () => { fresh.current = true; void q.refetch() },
    hasSource: enabled,
  }
}

export function Spin() {
  return <Loader2 className="h-4 w-4 animate-spin" />
}
