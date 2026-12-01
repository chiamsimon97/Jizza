import { Link, Navigate } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Network } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { accountHome, useAuthorization } from '@/auth/useAuthorization'
import { Badge } from '@/components/ui/Badge'
import { Card } from '@/components/ui/Card'
import { LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { PERMISSIONS } from '@/lib/permissions'
import { SettingsCard } from '@/organization/components/SettingsCard'
import { CalendarCard } from '@/organization/components/HolidaysCard'
import { NotTurnedOn } from '@/organization/components/StatePanels'
import { orgKeys } from '@/organization/queryKeys'
import { useBlueprintsEnabled } from '@/organization/useBlueprintsEnabled'
import { errorText } from '@/organization/useOrgActions'
import { TEMPLATES_PATH, useTurnOn } from '@/organization/useTurnOn'

/** Settings > Blueprints (spec 7.11): turn Blueprints on for the account. The rest of its settings come with later screens. */
export function BlueprintsSettings() {
  const { data: snapshot } = useAuthorization()
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const ws = snapshot?.activeWorkspace.id
  const { state, refetch } = useBlueprintsEnabled()
  const { turnOn, enabling, error, canEnable } = useTurnOn()
  const settings = useQuery({
    queryKey: orgKeys.settings(ws), queryFn: organizationApi.settings, enabled: state === 'on', retry: false,
  })

  if (state === 'loading') return <div className="page flex justify-center py-16" role="status"><Spinner /></div>
  if (state === 'off') return <Navigate to={accountHome(snapshot)} replace />
  if (state === 'error') return <div className="page"><LoadError what="Blueprints settings" onRetry={refetch} /></div>

  return (
    <div className="page">
      <PageHeader icon={Network} title="Blueprints" description={`The org chart and the work that moves along it, for ${orgName}.`} />
      {state === 'notOn' ? (
        // access/me answers 404 until Blueprints is on; turning it on is the account role's ceiling (Owner, Admin).
        <NotTurnedOn orgName={orgName}
          canEnable={canEnable} onEnable={turnOn} enabling={enabling}
          error={error ? errorText(error) : undefined} />
      ) : (
        <div className="space-y-4">
          <Card padding="lg" className="max-w-xl">
            <div className="flex items-center gap-2">
              <h2 className="font-semibold text-gray-900 dark:text-gray-100">Blueprints is on</h2>
              <Badge variant="success">On</Badge>
            </div>
            {settings.isError && <div className="mt-3"><LoadError what="the settings" onRetry={() => void settings.refetch()} /></div>}
            {settings.data?.enabledAt && (
              <dl className="mt-3 text-sm text-gray-600 dark:text-gray-300">
                <div className="flex gap-2"><dt className="text-gray-500 dark:text-gray-400">Turned on</dt><dd>{new Date(settings.data.enabledAt).toLocaleDateString()}</dd></div>
              </dl>
            )}
          </Card>
          {snapshot?.permissions.includes(PERMISSIONS.ORG_TEMPLATES_INSTALL) && (
            <Card padding="lg" className="max-w-xl">
              <h2 className="font-semibold text-gray-900 dark:text-gray-100">Templates</h2>
              <p className="mt-1 text-sm text-gray-600 dark:text-gray-400">
                Start from a ready-made set of units, positions and blueprints, then change anything. Nothing is invited or sent.
              </p>
              <Link to={TEMPLATES_PATH} className="mt-3 inline-block text-sm font-medium text-brand-600 hover:underline dark:text-brand-300">Choose a template</Link>
            </Card>
          )}
          {settings.data && <SettingsCard settings={settings.data} />}
          <CalendarCard settings={settings.data} />
          <Card padding="lg" className="max-w-xl">
            <h2 className="font-semibold text-gray-900 dark:text-gray-100">Agents of members</h2>
            <p className="mt-1 text-sm text-gray-600 dark:text-gray-400">
              Neither switch opens anyone’s personal memory. See what each account keeps and who can read it.
            </p>
            <Link to="/settings/whose-memory" className="mt-3 inline-block text-sm font-medium text-brand-600 hover:underline dark:text-brand-300">Whose memory is whose</Link>
          </Card>
        </div>
      )}
    </div>
  )
}
