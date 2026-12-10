import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Plug } from 'lucide-react'
import { ApiError } from '@/lib/api'
import { lendSummary, orgLendsApi, type LendKind, type LendSource } from '@/api/orgLends'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { Switch } from '@/components/ui/Switch'
import { confirmAction } from '@/components/ui/confirm'

export const LENDS_KEY = ['organization', 'lends'] as const

const KIND_WORDS: Record<LendKind, string> = { mcp: 'MCP connector', api: 'API connector' }

/**
 * Apps for job titles (Organization mode, phase 3). The organization's own connections, lent to a
 * job title or to everyone, so each member's own agents can use them for the organization's Jobs.
 * Everyone sees what is lent; the Owner and Admins lend and take back.
 */
export function LentApps() {
  const { data: snapshot } = useAuthorization()
  const orgName = snapshot?.activeWorkspace.name ?? 'this organization'
  const qc = useQueryClient()
  const overview = useQuery({ queryKey: LENDS_KEY, queryFn: orgLendsApi.overview, retry: false })
  const [notice, setNotice] = useState('')

  const takeBack = useMutation({
    mutationFn: (id: string) => orgLendsApi.takeBack(id),
    onSuccess: () => { setNotice('Taken back. Members’ agents can no longer use it.'); void qc.invalidateQueries({ queryKey: LENDS_KEY }) },
  })

  if (overview.isError) {
    const off = overview.error instanceof ApiError && overview.error.status === 404
    return (
      <div className="page">
        {off ? <EmptyState icon={Plug} title="Organization mode is off" description="Lending the organization's apps to job titles comes with Organization mode. Ask whoever runs Jizza to switch it on." />
          : <LoadError what="the apps lent to job titles" onRetry={() => void overview.refetch()} />}
      </div>
    )
  }
  if (overview.isPending) {
    return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading apps for job titles</span></div>
  }
  const data = overview.data

  return (
    <div className="page">
      <PageHeader icon={Plug} title="Apps for job titles"
        description={`${orgName}'s own connections, lent to a job title. Each member's own agents can then use them, but only for ${orgName}'s Jobs, and every use is written on the Job.`} />
      {notice && <p role="status" className="mb-4 rounded-lg bg-green-50 px-3 py-2 text-sm text-green-700 dark:bg-green-950/40 dark:text-green-300">{notice}</p>}

      <div className="space-y-4">
        <Card padding="lg">
          <h2 className="mb-3 text-base font-semibold">Lent now</h2>
          {data.lends.length === 0 ? (
            <p className="text-sm text-gray-600 dark:text-gray-400">Nothing is lent yet. Members' agents use only their own connections.</p>
          ) : (
            <ul className="divide-y divide-gray-200 dark:divide-gray-800">
              {data.lends.map(l => (
                <li key={l.id} className="flex flex-wrap items-start justify-between gap-3 py-3">
                  <div className="min-w-0">
                    <p className="font-medium">{l.sourceName} <span className="text-sm font-normal text-gray-500">({KIND_WORDS[l.kind]})</span> to {l.positionName}</p>
                    <p className="text-sm text-gray-600 dark:text-gray-400">{lendSummary(l)}</p>
                    {l.lentByName && <p className="text-xs text-gray-500">Lent by {l.lentByName}</p>}
                  </div>
                  {data.canLend && (
                    <Button size="sm" variant="secondary" loading={takeBack.isPending && takeBack.variables === l.id}
                      onClick={async () => {
                        if (await confirmAction(`Take ${l.sourceName} back from ${l.positionName}? Their agents stop using it at once.`, { confirmLabel: 'Take back' })) takeBack.mutate(l.id)
                      }}>
                      Take back
                    </Button>
                  )}
                </li>
              ))}
            </ul>
          )}
        </Card>

        {data.canLend ? <LendForm sources={data.sources} positions={data.positions} onLent={name => setNotice(`${name} is lent.`)} />
          : <p className="text-sm text-gray-600 dark:text-gray-400">Only the Owner or an Admin of {orgName} can lend its apps.</p>}
      </div>
    </div>
  )
}

function LendForm({ sources, positions, onLent }: {
  sources: LendSource[]
  positions: { id: string; name: string }[]
  onLent: (name: string) => void
}) {
  const qc = useQueryClient()
  const [sourceKey, setSourceKey] = useState('')
  const [positionId, setPositionId] = useState('')
  const [tools, setTools] = useState<string[]>([])
  const [askFirst, setAskFirst] = useState(true)
  const source = sources.find(s => `${s.kind}:${s.id}` === sourceKey) ?? null

  const lend = useMutation({
    mutationFn: () => orgLendsApi.lend({ kind: source!.kind, sourceId: source!.id, positionId: positionId || null, tools, askFirst }),
    onSuccess: () => {
      onLent(source!.name)
      setSourceKey(''); setTools([]); setPositionId(''); setAskFirst(true)
      void qc.invalidateQueries({ queryKey: LENDS_KEY })
    },
  })

  if (sources.length === 0) {
    return (
      <Card padding="lg">
        <h2 className="mb-2 text-base font-semibold">Lend an app</h2>
        <p className="text-sm text-gray-600 dark:text-gray-400">This organization has no connections of its own yet. Add an MCP server or an API connector in Settings &gt; Connectors while you are in the organization, then lend it here.</p>
      </Card>
    )
  }

  return (
    <Card padding="lg">
      <h2 className="mb-3 text-base font-semibold">Lend an app</h2>
      <div className="grid gap-3 sm:grid-cols-2">
        <label className="text-sm">
          <span className="mb-1 block font-medium">App</span>
          <select className="w-full rounded-lg border border-gray-300 bg-white px-2 py-2 text-sm font-normal dark:border-gray-700 dark:bg-gray-900 dark:text-gray-100" value={sourceKey} onChange={e => { setSourceKey(e.target.value); setTools([]) }}>
            <option value="">Choose a connection</option>
            {sources.map(s => (
              <option key={`${s.kind}:${s.id}`} value={`${s.kind}:${s.id}`}>{s.name} ({KIND_WORDS[s.kind]}){s.ready ? '' : ', not connected'}</option>
            ))}
          </select>
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium">To</span>
          <select className="w-full rounded-lg border border-gray-300 bg-white px-2 py-2 text-sm font-normal dark:border-gray-700 dark:bg-gray-900 dark:text-gray-100" value={positionId} onChange={e => setPositionId(e.target.value)}>
            <option value="">Everyone in the organization</option>
            {positions.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
          </select>
        </label>
      </div>

      {source && (
        <fieldset className="mt-4">
          <legend className="mb-1 text-sm font-medium">Which tools</legend>
          <p className="mb-2 text-xs text-gray-500">Leave all unticked to lend every switched-on tool.</p>
          <div className="grid gap-1 sm:grid-cols-2">
            {source.tools.map(t => (
              <label key={t.name} className="flex items-center gap-2 text-sm">
                <input type="checkbox" checked={tools.includes(t.name)}
                  onChange={e => setTools(e.target.checked ? [...tools, t.name] : tools.filter(x => x !== t.name))} />
                {t.label}{t.sideEffecting && <span className="text-xs text-amber-700 dark:text-amber-400">changes things</span>}
              </label>
            ))}
          </div>
        </fieldset>
      )}

      <div className="mt-4 flex items-center justify-between gap-3">
        <div>
          <p className="text-sm font-medium">Ask the person first</p>
          <p className="text-xs text-gray-500">Each call that changes something waits for the member's yes.</p>
        </div>
        <Switch checked={askFirst} onChange={setAskFirst} label="Ask the person first" />
      </div>

      {lend.isError && <p role="alert" className="mt-3 text-sm text-red-600">{lend.error instanceof ApiError ? lend.error.message : 'Could not lend it.'}</p>}
      <div className="mt-4 flex justify-end">
        <Button disabled={!source} loading={lend.isPending} onClick={() => lend.mutate()}>Lend</Button>
      </div>
    </Card>
  )
}
