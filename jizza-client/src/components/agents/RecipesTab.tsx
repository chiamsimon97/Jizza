import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { BookOpen, Building2, Download, History, Lock, LockOpen, Pencil, Plus, Trash2, Workflow } from 'lucide-react'
import { Card } from '@/components/ui/Card'
import { Button } from '@/components/ui/Button'
import { Switch } from '@/components/ui/Switch'
import { SlideOver, Field, fieldClass } from '@/components/ui/SlideOver'
import { EmptyState } from '@/components/ui/EmptyState'
import { Badge } from '@/components/ui/Badge'
import { recipesApi, updateAvailable, workflowRequest, type Recipe, type RecipeDraft } from '@/api/recipes'
import { recipeTemplatesApi } from '@/api/recipeTemplates'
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
  const [history, setHistory] = useState<Recipe | null>(null)
  const [shared, setShared] = useState(false)
  const { data: fromOrg } = useQuery({ queryKey: ['recipe-templates', 'available'], queryFn: recipeTemplatesApi.available })
  const done = () => void qc.invalidateQueries({ queryKey: key })
  const toggle = useMutation({ mutationFn: (r: Recipe) => recipesApi.update(r.id, { enabled: !r.enabled }), onSuccess: done })
  const takeUpdate = useMutation({ mutationFn: (r: Recipe) => recipeTemplatesApi.takeUpdate(r.id), onSuccess: done })
  const lock = useMutation({ mutationFn: (r: Recipe) => recipesApi.update(r.id, { locked: !r.locked }), onSuccess: done })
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
        {fromOrg && fromOrg.length > 0 && (
          <Button size="sm" variant="secondary" onClick={() => setShared(true)}><Building2 className="h-4 w-4" />From your organization</Button>
        )}
        <Button size="sm" onClick={() => setEditing('new')}><Plus className="h-4 w-4" />New recipe</Button>
      </div>
      {data && data.length === 0 && (
        <EmptyState icon={BookOpen} title="No recipes yet" description={`For example “Meeting brief”: when you ask about a meeting, look up the people, past emails and notes, and answer in five bullet points.`} />
      )}
      {data?.map(r => (
        <Card key={r.id} padding="lg">
          <div className="flex flex-wrap items-start gap-3">
            <div className="min-w-0 flex-1">
              <div className="flex flex-wrap items-center gap-1.5">
                <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{r.name}</h3>
                {r.source === 'review' && <Badge variant="info">Suggested by the review</Badge>}
                {r.source === 'org' && <Badge variant="info">From your organization</Badge>}
                {updateAvailable(r) && <Badge variant="warning">Newer version from your organization</Badge>}
                {r.locked && <Badge>Locked</Badge>}
                {r.unused && <Badge variant="warning">Not used for 60 days</Badge>}
              </div>
              <p className="text-sm text-gray-600 dark:text-gray-300">When: {r.whenToUse}</p>
              <p className="mt-1 text-xs text-gray-500">{r.uses ? `Used ${r.uses} ${r.uses === 1 ? 'time' : 'times'}` : 'Not used yet'}{r.apps.length ? ` · Apps: ${r.apps.join(', ')}` : ''}{r.version > 1 ? ` · Version ${r.version}` : ''}</p>
            </div>
            {updateAvailable(r) && !r.locked && (
              <Button size="sm" variant="secondary" loading={takeUpdate.isPending && takeUpdate.variables?.id === r.id} onClick={() => takeUpdate.mutate(r)}
                title="Your current text is kept as a version you can restore"><Download className="h-4 w-4" />Take version {r.templateLatest}</Button>
            )}
            <Switch checked={r.enabled} label={r.enabled ? `Turn ${r.name} off` : `Turn ${r.name} on`} onChange={() => toggle.mutate(r)} />
            <Button size="sm" variant="ghost" onClick={() => setEditing(r)} aria-label={`Edit ${r.name}`}><Pencil className="h-4 w-4" /></Button>
            <Button size="sm" variant="ghost" onClick={() => lock.mutate(r)} aria-label={r.locked ? `Unlock ${r.name}` : `Lock ${r.name}`}
              title={r.locked ? 'Unlock: suggestions and organization updates can be offered again' : 'Lock: no suggestions or organization updates for this recipe'}>
              {r.locked ? <Lock className="h-4 w-4" /> : <LockOpen className="h-4 w-4" />}
            </Button>
            <Button size="sm" variant="ghost" onClick={() => setHistory(r)} aria-label={`Versions of ${r.name}`}><History className="h-4 w-4" /></Button>
            <Button size="sm" variant="ghost" onClick={() => toWorkflow(r)}><Workflow className="h-4 w-4" />Turn into workflow</Button>
            <Button size="sm" variant="ghost" aria-label={`Delete ${r.name}`} onClick={() => remove.mutate(r.id)}><Trash2 className="h-4 w-4" /></Button>
          </div>
        </Card>
      ))}
      {takeUpdate.error && <p role="alert" className="text-sm text-red-600">{(takeUpdate.error as Error).message}</p>}
      {shared && fromOrg && <SharedRecipes agent={agent} templates={fromOrg} onClose={() => setShared(false)} onAdded={() => { done(); void qc.invalidateQueries({ queryKey: ['recipe-templates', 'available'] }) }} />}
      {history && <RecipeHistory recipe={history} onClose={() => setHistory(null)} onRestored={() => { setHistory(null); done() }} />}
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

const SOURCE: Record<Recipe['source'], string> = { person: 'You', review: 'Memory review, approved by you', org: 'Your organization' }

/** Every saved version, newest first. Restoring keeps history: it saves the old text as a new version. */
function RecipeHistory({ recipe, onClose, onRestored }: { recipe: Recipe; onClose: () => void; onRestored: () => void }) {
  const { data } = useQuery({ queryKey: ['recipe-versions', recipe.id], queryFn: () => recipesApi.versions(recipe.id) })
  const restore = useMutation({ mutationFn: (v: number) => recipesApi.restore(recipe.id, v), onSuccess: onRestored })
  return (
    <SlideOver open onClose={onClose} title={`Versions of ${recipe.name}`} description="Restoring saves the old text as a new version, so nothing is lost.">
      <ol className="space-y-3">
        {data?.map(v => (
          <li key={v.version} className="rounded-xl border border-gray-200 p-3 dark:border-gray-800">
            <div className="flex flex-wrap items-center gap-2">
              <span className="text-sm font-semibold text-gray-900 dark:text-gray-100">Version {v.version}</span>
              {v.version === recipe.version && <Badge variant="success">Current</Badge>}
              <span className="text-xs text-gray-500">{SOURCE[v.source] ?? v.source} · {new Date(v.at).toLocaleString()}</span>
              <span className="flex-1" />
              {v.version !== recipe.version && (
                <Button size="sm" variant="ghost" loading={restore.isPending && restore.variables === v.version} onClick={() => restore.mutate(v.version)}>Restore</Button>
              )}
            </div>
            {v.reason && <p className="mt-1 text-xs text-gray-500">{v.reason}</p>}
            <pre className="mt-2 whitespace-pre-wrap font-sans text-xs text-gray-700 dark:text-gray-300">{v.steps}</pre>
          </li>
        ))}
      </ol>
      {restore.error && <p role="alert" className="mt-3 text-sm text-red-600">{(restore.error as Error).message}</p>}
    </SlideOver>
  )
}

/** Recipes your organizations share: add one as your own copy under this agent. */
function SharedRecipes({ agent, templates, onClose, onAdded }: {
  agent: AgentDto; templates: import('@/api/recipeTemplates').RecipeTemplate[]; onClose: () => void; onAdded: () => void
}) {
  const add = useMutation({ mutationFn: (id: string) => recipeTemplatesApi.add(id, agent.id), onSuccess: onAdded })
  return (
    <SlideOver open onClose={onClose} title="Recipes from your organization"
      description={`Adding one gives ${agent.name} your own copy. When your organization changes it, you choose whether to take the new version.`}>
      <ul className="space-y-3">
        {templates.map(t => {
          const has = t.addedTo.includes(agent.id)
          return (
            <li key={t.id} className="rounded-xl border border-gray-200 p-3 dark:border-gray-800">
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-sm font-semibold text-gray-900 dark:text-gray-100">{t.name}</span>
                <span className="text-xs text-gray-500">{t.workspaceName ?? 'Your organization'} · version {t.version}</span>
                <span className="flex-1" />
                {has
                  ? <Badge variant="success">Added</Badge>
                  : <Button size="sm" loading={add.isPending && add.variables === t.id} onClick={() => add.mutate(t.id)}>Add to {agent.name}</Button>}
              </div>
              <p className="mt-1 text-xs text-gray-600 dark:text-gray-300">When: {t.whenToUse}</p>
              <pre className="mt-1 whitespace-pre-wrap font-sans text-xs text-gray-700 dark:text-gray-300">{t.steps}</pre>
            </li>
          )
        })}
      </ul>
      {add.error && <p role="alert" className="mt-3 text-sm text-red-600">{(add.error as Error).message}</p>}
    </SlideOver>
  )
}
