import { Link, Navigate } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, HeartPulse, Home, MessageSquare, Route as RouteIcon, Users } from 'lucide-react'
import { workspacesApi } from '@/api/workspaces'
import { useAuthorization } from '@/auth/useAuthorization'
import { useBlueprintsEnabled } from '@/organization/useBlueprintsEnabled'
import { PERMISSIONS } from '@/lib/permissions'
import { accountHome, isFamily } from '@/lib/account'
import { Badge } from '@/components/ui/Badge'
import { LoadError } from '@/components/ui/EmptyState'
import { Spinner } from '@/components/ui/Spinner'

/** The same caches as the Members page, so both stay in step. */
const MEMBERS_KEY = ['workspace', 'members']
const INVITATIONS_KEY = ['workspace', 'invitations']

const card = 'rounded-panel border border-gray-200 bg-white p-4 shadow-card dark:border-gray-800 dark:bg-gray-900'

/**
 * A Family account's home (web redesign phase 7). A Family used to open on a bare Members table. This
 * page says what a Family is for and shows, from data the app already loads: who is in it, invitations
 * still open, how health sharing works, and whether household jobs (Blueprints) are on. Every action
 * opens the page that already does it; nothing here changes anything by itself.
 */
export function FamilyHomePage() {
  const { data: snapshot } = useAuthorization()
  const canSeeMembers = !!snapshot?.permissions.includes(PERMISSIONS.MEMBERS_VIEW)
  const canManage = !!snapshot?.permissions.includes(PERMISSIONS.ORG_SETTINGS_MANAGE)
  const members = useQuery({ queryKey: MEMBERS_KEY, queryFn: workspacesApi.members, enabled: canSeeMembers })
  const invitations = useQuery({ queryKey: INVITATIONS_KEY, queryFn: workspacesApi.invitations, enabled: canSeeMembers })
  const blueprints = useBlueprintsEnabled()
  const name = snapshot?.activeWorkspace.name ?? 'Your Family'
  const open = (invitations.data ?? []).filter(i => i.status === 'PENDING')
  // Only a Family has this page; any other account goes to its own home.
  if (snapshot && !isFamily(snapshot)) return <Navigate to={accountHome(snapshot)} replace />

  return (
    <div className="page">
      <div className="mb-6 flex flex-wrap items-start gap-3">
        <span className="grid h-10 w-10 shrink-0 place-items-center rounded-panel bg-[rgb(var(--agent-health)/0.12)] text-[rgb(var(--agent-health))]"><Home className="h-5 w-5" /></span>
        <div className="min-w-0 flex-1">
          <h1 className="text-xl font-semibold tracking-tight text-gray-900 dark:text-gray-100">{name}</h1>
          <p className="max-w-2xl text-sm text-gray-500 dark:text-gray-400">
            A Family links your accounts so you can share health records and pass household jobs between you.
            Everyone keeps their own private account, chats and memory.
          </p>
        </div>
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <section className={card} aria-labelledby="family-members">
          <div className="mb-3 flex items-center gap-2">
            <Users className="h-4 w-4 text-gray-400" />
            <h2 id="family-members" className="font-semibold text-gray-900 dark:text-gray-100">Members</h2>
            {canSeeMembers && <Link to="/members" className="ml-auto inline-flex items-center gap-1 text-sm font-medium text-brand-600 hover:underline dark:text-brand-300">Manage <ArrowRight className="h-3.5 w-3.5" /></Link>}
          </div>
          {!canSeeMembers && <p className="text-sm text-gray-500 dark:text-gray-400">Ask the Family's Owner to see who is in it.</p>}
          {canSeeMembers && members.isLoading && <Spinner />}
          {canSeeMembers && members.isError && <LoadError what="the members" onRetry={() => void members.refetch()} />}
          {members.data && (
            <ul className="divide-y divide-gray-100 dark:divide-gray-800">
              {members.data.map(m => (
                <li key={m.id} className="flex items-center gap-3 py-2 text-sm">
                  <span className="min-w-0 flex-1 truncate text-gray-800 dark:text-gray-200">{m.email}{m.you && <span className="text-gray-400"> · you</span>}</span>
                  <Badge>{m.role === 'OWNER' ? 'Owner' : m.role === 'ADMIN' ? 'Admin' : 'Member'}</Badge>
                </li>
              ))}
              {open.map(i => (
                <li key={i.id} className="flex items-center gap-3 py-2 text-sm">
                  <span className="min-w-0 flex-1 truncate text-gray-500 dark:text-gray-400">{i.email}</span>
                  <Badge variant="warning">Invited</Badge>
                </li>
              ))}
            </ul>
          )}
        </section>

        <div className="flex flex-col gap-4">
          <section className={card} aria-labelledby="family-health">
            <div className="mb-2 flex items-center gap-2">
              <HeartPulse className="h-4 w-4 text-[rgb(var(--agent-health))]" />
              <h2 id="family-health" className="font-semibold text-gray-900 dark:text-gray-100">Health sharing</h2>
            </div>
            <p className="text-sm text-gray-600 dark:text-gray-300">
              Each person decides who in the Family sees their health record, and what. They do it from Health › Sharing
              in their own Individual account. Switch to yours from the account menu at the top left.
            </p>
          </section>

          <section className={card} aria-labelledby="family-jobs">
            <div className="mb-2 flex items-center gap-2">
              <RouteIcon className="h-4 w-4 text-gray-400" />
              <h2 id="family-jobs" className="font-semibold text-gray-900 dark:text-gray-100">Household jobs</h2>
              {blueprints.serverOn && <Badge variant={blueprints.on ? 'success' : 'default'}>{blueprints.on ? 'On' : 'Off'}</Badge>}
            </div>
            {blueprints.on ? (
              <p className="text-sm text-gray-600 dark:text-gray-300">
                Bills, trips, chores and doctor visits passed between you. <Link to="/work" className="font-medium text-brand-600 hover:underline dark:text-brand-300">Open household jobs</Link>
              </p>
            ) : blueprints.serverOn ? (
              <p className="text-sm text-gray-600 dark:text-gray-300">
                Pass bills, trips, chores and doctor visits between family members, with reminders and who does what. It starts from a household template you can change, and nobody is told anything until you choose.{' '}
                {canManage
                  ? <Link to="/settings/blueprints" className="font-medium text-brand-600 hover:underline dark:text-brand-300">Turn on household jobs</Link>
                  : 'Ask the Owner to turn it on.'}
              </p>
            ) : (
              <p className="text-sm text-gray-500 dark:text-gray-400">Household jobs aren't available on this Jizza server.</p>
            )}
          </section>

          <section className={`${card} flex items-start gap-3`}>
            <MessageSquare className="mt-0.5 h-4 w-4 shrink-0 text-gray-400" />
            <p className="text-sm text-gray-600 dark:text-gray-300">
              <b className="font-semibold text-gray-900 dark:text-gray-100">Looking for chat?</b> Chats with Jizza stay private in each person's own account. Switch to yours from the account menu.
            </p>
          </section>
        </div>
      </div>
    </div>
  )
}
