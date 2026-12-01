import { api } from '@/lib/api'
import type { JobView, MyWork, PostJobInput, StageApi } from '@/organization/jobTypes'

/**
 * My work: the person's open stages across every shared account, from their Individual account. Every call
 * names the account in the path and the server checks the person's membership of it, so nothing here depends
 * on which account is active. A server with the switch off answers 404.
 */
export const orgWorkApi = {
  status: () => api.get<{ enabled: boolean }>('/api/me/org-work/status'),
  list: () => api.get<MyWork>('/api/me/org-work'),
  /** Posts as the person from the Individual account: what the chat card's Post button calls. */
  postJob: (workspaceId: string, body: Partial<PostJobInput> & { blueprintId: string; title: string }) =>
    api.post<JobView>(`/api/me/org-work/${workspaceId}/jobs`, body),
  job: (workspaceId: string, jobId: string) => api.get<JobView>(`/api/me/org-work/${workspaceId}/jobs/${jobId}`),
}

/** The stage actions on a job of the shared account `workspaceId`, from the Individual account. */
export function myStageApi(workspaceId: string): StageApi {
  const at = (runId: string, action: string) => `/api/me/org-work/${workspaceId}/stages/${runId}/${action}`
  return {
    start: runId => api.post<JobView>(at(runId, 'start')),
    claim: runId => api.post<JobView>(at(runId, 'claim')),
    release: runId => api.post<JobView>(at(runId, 'release')),
    saveDraft: (runId, returns) => api.put<JobView>(at(runId, 'draft'), { returns }),
    handBack: (runId, returns) => api.post<JobView>(at(runId, 'hand-back'), { returns }),
    sendBack: (runId, target, reason) => api.post<JobView>(at(runId, 'send-back'), { target, reason }),
    decide: (runId, decision, comment, sendBackTo) => api.post<JobView>(at(runId, 'decide'), { decision, comment, sendBackTo }),
    askHelp: (runId, message) => api.post<JobView>(at(runId, 'ask-help'), { message }),
    passOn: (runId, to, note) => api.post<JobView>(at(runId, 'pass-on'), { ...to, note }),
  }
}
