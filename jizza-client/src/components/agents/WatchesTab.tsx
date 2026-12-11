import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Eye, Pencil, Plus, Trash2 } from 'lucide-react'
import { Card } from '@/components/ui/Card'
import { Button } from '@/components/ui/Button'
import { Switch } from '@/components/ui/Switch'
import { EmptyState } from '@/components/ui/EmptyState'
import { SlideOver, Field, fieldClass } from '@/components/ui/SlideOver'
import { ACTION_LABEL, watchesApi, type Watch, type WatchAction, type WatchInput, type WatchRule } from '@/api/watches'
import { mcpTriggersApi } from '@/api/mcp'
import { workflowsApi } from '@/api/workflows'
import type { AgentDto } from '@/types'

const ACTIONS: WatchAction[] = ['tell', 'draft', 'workflow', 'brief']
const OPS: { value: WatchRule['op']; label: string }[] = [
  { value: 'contains', label: 'contains' }, { value: 'not_contains', label: "doesn't contain" },
  { value: 'equals', label: 'is' }, { value: 'starts_with', label: 'starts with' },
]

/**
 * G29: watches on an agent. Fixed rules filter first; then the agent judges each new item and picks one of
 * the actions you allowed, always with its reason. It can only start workflows you list, and it sends a
 * draft only after you approve it.
 */
export function WatchesTab({ agent }: { agent: AgentDto }) {
  const qc = useQueryClient()
  const { data } = useQuery({ queryKey: ['watches'], queryFn: () => watchesApi.list() })
  const mine = (data ?? []).filter(w => (w.agentId ?? null) === (agent.orchestrator ? null : agent.id) || w.agentId === agent.id)
  const decisions = useQuery({ queryKey: ['watch-decisions'], queryFn: () => watchesApi.decisions() })
  const [editing, setEditing] = useState<Watch | 'new' | null>(null)
  const done = () => { void qc.invalidateQueries({ queryKey: ['watches'] }); void qc.invalidateQueries({ queryKey: ['watch-decisions'] }) }
  const toggle = useMutation({ mutationFn: (w: Watch) => watchesApi.update(w.id, { enabled: !w.enabled }), onSuccess: done })
  const remove = useMutation({ mutationFn: (id: string) => watchesApi.remove(id), onSuccess: done })
  const ids = new Set(mine.map(w => w.id))
  const recent = (decisions.data ?? []).filter(d => ids.has(d.watchId)).slice(0, 15)

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-3">
        <p className="min-w-0 flex-1 text-sm text-gray-500 dark:text-gray-400">
          A watch looks at each new item from an app check, like new emails. Your rules filter first, then {agent.name} picks one of the actions you allow and says why. Workflows stay fixed: a watch can only start the ones you list.
        </p>
        <Button size="sm" onClick={() => setEditing('new')}><Plus className="h-4 w-4" />New watch</Button>
      </div>
      {data && mine.length === 0 && (
        <EmptyState icon={Eye} title="No watches yet" description="For example “Important clients”: emails from acme.com; tell me now, or draft a reply for me to approve." />
      )}
      {mine.map(w => (
        <Card key={w.id} padding="lg">
          <div className="flex flex-wrap items-start gap-3">
            <div className="min-w-0 flex-1">
              <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{w.name}</h3>
              <p className="text-sm text-gray-600 dark:text-gray-300">Looks at: {w.app} · {w.triggerLabel}</p>
              <p className="mt-1 text-xs text-gray-500">May: {w.actions.map(a => ACTION_LABEL[a]).join(', ')} · spend this month {w.spentThisMonth.toFixed(2)} of {w.monthlyLimit.toFixed(2)}</p>
            </div>
            <Switch checked={w.enabled} label={w.enabled ? `Turn ${w.name} off` : `Turn ${w.name} on`} onChange={() => toggle.mutate(w)} />
            <Button size="sm" variant="ghost" aria-label={`Edit ${w.name}`} onClick={() => setEditing(w)}><Pencil className="h-4 w-4" /></Button>
            <Button size="sm" variant="ghost" aria-label={`Delete ${w.name}`} onClick={() => remove.mutate(w.id)}><Trash2 className="h-4 w-4" /></Button>
          </div>
        </Card>
      ))}
      {recent.length > 0 && (
        <Card padding="lg">
          <h3 className="mb-2 text-sm font-semibold text-gray-900 dark:text-gray-100">Recent decisions</h3>
          <ul className="space-y-2">
            {recent.map(d => (
              <li key={d.id} className="text-sm">
                <span className="font-medium text-gray-900 dark:text-gray-100">{ACTION_LABEL[d.action] ?? d.action}</span>
                {d.status !== 'done' && <span className="ml-1 text-xs text-gray-500">({d.status === 'waiting' ? 'waiting for your approval' : d.status})</span>}
                <span className="text-gray-600 dark:text-gray-300"> · {d.summary}</span>
                <p className="text-xs text-gray-500">Why: {d.why}</p>
              </li>
            ))}
          </ul>
        </Card>
      )}
      {editing && <WatchForm agent={agent} watch={editing === 'new' ? null : editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); done() }} />}
    </div>
  )
}

function WatchForm({ agent, watch, onClose, onSaved }: { agent: AgentDto; watch: Watch | null; onClose: () => void; onSaved: () => void }) {
  const checks = useQuery({ queryKey: ['mcp-triggers'], queryFn: () => mcpTriggersApi.list() })
  const flows = useQuery({ queryKey: ['workflows'], queryFn: () => workflowsApi.list() })
  const [d, setD] = useState<WatchInput>(watch ? { ...watch } : { name: '', instructions: '', rules: [], actions: ['tell', 'brief'], workflowIds: [], monthlyLimit: 1 })
  const [args, setArgs] = useState(watch?.sendArgs ? JSON.stringify(watch.sendArgs, null, 2) : '{\n  "to": "{{item.from}}",\n  "subject": "Re: {{item.subject}}",\n  "body": "{{draft}}"\n}')
  const [argsError, setArgsError] = useState<string | null>(null)
  const actions = d.actions ?? []
  const rules = d.rules ?? []
  const save = useMutation({
    mutationFn: (body: WatchInput) => watch ? watchesApi.update(watch.id, body) : watchesApi.create(body),
    onSuccess: onSaved,
  })
  const submit = (e: FormEvent) => {
    e.preventDefault()
    let sendArgs: Record<string, unknown> | undefined
    if (actions.includes('draft')) {
      try { sendArgs = JSON.parse(args) } catch { setArgsError('The send settings must be valid JSON'); return }
    }
    setArgsError(null)
    save.mutate({ ...d, agentId: agent.orchestrator ? null : agent.id, sendArgs })
  }
  const setRule = (i: number, r: Partial<WatchRule>) => setD({ ...d, rules: rules.map((x, j) => j === i ? { ...x, ...r } : x) })
  const flip = (a: WatchAction) => setD({ ...d, actions: actions.includes(a) ? actions.filter(x => x !== a) : [...actions, a] })
  return (
    <SlideOver open onClose={onClose} title={watch ? `Edit ${watch.name}` : 'New watch'} description={`${agent.name} judges each new item that gets past your rules.`}>
      <form onSubmit={submit} className="space-y-4">
        <Field label="Name"><input className={fieldClass} value={d.name ?? ''} onChange={e => setD({ ...d, name: e.target.value })} placeholder="Important clients" /></Field>
        <Field label="What to look at" hint="An app check from Settings › Apps › When something new arrives.">
          <select className={fieldClass} value={d.triggerId ?? ''} onChange={e => setD({ ...d, triggerId: e.target.value })}>
            <option value="">Choose a check</option>
            {(checks.data ?? []).map(c => <option key={c.id} value={c.id}>{c.serverName} · {c.label}</option>)}
          </select>
        </Field>
        <Field label="Rules (all must hold)">
          <div className="space-y-2">
            {rules.map((r, i) => (
              <div key={i} className="flex gap-2">
                <input aria-label="Field" className={fieldClass} value={r.field} onChange={e => setRule(i, { field: e.target.value })} placeholder="from" />
                <select aria-label="Test" className={fieldClass} value={r.op} onChange={e => setRule(i, { op: e.target.value as WatchRule['op'] })}>
                  {OPS.map(o => <option key={o.value} value={o.value}>{o.label}</option>)}
                </select>
                <input aria-label="Value" className={fieldClass} value={r.value} onChange={e => setRule(i, { value: e.target.value })} placeholder="acme.com" />
                <Button type="button" size="sm" variant="ghost" aria-label="Remove rule" onClick={() => setD({ ...d, rules: rules.filter((_, j) => j !== i) })}><Trash2 className="h-4 w-4" /></Button>
              </div>
            ))}
            <Button type="button" size="sm" variant="secondary" onClick={() => setD({ ...d, rules: [...rules, { field: 'from', op: 'contains', value: '' }] })}>Add a rule</Button>
          </div>
        </Field>
        <Field label="Instructions"><textarea className={fieldClass} rows={3} value={d.instructions ?? ''} onChange={e => setD({ ...d, instructions: e.target.value })} placeholder="If they ask something, draft a short polite reply. Anything else can wait for my brief." /></Field>
        <fieldset className="space-y-1 text-sm">
          <legend className="mb-1 font-medium text-gray-900 dark:text-gray-100">It may</legend>
          {ACTIONS.map(a => (
            <label key={a} className="flex items-center gap-2"><input type="checkbox" checked={actions.includes(a)} onChange={() => flip(a)} />{ACTION_LABEL[a]}</label>
          ))}
        </fieldset>
        {actions.includes('workflow') && (
          <Field label="Workflows it may start">
            <select multiple className={fieldClass} value={d.workflowIds ?? []} onChange={e => setD({ ...d, workflowIds: Array.from(e.target.selectedOptions).map(o => o.value) })}>
              {(flows.data ?? []).map(f => <option key={f.id} value={f.id}>{f.name}</option>)}
            </select>
          </Field>
        )}
        {actions.includes('draft') && (
          <>
            <Field label="App action that sends an approved draft" hint="A tool of the same app, like send_email."><input className={fieldClass} value={d.sendTool ?? ''} onChange={e => setD({ ...d, sendTool: e.target.value })} /></Field>
            <Field label="What it sends" hint="{{draft}} is the approved text; {{item.from}} and similar come from the item."><textarea className={`${fieldClass} font-mono`} rows={5} value={args} onChange={e => setArgs(e.target.value)} /></Field>
          </>
        )}
        <Field label="Monthly AI spend limit"><input className={fieldClass} type="number" min="0" step="0.5" value={d.monthlyLimit ?? 1} onChange={e => setD({ ...d, monthlyLimit: Number(e.target.value) })} /></Field>
        {(argsError || save.error) && <p role="alert" className="text-sm text-red-600">{argsError ?? (save.error as Error).message}</p>}
        <Button type="submit" loading={save.isPending}>{watch ? 'Save' : 'Add watch'}</Button>
      </form>
    </SlideOver>
  )
}
