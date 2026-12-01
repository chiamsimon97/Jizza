import { Outlet } from 'react-router-dom'
import { useAuthorization } from '@/auth/useAuthorization'
import { LoadError } from '@/components/ui/EmptyState'
import { Spinner } from '@/components/ui/Spinner'
import { NoPermission } from './components/StatePanels'
import { useOrgAccess } from './useOrgAccess'

/**
 * Route guard for a Blueprints screen that needs an org permission. It asks `access/me`, not the session's
 * permission list, which holds ceilings (review E-3). Loading, a failed read with a retry, and a person
 * without the permission each have their own state.
 */
export function RequireOrgPermission({ permission, what }: { permission: string; what: string }) {
  const { data: snapshot } = useAuthorization()
  const access = useOrgAccess()
  if (access.isError) return <div className="page"><LoadError what="your access" onRetry={() => void access.refetch()} /></div>
  if (access.isPending) return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading your access</span></div>
  if (!access.can(permission)) {
    return <div className="page"><NoPermission orgName={snapshot?.activeWorkspace.name ?? 'this organization'} what={what} /></div>
  }
  return <Outlet />
}
