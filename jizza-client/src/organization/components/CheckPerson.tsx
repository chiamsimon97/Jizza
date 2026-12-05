import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Ban, Check, CircleSlash, Lock, UserSearch } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Card } from '@/components/ui/Card'
import { LoadError } from '@/components/ui/EmptyState'
import { fieldClass, Field } from '@/components/ui/SlideOver'
import { Spinner } from '@/components/ui/Spinner'
import { ROLE_LABELS } from '@/lib/permissions'
import { checkRows, powersFor, scopeLabel, type CheckRow } from '@/organization/model/access'
import { orgKeys } from '@/organization/queryKeys'
import type { OrgAccessView, OrgMember } from '@/organization/types'
import { askAnAdmin } from './StatePanels'

function Result({ row, unit }: { row: CheckRow; unit: string | null }) {
  if (row.state === 'granted') {
    return (
      <span className="inline-flex items-center gap-1 rounded-full bg-green-100 px-2 py-0.5 text-xs font-medium text-green-700 dark:bg-green-900/30 dark:text-green-400">
        <Check className="h-3.5 w-3.5" aria-hidden="true" />Granted{row.scope ? `, ${scopeLabel(row.scope).toLowerCase()}` : ''}{unit ? ` (${unit})` : ''}
      </span>
    )
  }
  if (row.state === 'blocked') {
    return (
      <span className="inline-flex items-center gap-1 rounded-full bg-red-100 px-2 py-0.5 text-xs font-medium text-red-700 dark:bg-red-900/30 dark:text-red-400">
        <Ban className="h-3.5 w-3.5" aria-hidden="true" />Blocked
      </span>
    )
  }
  return (
    <span className="inline-flex items-center gap-1 rounded-full bg-gray-100 px-2 py-0.5 text-xs font-medium text-gray-600 dark:bg-gray-800 dark:text-gray-400">
      <CircleSlash className="h-3.5 w-3.5" aria-hidden="true" />Not given
    </span>
  )
}

/** One person's access: every grant with the position behind it, what the account role blocks, and what the role gives itself. */
export function AccessResult({ access }: { access: OrgAccessView }) {
  const rows = checkRows(access.grants, access.blocked)
  const unitOf = (r: CheckRow) =>
    r.state === 'granted' ? access.grants.find(g => g.permission === r.permission && g.scope === r.scope && g.unitName)?.unitName ?? null : null
  const seated = access.seats.length > 0
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2 text-xs">
        {seated
          ? access.seats.map(s => (
            <span key={s.id} className="rounded-full bg-brand-100 px-2 py-0.5 font-medium text-brand-700 dark:bg-brand-500/20 dark:text-brand-300">
              {s.title}{s.unitName ? `, ${s.unitName}` : ''}
            </span>
          ))
          : <span className="rounded-full bg-gray-100 px-2 py-0.5 font-medium text-gray-700 dark:bg-gray-800 dark:text-gray-300">No seat yet</span>}
        <span className="rounded-full border border-gray-200 px-2 py-0.5 text-gray-700 dark:border-gray-700 dark:text-gray-300">
          Account role: {ROLE_LABELS[access.role]}
        </span>
      </div>
      {!seated && access.role !== 'OWNER' && (
        <p role="note" className="rounded-lg bg-gray-100 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800 dark:text-gray-300">
          {access.role === 'ADMIN'
            ? 'An Admin with no seat sees the structure and no job. Everything about jobs comes from a job title.'
            : 'With no seat, no job title gives this person anything yet.'}
        </p>
      )}
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_16rem]">
        <div className="overflow-x-auto rounded-lg border border-gray-200 dark:border-gray-800">
          <table className="w-full min-w-[34rem] border-collapse text-left text-sm">
            <caption className="sr-only">Access of {access.displayName ?? access.email}</caption>
            <thead>
              <tr className="bg-gray-50 text-xs text-gray-600 dark:bg-gray-800/50 dark:text-gray-300">
                <th scope="col" className="px-3 py-2 font-semibold">Permission</th>
                <th scope="col" className="px-3 py-2 font-semibold">Result</th>
                <th scope="col" className="px-3 py-2 font-semibold">Given by</th>
                <th scope="col" className="px-3 py-2 font-semibold">Reason</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r, i) => (
                <tr key={`${r.permission}-${i}`} className={`border-t border-gray-100 dark:border-gray-800/70 ${r.state === 'blocked' ? 'opacity-75' : ''}`}>
                  <td className="px-3 py-2">
                    <span className="block text-gray-900 dark:text-gray-100">{r.label}</span>
                    <span className="block font-mono text-[11px] text-gray-500 dark:text-gray-400">{r.permission}</span>
                  </td>
                  <td className="px-3 py-2"><Result row={r} unit={unitOf(r)} /></td>
                  <td className="px-3 py-2 text-gray-700 dark:text-gray-300">{r.givenBy}</td>
                  <td className="px-3 py-2 text-xs text-gray-600 dark:text-gray-400">{r.reason}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <section aria-label="From account role" className="rounded-lg border border-gray-200 p-3 dark:border-gray-800">
          <h3 className="flex items-center gap-1.5 text-xs font-semibold text-gray-700 dark:text-gray-300">
            <Lock className="h-3.5 w-3.5" aria-hidden="true" />From account role
            <span className="ml-auto font-normal text-gray-500 dark:text-gray-400">Read-only</span>
          </h3>
          <ul className="mt-2 list-disc space-y-1 pl-4 text-sm text-gray-700 dark:text-gray-300">
            {powersFor(access.role).map(p => <li key={p}>{p}</li>)}
          </ul>
          <p className="mt-2 text-xs text-gray-500 dark:text-gray-400">These come from the {ROLE_LABELS[access.role]} role. A position cannot give or widen them.</p>
        </section>
      </div>
    </div>
  )
}

/** "Check a person" (spec 7.3): pick a member and see what they can do, and why. Needs the positions permission. */
export function CheckPerson({ members, canCheck, orgName }: { members: OrgMember[]; canCheck: boolean; orgName: string }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const [userId, setUserId] = useState('')
  const result = useQuery({
    queryKey: orgKeys.person(ws, userId),
    queryFn: () => organizationApi.accessOf(userId),
    enabled: canCheck && userId !== '',
    retry: false,
  })

  return (
    <Card padding="lg">
      <h2 className="flex items-center gap-2 font-semibold text-gray-900 dark:text-gray-100">
        <UserSearch className="h-4 w-4" aria-hidden="true" />Check a person
      </h2>
      <p className="mt-0.5 text-sm text-gray-500 dark:text-gray-400">
        What this person can actually do, which job title gives each permission, and anything their account role blocks.
      </p>
      {!canCheck ? (
        <p role="note" className="mt-3 flex items-start gap-2 rounded-lg bg-gray-100 px-3 py-2 text-sm text-gray-700 dark:bg-gray-800 dark:text-gray-300">
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>Checking needs the Job titles and access permission. {askAnAdmin(orgName)}</span>
        </p>
      ) : (
        <div className="mt-3 space-y-4">
          <div className="max-w-sm">
            <Field label="Person">
              <select className={fieldClass} value={userId} onChange={e => setUserId(e.target.value)}>
                <option value="">Choose a person</option>
                {members.map(m => <option key={m.userId} value={m.userId}>{m.displayName ? `${m.displayName} (${m.email})` : m.email}</option>)}
              </select>
            </Field>
          </div>
          {userId && result.isPending && <div className="flex justify-center py-6" role="status"><Spinner /><span className="sr-only">Checking access</span></div>}
          {userId && result.isError && <LoadError what="this person's access" onRetry={() => void result.refetch()} />}
          {userId && result.data && <AccessResult access={result.data} />}
        </div>
      )}
    </Card>
  )
}
