import { api } from '@/lib/api'
import type { WorkspaceRole } from '@/types'
import type {
  LevelInput, OrgAccessView, OrgLevel, OrgPosition, OrgSeat, OrgSettings, OrgStatus, OrgTree, OrgUnit, PositionInput, SeatInput, UnitInput, UnitPatch,
} from '@/organization/types'

/**
 * Organization Blueprints. Every path answers 404 while the server's switch is off, and for anyone who
 * is not a member of the account. Inviting someone for a seat needs a fresh password; the api client
 * asks for it and retries.
 */
export const organizationApi = {
  status: () => api.get<OrgStatus>('/api/organization/blueprints-status'),
  settings: () => api.get<OrgSettings>('/api/organization/settings'),
  enable: () => api.post<OrgSettings>('/api/organization/settings/enable'),
  access: () => api.get<OrgAccessView>('/api/organization/access/me'),
  /** Another member's access, for "Check a person". Needs the positions permission. */
  accessOf: (userId: string) => api.get<OrgAccessView>(`/api/organization/access/${userId}`),
  tree: () => api.get<OrgTree>('/api/organization/tree'),

  createUnit: (body: UnitInput) => api.post<OrgUnit>('/api/organization/units', body),
  updateUnit: (id: string, body: UnitPatch) => api.put<OrgUnit>(`/api/organization/units/${id}`, body),
  archiveUnit: (id: string) => api.post<void>(`/api/organization/units/${id}/archive`),

  createSeat: (body: SeatInput) => api.post<OrgSeat>('/api/organization/seats', body),
  assignSeat: (id: string, body: { userId: string; displayName: string }) =>
    api.post<OrgSeat>(`/api/organization/seats/${id}/assign`, body),
  handOverSeat: (id: string, body: { userId: string; displayName: string; note: string }) =>
    api.post<OrgSeat>(`/api/organization/seats/${id}/hand-over`, body),
  vacateSeat: (id: string) => api.post<OrgSeat>(`/api/organization/seats/${id}/vacate`),
  archiveSeat: (id: string) => api.post<void>(`/api/organization/seats/${id}/archive`),
  /** Needs a fresh password. Answers the same whether or not the address has an account. */
  inviteForSeat: (id: string, body: { email: string; displayName: string; role?: WorkspaceRole }) =>
    api.post<{ message: string }>(`/api/organization/seats/${id}/invite`, body),

  createLevel: (body: LevelInput) => api.post<OrgLevel>('/api/organization/levels', body),
  updateLevel: (id: string, body: Partial<LevelInput>) => api.put<OrgLevel>(`/api/organization/levels/${id}`, body),
  /** Refused with the reason while positions use the level. */
  deleteLevel: (id: string) => api.delete<void>(`/api/organization/levels/${id}`),

  createPosition: (body: PositionInput) => api.post<OrgPosition>('/api/organization/positions', body),
  updatePosition: (id: string, body: Partial<PositionInput>) => api.put<OrgPosition>(`/api/organization/positions/${id}`, body),
  /** Refused with the reason while seats or blueprints use the position. */
  deletePosition: (id: string) => api.delete<void>(`/api/organization/positions/${id}`),
}
