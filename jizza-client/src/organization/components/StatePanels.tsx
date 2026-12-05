import { Link } from 'react-router-dom'
import { LayoutTemplate, Lock, Network, Power, UserRound } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import { EmptyState } from '@/components/ui/EmptyState'
import type { OrgAccessView } from '@/organization/types'

/** "Ask an Admin of Acme Soft": the line every screen uses when someone may look but not change. */
export const askAnAdmin = (orgName: string) => `Ask an Admin of ${orgName}.`

export function NoPermission({ orgName, what }: { orgName: string; what: string }) {
  return (
    <div role="status">
      <EmptyState icon={Lock} title={`You can't ${what}`} description={`Your role doesn't allow it here. ${askAnAdmin(orgName)}`} />
    </div>
  )
}

/** Blueprints is on in the server but this account has not turned it on. */
export function NotTurnedOn({ orgName, canEnable, onEnable, enabling, error }: {
  orgName: string; canEnable: boolean; onEnable: () => void; enabling: boolean; error?: string
}) {
  return (
    <div role="status" className="flex flex-col items-center gap-3 rounded-2xl border border-dashed border-gray-300 px-6 py-16 text-center dark:border-gray-700">
      <div className="grid h-14 w-14 place-items-center rounded-2xl bg-brand-50 text-brand-500 dark:bg-brand-900/30 dark:text-brand-300">
        <Power className="h-7 w-7" strokeWidth={1.5} aria-hidden="true" />
      </div>
      <h2 className="text-sm font-semibold text-gray-900 dark:text-gray-100">Blueprints is not turned on for {orgName}</h2>
      <p className="max-w-sm text-sm text-gray-500 dark:text-gray-400">
        Turning it on adds the org chart, where people, seats and teams live, and the jobs that move between them.
        {canEnable ? '' : ` ${askAnAdmin(orgName)}`}
      </p>
      {canEnable && <Button size="sm" onClick={onEnable} loading={enabling}>Turn Blueprints on</Button>}
      {error && <p role="alert" className="text-sm text-red-500">{error}</p>}
    </div>
  )
}

/** The small line under a page title: whose seats the screen is drawn for (spec 7.1). */
export function ViewingAs({ access }: { access: OrgAccessView | undefined }) {
  if (!access) return null
  const seats = access.seats.map(s => (s.unitName ? `${s.title} in ${s.unitName}` : s.title))
  return (
    <p className="-mt-4 mb-5 flex items-center gap-1.5 text-xs text-gray-500 dark:text-gray-400">
      <UserRound className="h-3.5 w-3.5" aria-hidden="true" />
      {seats.length > 0
        ? <>Viewing as your seats: {seats.join(', ')}</>
        : access.role === 'OWNER' ? <>Viewing as the Owner. You can manage everything here without a seat.</>
        : access.role === 'ADMIN' ? <>Viewing as an Admin with no seat yet</>
        : <>Viewing as a member with no seat yet</>}
    </p>
  )
}

export function ChartEmpty({ onAddUnit, onAddSeat, templatesHref }: { onAddUnit?: () => void; onAddSeat?: () => void; templatesHref?: string }) {
  return (
    <div className="flex flex-col items-center gap-3 rounded-2xl border border-dashed border-gray-300 py-12 text-center dark:border-gray-700">
      <div className="grid h-14 w-14 place-items-center rounded-2xl bg-brand-50 text-brand-500 dark:bg-brand-900/30 dark:text-brand-300">
        <Network className="h-7 w-7" strokeWidth={1.5} aria-hidden="true" />
      </div>
      <h2 className="text-sm font-semibold text-gray-900 dark:text-gray-100">No teams yet</h2>
      <p className="max-w-sm text-sm text-gray-500 dark:text-gray-400">Start from a template or add your first team.</p>
      {(templatesHref || onAddUnit || onAddSeat) && (
        <div className="flex flex-wrap justify-center gap-2">
          {templatesHref && (
            <Link to={templatesHref}
              className="inline-flex items-center gap-1.5 rounded-lg bg-brand-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-brand-700">
              <LayoutTemplate className="h-4 w-4" aria-hidden="true" />Choose a template
            </Link>
          )}
          {onAddUnit && <Button size="sm" variant={templatesHref ? 'secondary' : undefined} onClick={onAddUnit}>Add a team</Button>}
          {onAddSeat && <Button size="sm" variant="secondary" onClick={onAddSeat}>Add a seat</Button>}
        </div>
      )}
    </div>
  )
}
