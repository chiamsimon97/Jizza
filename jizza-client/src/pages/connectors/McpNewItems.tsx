import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { BellPlus, FlaskConical, Plus, Trash2 } from 'lucide-react'
import { Card } from '@/components/ui/Card'
import { Button } from '@/components/ui/Button'
import { Switch } from '@/components/ui/Switch'
import { SlideOver, Field, fieldClass } from '@/components/ui/SlideOver'
import { mcpTriggersApi, type McpTrigger, type McpTriggerCheck } from '@/api/mcp'
import { usePermission } from '@/auth/usePermission'
import { PERMISSIONS } from '@/lib/permissions'
import { relativeTime } from '@/lib/timeRange'
import type { McpServer } from '@/types'
import { Empty, SectionHeader, errorText } from './shared'

export const MCP_TRIGGERS_KEY = ['mcp-triggers']

/**
 * G27: "When something new arrives". Jizza calls one of this server's reading tools on a timer and
 * starts the workflows that picked this check, once per new item. The first check only notes
 * what is already there.
 */
export function NewItemsCard({ server }: { server: McpServer }) {
  const qc = useQueryClient()
  const { data } = useQuery({ queryKey: MCP_TRIGGERS_KEY, queryFn: () => mcpTriggersApi.list() })
  const mine = (data ?? []).filter(t => t.serverId === server.id)
  const canModify = usePermission(PERMISSIONS.CONNECTOR_MODIFY)
  const [adding, setAdding] = useState(false)
  const [checks, setChecks] = useState<Record<string, McpTriggerCheck | string>>({})
  const done = () => {
    void qc.invalidateQueries({ queryKey: MCP_TRIGGERS_KEY })
    void qc.invalidateQueries({ queryKey: ['service-triggers'] })
  }
  const toggle = useMutation({ mutationFn: (t: McpTrigger) => mcpTriggersApi.update(t.id, { enabled: !t.enabled }), onSuccess: done })
  const remove = useMutation({ mutationFn: (id: string) => mcpTriggersApi.remove(id), onSuccess: done })
  const test = useMutation({
    mutationFn: (id: string) => mcpTriggersApi.test(id),
    onSuccess: (r, id) => setChecks(c => ({ ...c, [id]: r })),
    onError: (e, id) => setChecks(c => ({ ...c, [id]: errorText(e) })),
  })
  const readers = server.tools.filter(t => t.enabled && t.actionType === 'READ')

  return (
    <Card padding="lg" className="mb-6">
      <SectionHeader title="When something new arrives"
        description="Jizza checks one of this app's reading tools on a timer and starts your workflows once for each new item. Pick the check under a workflow's “Starts when”."
        action={canModify && readers.length > 0 ? <Button size="sm" variant="secondary" onClick={() => setAdding(true)}><Plus className="h-4 w-4" />Add a check</Button> : undefined} />
      {mine.length === 0 ? (
        <Empty>{readers.length ? 'No checks yet. Add one to start a workflow when, say, a new email or ticket arrives.' : 'This app has no tool marked as only reading, so there is nothing safe to check on a timer.'}</Empty>
      ) : (
        <ul className="divide-y divide-gray-100 dark:divide-gray-800">
          {mine.map(t => {
            const check = checks[t.id]
            return (
              <li key={t.id} className="py-3">
                <div className="flex flex-wrap items-center gap-2">
                  <BellPlus className="h-4 w-4 text-violet-500" />
                  <span className="text-sm font-medium text-gray-900 dark:text-gray-100">{t.label}</span>
                  <span className="text-xs text-gray-500">{t.tool} · every {t.pollIntervalMinutes} min · starts {t.workflowIds.length} {t.workflowIds.length === 1 ? 'workflow' : 'workflows'}</span>
                  <span className="ml-auto flex items-center gap-2">
                    <Switch checked={t.enabled} disabled={!canModify || toggle.isPending} label={t.enabled ? `Turn ${t.label} off` : `Turn ${t.label} on`} onChange={() => toggle.mutate(t)} />
                    <Button size="sm" variant="ghost" loading={test.isPending && test.variables === t.id} onClick={() => test.mutate(t.id)}><FlaskConical className="h-4 w-4" />Check now</Button>
                    {canModify && <Button size="sm" variant="ghost" aria-label={`Delete ${t.label}`} onClick={() => remove.mutate(t.id)}><Trash2 className="h-4 w-4" /></Button>}
                  </span>
                </div>
                <p className="mt-1 text-xs text-gray-500">
                  {t.lastError ? <span className="text-red-600">Last check failed: {t.lastError}</span>
                    : t.lastPolledAt ? `Last checked ${relativeTime(t.lastPolledAt)}; ${t.lastFound} new` : 'Not checked yet. The first check only notes what is already there.'}
                </p>
                {check && (
                  <p role="status" className="mt-1 text-xs text-gray-600 dark:text-gray-300">
                    {typeof check === 'string' ? <span className="text-red-600">{check}</span>
                      : check.ok ? `Found ${check.items} ${check.items === 1 ? 'item' : 'items'}; ${check.fresh} would count as new.`
                      : <span className="text-red-600">{check.error}</span>}
                  </p>
                )}
              </li>
            )
          })}
        </ul>
      )}
      {(toggle.error || remove.error) && <p className="mt-2 text-sm text-red-500">{errorText(toggle.error ?? remove.error)}</p>}
      <AddCheck server={server} tools={readers.map(t => t.name)} open={adding} onClose={() => setAdding(false)} onSaved={() => { setAdding(false); done() }} />
    </Card>
  )
}

function AddCheck({ server, tools, open, onClose, onSaved }: { server: McpServer; tools: string[]; open: boolean; onClose: () => void; onSaved: () => void }) {
  const [label, setLabel] = useState('')
  const [tool, setTool] = useState('')
  const [args, setArgs] = useState('{}')
  const [itemsPath, setItemsPath] = useState('')
  const [idField, setIdField] = useState('')
  const [every, setEvery] = useState(5)
  const [argsError, setArgsError] = useState<string | null>(null)
  const save = useMutation({
    mutationFn: (parsed: Record<string, unknown>) => mcpTriggersApi.create({
      serverId: server.id, label, tool: tool || tools[0], arguments: parsed,
      itemsPath: itemsPath || undefined, idField: idField || undefined, pollIntervalMinutes: every,
    }),
    onSuccess: onSaved,
  })
  const submit = (e: FormEvent) => {
    e.preventDefault()
    let parsed: unknown
    try { parsed = JSON.parse(args || '{}') } catch { parsed = null }
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) { setArgsError('Write the inputs as a JSON object, like {"folder": "inbox"}.'); return }
    setArgsError(null)
    save.mutate(parsed as Record<string, unknown>)
  }
  return (
    <SlideOver open={open} onClose={onClose} title="Add a check" description={`Jizza calls a ${server.name} tool that only reads, and remembers what it has seen.`}>
      <form onSubmit={submit} className="space-y-4">
        <Field label="Name"><input className={fieldClass} value={label} onChange={e => setLabel(e.target.value)} placeholder="New email from a client" /></Field>
        <Field label="Tool to check">
          <select className={fieldClass} value={tool || tools[0] || ''} onChange={e => setTool(e.target.value)}>
            {tools.map(t => <option key={t} value={t}>{t}</option>)}
          </select>
        </Field>
        <Field label="Its inputs (JSON)" hint="What to look for, the same way you would test the tool.">
          <textarea className={`${fieldClass} font-mono`} rows={3} value={args} onChange={e => setArgs(e.target.value)} />
        </Field>
        {argsError && <p role="alert" className="text-sm text-red-600">{argsError}</p>}
        <Field label="Where the list is (optional)" hint="Like messages or data.items. Left empty, Jizza uses the answer's only list.">
          <input className={fieldClass} value={itemsPath} onChange={e => setItemsPath(e.target.value)} />
        </Field>
        <Field label="Each item's id (optional)" hint="The field that tells items apart. Left empty, Jizza uses id.">
          <input className={fieldClass} value={idField} onChange={e => setIdField(e.target.value)} />
        </Field>
        <Field label="Check every (minutes)">
          <input className={fieldClass} type="number" min={1} max={1440} value={every} onChange={e => setEvery(Number(e.target.value) || 5)} />
        </Field>
        {save.error && <p role="alert" className="text-sm text-red-600">{errorText(save.error)}</p>}
        <Button type="submit" loading={save.isPending}>Add check</Button>
      </form>
    </SlideOver>
  )
}
