import { useQuery } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { orgKeys } from './queryKeys'
import type { OrgAccessView } from './types'

/**
 * What the signed-in person may do in the organization, from `access/me`. Buttons and menus are drawn
 * from this, never from the session's permission list, which holds ceilings (review E-3). The server
 * checks every request regardless.
 */
export function useOrgAccess(enabled = true) {
  const { data: snapshot } = useAuthorization()
  const workspaceId = snapshot?.activeWorkspace.id
  const query = useQuery({
    queryKey: orgKeys.access(workspaceId),
    queryFn: organizationApi.access,
    enabled: enabled && snapshot != null,
    retry: false,
    staleTime: 60_000,
  })
  return { ...query, can: (permission: string) => canDo(query.data, permission) }
}

export function canDo(access: OrgAccessView | undefined, permission: string): boolean {
  return access?.permissions.includes(permission) ?? false
}
