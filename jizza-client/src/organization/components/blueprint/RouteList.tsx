import { Lock } from 'lucide-react'
import type { BpGraph } from '@/organization/blueprintTypes'
import { STEP_META, routeRows, stepSummary, type OrgNames } from '@/organization/model/blueprint'

/**
 * The route as a list, read-only, for a narrow window (spec 7.7: at phone width the route, the checks and the
 * versions are read-only). It has the same steps as the board, in the order a job meets them.
 */
export function RouteList({ graph, names }: { graph: BpGraph; names: OrgNames }) {
  const rows = routeRows(graph)
  return (
    <section aria-label="Route as a list" className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Route</h2>
      <p role="note" className="mb-3 flex items-start gap-1.5 text-xs text-gray-500 dark:text-gray-400">
        <Lock className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
        Editing is for a desktop. Here you can read the route, the checks and the versions.
      </p>
      <ol className="space-y-2">
        {rows.map((r, i) => (
          <li key={r.node.id} className="rounded-lg border border-gray-200 p-3 dark:border-gray-700">
            <p className="text-[11px] font-bold uppercase tracking-wider text-gray-500 dark:text-gray-400">
              <span className="font-mono">{i + 1}.</span> {STEP_META[r.node.kind].label}
            </p>
            <p className="text-sm font-semibold text-gray-900 dark:text-gray-100">{r.node.label}</p>
            <p className="text-xs text-gray-600 dark:text-gray-400">{stepSummary(r.node, names)}</p>
            <dl className="mt-1.5 space-y-0.5 text-xs text-gray-600 dark:text-gray-400">
              {r.needs.length > 0 && <Row term="Needs" value={r.needs.join(', ')} mono />}
              {r.returns.length > 0 && <Row term="Returns" value={r.returns.join(', ')} mono />}
              {r.then.length > 0 && <Row term="Then" value={r.then.map(t => (t.via ? `${t.via}: ${t.to}` : t.to)).join('; ')} />}
              {r.sendBack.length > 0 && <Row term="Can send back to" value={r.sendBack.join(', ')} />}
            </dl>
          </li>
        ))}
      </ol>
    </section>
  )
}

function Row({ term, value, mono }: { term: string; value: string; mono?: boolean }) {
  return (
    <div className="flex gap-2">
      <dt className="w-28 shrink-0 font-medium">{term}</dt>
      <dd className={mono ? 'font-mono' : ''}>{value}</dd>
    </div>
  )
}
