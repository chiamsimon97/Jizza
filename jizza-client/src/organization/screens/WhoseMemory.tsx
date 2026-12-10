import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Brain } from 'lucide-react'
import { orgMemoryApi, type AccountMemory } from '@/api/orgMemory'
import { useAuthorization } from '@/auth/useAuthorization'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { Dialog } from '@/components/ui/Dialog'
import { LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { isOrganization } from '@/lib/account'
import { memoryKeys } from '@/organization/queryKeys'
import { errorText } from '@/organization/useOrgActions'

const LIVES_WHERE: string[][] = [
  ['A person’s memory, agents, chats, workflows, forms and guardrails', 'Their Individual account', 'The person', 'That person only. Not other members, not an Admin, not the Owner, not the Super Admin'],
  ['Org tree, roles, job titles and grants', 'The shared account', 'The account', 'Members with See the org chart'],
  ['Blueprints and versions', 'The shared account', 'The account', 'Members by blueprint access and scope'],
  ['Jobs: brief, values, record, events, comments, files', 'The shared account', 'The account', 'Members by view level; confidential jobs to people on them and the Owner'],
  ['Team notes', 'The shared account', 'The account and a team', 'Members with a role in that team or scope over it'],
  ['Change log', 'The shared account', 'The account', 'Owner and Admins'],
]

const PLANS: string[][] = [
  ['Model, tables, access rules, memory rules', 'The same', 'The same'],
  ['An agent working for a member', 'Reads and remembers by the two switches', 'Exactly the same'],
  ['Template pack', 'IT firm and other industry packs', 'Family pack'],
  ['Default calendar', 'Monday to Friday, 09:30 to 18:30', 'Seven days, 07:00 to 22:00'],
  ['Root team and wording', 'Company', 'Household'],
  ['People with no Jizza account', 'Rare (a role waiting for an invitation)', 'Usual (a young child, an elder): a planned holder, steps go to the head, marked “for <name>”'],
  ['Sharing of Kai and Vita items', 'Not offered', 'Offered by Kai and Vita as sharing of items, not of memory'],
]

function Table({ head, rows, label }: { head: string[]; rows: string[][]; label: string }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-left text-sm" aria-label={label}>
        <thead>
          <tr className="border-b border-gray-200 text-xs text-gray-500 dark:border-gray-800 dark:text-gray-400">
            {head.map((h, i) => <th key={i} scope="col" className="py-2 pr-4 font-medium">{h}</th>)}
          </tr>
        </thead>
        <tbody className="text-gray-700 dark:text-gray-300">
          {rows.map((r, i) => (
            <tr key={i} className="border-b border-gray-100 align-top dark:border-gray-800/60">
              {r.map((c, j) => <td key={j} className="py-2 pr-4">{c}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function readers(plan: string) {
  return plan.toLowerCase().startsWith('family')
    ? 'Parents across the family; a Child or Helper only the jobs they are on. The change log: Owner and Admins.'
    : 'Members by their job title and scope. Confidential jobs: people on the job and the Owner. The change log: Owner and Admins.'
}

function AccountCard({ a, onForget }: { a: AccountMemory; onForget: (a: AccountMemory) => void }) {
  return (
    <Card padding="lg" className="space-y-3" aria-label={a.account}>
      <div className="flex items-center gap-2">
        <span className="grid h-8 w-8 place-items-center rounded-lg bg-brand-50 text-sm font-semibold text-brand-600 dark:bg-brand-900/30 dark:text-brand-300" aria-hidden="true">{a.initial}</span>
        <h2 className="min-w-0 flex-1 truncate font-semibold text-gray-900 dark:text-gray-100">{a.account}</h2>
        <Badge variant="info">{a.plan}</Badge>
      </div>
      <div>
        <h3 className="text-xs font-semibold text-gray-700 dark:text-gray-300">What it keeps</h3>
        <p className="text-sm text-gray-600 dark:text-gray-400">People and roles, blueprints, jobs and their history, team notes. No agents, no chat, no memory of its own.</p>
      </div>
      <div>
        <h3 className="text-xs font-semibold text-gray-700 dark:text-gray-300">Who can read it</h3>
        <p className="text-sm text-gray-600 dark:text-gray-400">{readers(a.plan)}</p>
      </div>
      <div className="flex flex-wrap gap-2">
        <Badge variant={a.agentsMayRead ? 'success' : 'default'}>Your agents may read its jobs: {a.agentsMayRead ? 'on' : 'off'}</Badge>
        <Badge variant={a.agentsMayRemember ? 'success' : 'default'}>May remember job details: {a.agentsMayRemember ? 'on' : 'off'}</Badge>
      </div>
      <div className="flex flex-wrap items-center gap-2 text-sm text-gray-700 dark:text-gray-300">
        <span className="font-mono font-semibold">{a.memories}</span>
        <span>{a.memories === 1 ? 'memory came' : 'memories came'} from {a.account}</span>
        <Button size="sm" variant="secondary" disabled={a.memories === 0} onClick={() => onForget(a)}>Forget these</Button>
      </div>
    </Card>
  )
}

/**
 * Whose memory is whose (spec 7.13). One plain view, reached from the Memory page in the Individual account and from
 * Settings in a shared account. It shows only counts and switches, never what a memory says.
 */
export function WhoseMemory() {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const shared = isOrganization(snapshot)
  const orgName = snapshot?.activeWorkspace.name ?? 'this account'
  const mine = useQuery({ queryKey: memoryKeys.all, queryFn: orgMemoryApi.mine, retry: false })
  const [forgetting, setForgetting] = useState<AccountMemory | null>(null)
  const forget = useMutation({
    mutationFn: (workspaceId: string) => orgMemoryApi.forget(workspaceId),
    onSuccess: () => { setForgetting(null); return qc.invalidateQueries({ queryKey: memoryKeys.all }) },
  })

  return (
    <div className="page">
      <PageHeader icon={Brain} title="Whose memory is whose"
        description="Each person’s memory lives in their own Individual account and is never readable by a shared account or its members. A shared account keeps only records that people write." />
      {mine.isPending && <div className="flex justify-center py-12" role="status"><Spinner /></div>}
      {mine.isError && <LoadError what="this view" onRetry={() => void mine.refetch()} />}
      {mine.data && (
        <div className="space-y-4">
          <div className="grid gap-4 md:grid-cols-2">
            <Card padding="lg" className="space-y-3" aria-label="Yours">
              <div className="flex items-center gap-2">
                <span className="grid h-8 w-8 place-items-center rounded-lg bg-gray-100 text-sm font-semibold text-gray-600 dark:bg-gray-800 dark:text-gray-300" aria-hidden="true">M</span>
                <div className="min-w-0 flex-1">
                  <h2 className="font-semibold text-gray-900 dark:text-gray-100">Yours</h2>
                  <p className="text-xs text-gray-500 dark:text-gray-400">Individual account</p>
                </div>
                <Badge>Individual plan</Badge>
              </div>
              <p className="text-sm text-gray-600 dark:text-gray-400">Your agents, chats and memory, and your own workflows and guardrails.</p>
              <p className="rounded-lg bg-green-50 px-3 py-2 text-sm font-semibold text-green-800 dark:bg-green-900/20 dark:text-green-300">Only you can read these. No account you belong to can.</p>
            </Card>
            {mine.data.accounts.map(a => <AccountCard key={a.workspaceId} a={a} onForget={setForgetting} />)}
          </div>
          {mine.data.accounts.length === 0 && (
            <p className="text-sm text-gray-500 dark:text-gray-400">You do not belong to a shared account yet, so nothing of yours is kept anywhere but here.</p>
          )}
          {shared && (
            <Card padding="lg">
              <h2 className="font-semibold text-gray-900 dark:text-gray-100">For Admins of {orgName}</h2>
              <p className="mt-1 text-sm text-gray-600 dark:text-gray-400">
                The switch “Members’ agents may read jobs” lets a member’s agent read exactly what that member can see. The switch “May remember job
                details” lets it keep what it learned, tagged “From {orgName}”, until the membership ends. Neither opens anyone’s personal memory,
                chats or agents, and nothing a person marked restricted, health or financial is available to an agent filling a return.
              </p>
            </Card>
          )}
          <Card padding="lg">
            <h2 className="mb-2 font-semibold text-gray-900 dark:text-gray-100">What lives where</h2>
            <Table label="What lives where" head={['Thing', 'Lives in', 'Keyed to', 'Who can read it']} rows={LIVES_WHERE} />
          </Card>
          <Card padding="lg">
            <h2 className="mb-2 font-semibold text-gray-900 dark:text-gray-100">Organization and Family: the same, and where they differ</h2>
            <Table label="Organization and Family" head={['', 'Organization plan', 'Family plan']} rows={PLANS} />
          </Card>
        </div>
      )}
      {forgetting && (
        <Dialog open title={`Forget what came from ${forgetting.account}?`} onClose={() => { setForgetting(null); forget.reset() }}
          description={`${forgetting.memories} ${forgetting.memories === 1 ? 'memory' : 'memories'} your agents learned from its jobs will be removed from your memory. Nothing in ${forgetting.account} changes.`}>
          {forget.isError && <p role="alert" className="mb-3 text-sm text-red-500">{errorText(forget.error)}</p>}
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => { setForgetting(null); forget.reset() }}>Keep them</Button>
            <Button variant="danger" loading={forget.isPending} onClick={() => forget.mutate(forgetting.workspaceId)}>Forget these</Button>
          </div>
        </Dialog>
      )}
    </div>
  )
}
