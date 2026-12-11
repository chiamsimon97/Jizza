import { api } from '@/lib/api'

/** G29: watches on an agent. Fixed rules first, then the AI picks one allowed action and says why. */
export type WatchAction = 'tell' | 'draft' | 'workflow' | 'brief'
export interface WatchRule { field: string; op: 'contains' | 'not_contains' | 'equals' | 'starts_with'; value: string }
export interface Watch {
  id: string
  agentId?: string | null
  agentName: string
  name: string
  triggerId: string
  triggerLabel: string
  app: string
  rules: WatchRule[]
  instructions: string
  actions: WatchAction[]
  workflowIds: string[]
  sendTool?: string | null
  sendArgs?: Record<string, unknown> | null
  monthlyLimit: number
  spentThisMonth: number
  enabled: boolean
  lastDecidedAt?: string | null
}
export type WatchInput = Partial<Pick<Watch, 'agentId' | 'name' | 'triggerId' | 'rules' | 'instructions' | 'actions' | 'workflowIds' | 'sendTool' | 'sendArgs' | 'monthlyLimit' | 'enabled'>>
export interface WatchDecision {
  id: string
  watchId: string
  watchName: string
  itemId?: string | null
  summary: string
  action: WatchAction | 'ignore' | 'skipped'
  why: string
  message?: string | null
  draft?: string | null
  workflowId?: string | null
  notificationId?: string | null
  status: 'done' | 'waiting' | 'sending' | 'sent' | 'declined' | 'failed'
  error?: string | null
  at: string
}

export const watchesApi = {
  list: () => api.get<Watch[]>('/api/watches'),
  create: (body: WatchInput) => api.post<Watch>('/api/watches', body),
  update: (id: string, body: WatchInput) => api.patch<Watch>(`/api/watches/${id}`, body),
  remove: (id: string) => api.delete<void>(`/api/watches/${id}`),
  decisions: (watchId?: string) => api.get<WatchDecision[]>(`/api/watches/decisions${watchId ? `?watchId=${watchId}` : ''}`),
  tryItem: (id: string, item: unknown) => api.post<WatchDecision>(`/api/watches/${id}/try`, item),
}

export const ACTION_LABEL: Record<string, string> = {
  tell: 'Tell me now', draft: 'Draft a reply for approval', workflow: 'Start a workflow', brief: 'Save for my brief',
  ignore: 'Nothing to do', skipped: 'Skipped by a rule',
}
