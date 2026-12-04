import { useLocation } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Pause, Play, Search } from 'lucide-react'
import { guardrailsApi } from '@/api/guardrails'
import { useAuthorization } from '@/auth/useAuthorization'
import { useAssistantStore } from '@/jizza/assistantStore'
import { confirmAction } from '@/components/ui/confirm'
import { Logo } from './Sidebar'

/** The same cache the Guardrails page reads, so pausing here shows there at once and the other way round. */
const GUARDRAILS_KEY = ['guardrails'] as const

const isMac = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.platform)

/**
 * The bar above every page: "Ask Jizza" (the same as Ctrl/Cmd+K) and whether
 * your agents are running with Pause all one click away. Pausing asks first; resuming does not.
 */
export function TopBar() {
  const { pathname } = useLocation()
  const setDockOpen = useAssistantStore(s => s.setDockOpen)
  const { data: snapshot } = useAuthorization()
  // Pausing stops the person's own agents (the server keys it to the user, not the account), so it shows
  // in every account type.
  const signedIn = !!snapshot
  const onChatPage = pathname.startsWith('/chat')

  const ask = () => {
    if (onChatPage) document.querySelector<HTMLTextAreaElement>('textarea')?.focus()
    else setDockOpen(true)
  }

  return (
    <>
      <header className="hidden h-14 shrink-0 items-center gap-3 border-b border-gray-200 bg-white/85 px-5 backdrop-blur dark:border-gray-800 dark:bg-gray-900 md:flex">
        {/* Jizza's mark: it shows when Jizza is thinking, on every page. */}
        <Logo collapsed />
        <button type="button" onClick={ask}
          className="flex h-9 w-full max-w-md items-center gap-2 rounded-lg border border-gray-200 bg-gray-50 px-3 text-left text-sm text-gray-500 transition-colors hover:border-gray-300 hover:text-gray-700 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-500 dark:border-gray-800 dark:bg-gray-950 dark:text-gray-400 dark:hover:text-gray-200">
          <Search className="h-4 w-4 shrink-0" />
          <span className="flex-1 truncate">Ask Jizza, or jump to a page…</span>
          <kbd className="rounded border border-b-2 border-gray-300 bg-white px-1.5 font-mono text-[11px] text-gray-500 dark:border-gray-700 dark:bg-gray-900 dark:text-gray-400">
            {isMac ? '⌘ K' : 'Ctrl K'}
          </kbd>
        </button>
        <div className="flex-1" />
        {signedIn && <PauseControl />}
      </header>
      {signedIn && <PausedBanner />}
    </>
  )
}

function usePause() {
  const qc = useQueryClient()
  const { data } = useQuery({ queryKey: GUARDRAILS_KEY, queryFn: guardrailsApi.overview })
  const set = useMutation({
    mutationFn: (paused: boolean) => guardrailsApi.setPaused(paused),
    onSuccess: () => qc.invalidateQueries({ queryKey: GUARDRAILS_KEY }),
  })
  const pause = async () => {
    const ok = await confirmAction(
      'Running work stops at its next step and nothing new starts until you resume. Your chats, routines and settings stay as they are.',
      { title: 'Pause all agents?', confirmLabel: 'Pause all agents', danger: true },
    )
    if (ok) set.mutate(true)
  }
  return { paused: data?.paused, known: !!data, busy: set.isPending, pause, resume: () => set.mutate(false) }
}

function PauseControl() {
  const { paused, known, busy, pause, resume } = usePause()
  if (!known) return null
  return (
    <div className="flex h-8 items-center gap-2 whitespace-nowrap rounded-full border border-gray-200 bg-white pl-3 pr-1 text-sm text-gray-600 dark:border-gray-800 dark:bg-gray-900 dark:text-gray-300">
      <span aria-hidden className={`h-2 w-2 rounded-full ${paused ? 'bg-warn' : 'bg-ok'}`} />
      {paused ? 'All agents paused' : 'Agents running'}
      <button type="button" disabled={busy} onClick={paused ? resume : () => { void pause() }}
        className="inline-flex h-6 items-center gap-1 rounded-full border border-gray-300 px-2.5 text-xs font-medium text-gray-700 transition-colors hover:bg-gray-100 disabled:opacity-50 dark:border-gray-700 dark:text-gray-200 dark:hover:bg-gray-800">
        {paused ? <Play className="h-3 w-3" /> : <Pause className="h-3 w-3" />}
        {paused ? 'Resume' : 'Pause all'}
      </button>
    </div>
  )
}

function PausedBanner() {
  const { paused, busy, resume } = usePause()
  if (!paused) return null
  return (
    <div role="status" className="flex shrink-0 items-center gap-3 border-b border-gray-200 bg-warn-soft px-5 py-2 text-sm text-warn dark:border-gray-800">
      <Pause className="h-4 w-4 shrink-0" />
      <span><b className="font-semibold">All agents are paused.</b> Nothing new starts. Approvals still wait in your Inbox.</span>
      <button type="button" disabled={busy} onClick={resume}
        className="ml-auto inline-flex h-7 items-center gap-1 rounded-md border border-warn/40 bg-white/60 px-2.5 text-xs font-medium hover:bg-white disabled:opacity-50 dark:bg-transparent">
        <Play className="h-3 w-3" />Resume
      </button>
    </div>
  )
}
