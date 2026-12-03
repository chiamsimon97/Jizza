import { Check, Lock, Minus, Pencil, Trash2 } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import {
  ORG_PERMISSIONS, rolesLine, SCOPE_WORD, scopeLabel, type MatrixRow,
} from '@/organization/model/access'

/** A grant's scope as a small word beside its tick: "org", "subtree", "unit" or "seat". */
export function ScopeBadge({ scope, starred }: { scope: string; starred?: boolean }) {
  return (
    <span className="rounded bg-gray-100 px-1.5 py-0.5 font-mono text-[11px] text-gray-700 dark:bg-gray-800 dark:text-gray-300">
      {scope}{starred ? '*' : ''}
    </span>
  )
}

/**
 * Positions against the org permissions (spec 7.3). A tick with the scope word is a grant; a dash is none.
 * The last column is read-only: powers over members, connectors and guardrails come from the account role.
 */
export function PositionsMatrix({ rows, onEdit, onRemove }: {
  rows: MatrixRow[]
  onEdit?: (row: MatrixRow) => void
  onRemove?: (row: MatrixRow) => void
}) {
  return (
    <div className="overflow-x-auto rounded-lg border border-gray-200 dark:border-gray-800">
      <table className="w-full min-w-[64rem] border-collapse text-left text-sm">
        <caption className="sr-only">Job titles against permissions</caption>
        <thead>
          <tr className="bg-gray-50 text-xs text-gray-600 dark:bg-gray-800/50 dark:text-gray-300">
            <th scope="col" className="sticky left-0 z-10 min-w-[11rem] bg-gray-50 px-3 py-2 font-semibold dark:bg-gray-800">Job title</th>
            <th scope="col" className="px-3 py-2 font-semibold">Level</th>
            <th scope="col" className="px-3 py-2 font-semibold">Scope</th>
            {ORG_PERMISSIONS.map(p => (
              <th key={p.name} scope="col" className="min-w-[5.5rem] px-2 py-2 text-center font-semibold">
                {p.label}
                <span className="mt-0.5 block font-mono text-[10px] font-normal text-gray-500 dark:text-gray-400">{p.name}</span>
              </th>
            ))}
            <th scope="col" className="min-w-[11rem] px-3 py-2 font-semibold">From account role</th>
          </tr>
          <tr className="border-y border-gray-200 text-[11px] text-gray-500 dark:border-gray-800 dark:text-gray-400">
            <th scope="row" colSpan={3} className="sticky left-0 bg-white px-3 py-1.5 text-left font-medium dark:bg-gray-900">
              Account roles that may hold it (the ceiling)
            </th>
            {ORG_PERMISSIONS.map(p => <td key={p.name} className="px-2 py-1.5 text-center">{rolesLine(p.roles)}</td>)}
            <td className="px-3 py-1.5">Read-only</td>
          </tr>
        </thead>
        <tbody>
          {rows.map((row, i) => (
            <tr key={row.position.id} className="border-b border-gray-100 last:border-0 dark:border-gray-800/70">
              <th scope="row" className="sticky left-0 bg-white px-3 py-2 text-left dark:bg-gray-900">
                <span className="flex items-start justify-between gap-2">
                  <span className="min-w-0">
                    <span className="block font-medium text-gray-900 dark:text-gray-100">{row.position.name}</span>
                    <span className="block text-xs font-normal text-gray-500 dark:text-gray-400">
                      {row.seats === 0 ? 'No seats' : `${row.seats} ${row.seats === 1 ? 'seat' : 'seats'}`}
                    </span>
                  </span>
                  {onEdit && (
                    <span className="flex shrink-0">
                      <Button size="sm" variant="ghost" aria-label={`Edit ${row.position.name}`} onClick={() => onEdit(row)}>
                        <Pencil className="h-3.5 w-3.5" aria-hidden="true" />Edit
                      </Button>
                      {onRemove && (
                        <Button size="sm" variant="ghost" aria-label={`Remove ${row.position.name}`} onClick={() => onRemove(row)}>
                          <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                        </Button>
                      )}
                    </span>
                  )}
                </span>
              </th>
              <td className="px-3 py-2 text-gray-700 dark:text-gray-300">
                {row.level
                  ? <><span className="font-mono text-xs">L{row.level.rank}</span> {row.level.name}</>
                  : <span className="text-gray-400">No level</span>}
              </td>
              <td className="px-3 py-2 text-gray-700 dark:text-gray-300">{scopeLabel(row.position.scope)}</td>
              {ORG_PERMISSIONS.map(p => {
                const cell = row.cells[p.name]
                return (
                  <td key={p.name} className="px-2 py-2 text-center">
                    {cell ? (
                      <span className="inline-flex flex-col items-center gap-0.5"
                        title={`${p.label} at scope ${SCOPE_WORD[cell.scope]}${cell.limited ? `; takes effect only for an account ${rolesLine(p.roles)}` : ''}`}>
                        <Check className="h-4 w-4 text-green-600 dark:text-green-400" aria-hidden="true" />
                        <span className="sr-only">Granted at scope </span>
                        <ScopeBadge scope={SCOPE_WORD[cell.scope]} starred={cell.limited} />
                      </span>
                    ) : (
                      <span className="inline-flex text-gray-300 dark:text-gray-600"><Minus className="h-4 w-4" aria-hidden="true" /><span className="sr-only">Not granted</span></span>
                    )}
                  </td>
                )
              })}
              {i === 0 && (
                <td rowSpan={rows.length} className="border-l border-gray-100 px-3 py-2 align-top text-xs text-gray-600 dark:border-gray-800 dark:text-gray-400">
                  <Lock className="mb-1 h-3.5 w-3.5" aria-hidden="true" />
                  Members, connectors, devices and guardrails come from the person's account role. A job title
                  cannot give them. An Owner holds every permission here without a job title.
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
