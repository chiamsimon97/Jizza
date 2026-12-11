import { useMemo } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Briefcase, CheckCircle2, ClipboardCheck, GitBranch, Hand, MessageCircleQuestion, TriangleAlert, type LucideIcon } from 'lucide-react'
import { notificationsApi } from '@/api/notifications'
import { useJobStepsWaiting } from '@/organization/useMyWork'
import { Spinner } from '@/components/ui/Spinner'
import { WAIT_LABEL, waitingFromNotifications, waitingFromWork, type WaitItem, type WaitKind } from './waiting'

export const WAIT_ICON: Record<WaitKind, LucideIcon> = {
  approval: ClipboardCheck, question: MessageCircleQuestion, review: GitBranch, handoff: Hand, failed: TriangleAlert, stage: Briefcase,
}

/** Everything waiting on the person, from the inbox and their Job stages, in one list. */
export function useWaitingForMe() {
  const inbox = useQuery({ queryKey: ['notifications', 'waiting'], queryFn: () => notificationsApi.list(), refetchInterval: 60_000 })
  const work = useJobStepsWaiting()
  const items = useMemo(() => {
    const all = [...waitingFromNotifications(inbox.data, Date.now()), ...waitingFromWork(work.data, work.orgLinks)]
    return all.sort((a, b) => Number(b.urgent) - Number(a.urgent) || b.at.localeCompare(a.at))
  }, [inbox.data, work.data, work.orgLinks])
  return { items, loading: inbox.isLoading, error: inbox.error }
}

export function ago(at: string): string {
  const mins = Math.max(0, Math.round((Date.now() - Date.parse(at)) / 60_000))
  if (mins < 60) return mins <= 1 ? 'just now' : `${mins} min ago`
  const hours = Math.round(mins / 60)
  if (hours < 24) return `${hours} h ago`
  return `${Math.round(hours / 24)} d ago`
}

/** The list itself; `limit` shows the first few with a link to the rest. */
export function WaitingList({ limit }: { limit?: number }) {
  const { items, loading, error } = useWaitingForMe()
  if (loading) return <Spinner />
  if (error) return <p className="text-sm text-red-600">Could not load what is waiting for you.</p>
  if (items.length === 0) {
    return (
      <p className="flex items-center gap-2 text-sm text-gray-600 dark:text-gray-400">
        <CheckCircle2 className="h-4 w-4 text-emerald-600" aria-hidden />Nothing is waiting for you.
      </p>
    )
  }
  const shown = limit ? items.slice(0, limit) : items
  return (
    <div>
      <p className="sr-only" role="status" aria-live="polite">{items.length} waiting for you</p>
      <ul className="divide-y divide-gray-100 dark:divide-gray-800">
        {shown.map(item => <WaitRow key={item.id} item={item} />)}
      </ul>
      {limit && items.length > limit && (
        <Link to="/tasks/waiting" className="mt-2 inline-block text-sm text-brand-600 hover:underline dark:text-brand-400">
          See all {items.length}
        </Link>
      )}
    </div>
  )
}

function WaitRow({ item }: { item: WaitItem }) {
  const Icon = WAIT_ICON[item.kind]
  return (
    <li>
      <Link to={item.to} className="flex items-start gap-3 rounded-md px-1 py-2.5 hover:bg-gray-50 dark:hover:bg-gray-800/50">
        <Icon className={`mt-0.5 h-4 w-4 shrink-0 ${item.urgent ? 'text-red-600' : 'text-gray-500'}`} aria-hidden />
        <span className="min-w-0 flex-1">
          <span className="block text-xs font-medium uppercase tracking-wide text-gray-500">{WAIT_LABEL[item.kind]}{item.urgent ? ' · urgent' : ''}</span>
          <span className="block truncate text-sm text-gray-900 dark:text-gray-100">{item.title}</span>
          {(item.why || item.who) && (
            <span className="block truncate text-xs text-gray-500">{[item.who, item.why].filter(Boolean).join(' · ')}</span>
          )}
        </span>
        <span className="shrink-0 text-xs text-gray-400">{ago(item.at)}</span>
      </Link>
    </li>
  )
}
