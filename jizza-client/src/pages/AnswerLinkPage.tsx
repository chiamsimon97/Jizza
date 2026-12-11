import { useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, Clock } from 'lucide-react'
import { answerLinksApi, type AnswerLinkView } from '@/api/notifications'
import { Button } from '@/components/ui/Button'
import { Spinner } from '@/components/ui/Spinner'
import { Shell } from '@/pages/PublicFormPage'

const ASKS: Record<AnswerLinkView['kind'], string> = {
  PERMISSION_REQUEST: 'is waiting for your OK',
  WORKFLOW_REVIEW: 'is waiting for you to check its work',
  INSTRUCTION_REQUIRED: 'needs an answer from you',
  INFO: 'has an update for you',
}

/**
 * The page a reminder email links to. Needs no sign-in: it shows only who is waiting, and lets
 * you decline. Approving opens Jizza, because an OK can spend money or change things, and
 * mail scanners open links on their own.
 */
export function AnswerLinkPage() {
  const { id = '' } = useParams()
  const [params] = useSearchParams()
  const t = params.get('t') ?? ''
  const qc = useQueryClient()
  const key = ['answer-link', id, t]
  const { data: view, isLoading, isError } = useQuery({ queryKey: key, queryFn: () => answerLinksApi.view(id, t), retry: false, enabled: !!t })
  const [reason, setReason] = useState('')
  const [declining, setDeclining] = useState(false)
  const decline = useMutation({
    mutationFn: () => answerLinksApi.decline(id, t, reason.trim() || undefined),
    onSuccess: v => qc.setQueryData(key, v),
  })

  if (t && isLoading) return <Shell><div className="flex justify-center py-16"><Spinner /></div></Shell>
  if (!t || isError || !view) {
    return <Shell><div className="py-16 text-center"><p className="text-lg font-semibold text-gray-900 dark:text-gray-100">This link isn’t working</p><p className="mt-1 text-sm text-gray-500">It may be wrong or out of date. Open Jizza to see what is waiting for you.</p><Link to="/notifications" className="mt-4 inline-block text-sm text-brand-600 underline">Open Jizza</Link></div></Shell>
  }

  const open = `/notifications?focus=${encodeURIComponent(view.id)}`
  if (decline.isSuccess || view.state === 'answered') {
    return (
      <Shell>
        <div className="py-12 text-center">
          <CheckCircle2 className="mx-auto h-10 w-10 text-emerald-500" />
          <p className="mt-3 text-lg font-semibold text-gray-900 dark:text-gray-100">{decline.isSuccess ? `Declined. ${view.from} won’t go ahead.` : 'This has already been answered.'}</p>
          <Link to={open} className="mt-4 inline-block text-sm text-brand-600 underline">Open in Jizza</Link>
        </div>
      </Shell>
    )
  }
  if (view.state === 'expired') {
    return (
      <Shell>
        <div className="py-12 text-center">
          <Clock className="mx-auto h-10 w-10 text-gray-400" />
          <p className="mt-3 text-lg font-semibold text-gray-900 dark:text-gray-100">This request has run out of time.</p>
          <Link to={open} className="mt-4 inline-block text-sm text-brand-600 underline">Open in Jizza</Link>
        </div>
      </Shell>
    )
  }

  const needReason = view.reasonRequired && !reason.trim()
  return (
    <Shell>
      <h1 className="text-xl font-semibold text-gray-900 dark:text-gray-100">{view.from} {ASKS[view.kind]}</h1>
      <p className="mt-1 text-sm text-gray-500">The details stay in Jizza. Sign in to see them and approve.</p>
      {view.expiresAt && <p className="mt-1 text-xs text-gray-400">Waits until {new Date(view.expiresAt).toLocaleString()}</p>}
      <div className="mt-6 flex flex-wrap gap-3">
        <Link to={open} className="inline-flex items-center rounded-lg bg-brand-500 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-brand-600">Open in Jizza to approve</Link>
        {view.canDecline && !declining && <Button variant="secondary" onClick={() => setDeclining(true)}>Decline</Button>}
      </div>
      {view.canDecline && declining && (
        <div className="mt-6 space-y-3">
          <label className="block text-sm font-medium text-gray-700 dark:text-gray-300" htmlFor="decline-reason">
            Why not?{view.reasonRequired ? '' : ' (optional)'}
          </label>
          <textarea id="decline-reason" rows={3} value={reason} onChange={e => setReason(e.target.value)}
            className="w-full rounded-lg border border-gray-300 bg-white px-3 py-2 text-sm dark:border-gray-700 dark:bg-gray-950" />
          {decline.isError && <p role="alert" className="text-sm text-red-600">{(decline.error as Error).message}</p>}
          <Button variant="danger" disabled={needReason} loading={decline.isPending} onClick={() => decline.mutate()}>Decline</Button>
        </div>
      )}
    </Shell>
  )
}
