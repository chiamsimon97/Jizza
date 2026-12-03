import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router-dom'
import { History, Workflow, Plus, Shield, Sparkles } from 'lucide-react'
import { WorkflowPlanner } from '@/jizza/WorkflowPlanner'
import { Button } from '@/components/ui/Button'
import { PageHeader } from '@/components/ui/PageHeader'
import { WorkflowForm } from '@/components/forms/WorkflowForm'
import type { WorkflowDto } from '@/types'
import { useFormStore } from '@/jizza/formStore'
import { workflowsApi } from '@/api/workflows'
import { Card } from '@/components/ui/Card'
import { Badge } from '@/components/ui/Badge'
import { Spinner } from '@/components/ui/Spinner'
import { EmptyState, LoadError } from '@/components/ui/EmptyState'
import { WorkflowGuardrails } from '@/components/guardrails/WorkflowGuardrails'
import { ReuseSettings } from '@/components/workflow/ReuseSettings'
import { WorkflowTriggerControls } from '@/components/workflow/WorkflowTriggerControls'
import { DeleteWorkflowButton } from '@/components/workflow/DeleteWorkflowButton'

export function WorkflowsPage() {
  const openForm = useFormStore(s => s.open)
  const [guarding, setGuarding] = useState<string | null>(null)
  const [planning, setPlanning] = useState(false)
  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: ['workflows'],
    queryFn: () => workflowsApi.list(),
  })

  // A saved workflow opens in the same builder.
  const openWorkflow = (wf: WorkflowDto, focusNode?: string) => {
    openForm('new_workflow', { id: wf.id, name: wf.name, description: wf.description, status: wf.status, version: wf.version, graph: wf.graph, ...(focusNode ? { focusNode } : {}) })
  }

  // The run history links here with ?open=<id> to jump straight into that workflow's builder, and
  // &node=<step> to open on one step, such as one with a fix to review.
  const [params, setParams] = useSearchParams()
  const openId = params.get('open')
  const nodeId = params.get('node')
  // It is read afresh: the list can still hold an older version (just after an edited recording
  // saved a new one), and saving that would undo the newer steps.
  useEffect(() => {
    if (!openId || !data?.some(w => w.id === openId)) return
    let live = true
    setParams(prev => { const next = new URLSearchParams(prev); next.delete('open'); next.delete('node'); return next }, { replace: true })
    workflowsApi.get(openId)
      .catch(() => data.find(w => w.id === openId)!)
      .then(wf => { if (live) openWorkflow(wf, nodeId ?? undefined) })
    return () => { live = false }
  }, [openId, nodeId, data])

  return (
    <div className="page">
      <WorkflowForm />
      <WorkflowPlanner open={planning} onClose={() => setPlanning(false)} />
      <PageHeader icon={Workflow} title="Workflows" description="Multi-step automations and their runs." actions={<>
        <Link to="/runs" className="inline-flex items-center gap-2 rounded-lg px-3 py-1.5 text-sm font-medium text-gray-600 hover:bg-gray-100 hover:text-gray-900 dark:text-gray-300 dark:hover:bg-gray-800"><History className="h-4 w-4" />Run history</Link>
        <Button size="sm" variant="secondary" onClick={() => openForm('new_workflow')}><Plus className="h-4 w-4" />New workflow</Button>
        <Button size="sm" onClick={() => setPlanning(true)}><Sparkles className="h-4 w-4" />Plan with Jizza</Button>
      </>} />

      {isLoading && <div className="flex justify-center py-16"><Spinner /></div>}

      {isError && <LoadError what="your workflows" onRetry={() => void refetch()} />}
      {!isLoading && !isError && (!data || data.length === 0) && (
        <EmptyState icon={Workflow} title="No workflows yet" description="A workflow is a set of steps Jizza runs the same way every time, such as summarising your week every Friday. Describe one to Jizza, or build it step by step." />
      )}

      {data && data.length > 0 && (
        <div className="stagger space-y-2">
          {data.map(wf => (
            <Card key={wf.id} padding="md"
              role="button" tabIndex={0} aria-label={`Open ${wf.name}`}
              interactive className="cursor-pointer"
              onClick={() => openWorkflow(wf)}
              onKeyDown={e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); openWorkflow(wf) } }}>
              <div className="flex items-start justify-between gap-3">
                <div className="flex-1 min-w-0">
                  <p className="text-sm font-medium text-gray-900 dark:text-gray-100">{wf.name}</p>
                  {wf.description && (
                    <p className="text-xs text-gray-500 dark:text-gray-400 mt-0.5">{wf.description}</p>
                  )}
                  <div className="mt-2"><WorkflowTriggerControls workflowId={wf.id} compact /></div>
                </div>
                <div className="flex shrink-0 items-center gap-2">
                  <Link to={`/runs?wf=${wf.id}`} onClick={e => e.stopPropagation()} onKeyDown={e => e.stopPropagation()}
                    className="inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-sm font-medium text-gray-600 hover:bg-gray-100 hover:text-gray-900 dark:text-gray-300 dark:hover:bg-gray-800">
                    <History className="h-4 w-4" />Runs
                  </Link>
                  <Button size="sm" variant="ghost" aria-expanded={guarding === wf.id}
                    onClick={e => { e.stopPropagation(); setGuarding(guarding === wf.id ? null : wf.id) }}
                    onKeyDown={e => e.stopPropagation()}>
                    <Shield className="h-4 w-4" />Guardrails
                  </Button>
                  {wf.reuse && <Badge variant="default">Reused by Jizza</Badge>}
                  <Badge variant={wf.status === 'ACTIVE' ? 'success' : 'default'}>{workflowStatusLabel(wf.status)}</Badge>
                  <DeleteWorkflowButton workflowId={wf.id} name={wf.name} />
                </div>
              </div>
              {guarding === wf.id && (
                // Setting a step's mode here must not also open the workflow behind it.
                <div className="mt-3 border-t border-gray-100 pt-3 dark:border-gray-800"
                  onClick={e => e.stopPropagation()} onKeyDown={e => e.stopPropagation()}>
                  <ReuseSettings workflow={wf} />
                  <WorkflowGuardrails workflowId={wf.id} />
                </div>
              )}
            </Card>
          ))}
        </div>
      )}
    </div>
  )
}

/** The workflow's status in words instead of the server's ACTIVE / DRAFT. */
function workflowStatusLabel(status: string): string {
  const labels: Record<string, string> = { ACTIVE: 'On', DRAFT: 'Draft', PAUSED: 'Paused', DISABLED: 'Off', ARCHIVED: 'Archived' }
  return labels[status] ?? status.charAt(0) + status.slice(1).toLowerCase()
}
