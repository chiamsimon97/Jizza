import { useMutation, useQueryClient } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import type { BlueprintDetail, CreateBlueprintInput } from './blueprintTypes'
import { orgKeys } from './queryKeys'

/** Creating, publishing, archiving and discarding a draft. Each one refreshes the account's blueprints on success. */
export function useBlueprintActions() {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const done = () => qc.invalidateQueries({ queryKey: orgKeys.blueprints(ws) })
  return {
    create: useMutation({
      mutationFn: (v: CreateBlueprintInput) => organizationApi.createBlueprint(v),
      onSuccess: (detail: BlueprintDetail) => {
        qc.setQueryData(orgKeys.blueprint(ws, detail.summary.id), detail)
        void qc.invalidateQueries({ queryKey: orgKeys.blueprintLists(ws) })
      },
    }),
    publish: useMutation({ mutationFn: (id: string) => organizationApi.publishBlueprint(id), onSuccess: done }),
    archive: useMutation({ mutationFn: (id: string) => organizationApi.archiveBlueprint(id), onSuccess: done }),
    discard: useMutation({ mutationFn: (id: string) => organizationApi.discardBlueprintDraft(id), onSuccess: done }),
  }
}
