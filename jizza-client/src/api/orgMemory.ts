import { api } from '@/lib/api'

/** One shared account the person belongs to, as it bears on their own memory. It never carries memory content. */
export interface AccountMemory {
  workspaceId: string
  account: string
  initial: string
  plan: string
  blueprintsOn: boolean
  agentsMayRead: boolean
  agentsMayRemember: boolean
  /** How many of the person's memories were learned from this account's jobs. */
  memories: number
}

export interface OrgMemory { accounts: AccountMemory[] }

/**
 * "Whose memory is whose" (spec 7.13). Always the signed-in person's own view across their shared accounts, so
 * nothing here depends on the active account. A server with the switch off answers 404.
 */
export const orgMemoryApi = {
  mine: () => api.get<OrgMemory>('/api/me/org-memory'),
  forget: (workspaceId: string) => api.post<{ workspaceId: string; forgotten: number }>(`/api/me/org-memory/${workspaceId}/forget`, {}),
}
