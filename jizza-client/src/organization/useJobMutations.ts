import { useMutation, useQueryClient } from '@tanstack/react-query'
import { organizationApi, orgStageApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { useMemo } from 'react'
import type { JobView, PostJobInput, UpdateJobInput } from './jobTypes'
import { orgKeys } from './queryKeys'

/**
 * Everything a person does to one job inside the organization account besides the stage actions: comment, add a file,
 * change priority, cancel, reassign, amend and send on again, and who is on a confidential job. Each answer is the
 * job page again, which replaces what is on screen; the lists are refreshed.
 */
export function useJobMutations(jobId: string) {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const apply = (view: JobView) => {
    qc.setQueryData(orgKeys.job(ws, jobId), view)
    void qc.invalidateQueries({ queryKey: orgKeys.jobLists(ws) })
  }
  const stale = () => {
    void qc.invalidateQueries({ queryKey: orgKeys.job(ws, jobId) })
    void qc.invalidateQueries({ queryKey: orgKeys.jobLists(ws) })
  }
  return {
    apply,
    stale,
    stageApi: useMemo(() => orgStageApi(jobId), [jobId]),
    comment: useMutation({ mutationFn: (v: { body: string; mentions: string[] }) => organizationApi.comment(jobId, v), onSuccess: apply }),
    attach: useMutation({ mutationFn: (fileId: string) => organizationApi.attachFile(jobId, fileId), onSuccess: apply }),
    update: useMutation({ mutationFn: (v: UpdateJobInput) => organizationApi.updateJob(jobId, v), onSuccess: apply }),
    reassign: useMutation({ mutationFn: (v: { runId: string; seatId: string }) => organizationApi.reassignStage(jobId, v.runId, v.seatId), onSuccess: apply }),
    resend: useMutation({
      mutationFn: (v: { title: string; brief: string; startValues: Record<string, unknown> }) => organizationApi.resendJob(jobId, v),
      onSuccess: apply,
    }),
    addParticipant: useMutation({ mutationFn: (userId: string) => organizationApi.addParticipant(jobId, userId), onSuccess: apply }),
    removeParticipant: useMutation({ mutationFn: (userId: string) => organizationApi.removeParticipant(jobId, userId), onSuccess: apply }),
  }
}

/** Posting a job: the answer is the new job page; the lists are refreshed. */
export function usePostJob() {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  return useMutation({
    mutationFn: async (v: { input: PostJobInput; fileIds: string[] }) => {
      let view = await organizationApi.postJob(v.input)
      const failed: string[] = []
      for (const id of v.fileIds) {
        try { view = await organizationApi.attachFile(view.id, id) } catch { failed.push(id) }
      }
      return { view, failedFiles: failed.length }
    },
    onSuccess: ({ view }) => {
      qc.setQueryData(orgKeys.job(ws, view.id), view)
      void qc.invalidateQueries({ queryKey: orgKeys.jobLists(ws) })
    },
  })
}
