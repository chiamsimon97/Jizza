import { useQuery } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { hasMembers, useAuthorization } from '@/auth/useAuthorization'
import { ApiError } from '@/lib/api'
import { orgKeys } from './queryKeys'

/**
 * - `loading`: not known yet.
 * - `off`: the server's switch is off (404), or this is an Individual account. Nothing shows.
 * - `notOn`: the server has Blueprints, but this account has not turned it on.
 * - `on`: Blueprints is on for this account.
 * - `error`: the status could not be read. Menus stay hidden; a page offers a retry.
 */
export type BlueprintsState = 'loading' | 'off' | 'notOn' | 'on' | 'error'

export function blueprintsState(
  org: boolean, snapshotKnown: boolean, query: { isPending: boolean; error: unknown; data?: { organization: boolean } },
): BlueprintsState {
  if (!snapshotKnown) return 'loading'
  if (!org) return 'off'
  if (query.error) return query.error instanceof ApiError && query.error.status === 404 ? 'off' : 'error'
  if (query.isPending || !query.data) return 'loading'
  return query.data.organization ? 'on' : 'notOn'
}

/**
 * Whether the Blueprints screens and menu entries show for the active account. A 404 from the status
 * route means the server's switch is off; that is read as "hide" and is never retried, like the
 * Portfolio's switch. Organization and Family accounts ask (spec 2.12: one model, two plans); Individual accounts never do.
 */
export function useBlueprintsEnabled() {
  const { data: snapshot } = useAuthorization()
  const org = hasMembers(snapshot)
  const workspaceId = snapshot?.activeWorkspace.id
  const query = useQuery({
    queryKey: orgKeys.status(workspaceId),
    queryFn: organizationApi.status,
    enabled: org,
    retry: (count, err) => !(err instanceof ApiError && err.status === 404) && count < 1,
    staleTime: 5 * 60_000,
  })
  const state = blueprintsState(org, snapshot != null, query)
  return {
    state,
    on: state === 'on',
    /** The server has Blueprints, whether or not this account turned it on. */
    serverOn: state === 'on' || state === 'notOn',
    refetch: () => void query.refetch(),
  }
}
