import { useQuery } from '@tanstack/react-query'
import { useAuthorization } from '@/auth/useAuthorization'
import { hasMembers } from '@/lib/account'
import { orgWorkApi } from '@/api/orgWork'
import { openCount } from './model/work'
import { workKeys } from './queryKeys'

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
