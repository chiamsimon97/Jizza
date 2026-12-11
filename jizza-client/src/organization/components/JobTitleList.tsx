import { ChevronRight, Pencil, Plus, Trash2, UsersRound } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import {
  ORG_PERMISSIONS, PERMISSION_GROUPS, SCOPE_SHORT, accessSummary, scopeLabel, type LevelRow, type MatrixRow,
} from '@/organization/model/access'

const LABEL = new Map(ORG_PERMISSIONS.map(p => [p.name, p.label]))
/** Job titles as compact cards, side by side, so a whole organization fits on a screen or two. */
const GRID = 'grid gap-2 md:grid-cols-2 2xl:grid-cols-3'

/**
 * Job titles grouped by level, each saying in words what it lets a person do and how far that reaches.
 * This replaces the wide permission grid as the first view; the grid is still there as "Compare all".
 */
export function JobTitleList({ rows, levels, onEdit, onRemove, onAddTitle, onRenameLevel, onRemoveLevel, onAddLevel }: {
  rows: MatrixRow[]
  levels: LevelRow[]
  onEdit?: (row: MatrixRow) => void
  onRemove?: (row: MatrixRow) => void
  onAddTitle?: () => void
  onRenameLevel?: (row: LevelRow) => void
  onRemoveLevel?: (row: LevelRow) => void
  onAddLevel?: () => void
}) {
  const sorted = [...levels].sort((a, b) => a.level.rank - b.level.rank)
  const orphans = rows.filter(r => !r.level)
  return (
    <div className="space-y-5">
      {sorted.map(l => {
        const titles = rows.filter(r => r.level?.id === l.level.id)
        return (
          <section key={l.level.id} aria-label={`Level ${l.level.rank}: ${l.level.name}`} className="space-y-2">
            <header className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
              <h3 className="font-semibold text-gray-900 dark:text-gray-100">
                <span className="mr-1.5 font-mono text-xs font-medium text-gray-500 dark:text-gray-400">L{l.level.rank}</span>{l.level.name}
              </h3>
              <span className="text-xs text-gray-500 dark:text-gray-400">
                Starts at: {scopeLabel(l.level.startingScope)} · {l.positions === 0 ? 'No job titles' : `${l.positions} ${l.positions === 1 ? 'job title' : 'job titles'}`}
              </span>
              {(onRenameLevel || onRemoveLevel) && (
                <span className="ml-auto flex gap-1">
                  {onRenameLevel && <Button size="sm" variant="ghost" aria-label={`Rename ${l.level.name}`} onClick={() => onRenameLevel(l)}>Rename</Button>}
                  {onRemoveLevel && <Button size="sm" variant="ghost" aria-label={`Remove ${l.level.name}`} onClick={() => onRemoveLevel(l)}><Trash2 className="h-3.5 w-3.5" aria-hidden="true" /></Button>}
                </span>
              )}
            </header>
            {titles.length === 0
              ? <p className="rounded-panel border border-dashed border-gray-300 px-4 py-3 text-sm text-gray-500 dark:border-gray-700 dark:text-gray-400">No job titles on this level yet.</p>
              : <ul className={GRID}>
                  {titles.map(row => <TitleRow key={row.position.id} row={row} onEdit={onEdit} onRemove={onRemove} />)}
                </ul>}
          </section>
        )
      })}
      {orphans.length > 0 && (
        <section aria-label="Job titles with no level" className="space-y-2">
          <h3 className="font-semibold text-gray-900 dark:text-gray-100">No level</h3>
          <ul className={GRID}>
            {orphans.map(row => <TitleRow key={row.position.id} row={row} onEdit={onEdit} onRemove={onRemove} />)}
          </ul>
        </section>
      )}
      {(onAddTitle || onAddLevel) && (
        <div className="flex flex-wrap gap-2">
          {onAddLevel && <Button size="sm" variant="secondary" onClick={onAddLevel}><Plus className="h-4 w-4" />Add a level</Button>}
        </div>
      )}
    </div>
  )
}

function TitleRow({ row, onEdit, onRemove }: { row: MatrixRow; onEdit?: (row: MatrixRow) => void; onRemove?: (row: MatrixRow) => void }) {
  const granted = new Set(Object.keys(row.cells))
  return (
    <li className="flex flex-col gap-2 rounded-panel border border-gray-200 bg-white px-4 py-3 shadow-card dark:border-gray-800 dark:bg-gray-900">
      <div className="flex items-start gap-2">
        <div className="min-w-0 flex-1">
          <p className="font-semibold text-gray-900 dark:text-gray-100">{row.position.name}</p>
          <p className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-gray-500 dark:text-gray-400">
            <UsersRound className="h-3.5 w-3.5" aria-hidden="true" />
            {row.seats === 0 ? 'Nobody in it yet' : `${row.seats} ${row.seats === 1 ? 'role' : 'roles'}`}
            <span aria-hidden="true">·</span>
            Reaches: {scopeLabel(row.position.scope)}
          </p>
        </div>
        {onEdit && (
          <div className="flex shrink-0 gap-1">
            <Button size="sm" variant="secondary" aria-label={`Edit ${row.position.name}`} onClick={() => onEdit(row)}>
              <Pencil className="h-3.5 w-3.5" aria-hidden="true" />Edit
            </Button>
            {onRemove && (
              <Button size="sm" variant="ghost" aria-label={`Remove ${row.position.name}`} onClick={() => onRemove(row)}>
                <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
              </Button>
            )}
          </div>
        )}
      </div>
      <p className="text-sm text-gray-700 dark:text-gray-300">{accessSummary(granted)}</p>
      {granted.size > 0 && (
        <details className="group text-sm">
          <summary className="inline-flex cursor-pointer list-none items-center gap-1 text-xs font-semibold text-brand-700 hover:underline dark:text-brand-300">
            <ChevronRight className="h-3.5 w-3.5 transition-transform group-open:rotate-90" aria-hidden="true" />
            Everything it allows ({granted.size})
          </summary>
          <dl className="mt-2 space-y-1">
            {PERMISSION_GROUPS.map(g => {
              const mine = g.names.filter(n => granted.has(n))
              if (mine.length === 0) return null
              return (
                <div key={g.title} className="flex flex-wrap items-baseline gap-x-2 gap-y-1">
                  <dt className="w-24 shrink-0 text-xs font-medium text-gray-500 dark:text-gray-400">{g.title}</dt>
                  <dd className="flex min-w-0 flex-1 flex-wrap gap-1">
                    {mine.map(n => {
                      const cell = row.cells[n]
                      return (
                        <span key={n} className="inline-flex items-center gap-1 rounded-full bg-gray-100 px-2 py-0.5 text-xs text-gray-700 dark:bg-gray-800 dark:text-gray-300"
                          title={cell.limited ? 'Takes effect only for an Owner or Admin' : undefined}>
                          {LABEL.get(n)}
                          {cell.own && <span className="text-gray-500 dark:text-gray-400">· {SCOPE_SHORT[cell.scope]}</span>}
                          {cell.limited && <span className="text-gray-500 dark:text-gray-400">· Owner or Admin only</span>}
                        </span>
                      )
                    })}
                  </dd>
                </div>
              )
            })}
          </dl>
        </details>
      )}
    </li>
  )
}
