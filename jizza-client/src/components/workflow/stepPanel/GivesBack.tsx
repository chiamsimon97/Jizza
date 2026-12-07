import type { DataField } from '../dataMapping'

const sample = (output: unknown, path: string): string => {
  let v: unknown = output
  for (const part of path.split('.')) v = v && typeof v === 'object' ? (v as Record<string, unknown>)[part] : undefined
  if (v === undefined || v === null) return ''
  const text = typeof v === 'string' ? v : JSON.stringify(v)
  return text.length > 40 ? `${text.slice(0, 39)}…` : text
}

/** What later steps can map in from this step, with each value from the last run when there was one. */
export function GivesBack({ nodeId, fields, output }: { nodeId: string; fields: DataField[]; output?: unknown }) {
  return (
    <div className="flex flex-col gap-1.5">
      <ul className="divide-y divide-gray-100 overflow-hidden rounded-lg border border-gray-100 dark:divide-gray-800 dark:border-gray-800">
        {fields.map(f => {
          const path = f.expr.slice(`nodes.${nodeId}.`.length)
          const value = output === undefined ? '' : sample(output, path)
          return (
            <li key={f.expr} className="flex min-w-0 items-center gap-2 px-2 py-1 text-xs">
              <span className="min-w-0 flex-1 truncate font-medium text-gray-800 dark:text-gray-200">{f.label}</span>
              {f.type && f.type !== 'any' && <span className="shrink-0 rounded bg-green-50 px-1.5 text-[10px] text-green-800 dark:bg-green-500/10 dark:text-green-300">{f.type}</span>}
              {value && <code className="max-w-[45%] shrink-0 truncate text-[11px] text-gray-500">{value}</code>}
            </li>
          )
        })}
      </ul>
      <p className="text-[11px] text-gray-500">Later steps pick these with {'{}'} or Ctrl+E.</p>
    </div>
  )
}
