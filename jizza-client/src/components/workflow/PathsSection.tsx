import { useState } from 'react'
import { CornerDownLeft, Pencil, Plus, Trash2 } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import { fieldClass } from '@/components/ui/SlideOver'
import {
  DEFAULT_PATH_WAIT, MAX_PATH_WAIT, POPUP_CLICK, addChoicePath, addSidePath, choiceExit, choicePathsOf, choicesOf, isChoiceStep,
  pathExit, pathFieldsOf, pathsOf, removeChoicePath, removeSidePath, sidePathChain, sidePathLabel, sidePathOf, updateSidePath,
  type CanvasGraph, type CanvasNode, type ExitKey, type SidePath,
} from './canvasModel'

/**
 * A browser step's Paths: one row per field (column, or the whole step) with the side paths on it,
 * which run when the field sets off a popup and then come back to the step; and, on a choice step,
 * one row per choice, which can have its own exit. "Add path" puts a path with a first step on it;
 * "Record path" records its steps in Chrome onto it.
 */
export function PathsSection({ node, graph, readOnly, onGraph, onRecord }: {
  node: CanvasNode
  graph: CanvasGraph
  readOnly?: boolean
  onGraph: (graph: CanvasGraph) => void
  /** Saves the step and records steps in Chrome onto this exit. */
  onRecord?: (graph: CanvasGraph, branch: ExitKey) => void
}) {
  const [editing, setEditing] = useState<string | null>(null)
  const [another, setAnother] = useState('')
  if (sidePathOf(graph, node.id)) {
    return (
      <PathsFrame>
        <p className="text-[11px] text-gray-500">This step is on a side path, so it can't have paths of its own.</p>
      </PathsFrame>
    )
  }
  const fields = pathFieldsOf(node)
  const paths = pathsOf(node)
  const rows: Array<{ key?: string; label: string; options?: string[] }> = [...fields, { label: 'The whole step' }]
  // A path on a field the step no longer has still shows, so it can be removed.
  for (const p of paths) if (p.field !== undefined && !fields.some(f => f.key === p.field) && !rows.some(r => r.key === p.field)) rows.splice(rows.length - 1, 0, { key: p.field, label: p.field })
  const choices = isChoiceStep(node) ? [...new Set([...choicesOf(node), ...choicePathsOf(node)])] : []
  const wired = choicePathsOf(node)

  const add = (field: string | undefined) => {
    const r = addSidePath(graph, node.id, { field, on: 'popup', waitMs: DEFAULT_PATH_WAIT }, POPUP_CLICK)
    onGraph(r.graph)
    setEditing(r.pathId)
  }
  const record = (field: string | undefined) => {
    const r = addSidePath(graph, node.id, { field, on: 'popup', waitMs: DEFAULT_PATH_WAIT })
    onRecord?.(r.graph, pathExit(r.pathId))
  }

  return (
    <PathsFrame>
      <p className="text-[11px] text-gray-500">
        A side path runs when a field sets off a popup (or always, for a value), then comes back here: the next field, then the next row.
        {choices.length > 0 && ' A choice path gives a choice its own way on; any other choice takes the usual exit.'}
      </p>
      <ul className="flex flex-col gap-1.5" aria-label="Side paths">
        {rows.map(row => {
          const here = paths.filter(p => p.field === row.key)
          return (
            <li key={row.key ?? '(step)'} className="rounded-lg border border-gray-200 p-2 dark:border-gray-700">
              <div className="flex flex-wrap items-center gap-2">
                <span className="min-w-0 flex-1 truncate text-xs font-medium text-gray-800 dark:text-gray-200">{row.label}</span>
                {here.length === 0 && <span className="text-[11px] text-gray-400">{row.key === undefined ? 'No path (runs after the step)' : 'No path'}</span>}
                {!readOnly && <>
                  <Button type="button" size="sm" variant="secondary" aria-label={`Add path for ${row.label}`} onClick={() => add(row.key)}>
                    <Plus className="h-3.5 w-3.5" />Add path
                  </Button>
                  {onRecord && (
                    <Button type="button" size="sm" variant="secondary" aria-label={`Record path for ${row.label}`} onClick={() => record(row.key)}>
                      <span className="h-2 w-2 rounded-full bg-red-500" />Record path
                    </Button>
                  )}
                </>}
              </div>
              {here.map(p => (
                <SidePathRow key={p.id} node={node} graph={graph} path={p} options={row.options} readOnly={readOnly}
                  open={editing === p.id} onOpen={() => setEditing(editing === p.id ? null : p.id)}
                  onChange={patch => onGraph(updateSidePath(graph, node.id, p.id, patch))}
                  onRemove={() => { onGraph(removeSidePath(graph, node.id, p.id)); if (editing === p.id) setEditing(null) }} />
              ))}
            </li>
          )
        })}
      </ul>

      {isChoiceStep(node) && (
        <ul className="flex flex-col gap-1.5" aria-label="Choice paths">
          {choices.map(choice => {
            const has = wired.includes(choice)
            const to = has ? graph.nodes.find(n => n.id === graph.edges.find(e => e.from === node.id && e.branch === choiceExit(choice))?.to) : undefined
            return (
              <li key={choice} className="flex flex-wrap items-center gap-2 rounded-lg border border-gray-200 p-2 dark:border-gray-700">
                <span className="min-w-0 flex-1 truncate text-xs font-medium text-gray-800 dark:text-gray-200">{choice}</span>
                {has
                  ? <>
                      <span className="rounded-full bg-teal-50 px-2 py-0.5 text-[10px] font-semibold text-teal-700 dark:bg-teal-500/10 dark:text-teal-300">Choice path</span>
                      <span className="text-[11px] text-gray-500">{to ? `goes on to “${to.label}”` : 'not wired yet: drag from its port'}</span>
                      {!readOnly && <>
                        {onRecord && <Button type="button" size="sm" variant="secondary" aria-label={`Record path for ${choice}`} onClick={() => onRecord(graph, choiceExit(choice))}><span className="h-2 w-2 rounded-full bg-red-500" />Record path</Button>}
                        <Button type="button" size="sm" variant="ghost" aria-label={`Remove path for ${choice}`} onClick={() => onGraph(removeChoicePath(graph, node.id, choice))}><Trash2 className="h-3.5 w-3.5" />Remove</Button>
                      </>}
                    </>
                  : <>
                      <span className="text-[11px] text-gray-400">Usual exit</span>
                      {!readOnly && <>
                        <Button type="button" size="sm" variant="secondary" aria-label={`Add path for ${choice}`} onClick={() => onGraph(addChoicePath(graph, node.id, choice).graph)}><Plus className="h-3.5 w-3.5" />Add path</Button>
                        {onRecord && <Button type="button" size="sm" variant="secondary" aria-label={`Record path for ${choice}`} onClick={() => onRecord(addChoicePath(graph, node.id, choice).graph, choiceExit(choice))}><span className="h-2 w-2 rounded-full bg-red-500" />Record path</Button>}
                      </>}
                    </>}
              </li>
            )
          })}
          {!readOnly && (
            <li>
              <form className="flex gap-2" onSubmit={e => { e.preventDefault(); if (another.trim()) { onGraph(addChoicePath(graph, node.id, another).graph); setAnother('') } }}>
                <input className={fieldClass} aria-label="Another choice" placeholder="Another choice, by its name" value={another} maxLength={200} onChange={e => setAnother(e.target.value)} />
                <Button type="submit" size="sm" variant="secondary" disabled={!another.trim()}>Add</Button>
              </form>
            </li>
          )}
        </ul>
      )}
    </PathsFrame>
  )
}

function PathsFrame({ children }: { children: React.ReactNode }) {
  return (
    <section aria-label="Paths" className="flex flex-col gap-2 border-t border-gray-100 pt-3 dark:border-gray-800">
      <p className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-wide text-gray-500">
        Paths <span className="font-normal normal-case tracking-normal text-gray-400">side paths come back here</span>
      </p>
      {children}
    </section>
  )
}

/** One side path: what sets it off, how long it waits, its steps; Edit opens its settings. */
function SidePathRow({ node, graph, path, options, readOnly, open, onOpen, onChange, onRemove }: {
  node: CanvasNode; graph: CanvasGraph; path: SidePath; options?: string[]; readOnly?: boolean
  open: boolean; onOpen: () => void
  onChange: (patch: Partial<Omit<SidePath, 'id'>>) => void
  onRemove: () => void
}) {
  const name = sidePathLabel(node, path)
  const steps = sidePathChain(graph, node.id, path.id).map(id => graph.nodes.find(n => n.id === id)?.label ?? id)
  const wait = path.waitMs ?? DEFAULT_PATH_WAIT
  const fields = pathFieldsOf(node)
  return (
    <div className="mt-1.5 rounded-md bg-amber-50/60 p-2 dark:bg-amber-500/5" data-testid="side-path">
      <div className="flex flex-wrap items-center gap-1.5 text-[11px]">
        <span className="rounded-full border border-dashed border-amber-400 bg-amber-50 px-2 py-0.5 font-semibold text-amber-700 dark:bg-amber-500/10 dark:text-amber-300">Side path</span>
        <span className="text-gray-600 dark:text-gray-300">When: {path.on === 'always' ? 'always' : 'a popup shows'} · value: {path.value ?? 'any'}</span>
        <span className="flex-1" />
        {!readOnly && <>
          <button type="button" aria-label={`Edit path ${name}`} onClick={onOpen} className="inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-gray-600 hover:bg-gray-100 dark:text-gray-300 dark:hover:bg-gray-800"><Pencil className="h-3 w-3" />Edit</button>
          <button type="button" aria-label={`Remove path ${name}`} onClick={onRemove} className="inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-red-600 hover:bg-red-50 dark:text-red-400 dark:hover:bg-red-500/10"><Trash2 className="h-3 w-3" />Remove</button>
        </>}
      </div>
      <p className="mt-1 flex items-start gap-1 text-[11px] text-gray-500">
        <CornerDownLeft className="mt-0.5 h-3 w-3 shrink-0 text-amber-600" />
        <span>
          {steps.length ? `${steps.length} ${steps.length === 1 ? 'step' : 'steps'}: ${steps.join(', ')}` : 'No steps yet: record them, or wire its port on the canvas'}
          {path.on === 'popup' && ` · waits up to ${wait / 1000} s for the popup${path.field !== undefined ? ' after the field is set' : ''}`}
        </span>
      </p>
      {open && !readOnly && (
        <div className="mt-2 grid grid-cols-1 gap-2 sm:grid-cols-2" role="group" aria-label={`Settings of ${name}`}>
          <label className="flex flex-col gap-1 text-[11px] font-medium text-gray-700 dark:text-gray-300">On
            <select className={fieldClass} aria-label="Path field" value={path.field ?? ''} onChange={e => onChange({ field: e.target.value || undefined })}>
              <option value="">The whole step</option>
              {fields.map(f => <option key={f.key} value={f.key}>{f.label}</option>)}
              {path.field !== undefined && !fields.some(f => f.key === path.field) && <option value={path.field}>{path.field}</option>}
            </select>
          </label>
          <label className="flex flex-col gap-1 text-[11px] font-medium text-gray-700 dark:text-gray-300">Only for the value
            {options?.length
              ? <select className={fieldClass} aria-label="Path value" value={path.value ?? ''} onChange={e => onChange({ value: e.target.value || undefined })}>
                  <option value="">Any value</option>
                  {options.map(o => <option key={o} value={o}>{o}</option>)}
                  {path.value && !options.includes(path.value) && <option value={path.value}>{path.value}</option>}
                </select>
              : <input className={fieldClass} aria-label="Path value" placeholder="Any value" value={path.value ?? ''} maxLength={200} onChange={e => onChange({ value: e.target.value || undefined })} />}
          </label>
          <fieldset className="flex flex-col gap-1 text-[11px] font-medium text-gray-700 dark:text-gray-300">
            <legend className="mb-1">Runs when</legend>
            <label className="flex items-center gap-1.5 font-normal"><input type="radio" name={`on-${path.id}`} checked={path.on === 'popup'} onChange={() => onChange({ on: 'popup' })} />A popup shows</label>
            <label className="flex items-center gap-1.5 font-normal"><input type="radio" name={`on-${path.id}`} checked={path.on === 'always'} onChange={() => onChange({ on: 'always' })} />Always{path.field !== undefined ? ' (for the value)' : ''}</label>
          </fieldset>
          <label className="flex flex-col gap-1 text-[11px] font-medium text-gray-700 dark:text-gray-300">Wait for the popup (ms)
            <input type="number" className={fieldClass} aria-label="Path wait" min={0} max={MAX_PATH_WAIT} step={500} value={wait} disabled={path.on === 'always'}
              onChange={e => onChange({ waitMs: Math.max(0, Math.min(MAX_PATH_WAIT, Number(e.target.value) || 0)) })} />
          </label>
          <label className="flex flex-col gap-1 text-[11px] font-medium text-gray-700 dark:text-gray-300 sm:col-span-2">Name (optional)
            <input className={fieldClass} aria-label="Path name" placeholder={name} value={path.label ?? ''} maxLength={120} onChange={e => onChange({ label: e.target.value || undefined })} />
          </label>
          {path.on === 'always' && path.field !== undefined && !path.value && (
            <p className="text-[11px] text-red-600 sm:col-span-2">Always on a field needs the value it runs for.</p>
          )}
        </div>
      )}
    </div>
  )
}
