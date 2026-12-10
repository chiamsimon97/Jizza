import { useCallback, useEffect, useReducer, useRef, useState, type ReactNode } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ArrowLeft, Check, ChevronDown, CloudOff, Eye, History, Keyboard, Loader2, Monitor, Palette as PaletteIcon, Plus,
  Redo2, Rocket, Share2, Smartphone, Sparkles, Trash2, Undo2, Wand2, Wrench, X,
} from 'lucide-react'
import { modulesApi, type ModuleView, type PageView } from '@/api/modules'
import { ApiError } from '@/lib/api'
import { confirmAction } from '@/components/ui/confirm'
import { EmptyState } from '@/components/ui/EmptyState'
import type { PageDef, Theme } from '../types'
import { emptyPage } from '../types'
import { themeStyle } from '../theme'
import { PageProvider } from '../render/context'
import { PageRenderer } from '../render/PageRenderer'
import { builderLink, moduleKeys, pageLink, useModulesEnabled } from '../hooks'
import { builderReducer, initialBuilder } from './state'
import { Canvas } from './Canvas'
import { Palette } from './Palette'
import { Inspector } from './Inspector'
import { ThemePanel } from './ThemePanel'
import { Labelled, Section, inputCls } from './atoms'
import { ToolMap } from './ToolMap'
import { WireList } from '../pages/DescribePage'
import type { GenerateResult } from '@/api/modules'

/** /pages/:moduleId/:slug/edit: the drag-and-drop builder. */
export function BuilderPage() {
  const { moduleId = '', slug = '' } = useParams()
  const on = useModulesEnabled()
  const page = useQuery({ queryKey: moduleKeys.page(moduleId, slug), queryFn: () => modulesApi.page(moduleId, slug), enabled: on, retry: false, refetchOnWindowFocus: false })
  if (!on) return null
  if (page.isError) return <div className="page"><EmptyState icon={X} title="This page can't be found" description="It may have been deleted, or it isn't yours to change." /></div>
  if (!page.data) return <div className="grid h-[80vh] place-items-center"><Loader2 className="h-6 w-6 animate-spin text-brand-500" /></div>
  if (!page.data.canEdit) return <div className="page"><EmptyState icon={X} title="Only the page's owner can change it" /></div>
  return <Builder key={`${moduleId}/${slug}`} initial={page.data} />
}

type SaveState = 'saved' | 'saving' | 'dirty' | 'error'

function Builder({ initial }: { initial: PageView }) {
  const nav = useNavigate()
  const qc = useQueryClient()
  const moduleId = initial.moduleId
  const [slug, setSlug] = useState(initial.slug)
  const [state, dispatch] = useReducer(builderReducer, initialBuilder(initial.draft ?? emptyPage(), initial.title))
  const [mod, setMod] = useState<ModuleView>(initial.module)
  const [theme, setTheme] = useState<Theme>(initial.module.theme ?? {})
  const [save, setSave] = useState<SaveState>('saved')
  const [saveError, setSaveError] = useState<string | null>(null)
  const [mode, setMode] = useState<'build' | 'preview' | 'map'>(() => (new URLSearchParams(window.location.search).get('view') === 'map' ? 'map' : 'build'))
  const [asking, setAsking] = useState(false)
  const [device, setDevice] = useState<'desktop' | 'phone'>('desktop')
  const [side, setSide] = useState<'page' | 'theme'>('page')
  const [publishError, setPublishError] = useState<string | null>(null)
  const [published, setPublished] = useState({ version: initial.publishedVersion, at: initial.publishedAt, def: initial.published })
  const [showKeys, setShowKeys] = useState(false)
  const savedRev = useRef(0)
  const timer = useRef<number>()

  const flush = useCallback(async () => {
    window.clearTimeout(timer.current)
    if (state.rev === savedRev.current) return true
    const rev = state.rev
    setSave('saving')
    try {
      const p = await modulesApi.savePage(moduleId, slug, { title: state.title, draft: state.def })
      savedRev.current = rev
      setSave(rev === state.rev ? 'saved' : 'dirty')
      setSaveError(null)
      if (p.slug !== slug) setSlug(p.slug)
      return true
    } catch (e) {
      setSave('error')
      setSaveError(e instanceof ApiError ? e.message : 'Could not save')
      return false
    }
  }, [moduleId, slug, state.rev, state.title, state.def])

  // Autosave a moment after the last change.
  useEffect(() => {
    if (state.rev === savedRev.current) return
    setSave('dirty')
    timer.current = window.setTimeout(() => { void flush() }, 700)
    return () => window.clearTimeout(timer.current)
  }, [state.rev, flush])

  // The theme belongs to the whole group of pages; saved a moment after the last change.
  const themeTimer = useRef<number>()
  const changeTheme = (t: Theme) => {
    setTheme(t)
    window.clearTimeout(themeTimer.current)
    themeTimer.current = window.setTimeout(async () => {
      try { setMod(await modulesApi.update(moduleId, { theme: t })) } catch { /* shown on next save */ }
    }, 500)
  }

  const publish = useMutation({
    mutationFn: async () => {
      if (!(await flush())) throw new Error(saveError ?? 'Could not save')
      return modulesApi.publish(moduleId, slug)
    },
    onSuccess: p => {
      setPublished({ version: p.publishedVersion, at: p.publishedAt, def: p.published })
      setPublishError(null)
      void qc.invalidateQueries({ queryKey: moduleKeys.all })
    },
    onError: e => setPublishError(e instanceof ApiError ? e.message : (e as Error).message),
  })

  // Keyboard: undo, redo, duplicate, delete, deselect, preview.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const t = e.target as HTMLElement
      const typing = t.closest('input, textarea, select, [contenteditable="true"]')
      const mod = e.metaKey || e.ctrlKey
      if (mod && e.key.toLowerCase() === 'z' && !typing) { e.preventDefault(); dispatch({ type: e.shiftKey ? 'redo' : 'undo' }) }
      else if (mod && e.key.toLowerCase() === 'y' && !typing) { e.preventDefault(); dispatch({ type: 'redo' }) }
      else if (mod && e.key.toLowerCase() === 's') { e.preventDefault(); void flush() }
      else if (mod && e.key.toLowerCase() === 'd' && state.selected && !typing) { e.preventDefault(); dispatch({ type: 'duplicate', id: state.selected }) }
      else if ((e.key === 'Delete' || e.key === 'Backspace') && state.selected && !typing) { e.preventDefault(); dispatch({ type: 'remove', id: state.selected }) }
      else if (e.key === 'Escape' && !typing) dispatch({ type: 'select', id: null })
      else if (e.key === '?' && !typing) setShowKeys(s => !s)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [state.selected, flush])

  // Warn before leaving with unsaved changes.
  useEffect(() => {
    const before = (e: BeforeUnloadEvent) => { if (state.rev !== savedRev.current) e.preventDefault() }
    window.addEventListener('beforeunload', before)
    return () => window.removeEventListener('beforeunload', before)
  }, [state.rev])

  const selected = state.def.components.find(c => c.id === state.selected)
  const changed = JSON.stringify(published.def) !== JSON.stringify(state.def) || !published.def
  const narrow = device === 'phone'

  const goPreview = async () => { await flush(); setMode('preview') }
  const switchPage = async (to: string) => { await flush(); nav(builderLink(moduleId, to)) }

  return (
    <div className="flex h-[calc(100vh-3.5rem)] flex-col bg-gray-50 dark:bg-gray-950">
      {/* Top bar */}
      <header className="flex flex-wrap items-center gap-2 border-b border-gray-200 bg-white px-3 py-2 dark:border-gray-800 dark:bg-gray-900">
        <Link to={pageLink(moduleId, slug)} onClick={() => void flush()} aria-label="Back to the page" className="rounded-lg p-1.5 text-gray-500 hover:bg-gray-100 dark:hover:bg-gray-800"><ArrowLeft className="h-4 w-4" /></Link>
        <div className="min-w-0">
          <PagePicker mod={mod} slug={slug} onPick={switchPage} onAdded={async (s) => { await qc.invalidateQueries({ queryKey: moduleKeys.all }); setMod(await modulesApi.get(moduleId)); void switchPage(s) }} />
          <input value={state.title} onChange={e => dispatch({ type: 'title', title: e.target.value })} aria-label="Page name"
            className="block w-56 border-0 bg-transparent p-0 text-sm font-semibold text-gray-900 focus:ring-0 dark:text-gray-100" />
        </div>
        <SaveBadge state={save} error={saveError} onRetry={() => void flush()} />
        <div className="mx-auto flex items-center gap-1">
          <IconBtn label="Undo (Ctrl+Z)" onClick={() => dispatch({ type: 'undo' })} disabled={!state.past.length}><Undo2 className="h-4 w-4" /></IconBtn>
          <IconBtn label="Redo (Ctrl+Shift+Z)" onClick={() => dispatch({ type: 'redo' })} disabled={!state.future.length}><Redo2 className="h-4 w-4" /></IconBtn>
          <span className="mx-1 h-5 w-px bg-gray-200 dark:bg-gray-700" />
          <div role="group" aria-label="Mode" className="flex rounded-lg bg-gray-100 p-0.5 dark:bg-gray-800">
            <ModeBtn on={mode === 'build'} onClick={() => setMode('build')}><Wrench className="h-3.5 w-3.5" />Build</ModeBtn>
            <ModeBtn on={mode === 'map'} onClick={() => setMode('map')}><Share2 className="h-3.5 w-3.5" />Map</ModeBtn>
            <ModeBtn on={mode === 'preview'} onClick={() => void goPreview()}><Eye className="h-3.5 w-3.5" />Try it</ModeBtn>
          </div>
          <div role="group" aria-label="Screen" className="flex rounded-lg bg-gray-100 p-0.5 dark:bg-gray-800">
            <ModeBtn on={device === 'desktop'} onClick={() => setDevice('desktop')} label="Computer"><Monitor className="h-3.5 w-3.5" /></ModeBtn>
            <ModeBtn on={device === 'phone'} onClick={() => setDevice('phone')} label="Phone"><Smartphone className="h-3.5 w-3.5" /></ModeBtn>
          </div>
          <IconBtn label="Look" onClick={() => { dispatch({ type: 'select', id: null }); setSide('theme') }} active={!selected && side === 'theme'}><PaletteIcon className="h-4 w-4" /></IconBtn>
          <IconBtn label="Keyboard shortcuts (?)" onClick={() => setShowKeys(s => !s)}><Keyboard className="h-4 w-4" /></IconBtn>
        </div>
        <div className="relative">
          <button type="button" onClick={() => setAsking(a => !a)} aria-expanded={asking}
            className="inline-flex items-center gap-1.5 rounded-lg border border-brand-200 bg-gradient-to-r from-brand-50 to-violet-50 px-3 py-1.5 text-sm font-medium text-brand-700 transition hover:shadow-md active:scale-95 dark:border-brand-900 dark:from-brand-900/30 dark:to-violet-900/30 dark:text-brand-200">
            <Sparkles className="h-4 w-4" />Change with Jizza
          </button>
          {asking && <AskJizza moduleId={moduleId} slug={slug} flush={flush} onClose={() => setAsking(false)}
            onChanged={def => dispatch({ type: 'replace', def })} />}
        </div>
        <Versions moduleId={moduleId} slug={slug} current={published.version} onRestored={p => dispatch({ type: 'load', def: p.draft ?? emptyPage(), title: p.title })} />
        <button type="button" onClick={() => publish.mutate()} disabled={publish.isPending || (!changed && save === 'saved')}
          className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-sm font-medium text-white shadow-sm transition active:scale-95 disabled:opacity-60 ${changed ? 'bg-brand-500 hover:bg-brand-600 hover:shadow-glow' : 'bg-emerald-600'}`}>
          {publish.isPending ? <Loader2 className="h-4 w-4 animate-spin" /> : changed ? <Rocket className="h-4 w-4" /> : <Check className="h-4 w-4" />}
          {changed ? (published.version ? 'Publish changes' : 'Publish') : `Published v${published.version}`}
        </button>
      </header>
      {publishError && (
        <div className="flex items-center gap-2 border-b border-red-200 bg-red-50 px-4 py-2 text-sm text-red-800 animate-fade-in dark:border-red-900 dark:bg-red-950/50 dark:text-red-200">
          <span className="flex-1">Not published yet: {publishError}</span>
          <button type="button" aria-label="Dismiss" onClick={() => setPublishError(null)}><X className="h-4 w-4" /></button>
        </div>
      )}

      {mode === 'map' ? (
        <ToolMap def={state.def} dispatch={dispatch} moduleId={moduleId} slug={slug}
          onEdit={id => { setMode('build'); dispatch({ type: 'select', id }) }} />
      ) : mode === 'preview' ? (
        <div className="min-h-0 flex-1 overflow-y-auto p-6">
          <div className={`mx-auto transition-all duration-300 ${narrow ? 'w-[390px] rounded-[2rem] border-8 border-gray-900 bg-white p-3 shadow-2xl dark:bg-gray-950' : 'max-w-6xl'}`}>
            <p className="mb-3 text-center text-xs text-gray-500">This is how people see it. Buttons really run, on your draft.</p>
            <PageRenderer moduleId={moduleId} slug={slug} def={state.def} theme={theme} mode="preview" narrow={narrow} />
          </div>
        </div>
      ) : (
        <div className="flex min-h-0 flex-1">
          <aside className="hidden w-64 shrink-0 border-r border-gray-200 bg-white lg:block dark:border-gray-800 dark:bg-gray-900">
            <Palette def={state.def} selected={state.selected} dispatch={dispatch} />
          </aside>
          <main className="min-w-0 flex-1 overflow-y-auto px-6 py-8" onClick={e => { if (e.target === e.currentTarget) dispatch({ type: 'select', id: null }) }}>
            <div style={themeStyle(theme)} className={`mx-auto transition-all duration-300 ${narrow ? 'w-[390px] rounded-[2rem] border-8 border-gray-900 bg-white p-3 shadow-2xl dark:bg-gray-950' : 'max-w-6xl'}`}>
              <PageProvider moduleId={moduleId} slug={slug} mode="edit" theme={theme} narrow={narrow}>
                <Canvas def={state.def} selected={state.selected} dispatch={dispatch} />
              </PageProvider>
            </div>
          </main>
          <aside className="w-80 shrink-0 border-l border-gray-200 bg-white dark:border-gray-800 dark:bg-gray-900">
            {selected ? <Inspector key={selected.id} c={selected} def={state.def} dispatch={dispatch} /> : (
              <div className="flex h-full flex-col">
                <div role="tablist" className="flex border-b border-gray-200 px-2 dark:border-gray-800">
                  {(['page', 'theme'] as const).map(t => (
                    <button key={t} type="button" role="tab" aria-selected={side === t} onClick={() => setSide(t)}
                      className={`-mb-px border-b-2 px-3 py-2.5 text-sm font-medium ${side === t ? 'border-brand-500 text-brand-700 dark:text-brand-300' : 'border-transparent text-gray-500'}`}>{t === 'page' ? 'Page' : 'Look'}</button>
                  ))}
                </div>
                <div className="min-h-0 flex-1 overflow-y-auto">
                  {side === 'theme' ? <ThemePanel theme={theme} onChange={changeTheme} /> : (
                    <PagePanel def={state.def} onChange={patch => dispatch({ type: 'page', patch })} mod={mod} slug={slug}
                      onDeleted={() => nav(mod.pages.length > 1 ? builderLink(moduleId, mod.pages.find(p => p.slug !== slug)!.slug) : '/pages')} />
                  )}
                </div>
              </div>
            )}
          </aside>
        </div>
      )}
      {showKeys && <Shortcuts onClose={() => setShowKeys(false)} />}
    </div>
  )
}

/** Ask Jizza to change this page in words; the change lands in the draft and Undo takes it back. */
function AskJizza({ moduleId, slug, flush, onClose, onChanged }: {
  moduleId: string; slug: string; flush: () => Promise<boolean>; onClose: () => void; onChanged: (def: PageDef) => void
}) {
  const [text, setText] = useState('')
  const [done, setDone] = useState<GenerateResult | null>(null)
  const [error, setError] = useState<string | null>(null)
  const run = useMutation({
    mutationFn: async () => {
      await flush()
      const r = await modulesApi.generate({ moduleId, slug, prompt: text.trim() })
      const p = await modulesApi.page(moduleId, slug)
      return { r, def: p.draft ?? emptyPage() }
    },
    onMutate: () => { setError(null); setDone(null) },
    onSuccess: ({ r, def }) => { onChanged(def); setDone(r); setText('') },
    onError: e => setError(e instanceof ApiError ? e.message : 'Jizza could not change it just now'),
  })
  const ideas = ['Add a total at the top', 'Make the chart a donut by sector', 'Add a Sell button on each row', 'Put a search and a filter by status on the list']
  return (
    <div className="absolute right-0 top-full z-30 mt-2 w-[26rem] rounded-xl border border-gray-200 bg-white p-3 shadow-xl animate-fade-in dark:border-gray-700 dark:bg-gray-900">
      <form onSubmit={e => { e.preventDefault(); if (text.trim().length >= 4) run.mutate() }}>
        <div className="mb-2 flex items-center gap-2 text-sm font-semibold"><Wand2 className="h-4 w-4 text-brand-500" />What should change?
          <button type="button" aria-label="Close" onClick={onClose} className="ml-auto rounded p-1 text-gray-400 hover:bg-gray-100 dark:hover:bg-gray-800"><X className="h-4 w-4" /></button>
        </div>
        <textarea autoFocus rows={2} value={text} onChange={e => setText(e.target.value)} disabled={run.isPending}
          onKeyDown={e => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); if (text.trim().length >= 4) run.mutate() } }}
          placeholder="Say it in your words. Jizza changes the draft; Undo brings it back."
          className="w-full resize-none rounded-lg border border-gray-300 bg-white px-3 py-2 text-sm outline-none focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 dark:border-gray-700 dark:bg-gray-900" />
        {!text && !done && !run.isPending && (
          <div className="mt-1.5 flex flex-wrap gap-1">{ideas.map(i => <button key={i} type="button" onClick={() => setText(i)} className="rounded-full bg-gray-100 px-2 py-0.5 text-[11px] text-gray-600 hover:bg-brand-50 hover:text-brand-700 dark:bg-gray-800 dark:text-gray-300">{i}</button>)}</div>
        )}
        {run.isPending && <p className="mt-2 flex items-center gap-2 text-xs text-gray-500" aria-live="polite"><Loader2 className="h-3.5 w-3.5 animate-spin text-brand-500" />Jizza is changing the page…</p>}
        {error && <p className="mt-2 text-xs text-red-600">{error}</p>}
        {done && (
          <div className="mt-2 space-y-2 animate-fade-in">
            <p className="flex items-center gap-1.5 text-xs font-medium text-emerald-700"><Check className="h-3.5 w-3.5" />Changed. Press Undo to take it back.</p>
            {done.notes.length > 0 && <ul className="list-disc pl-4 text-xs text-gray-600 dark:text-gray-300">{done.notes.map(n => <li key={n}>{n}</li>)}</ul>}
            <WireList wires={done.wires} />
          </div>
        )}
        <div className="mt-2 flex justify-end">
          <button type="submit" disabled={run.isPending || text.trim().length < 4}
            className="inline-flex items-center gap-1.5 rounded-lg bg-brand-500 px-3 py-1.5 text-sm font-medium text-white transition hover:bg-brand-600 active:scale-95 disabled:opacity-50"><Sparkles className="h-4 w-4" />Change it</button>
        </div>
      </form>
    </div>
  )
}

function SaveBadge({ state, error, onRetry }: { state: SaveState; error: string | null; onRetry: () => void }) {
  if (state === 'error') return <button type="button" onClick={onRetry} title={error ?? ''} className="inline-flex items-center gap-1 rounded-full bg-red-50 px-2 py-0.5 text-xs text-red-700 dark:bg-red-950/50 dark:text-red-300"><CloudOff className="h-3 w-3" />Not saved. Retry</button>
  return (
    <span className="inline-flex items-center gap-1 text-xs text-gray-400" aria-live="polite">
      {state === 'saving' ? <><Loader2 className="h-3 w-3 animate-spin" />Saving</> : state === 'dirty' ? 'Changes…' : <><Check className="h-3 w-3" />Draft saved</>}
    </span>
  )
}

function IconBtn({ label, onClick, disabled, active, children }: { label: string; onClick: () => void; disabled?: boolean; active?: boolean; children: ReactNode }) {
  return (
    <button type="button" aria-label={label} title={label} onClick={onClick} disabled={disabled}
      className={`rounded-lg p-1.5 transition disabled:opacity-30 ${active ? 'bg-brand-50 text-brand-700 dark:bg-brand-900/30 dark:text-brand-200' : 'text-gray-500 hover:bg-gray-100 hover:text-gray-900 dark:hover:bg-gray-800 dark:hover:text-gray-100'}`}>
      {children}
    </button>
  )
}

function ModeBtn({ on, onClick, label, children }: { on: boolean; onClick: () => void; label?: string; children: ReactNode }) {
  return (
    <button type="button" aria-pressed={on} aria-label={label} title={label} onClick={onClick}
      className={`inline-flex items-center gap-1 rounded-md px-2.5 py-1 text-xs font-medium transition ${on ? 'bg-white text-brand-700 shadow-sm dark:bg-gray-900 dark:text-brand-300' : 'text-gray-500 hover:text-gray-800 dark:hover:text-gray-200'}`}>
      {children}
    </button>
  )
}

function PagePicker({ mod, slug, onPick, onAdded }: { mod: ModuleView; slug: string; onPick: (s: string) => void; onAdded: (s: string) => void }) {
  const [open, setOpen] = useState(false)
  const add = useMutation({ mutationFn: () => modulesApi.addPage(mod.id, { title: `Page ${mod.pages.length + 1}` }), onSuccess: p => { setOpen(false); onAdded(p.slug) } })
  return (
    <div className="relative">
      <button type="button" onClick={() => setOpen(o => !o)} className="inline-flex items-center gap-0.5 text-[11px] text-gray-500 hover:text-gray-800 dark:hover:text-gray-200">
        {mod.agentName} · {mod.name}<ChevronDown className="h-3 w-3" />
      </button>
      {open && (
        <>
          <div className="fixed inset-0 z-20" onClick={() => setOpen(false)} />
          <div className="absolute left-0 z-30 mt-1 w-56 rounded-xl border border-gray-200 bg-white p-1 shadow-xl animate-fade-in dark:border-gray-700 dark:bg-gray-900">
            {mod.pages.map(p => (
              <button key={p.slug} type="button" onClick={() => { setOpen(false); if (p.slug !== slug) onPick(p.slug) }}
                className={`flex w-full items-center gap-2 rounded-lg px-2 py-1.5 text-left text-sm hover:bg-gray-50 dark:hover:bg-gray-800 ${p.slug === slug ? 'font-medium text-brand-700 dark:text-brand-300' : ''}`}>
                <span className="flex-1 truncate">{p.title}</span>{!p.published && <span className="text-[10px] text-amber-600">draft</span>}
              </button>
            ))}
            <button type="button" onClick={() => add.mutate()} className="flex w-full items-center gap-2 rounded-lg px-2 py-1.5 text-left text-sm text-brand-600 hover:bg-brand-50 dark:hover:bg-brand-900/20"><Plus className="h-4 w-4" />Add a page here</button>
          </div>
        </>
      )}
    </div>
  )
}

function Versions({ moduleId, slug, current, onRestored }: { moduleId: string; slug: string; current: number; onRestored: (p: PageView) => void }) {
  const [open, setOpen] = useState(false)
  const versions = useQuery({ queryKey: moduleKeys.versions(moduleId, slug), queryFn: () => modulesApi.versions(moduleId, slug), enabled: open })
  const restore = useMutation({ mutationFn: (v: number) => modulesApi.restore(moduleId, slug, v), onSuccess: p => { setOpen(false); onRestored(p) } })
  if (!current) return null
  return (
    <div className="relative">
      <button type="button" onClick={() => setOpen(o => !o)} className="inline-flex items-center gap-1 rounded-lg px-2 py-1.5 text-xs text-gray-600 hover:bg-gray-100 dark:text-gray-300 dark:hover:bg-gray-800"><History className="h-4 w-4" />Versions</button>
      {open && (
        <>
          <div className="fixed inset-0 z-20" onClick={() => setOpen(false)} />
          <div className="absolute right-0 z-30 mt-1 w-64 rounded-xl border border-gray-200 bg-white p-1 shadow-xl animate-fade-in dark:border-gray-700 dark:bg-gray-900">
            <p className="px-2 py-1 text-[11px] text-gray-400">Bring an old version back into your draft</p>
            {versions.data?.map(v => (
              <div key={v.version} className="flex items-center gap-2 rounded-lg px-2 py-1.5 text-sm hover:bg-gray-50 dark:hover:bg-gray-800">
                <span className="flex-1">v{v.version} <span className="text-xs text-gray-400">{new Date(v.publishedAt).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })}</span></span>
                {v.current ? <span className="text-[10px] font-medium text-emerald-600">live</span>
                  : <button type="button" onClick={async () => { if (await confirmAction(`Replace your draft with version ${v.version}?`, { confirmLabel: 'Bring it back' })) restore.mutate(v.version) }} className="text-xs text-brand-600 hover:underline">Bring back</button>}
              </div>
            ))}
          </div>
        </>
      )}
    </div>
  )
}

function PagePanel({ def, onChange, mod, slug, onDeleted }: { def: PageDef; onChange: (p: Partial<PageDef>) => void; mod: ModuleView; slug: string; onDeleted: () => void }) {
  const qc = useQueryClient()
  const [field, setField] = useState('')
  const remove = useMutation({
    mutationFn: () => (mod.pages.length > 1 ? modulesApi.removePage(mod.id, slug) : modulesApi.remove(mod.id)),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: moduleKeys.all }); onDeleted() },
  })
  return (
    <>
      <Section title="This page">
        <p className="text-xs text-gray-500">Click a part on the page to change it, or drag a new one in from the left.</p>
        <Labelled label="Notes for Jizza" hint="What this page is for. Jizza reads it when you ask about the page.">
          <textarea rows={3} className={inputCls} value={def.notes ?? ''} onChange={e => onChange({ notes: e.target.value || undefined })} />
        </Labelled>
      </Section>
      <Section title="Page filters" action={<span className="text-[11px] text-gray-400">used by filter bars</span>}>
        <ul className="space-y-1">
          {def.filters.map((f, i) => (
            <li key={f.field} className="flex items-center gap-2 rounded-lg bg-gray-50 px-2 py-1 text-sm dark:bg-gray-800/60">
              <input value={f.label} onChange={e => onChange({ filters: def.filters.map((x, j) => (j === i ? { ...x, label: e.target.value } : x)) })} className="min-w-0 flex-1 border-0 bg-transparent p-0 text-sm focus:ring-0" />
              <code className="text-[10px] text-gray-400">{f.field}</code>
              <button type="button" aria-label="Remove" onClick={() => onChange({ filters: def.filters.filter((_, j) => j !== i) })} className="text-gray-400 hover:text-red-600"><X className="h-3.5 w-3.5" /></button>
            </li>
          ))}
        </ul>
        <form className="flex gap-1.5" onSubmit={e => { e.preventDefault(); const f = field.trim(); if (f && !def.filters.some(x => x.field === f)) onChange({ filters: [...def.filters, { field: f, label: f }] }); setField('') }}>
          <input value={field} onChange={e => setField(e.target.value)} placeholder="Field name, such as sector" className={`${inputCls} text-xs`} />
          <button type="submit" className="rounded-lg bg-gray-100 px-2 dark:bg-gray-800"><Plus className="h-4 w-4" /></button>
        </form>
      </Section>
      <Section title="Danger">
        <button type="button" onClick={async () => { if (await confirmAction(mod.pages.length > 1 ? 'Delete this page?' : `Delete ${mod.name}? It is the only page in it.`, { danger: true, confirmLabel: 'Delete' })) remove.mutate() }}
          className="inline-flex items-center gap-1.5 rounded-lg border border-red-200 px-3 py-1.5 text-xs text-red-600 hover:bg-red-50 dark:border-red-900 dark:hover:bg-red-950/40"><Trash2 className="h-3.5 w-3.5" />Delete this page</button>
      </Section>
    </>
  )
}

function Shortcuts({ onClose }: { onClose: () => void }) {
  const rows: [string, string][] = [['Ctrl Z', 'Undo'], ['Ctrl Shift Z', 'Redo'], ['Ctrl S', 'Save now'], ['Ctrl D', 'Duplicate the part'], ['Delete', 'Remove the part'], ['Esc', 'Let go of the part'], ['?', 'Show these']]
  return (
    <div className="fixed bottom-4 left-1/2 z-40 w-72 -translate-x-1/2 rounded-xl bg-gray-900 p-4 text-sm text-white shadow-2xl animate-fade-in-up">
      <div className="mb-2 flex items-center justify-between"><p className="font-semibold">Shortcuts</p><button type="button" aria-label="Close" onClick={onClose}><X className="h-4 w-4" /></button></div>
      <dl className="space-y-1">{rows.map(([k, v]) => <div key={k} className="flex justify-between"><dt><kbd className="rounded bg-white/10 px-1.5 py-0.5 text-xs">{k}</kbd></dt><dd className="text-gray-300">{v}</dd></div>)}</dl>
    </div>
  )
}
