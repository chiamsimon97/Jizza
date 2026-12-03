import { Pencil, Plus, Trash2 } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { scopeLabel, type LevelRow } from '@/organization/model/access'

/** The ladder (spec 2.4): rank, name and starting scope, with the positions on each level. */
export function LevelsCard({ rows, canManage, onAdd, onEdit, onRemove }: {
  rows: LevelRow[]
  canManage: boolean
  onAdd: () => void
  onEdit: (row: LevelRow) => void
  onRemove: (row: LevelRow) => void
}) {
  return (
    <Card padding="lg">
      <div className="flex flex-wrap items-start gap-3">
        <div className="min-w-0 flex-1">
          <h2 className="font-semibold text-gray-900 dark:text-gray-100">Levels</h2>
          <p className="mt-0.5 text-sm text-gray-500 dark:text-gray-400">
            The ladder, from rank 1 down. A level is for display and sorting, and gives a new position its starting scope.
          </p>
        </div>
        {canManage && <Button size="sm" variant="secondary" onClick={onAdd}><Plus className="h-4 w-4" />Add a level</Button>}
      </div>
      {rows.length === 0 ? (
        <p className="mt-3 text-sm text-gray-500 dark:text-gray-400">No levels yet.{canManage ? ' Add the first one.' : ''}</p>
      ) : (
        <ul className="mt-3 divide-y divide-gray-100 dark:divide-gray-800">
          {rows.map(row => (
            <li key={row.level.id} className="flex flex-wrap items-center gap-x-4 gap-y-1 py-2">
              <span className="w-8 font-mono text-xs text-gray-500 dark:text-gray-400">L{row.level.rank}</span>
              <span className="min-w-0 flex-1">
                <span className="block font-medium text-gray-900 dark:text-gray-100">{row.level.name}</span>
                <span className="block text-xs text-gray-500 dark:text-gray-400">
                  Starts at: {scopeLabel(row.level.startingScope)} · {row.positions === 0 ? 'No job titles' : `${row.positions} ${row.positions === 1 ? 'job title' : 'job titles'}`}
                </span>
              </span>
              {canManage && (
                <span className="flex gap-1">
                  <Button size="sm" variant="ghost" aria-label={`Rename ${row.level.name}`} onClick={() => onEdit(row)}>
                    <Pencil className="h-3.5 w-3.5" aria-hidden="true" />Rename
                  </Button>
                  <Button size="sm" variant="ghost" aria-label={`Remove ${row.level.name}`} onClick={() => onRemove(row)}>
                    <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />Remove
                  </Button>
                </span>
              )}
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}
