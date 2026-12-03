import { useState } from 'react'
import { Badge } from '@/components/ui/Badge'
import { kindLabel, type UnitNode } from '@/organization/model/chart'
import { headLine } from './ChartTree'

function countUnits(node: UnitNode): number {
  return node.children.reduce((n, c) => n + 1 + countUnits(c), 0)
}

function DiagramNode({ node, onOpen }: { node: UnitNode; onOpen: (id: string) => void }) {
  const [open, setOpen] = useState(true)
  const below = countUnits(node)
  const top = node.depth === 0
  const vacantHead = node.head && !node.head.holderLabel
  return (
    <li>
      <div className="flex flex-col items-center">
        <button type="button" onClick={() => onOpen(node.unit.id)} aria-label={`${node.unit.name}, open in the tree`}
          className={`flex flex-col items-center rounded-xl border bg-white px-3 py-3 text-center shadow-sm transition hover:-translate-y-0.5 hover:shadow-md dark:bg-gray-900 ${
            top ? 'w-48 border-brand-300 ring-2 ring-brand-500/20 dark:border-brand-700' : 'w-40 border-gray-200 dark:border-gray-700'}`}>
          <span className="w-full truncate text-sm font-semibold text-gray-900 dark:text-gray-100">{node.unit.name}</span>
          <Badge variant="info" className="mt-1">{kindLabel(node.unit.kind)}</Badge>
          <span className="mt-1.5 w-full truncate text-xs text-gray-500 dark:text-gray-400">
            Head: {vacantHead ? 'vacant seat' : headLine(node)}
          </span>
          <span className="text-xs text-gray-500 dark:text-gray-400">{node.seats.length} {node.seats.length === 1 ? 'seat' : 'seats'}</span>
        </button>
        {below > 0 && !top && (
          <button type="button" onClick={() => setOpen(o => !o)} aria-expanded={open} aria-label={`${open ? 'Hide' : 'Show'} the ${below} ${below === 1 ? 'team' : 'teams'} under ${node.unit.name}`}
            className="relative z-10 -mt-2.5 rounded-full border border-gray-200 bg-white px-2 py-0.5 text-[11px] text-gray-500 hover:text-gray-800 dark:border-gray-700 dark:bg-gray-900 dark:text-gray-400 dark:hover:text-gray-200">
            {open ? 'Hide' : 'Show'} {below}
          </button>
        )}
      </div>
      {open && node.children.length > 0 && (
        <ul>{node.children.map(c => <DiagramNode key={c.unit.id} node={c} onOpen={onOpen} />)}</ul>
      )}
    </li>
  )
}

/** The org diagram: units drawn top-down with the Agents page's `.org-tree` lines. A card opens the unit in the tree. */
export function ChartDiagram({ roots, onOpen }: { roots: UnitNode[]; onOpen: (unitId: string) => void }) {
  return (
    <div className="overflow-x-auto rounded-xl border border-gray-200 bg-white px-4 py-8 dark:border-gray-800 dark:bg-gray-900">
      <div className="org-tree mx-auto w-max min-w-full" role="group" aria-label="Org diagram of teams and their heads">
        <ul>{roots.map(r => <DiagramNode key={r.unit.id} node={r} onOpen={onOpen} />)}</ul>
      </div>
    </div>
  )
}
