import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { ArrowRight, Route as RouteIcon } from 'lucide-react'
import {
  appReachApi, lentApi, METHOD_LABEL, rpaKind, type ReachApp, type ReachInventory, type ReachMethod, type ReachWay,
} from '@/api/appReach'
import { PageHeader } from '@/components/ui/PageHeader'
import { Card } from '@/components/ui/Card'
import { Badge } from '@/components/ui/Badge'
import { Spinner } from '@/components/ui/Spinner'
import { EmptyState } from '@/components/ui/EmptyState'

export const APP_REACH_KEY = ['app-reach'] as const

const LADDER: ReachMethod[] = ['MCP', 'API', 'RPA']

function errorText(err: unknown) {
  return err instanceof Error ? err.message : 'That did not work'
}

/**
 * The reach ladder: for every app the person's agents can reach, the ways in and the order Jizza
 * tries them (MCP connector, then API connector, then an RPA agent replaying a recording). A pin
 * puts one way first or makes it the only way.
 */
export function AppReachPage() {
  const { data, isLoading, error } = useQuery({ queryKey: APP_REACH_KEY, queryFn: appReachApi.list })
  return (
    <div className="page">
      <PageHeader icon={RouteIcon} title="Ways into apps"
        description="Jizza tries an MCP connector first, then an API connector, then an RPA agent that replays your recording. Pin a way to try it first, or to use only it." />
      <div className="grid max-w-3xl grid-cols-[minmax(0,1fr)] gap-4">
        {isLoading && <Card padding="lg"><Spinner /></Card>}
        {error && <Card padding="lg"><p className="text-sm text-red-600">{errorText(error)}</p></Card>}
        {data && <Inventory data={data} />}
        <LentToMeCard />
      </div>
    </div>
  )
}

function Inventory({ data }: { data: ReachInventory }) {
  return (
    <>
      <RpaAgents data={data} />
      {data.apps.length === 0
        ? (
          <Card padding="lg">
            <EmptyState icon={RouteIcon} title="No apps yet"
              description="Add an MCP server or an API connector in Apps, or record the steps with an RPA agent, and the app shows here." />
            <div className="mt-3 flex justify-center gap-4 text-sm">
              <Link className="text-brand-600 hover:underline" to="/connectors">Add an app</Link>
              <Link className="text-brand-600 hover:underline" to="/recordings">Record steps</Link>
            </div>
          </Card>
        )
        : data.apps.map((app) => <AppCard key={app.key} app={app} />)}
    </>
  )
}

/** Apps an organization lends the person for its Jobs; shown only when there are some. */
function LentToMeCard() {
  const { data } = useQuery({ queryKey: [...APP_REACH_KEY, 'lent'], queryFn: lentApi.mine, retry: false })
  if (!data || data.length === 0) return null
  return (
    <Card padding="lg">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Lent by your organization</h2>
      <p className="mt-1 text-sm text-gray-500">Your agents may use these only for that organization's Jobs, and each use is written on the Job.</p>
      <ul className="mt-2 space-y-2">
        {data.map((l) => (
          <li key={`${l.orgId}:${l.sourceName}`} className="text-sm">
            <span className="font-medium">{l.sourceName}</span> ({l.method}) from {l.orgName}: {l.tools.join(', ')}
            {l.askFirst && <span className="ml-1 text-xs text-gray-500">You approve each change first.</span>}
          </li>
        ))}
      </ul>
    </Card>
  )
}

function RpaAgents({ data }: { data: ReachInventory }) {
  const hasMac = data.rpaAgents.some((a) => a.platform === 'macos')
  return (
    <Card padding="lg">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">RPA agents</h2>
      <p className="mt-1 text-sm text-gray-500">They work an app's own screens when it has no connector.</p>
      {data.rpaAgents.length === 0
        ? <p className="mt-2 text-sm text-gray-600 dark:text-gray-400">None paired yet. Pair the browser extension or a desktop agent in <Link className="text-brand-600 hover:underline" to="/settings/devices">Devices</Link>.</p>
        : (
          <ul className="mt-2 flex flex-wrap gap-2">
            {data.rpaAgents.map((a) => (
              <li key={a.id}>
                <Badge variant={a.online ? 'success' : 'default'}>{rpaKind(a.platform)}: {a.name}{a.online ? '' : ' (offline)'}</Badge>
              </li>
            ))}
          </ul>
        )}
      {!hasMac && <p className="mt-2 text-xs text-gray-500">For Mac apps, pair the Mac agent in <Link className="text-brand-600 hover:underline" to="/settings/devices">Devices</Link> (Create agent › macOS).</p>}
    </Card>
  )
}

/** One rung of an app's ladder: the ways of one kind, or "none". */
function Rung({ method, ways, place }: { method: ReachMethod; ways: ReachWay[]; place: number }) {
  const ready = ways.filter((w) => w.ready)
  const unit = method === 'MCP' ? 'tools' : method === 'API' ? 'actions' : 'recordings'
  const count = method === 'RPA' ? ready.length : ready.reduce((n, w) => n + w.count, 0)
  let state: string
  let variant: 'success' | 'warning' | 'default' = 'default'
  if (ways.length === 0) state = 'None'
  else if (ready.length === 0) { state = 'Not ready'; variant = 'warning' }
  else { state = `${count} ${unit}`; variant = 'success' }
  return (
    <div className={`min-w-0 flex-1 rounded-lg border px-3 py-2 ${place === 0 ? 'border-brand-500 ring-1 ring-brand-500' : 'border-gray-200 dark:border-gray-700'}`}>
      <div className="flex items-center justify-between gap-2">
        <span className="text-sm font-medium text-gray-800 dark:text-gray-200">{METHOD_LABEL[method]}</span>
        {place >= 0 && <span className="text-xs text-gray-500">{place === 0 ? 'Tried first' : `Then ${place + 1}`}</span>}
      </div>
      <div className="mt-1"><Badge variant={variant}>{state}</Badge></div>
      {ways.length > 0 && (
        <p className="mt-1 truncate text-xs text-gray-500" title={ways.map((w) => w.name).join(', ')}>
          {ways.map((w) => w.name).join(', ')}
        </p>
      )}
    </div>
  )
}

function AppCard({ app }: { app: ReachApp }) {
  const qc = useQueryClient()
  const pin = useMutation({
    mutationFn: async (choice: string): Promise<unknown> => {
      if (choice === 'ladder') return appReachApi.clear(app.key)
      const [method, mode] = choice.split(':') as [ReachMethod, string]
      return appReachApi.pin(app.key, method, mode === 'only')
    },
    onSuccess: () => qc.invalidateQueries({ queryKey: APP_REACH_KEY }),
  })
  const methods = LADDER.filter((m) => app.ways.some((w) => w.method === m))
  const current = app.pin ? `${app.pin.method}:${app.pin.only ? 'only' : 'first'}` : 'ladder'
  return (
    <Card padding="lg">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="font-semibold text-gray-900 dark:text-gray-100">{app.name}</h2>
        <span className="text-xs text-gray-500">{app.key}</span>
      </div>
      <div className="mt-3 flex flex-col gap-2 sm:flex-row sm:items-stretch">
        {LADDER.map((m, i) => (
          <div key={m} className="flex min-w-0 flex-1 items-center gap-2">
            <Rung method={m} ways={app.ways.filter((w) => w.method === m)} place={app.order.indexOf(m)} />
            {i < LADDER.length - 1 && <ArrowRight className="hidden h-4 w-4 shrink-0 text-gray-400 sm:block" aria-hidden />}
          </div>
        ))}
      </div>
      <p className="mt-3 text-sm text-gray-600 dark:text-gray-400">
        {app.chosen
          ? <>Jizza uses the <strong>{METHOD_LABEL[app.chosen]}</strong> first{app.pin?.only ? ', and only that way.' : ', and a later way only for a job the first cannot do.'}</>
          : 'No way into this app is ready. Reconnect it in Apps or save a recording.'}
      </p>
      {methods.length > 0 && (
        <label className="mt-3 flex flex-wrap items-center gap-2 text-sm">
          <span className="text-gray-700 dark:text-gray-300">Order</span>
          <select
            className="rounded-md border border-gray-300 bg-white px-2 py-1 text-sm dark:border-gray-600 dark:bg-gray-800"
            value={current}
            disabled={pin.isPending}
            onChange={(e) => pin.mutate(e.target.value)}
            aria-label={`How Jizza reaches ${app.name}`}
          >
            <option value="ladder">Standard: MCP, then API, then RPA</option>
            {methods.map((m) => <option key={`${m}:first`} value={`${m}:first`}>Try the {METHOD_LABEL[m]} first</option>)}
            {methods.map((m) => <option key={`${m}:only`} value={`${m}:only`}>Use only the {METHOD_LABEL[m]}</option>)}
          </select>
          {pin.isPending && <Spinner />}
          {pin.error && <span className="text-red-600">{errorText(pin.error)}</span>}
        </label>
      )}
    </Card>
  )
}
