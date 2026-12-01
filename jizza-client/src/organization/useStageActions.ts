import { useCallback, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { ApiError } from '@/lib/api'
import type { JobView, StageApi } from '@/organization/jobTypes'

/** What the person is told when a stage action finds the stage already moved on (the server answers 409). */
export const CONFLICT_TEXT = 'Someone else has just handed this back. Your entries are kept.'

export function conflictMessage(err: unknown): string | null {
  if (!(err instanceof ApiError) || err.status !== 409) return null
  const detail = err.problem.detail ?? ''
  return detail ? `${CONFLICT_TEXT} ${detail}` : CONFLICT_TEXT
}

export function actionError(err: unknown): string {
  return err instanceof Error && err.message ? err.message : 'That did not work. Try again.'
}

/**
 * Runs the stage actions of one job through whichever route the screen uses (inside the organization, or from the
 * Individual account) and keeps the answer. A 409 says the stage changed under the person: the message is shown
 * and `onStale` refreshes the job and the lists. Anything else is shown as the server worded it.
 */
export function useStageActions({ api, onView, onStale }: {
  api: StageApi
  onView: (view: JobView) => void
  onStale: () => void
}) {
  const [error, setError] = useState<string | null>(null)
  const [conflict, setConflict] = useState<string | null>(null)
  const mutation = useMutation({
    mutationFn: (run: (api: StageApi) => Promise<JobView>) => run(api),
    onSuccess: view => { setError(null); setConflict(null); onView(view) },
    onError: err => {
      const c = conflictMessage(err)
      if (c) { setConflict(c); setError(null); onStale() } else { setConflict(null); setError(actionError(err)) }
    },
  })
  const { mutate } = mutation
  const run = useCallback((fn: (api: StageApi) => Promise<JobView>) => { mutate(fn) }, [mutate])
  const clear = useCallback(() => { setError(null); setConflict(null) }, [])
  return { run, busy: mutation.isPending, error, conflict, clear }
}
