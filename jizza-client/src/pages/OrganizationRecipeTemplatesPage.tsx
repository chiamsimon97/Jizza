import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { BookOpen, Plus, Trash2 } from 'lucide-react'
import { PageHeader } from '@/components/ui/PageHeader'
import { Button } from '@/components/ui/Button'
import { Badge } from '@/components/ui/Badge'
import { Spinner } from '@/components/ui/Spinner'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { Field, SlideOver, fieldClass } from '@/components/ui/SlideOver'
import { Section, errorText } from '@/components/agents/agentParts'
import { orgRecipeTemplatesApi, type RecipeTemplate, type RecipeTemplateBody } from '@/api/recipeTemplates'

const KEY = ['recipe-templates', 'organization'] as const

/**
 * Recipes the organization shares. A member adds a copy under one of their agents; a new version
 * shows on their copy and is taken only when they choose. Text with orders hidden for the AI is refused.
 */
export function OrganizationRecipeTemplatesPage() {
  const qc = useQueryClient()
  const { data, isLoading, isError, refetch } = useQuery({ queryKey: KEY, queryFn: orgRecipeTemplatesApi.list })
  const [editing, setEditing] = useState<RecipeTemplate | 'new' | null>(null)
  const [error, setError] = useState('')
  const refresh = () => qc.invalidateQueries({ queryKey: KEY })
  const act = (fn: () => Promise<unknown>) => { setError(''); fn().then(refresh).catch(e => setError(errorText(e, 'That did not work'))) }

  return (
    <div className="page">
      <PageHeader icon={BookOpen} title="Shared recipes"
        description="How your organization likes open-ended work done, like a client status update. Members add their own copy and choose when to take a new version."
        actions={<Button onClick={() => setEditing('new')}><Plus className="h-4 w-4" /> New recipe</Button>} />
      {error && <p role="alert" className="mb-3 text-sm text-red-600">{error}</p>}
      {isLoading && <div className="flex justify-center py-16"><Spinner /></div>}
      {isError && <LoadError what="recipes" onRetry={() => void refetch()} />}
      {!isLoading && data?.length === 0 && (
        <EmptyState icon={BookOpen} title="No shared recipes yet" description="Write one so every member's agents do the same kind of work the same way." />
      )}
      <div className="flex flex-col gap-3">
        {data?.map(t => (
          <Section key={t.id} title={t.name} hint={`When: ${t.whenToUse} · version ${t.version}${t.apps.length ? ` · Apps: ${t.apps.join(', ')}` : ''}`}
            actions={<div className="flex flex-wrap items-center gap-1">
              <Badge variant={t.published ? 'success' : 'default'}>{t.published ? 'Shared' : 'Draft'}</Badge>
              <Button size="sm" variant="ghost" onClick={() => setEditing(t)}>Edit</Button>
              {t.published
                ? <Button size="sm" variant="secondary" onClick={() => act(() => orgRecipeTemplatesApi.unpublish(t.id))}>Stop sharing</Button>
                : <Button size="sm" onClick={() => act(() => orgRecipeTemplatesApi.publish(t.id))}>Share with members</Button>}
              {!t.published && (
                <Button size="sm" variant="ghost" aria-label={`Delete ${t.name}`} onClick={() => act(() => orgRecipeTemplatesApi.remove(t.id))}><Trash2 className="h-3.5 w-3.5" /></Button>
              )}
            </div>}>
            <pre className="whitespace-pre-wrap font-sans text-sm text-gray-700 dark:text-gray-300">{t.steps}</pre>
          </Section>
        ))}
      </div>
      {editing && <TemplateForm template={editing === 'new' ? null : editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); void refresh() }} />}
    </div>
  )
}

function TemplateForm({ template, onClose, onSaved }: { template: RecipeTemplate | null; onClose: () => void; onSaved: () => void }) {
  const [d, setD] = useState<RecipeTemplateBody>(template ? { ...template } : { name: '', whenToUse: '', steps: '', answerFormat: '' })
  const [apps, setApps] = useState((template?.apps ?? []).join(', '))
  const save = useMutation({
    mutationFn: () => {
      const body = { ...d, apps: apps.split(',').map(a => a.trim()).filter(Boolean) }
      return template ? orgRecipeTemplatesApi.update(template.id, body) : orgRecipeTemplatesApi.create(body)
    },
    onSuccess: onSaved,
  })
  const submit = (e: FormEvent) => { e.preventDefault(); save.mutate() }
  return (
    <SlideOver open onClose={onClose} title={template ? `Edit ${template.name}` : 'New shared recipe'}
      description={template?.published ? 'Members who have a copy see that a newer version is ready and take it when they want.' : 'Write it the way you would explain it to a new colleague.'}>
      <form onSubmit={submit} className="space-y-4">
        <Field label="Name"><input className={fieldClass} value={d.name ?? ''} onChange={e => setD({ ...d, name: e.target.value })} placeholder="Client status update" /></Field>
        <Field label="When to use it"><textarea className={fieldClass} rows={2} value={d.whenToUse ?? ''} onChange={e => setD({ ...d, whenToUse: e.target.value })} placeholder="When I ask for a status update for a client" /></Field>
        <Field label="Steps"><textarea className={fieldClass} rows={6} value={d.steps ?? ''} onChange={e => setD({ ...d, steps: e.target.value })} placeholder={'1. Open the client\'s Jobs\n2. List what moved this week\n3. Name any risks'} /></Field>
        <Field label="How the answer should look (optional)"><textarea className={fieldClass} rows={2} value={d.answerFormat ?? ''} onChange={e => setD({ ...d, answerFormat: e.target.value })} /></Field>
        <Field label="Apps to use (optional)" hint="Separate with commas, like Jira, Gmail."><input className={fieldClass} value={apps} onChange={e => setApps(e.target.value)} /></Field>
        {save.error && <p role="alert" className="text-sm text-red-600">{errorText(save.error, 'Could not save')}</p>}
        <Button type="submit" loading={save.isPending}>{template ? 'Save' : 'Add recipe'}</Button>
      </form>
    </SlideOver>
  )
}
