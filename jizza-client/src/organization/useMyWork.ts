import { useQuery } from '@tanstack/react-query'
import { useAuthorization } from '@/auth/useAuthorization'
import { hasMembers } from '@/lib/account'
import { orgWorkApi } from '@/api/orgWork'
import { openCount } from './model/work'
import { workKeys } from './queryKeys'
import type { MyWork } from './jobTypes'

/**
 * Whether the person has a shared account with Blueprints on, so My work shows at all. Asked only in the Individual
 * account; a 404 (the server's switch is off) or a failed answer means "hide", and is never retried.
 */
export function useMyWorkEnabled() {
  const { data: snapshot } = useAuthorization()
  const personal = !!snapshot && !hasMembers(snapshot)
  const status = useQuery({ queryKey: workKeys.status, queryFn: orgWorkApi.status, enabled: personal, retry: false, staleTime: 5 * 60_000 })
  return { enabled: personal && status.data?.enabled === true, loading: personal && status.isPending }
}

/** Every open stage the person holds across their shared accounts. Refreshes every minute while the app is open. */
export function useMyWork() {
  const { enabled, loading } = useMyWorkEnabled()
  const query = useQuery({ queryKey: workKeys.list, queryFn: orgWorkApi.list, enabled, retry: false, refetchInterval: 60_000 })
  return { ...query, enabled, statusLoading: loading, open: openCount(query.data) }
}

/**
 * The person's job steps for the waiting lists (Home "Needs you", Inbox, Waiting for me). In the Individual
 * account: every shared account's steps, opening on Tasks › My work. In an Organization or Family account: only
 * that account's steps, each opening its own job page, since My work lives in the Individual account. The list
 * route is per person, so it answers the same from any account.
 */
export function useJobStepsWaiting() {
  const { data: snapshot } = useAuthorization()
  const shared = !!snapshot && hasMembers(snapshot)
  const here = snapshot?.activeWorkspace.id
  const personal = useMyWork()
  const status = useQuery({ queryKey: workKeys.status, queryFn: orgWorkApi.status, enabled: shared, retry: false, staleTime: 5 * 60_000 })
  const sharedOn = shared && status.data?.enabled === true
  const list = useQuery({ queryKey: workKeys.list, queryFn: orgWorkApi.list, enabled: sharedOn, retry: false, refetchInterval: 60_000 })
  if (!shared) return { data: personal.data, orgLinks: false }
  const data: MyWork | undefined = list.data
    ? { ...list.data, groups: list.data.groups.filter(g => g.workspaceId === here) }
    : undefined
  return { data, orgLinks: true }
}
