import { useMemo, useState } from 'react'
import { ChevronLeft, ChevronRight, Search, UserX } from 'lucide-react'
import { Badge } from '@/components/ui/Badge'
import { Button } from '@/components/ui/Button'
import { fieldClass } from '@/components/ui/SlideOver'
import { directoryRows, paginate, searchRows, type Chart } from '@/organization/model/chart'
import type { OrgMember } from '@/organization/types'
import { PersonLine, SeatAvatar } from './SeatParts'

/** People, seats and load: paged, and searchable by name, email, seat, unit or position. */
export function Directory({ chart, members }: { chart: Chart; members: OrgMember[] }) {
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(1)
  const all = useMemo(() => directoryRows(chart, members), [chart, members])
  const found = useMemo(() => searchRows(all, query), [all, query])
  const view = paginate(found, page)
  return (
    <div className="space-y-3">
      <label className="flex max-w-sm flex-col gap-1">
        <span className="text-sm font-medium text-gray-700 dark:text-gray-300">Search people and seats</span>
        <span className="relative">
          <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-gray-400" aria-hidden="true" />
          <input type="search" className={`${fieldClass} pl-9`} value={query} placeholder="Name, email, seat or team"
            onChange={e => { setQuery(e.target.value); setPage(1) }} />
        </span>
      </label>
      {found.length === 0 ? (
        <p className="rounded-xl border border-dashed border-gray-300 px-4 py-8 text-center text-sm text-gray-500 dark:border-gray-700 dark:text-gray-400">
          {query.trim() ? 'No person or seat matches that search.' : 'No people or seats yet.'}
        </p>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-gray-200 dark:border-gray-800">
          <table className="w-full min-w-[640px] text-left text-sm">
            <thead className="bg-gray-50 text-xs uppercase tracking-wider text-gray-500 dark:bg-gray-900 dark:text-gray-400">
              <tr>
                <th scope="col" className="px-4 py-2.5 font-medium">Person</th>
                <th scope="col" className="px-4 py-2.5 font-medium">Seat</th>
                <th scope="col" className="px-4 py-2.5 font-medium">Team</th>
                <th scope="col" className="px-4 py-2.5 font-medium">Level</th>
                <th scope="col" className="px-4 py-2.5 font-medium">Seats held</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-gray-100 bg-white dark:divide-gray-800 dark:bg-gray-950">
              {view.rows.map(r => (
                <tr key={r.key}>
                  <td className="px-4 py-2.5">
                    <span className="flex items-center gap-3">
                      <SeatAvatar size="sm" label={r.kind === 'seat' || r.kind === 'no-seat' ? r.name : null} vacant={r.kind === 'vacant'} />
                      {r.kind === 'vacant' ? (
                        <span className="min-w-0">
                          <span className="block font-medium text-gray-900 dark:text-gray-100">{r.name}</span>
                          {r.email && <span className="block truncate text-xs text-gray-500 dark:text-gray-400">{r.email}</span>}
                        </span>
                      ) : <PersonLine name={r.name} email={r.email} />}
                    </span>
                  </td>
                  <td className="px-4 py-2.5 text-gray-700 dark:text-gray-300">
                    {r.kind === 'no-seat'
                      ? <Badge variant="warning" className="gap-1"><UserX className="h-3 w-3" aria-hidden="true" />No seat yet</Badge>
                      : r.seatTitle}
                  </td>
                  <td className="px-4 py-2.5 text-gray-700 dark:text-gray-300">{r.unitName}</td>
                  <td className="px-4 py-2.5 font-mono text-xs text-gray-600 dark:text-gray-400">{r.levelLabel}</td>
                  <td className="px-4 py-2.5 font-mono text-xs text-gray-600 dark:text-gray-400">{r.kind === 'vacant' ? '' : r.load}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <div className="flex flex-wrap items-center justify-between gap-2 text-sm text-gray-500 dark:text-gray-400">
        <span aria-live="polite">{view.total === 0 ? 'Nothing to show' : `Showing ${view.from}–${view.to} of ${view.total}`}</span>
        {view.pages > 1 && (
          <nav aria-label="Directory pages" className="flex items-center gap-2">
            <Button size="sm" variant="secondary" disabled={view.page <= 1} onClick={() => setPage(view.page - 1)}>
              <ChevronLeft className="h-4 w-4" />Previous
            </Button>
            <span>Page {view.page} of {view.pages}</span>
            <Button size="sm" variant="secondary" disabled={view.page >= view.pages} onClick={() => setPage(view.page + 1)}>
              Next<ChevronRight className="h-4 w-4" />
            </Button>
          </nav>
        )}
      </div>
    </div>
  )
}
