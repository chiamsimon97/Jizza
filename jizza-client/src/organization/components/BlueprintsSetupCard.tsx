import { Network } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { useBlueprintsEnabled } from '@/organization/useBlueprintsEnabled'
import { errorText } from '@/organization/useOrgActions'
import { useTurnOn } from '@/organization/useTurnOn'

/**
 * The first thing an Owner or Admin sees on a new Organization or Family account while the server has
 * Blueprints and the account has not turned it on: one button that turns it on and opens Templates.
 * Nothing shows when the server's switch is off, once it is on, or for a role that cannot turn it on.
 */
export function BlueprintsSetupCard({ family }: { family: boolean }) {
  const { state } = useBlueprintsEnabled()
  const { turnOn, enabling, error, canEnable } = useTurnOn()
  if (state !== 'notOn' || !canEnable) return null
  return (
    <Card padding="lg" className="mb-6 max-w-5xl">
      <div className="flex flex-wrap items-start gap-4">
        <div className="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-brand-50 text-brand-500 dark:bg-brand-900/30 dark:text-brand-300">
          <Network className="h-6 w-6" strokeWidth={1.5} aria-hidden="true" />
        </div>
        <div className="min-w-0 flex-1">
          <h2 className="font-semibold text-gray-900 dark:text-gray-100">Set up Blueprints</h2>
          <p className="mt-1 text-sm text-gray-600 dark:text-gray-400">
            {family
              ? 'Turn it on and start from the Family template: parents, children and helpers, with routes for bills, trips, chores and doctor visits.'
              : 'Turn it on and start from a template, such as the IT firm: teams, roles, job titles and blueprints, all ready to change.'}
            {' '}Nothing is invited or sent.
          </p>
          {error && <p role="alert" className="mt-2 text-sm text-red-500">{errorText(error)}</p>}
        </div>
        <Button size="sm" onClick={turnOn} loading={enabling}>Turn on and choose a template</Button>
      </div>
    </Card>
  )
}
