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
        Turning it on adds the org chart, where people, roles and teams live, and the jobs that move between them.
        {canEnable ? '' : ` ${askAnAdmin(orgName)}`}
      </p>
      {canEnable && <Button size="sm" onClick={onEnable} loading={enabling}>Turn Blueprints on</Button>}
      {error && <p role="alert" className="text-sm text-red-500">{error}</p>}
    </div>
  )
}

/** Who the screen is drawn for, in a few words: "You: CEO", "You: Owner", "You: no role yet". */
export function youText(access: OrgAccessView): string {
  const titles = [...new Set(access.seats.map(s => s.title))]
  if (titles.length > 0) return `You: ${titles.join(', ')}`
  if (access.role === 'OWNER') return 'You: Owner, sees everything'
  if (access.role === 'ADMIN') return 'You: Admin, no role yet'
  return 'You: no role yet'
}

/**
 * The pill beside a page title that says who the page is drawn for (spec 7.1), with the full line as its
 * tooltip. With `viewOnly`, a second pill says the page can be looked at but not changed.
 */
export function ViewingAs({ access, viewOnly, orgName }: { access: OrgAccessView | undefined; viewOnly?: boolean; orgName?: string }) {
  if (!access) return null
  const full = access.seats.length > 0
    ? `Drawn for your roles: ${access.seats.map(s => (s.unitName ? `${s.title} in ${s.unitName}` : s.title)).join(', ')}`
    : youText(access)
  return (
    <>
      <span title={full} className="inline-flex items-center gap-1 whitespace-nowrap rounded-full bg-gray-100 px-2.5 py-0.5 text-xs font-semibold text-gray-700 dark:bg-gray-800 dark:text-gray-300">
        <UserRound className="h-3 w-3" aria-hidden="true" />{youText(access)}
      </span>
      {viewOnly && (
        <span title={orgName ? `You can look but not change. ${askAnAdmin(orgName)}` : 'You can look but not change.'}
          className="inline-flex items-center gap-1 whitespace-nowrap rounded-full bg-gray-100 px-2.5 py-0.5 text-xs font-semibold text-gray-700 dark:bg-gray-800 dark:text-gray-300">
          <Lock className="h-3 w-3" aria-hidden="true" />View only
        </span>
      )}
    </>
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
          {onAddSeat && <Button size="sm" variant="secondary" onClick={onAddSeat}>Add a role</Button>}
        </div>
      )}
    </div>
  )
}
