import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ClipboardList, Zap } from 'lucide-react'
import { Link } from 'react-router-dom'
import { formsApi } from '@/api/forms'
import { orgMemoryApi } from '@/api/orgMemory'
import { memoryKeys } from '@/organization/queryKeys'
import { useMyWorkEnabled } from '@/organization/useMyWork'
import { workflowsApi } from '@/api/workflows'
import { Switch } from '@/components/ui/Switch'
import type { WorkflowDto } from '@/types'

export const SERVICE_TRIGGERS_KEY = ['service-triggers']

/**
 * A saved workflow's triggers: whether it is on, the form whose submissions start it, and the service event
 * (a polling or instant trigger) that starts it. Off,
 * nothing starts it unattended; the person can still run it by hand to test it.
 */
export function WorkflowTriggerControls({ workflowId, compact }: { workflowId: string; compact?: boolean }) {
  const qc = useQueryClient()
  const { data: workflows } = useQuery({ queryKey: ['workflows'], queryFn: () => workflowsApi.list() })
  const { data: forms } = useQuery({ queryKey: ['forms'], queryFn: () => formsApi.list() })
  const { data: triggers } = useQuery({ queryKey: SERVICE_TRIGGERS_KEY, queryFn: () => workflowsApi.serviceTriggers() })
  const myWork = useMyWorkEnabled()
  const { data: shared } = useQuery({ queryKey: memoryKeys.all, queryFn: () => orgMemoryApi.mine(), enabled: myWork.enabled })
  const wf = workflows?.find(w => w.id === workflowId)
  const refresh = (saved: WorkflowDto) => {
    qc.setQueryData<WorkflowDto[]>(['workflows'], list => list?.map(w => (w.id === saved.id ? { ...w, ...saved } : w)))
    void qc.invalidateQueries({ queryKey: ['forms'] })
  }
  const toggle = useMutation({ mutationFn: (on: boolean) => workflowsApi.setEnabled(workflowId, on), onSuccess: refresh })
  const pickForm = useMutation({ mutationFn: (formId: string | null) => workflowsApi.setFormTrigger(workflowId, formId), onSuccess: refresh })
  const pickTrigger = useMutation({
    mutationFn: (triggerId: string | null) => workflowsApi.setServiceTrigger(workflowId, triggerId),
    onSuccess: saved => { refresh(saved); void qc.invalidateQueries({ queryKey: SERVICE_TRIGGERS_KEY }) },
  })
  const pickOrg = useMutation({ mutationFn: (orgId: string | null) => workflowsApi.setOrgTrigger(workflowId, orgId), onSuccess: refresh })
  if (!wf) return null
  const orgs = shared?.accounts.filter(a => a.blueprintsOn) ?? []
  const form = forms?.find(f => f.id === wf.formId)
  const trigger = triggers?.find(t => t.workflowIds.includes(workflowId))
  const error = (toggle.error ?? pickForm.error ?? pickTrigger.error ?? pickOrg.error) as Error | null
  return (
    <div className={`flex flex-wrap items-center gap-x-3 gap-y-1 ${compact ? '' : 'text-sm'}`} onClick={e => e.stopPropagation()} onKeyDown={e => e.stopPropagation()}>
      <span className="inline-flex items-center gap-1.5 text-xs text-gray-600 dark:text-gray-300">
        <Switch checked={!!wf.enabled} disabled={toggle.isPending} label={wf.enabled ? `Turn ${wf.name} off` : `Turn ${wf.name} on`} onChange={on => toggle.mutate(on)} />
        {wf.enabled ? 'On' : 'Off'}
      </span>
      <label className="inline-flex items-center gap-1.5 text-xs text-gray-600 dark:text-gray-300">
        <ClipboardList className="h-3.5 w-3.5" />
        <span className="sr-only sm:not-sr-only">Starts when</span>
        <select aria-label="Form that starts this workflow" disabled={pickForm.isPending}
          className="max-w-[12rem] rounded-md border border-gray-300 bg-white px-1.5 py-1 text-xs dark:border-gray-700 dark:bg-gray-900"
          value={wf.formId ?? ''} onChange={e => pickForm.mutate(e.target.value || null)}>
          <option value="">no form is sent</option>
          {forms?.map(f => <option key={f.id} value={f.id}>“{f.name}” is sent</option>)}
        </select>
      </label>
      {form && <Link to={`/forms/${form.id}`} className="text-xs text-brand-600 hover:underline">Open form</Link>}
      {!!triggers?.length && (
        <label className="inline-flex items-center gap-1.5 text-xs text-gray-600 dark:text-gray-300">
          <Zap className="h-3.5 w-3.5" />
          <span className="sr-only sm:not-sr-only">or when</span>
          <select aria-label="Service event that starts this workflow" disabled={pickTrigger.isPending}
            className="max-w-[14rem] rounded-md border border-gray-300 bg-white px-1.5 py-1 text-xs dark:border-gray-700 dark:bg-gray-900"
            value={trigger?.triggerId ?? ''} onChange={e => pickTrigger.mutate(e.target.value || null)}>
            <option value="">no service event</option>
            {triggers.map(t => <option key={t.triggerId} value={t.triggerId}>{t.serviceName}: {t.label}</option>)}
          </select>
        </label>
      )}
      {orgs.length > 0 && (
        <label className="inline-flex items-center gap-1.5 text-xs text-gray-600 dark:text-gray-300">
          <span className="sr-only sm:not-sr-only">or when</span>
          <select aria-label="Organization job that starts this workflow" disabled={pickOrg.isPending}
            className="max-w-[14rem] rounded-md border border-gray-300 bg-white px-1.5 py-1 text-xs dark:border-gray-700 dark:bg-gray-900"
            value={wf.triggerConfig?.kind === 'org_job_reaches_me' ? wf.triggerConfig.organizationId ?? '' : ''}
            onChange={e => pickOrg.mutate(e.target.value || null)}>
            <option value="">no job reaches me</option>
            {orgs.map(a => <option key={a.workspaceId} value={a.workspaceId}>a job reaches me in {a.account}</option>)}
          </select>
        </label>
      )}
      {trigger && <Link to={`/connectors/${trigger.serviceId}/triggers`} className="text-xs text-brand-600 hover:underline">Open trigger</Link>}
      {(form || trigger) && !wf.enabled && <span className="text-[11px] text-amber-700 dark:text-amber-300">Turn it on so {form ? 'the form' : 'the service'} can start it.</span>}
      {trigger && wf.enabled && (!trigger.enabled || !trigger.live) && <span className="text-[11px] text-amber-700 dark:text-amber-300">{!trigger.live ? 'Publish the service so its trigger runs.' : 'The trigger is off.'}</span>}
      {error && <span className="text-[11px] text-red-600">{error.message}</span>}
    </div>
  )
}
