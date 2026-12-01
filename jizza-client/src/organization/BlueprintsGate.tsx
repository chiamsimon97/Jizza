import { Navigate, Outlet } from 'react-router-dom'
import { accountHome, useAuthorization } from '@/auth/useAuthorization'
import { LoadError } from '@/components/ui/EmptyState'
import { Spinner } from '@/components/ui/Spinner'
import { PERMISSIONS } from '@/lib/permissions'
import { NotTurnedOn } from './components/StatePanels'
import { errorText, useOrgActions } from './useOrgActions'
import { useBlueprintsEnabled } from './useBlueprintsEnabled'

/**
 * Route guard for the Blueprints screens. Switch off (or not an Organization account): the page is
 * not there and the person goes home. Not turned on: the page says so, and offers the button to an
 * Owner or Admin.
 */
export function BlueprintsGate() {
  const { data: snapshot } = useAuthorization()
  const { state, refetch } = useBlueprintsEnabled()
  const { enable } = useOrgActions()
  if (state === 'loading') return <div className="page flex justify-center py-16" role="status"><Spinner /></div>
  if (state === 'off') return <Navigate to={accountHome(snapshot)} replace />
  if (state === 'error') return <div className="page"><LoadError what="Blueprints" onRetry={refetch} /></div>
  if (state === 'notOn') {
    return (
      <div className="page">
        {/* access/me answers 404 until Blueprints is on; turning it on is the account role's ceiling (Owner, Admin). */}
        <NotTurnedOn orgName={snapshot?.activeWorkspace.name ?? 'this organization'}
          canEnable={snapshot?.permissions.includes(PERMISSIONS.ORG_SETTINGS_MANAGE) ?? false}
          onEnable={() => enable.mutate()} enabling={enable.isPending}
          error={enable.error ? errorText(enable.error) : undefined} />
      </div>
    )
  }
  return <Outlet />
}
