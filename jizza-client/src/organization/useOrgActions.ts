import { useMutation, useQueryClient } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { orgKeys } from './queryKeys'

/** Every change to the chart, the levels and the positions. Each one refreshes the whole account's Blueprints data on success. */
export function useOrgActions() {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const workspaceId = snapshot?.activeWorkspace.id
  const done = () => qc.invalidateQueries({ queryKey: orgKeys.workspace(workspaceId) })
  return {
    enable: useMutation({ mutationFn: () => organizationApi.enable(), onSuccess: done }),
    createUnit: useMutation({ mutationFn: (v: Parameters<typeof organizationApi.createUnit>[0]) => organizationApi.createUnit(v), onSuccess: done }),
    updateUnit: useMutation({
      mutationFn: (v: { id: string; patch: Parameters<typeof organizationApi.updateUnit>[1] }) =>
        organizationApi.updateUnit(v.id, v.patch),
      onSuccess: done,
    }),
    archiveUnit: useMutation({ mutationFn: (id: string) => organizationApi.archiveUnit(id), onSuccess: done }),
    createSeat: useMutation({ mutationFn: (v: Parameters<typeof organizationApi.createSeat>[0]) => organizationApi.createSeat(v), onSuccess: done }),
    assignSeat: useMutation({
      mutationFn: (v: { id: string; userId: string; displayName: string }) =>
        organizationApi.assignSeat(v.id, { userId: v.userId, displayName: v.displayName }),
      onSuccess: done,
    }),
    handOverSeat: useMutation({
      mutationFn: (v: { id: string; userId: string; displayName: string; note: string }) =>
        organizationApi.handOverSeat(v.id, { userId: v.userId, displayName: v.displayName, note: v.note }),
      onSuccess: done,
    }),
    inviteForSeat: useMutation({
      mutationFn: (v: { id: string; email: string; displayName: string; role?: Parameters<typeof organizationApi.inviteForSeat>[1]['role'] }) =>
        organizationApi.inviteForSeat(v.id, { email: v.email, displayName: v.displayName, role: v.role }),
      onSuccess: done,
    }),
    createLevel: useMutation({ mutationFn: (v: Parameters<typeof organizationApi.createLevel>[0]) => organizationApi.createLevel(v), onSuccess: done }),
    updateLevel: useMutation({
      mutationFn: (v: { id: string; patch: Parameters<typeof organizationApi.updateLevel>[1] }) => organizationApi.updateLevel(v.id, v.patch),
      onSuccess: done,
    }),
    deleteLevel: useMutation({ mutationFn: (id: string) => organizationApi.deleteLevel(id), onSuccess: done }),
    createPosition: useMutation({ mutationFn: (v: Parameters<typeof organizationApi.createPosition>[0]) => organizationApi.createPosition(v), onSuccess: done }),
    updatePosition: useMutation({
      mutationFn: (v: { id: string; patch: Parameters<typeof organizationApi.updatePosition>[1] }) => organizationApi.updatePosition(v.id, v.patch),
      onSuccess: done,
    }),
    deletePosition: useMutation({ mutationFn: (id: string) => organizationApi.deletePosition(id), onSuccess: done }),
  }
}

export function errorText(err: unknown) {
  return err instanceof Error ? err.message : 'That did not work'
}
