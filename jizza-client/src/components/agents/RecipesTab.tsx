import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { BookOpen, Pencil, Plus, Trash2, Workflow } from 'lucide-react'
import { Card } from '@/components/ui/Card'
import { Button } from '@/components/ui/Button'
import { Switch } from '@/components/ui/Switch'
import { SlideOver, Field, fieldClass } from '@/components/ui/SlideOver'
import { EmptyState } from '@/components/ui/EmptyState'
import { recipesApi, workflowRequest, type Recipe, type RecipeDraft } from '@/api/recipes'
import { useAssistantStore } from '@/jizza/assistantStore'
import type { AgentDto } from '@/types'

/**
 * G14: an agent's recipes. For open-ended work like a meeting brief: the agent follows the one that
 * matches and says "Using your … recipe". A recipe that never changes can become a fixed workflow.
 */
export function RecipesTab({ agent }: { agent: AgentDto }) {
  const qc = useQueryClient()
  const key = ['recipes', agent.id]
  const { data } = useQuery({ queryKey: key, queryFn: () => recipesApi.list(agent.id) })
  const [editing, setEditing] = useState<Recipe | 'new' | null>(null)
  const done = () => void qc.invalidateQueries({ queryKey: key })
  const toggle = useMutation({ mutationFn: (r: Recipe) => recipesApi.update(r.id, { enabled: !r.enabled }), onSuccess: done })
  const remove = useMutation({ mutationFn: (id: string) => recipesApi.remove(id), onSuccess: done })
  const send = useAssistantStore(s => s.send)
  const setDockOpen = useAssistantStore(s => s.setDockOpen)
  const toWorkflow = (r: Recipe) => { setDockOpen(true); void send(workflowRequest(r, agent.name)) }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-3">
        <p className="min-w-0 flex-1 text-sm text-gray-500 dark:text-gray-400">
          Recipes tell {agent.name} how you like open-ended work done: when to use one, the steps in your words, how the answer should look and which apps to use. {agent.name} follows the one that matches and says which.
        </p>
        <Button size="sm" onClick={() => setEditing('new')}><Plus className="h-4 w-4" />New recipe</Button>
      </div>
      {data && data.length === 0 && (
        <EmptyState icon={BookOpen} title="No recipes yet" description={`For example “Meeting brief”: when you ask about a meeting, look up the people, past emails and notes, and answer in five bullet points.`} />
      )}
      {data?.map(r => (
        <Card key={r.id} padding="lg">
          <div className="flex flex-wrap items-start gap-3">
            <div className="min-w-0 flex-1">
              <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{r.name}</h3>
              <p className="text-sm text-gray-600 dark:text-gray-300">When: {r.whenToUse}</p>
              <p className="mt-1 text-xs text-gray-500">{r.uses ? `Used ${r.uses} ${r.uses === 1 ? 'time' : 'times'}` : 'Not used yet'}{r.apps.length ? ` · Apps: ${r.apps.join(', ')}` : ''}</p>
            </div>
            <Switch checked={r.enabled} label={r.enabled ? `Turn ${r.name} off` : `Turn ${r.name} on`} onChange={() => toggle.mutate(r)} />
            <Button size="sm" variant="ghost" onClick={() => setEditing(r)} aria-label={`Edit ${r.name}`}><Pencil className="h-4 w-4" /></Button>
            <Button size="sm" variant="ghost" onClick={() => toWorkflow(r)}><Workflow className="h-4 w-4" />Turn into workflow</Button>
            <Button size="sm" variant="ghost" aria-label={`Delete ${r.name}`} onClick={() => remove.mutate(r.id)}><Trash2 className="h-4 w-4" /></Button>
          </div>
        </Card>
      ))}
      {editing && <RecipeForm agentId={agent.id} recipe={editing === 'new' ? null : editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); done() }} />}
    </div>
  )
}

function RecipeForm({ agentId, recipe, onClose, onSaved }: { agentId: string; recipe: Recipe | null; onClose: () => void; onSaved: () => void }) {
  const [d, setD] = useState<RecipeDraft>(recipe ? { ...recipe } : { name: '', whenToUse: '', steps: '', answerFormat: '', apps: [] })
  const [apps, setApps] = useState((recipe?.apps ?? []).join(', '))
  const save = useMutation({
    mutationFn: () => {
      const body = { ...d, apps: apps.split(',').map(a => a.trim()).filter(Boolean) }
      return recipe ? recipesApi.update(recipe.id, body) : recipesApi.create(agentId, body)
    },
    onSuccess: onSaved,
  })
  const submit = (e: FormEvent) => { e.preventDefault(); save.mutate() }
  return (
    <SlideOver open onClose={onClose} title={recipe ? `Edit ${recipe.name}` : 'New recipe'} description="Write it the way you would explain it to a new colleague.">
      <form onSubmit={submit} className="space-y-4">
        <Field label="Name"><input className={fieldClass} value={d.name ?? ''} onChange={e => setD({ ...d, name: e.target.value })} placeholder="Meeting brief" /></Field>
        <Field label="When to use it"><textarea className={fieldClass} rows={2} value={d.whenToUse ?? ''} onChange={e => setD({ ...d, whenToUse: e.target.value })} placeholder="When I ask to prepare for a meeting or call" /></Field>
        <Field label="Steps"><textarea className={fieldClass} rows={5} value={d.steps ?? ''} onChange={e => setD({ ...d, steps: e.target.value })} placeholder={'1. Find the meeting in my calendar\n2. Look up each person and our last emails\n3. Read my notes about them'} /></Field>
        <Field label="How the answer should look (optional)"><textarea className={fieldClass} rows={2} value={d.answerFormat ?? ''} onChange={e => setD({ ...d, answerFormat: e.target.value })} placeholder="Five bullet points, then open questions" /></Field>
        <Field label="Apps to use (optional)" hint="Separate with commas, like Gmail, Calendar."><input className={fieldClass} value={apps} onChange={e => setApps(e.target.value)} /></Field>
        {save.error && <p role="alert" className="text-sm text-red-600">{(save.error as Error).message}</p>}
        <Button type="submit" loading={save.isPending}>{recipe ? 'Save' : 'Add recipe'}</Button>
      </form>
    </SlideOver>
  )
}
