import { api } from '@/lib/api'
import type { WorkspaceRole } from '@/types'
import type {
  BlueprintDetail, BlueprintSummary, BlueprintVersion, CreateBlueprintInput, DraftInput, DryRunInput, DryRunResult, HealthWarning, PublishResult,
  RouteEstimate, SaveResult, UsedBy,
} from '@/organization/blueprintTypes'
import type {
  BlueprintRepeat, ImportResult, InstallMode, InstallReport, InviteProgress, RepeatInput, SettingsInput, TemplateListing,
} from '@/organization/templateTypes'
import type {
  JobFilter, JobPage, JobView, PostJobInput, QueueItem, StageApi, UpdateJobInput,
} from '@/organization/jobTypes'
import type { OrgInsights, OrgPanel, ReplayResult } from '@/organization/panelTypes'
import type { UnitNote, UnitNotePage } from '@/organization/types'
import type {
  AwayInput, AwayPreview, AwayPreviewInput, AwayView, LevelInput, OrgAccessView, OrgHoliday, OrgLevel, OrgPosition, OrgSeat, OrgSettings, OrgStatus, OrgTree, OrgUnit, PositionInput, SeatInput, UnitInput, UnitPatch,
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
  // While Organization mode is on, its screens show as if it were one more permission (ORG_MODE_MARK).
  access: () => api.get<OrgAccessView>('/api/organization/access/me')
    .then(v => (v.orgMode ? { ...v, permissions: [...v.permissions, ORG_MODE_MARK] } : v)),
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

  blueprints: (includeArchived = false) =>
    api.get<BlueprintSummary[]>(`/api/organization/blueprints${includeArchived ? '?includeArchived=true' : ''}`),
  blueprint: (id: string) => api.get<BlueprintDetail>(`/api/organization/blueprints/${id}`),
  createBlueprint: (body: CreateBlueprintInput) => api.post<BlueprintDetail>('/api/organization/blueprints', body),
  /** Saves the draft and answers with the live check: warnings and errors, never a refusal. */
  saveBlueprintDraft: (id: string, body: DraftInput) => api.put<SaveResult>(`/api/organization/blueprints/${id}`, body),
  discardBlueprintDraft: (id: string) => api.delete<void>(`/api/organization/blueprints/${id}/draft`),
  /** Refused with 422 and every problem while the draft has an error. Answers with the health-check warnings too; they never block. */
  publishBlueprint: (id: string) => api.post<PublishResult>(`/api/organization/blueprints/${id}/publish`),
  /** A pretend job along the route: who would get each stage and why. Writes nothing and sends nothing. */
  dryRun: (id: string, body: DryRunInput) => api.post<DryRunResult>(`/api/organization/blueprints/${id}/dry-run`, body),
  blueprintHealth: (id: string) => api.get<HealthWarning[]>(`/api/organization/blueprints/${id}/health`),
  blueprintEstimate: (id: string, priority?: string) =>
    api.get<RouteEstimate>(`/api/organization/blueprints/${id}/estimate${priority ? `?priority=${priority}` : ''}`),
  /** Refused with 409 and the names of the blueprints that still use this one. */
  archiveBlueprint: (id: string) => api.post<void>(`/api/organization/blueprints/${id}/archive`),
  /** The metro map: a line for each published blueprint, its stations, and the open jobs the person may see at them. */
  panel: () => api.get<OrgPanel>('/api/organization/panel'),
  /** "Where work waits": per stage, the last 30 days. 403 without the insights permission. */
  insights: () => api.get<OrgInsights>('/api/organization/insights'),
  /** The draft over recent finished jobs, beside what really happened. Writes nothing. */
  replay: (id: string) => api.post<ReplayResult>(`/api/organization/blueprints/${id}/replay`),
  blueprintVersions: (id: string) => api.get<BlueprintVersion[]>(`/api/organization/blueprints/${id}/versions`),
  blueprintUsedBy: (id: string) => api.get<UsedBy[]>(`/api/organization/blueprints/${id}/used-by`),

  updateSettings: (body: SettingsInput) => api.put<OrgSettings>('/api/organization/settings', body),

  templates: () => api.get<TemplateListing>('/api/organization/templates'),
  installTemplate: (key: string, mode: InstallMode) => api.post<InstallReport>(`/api/organization/templates/${key}/install`, { mode }),
  /** Reads a file of people. With `apply` false it only says what would change; it never sends an invitation either way. */
  importPeople: (csv: string, apply: boolean) => api.post<ImportResult>('/api/organization/import', { csv, apply }),
  /** Asks every planned person to join, in the background and within the hourly limit. Needs a fresh password. */
  invitePlanned: () => api.post<InviteProgress>('/api/organization/import/invite-planned'),
  invitePlannedProgress: () => api.get<InviteProgress>('/api/organization/import/invite-planned'),

  repeats: (blueprintId: string) => api.get<BlueprintRepeat[]>(`/api/organization/blueprints/${blueprintId}/repeats`),
  createRepeat: (blueprintId: string, body: RepeatInput) => api.post<BlueprintRepeat>(`/api/organization/blueprints/${blueprintId}/repeats`, body),
  updateRepeat: (blueprintId: string, id: string, body: RepeatInput) => api.put<BlueprintRepeat>(`/api/organization/blueprints/${blueprintId}/repeats/${id}`, body),
  deleteRepeat: (blueprintId: string, id: string) => api.delete<void>(`/api/organization/blueprints/${blueprintId}/repeats/${id}`),

  holidays: () => api.get<OrgHoliday[]>('/api/organization/settings/holidays'),
  addHoliday: (body: { day: string; name: string }) => api.post<OrgHoliday>('/api/organization/settings/holidays', body),
  removeHoliday: (id: string) => api.delete<void>(`/api/organization/settings/holidays/${id}`),

  /** What a leave would do, before it is saved. For someone else, needs the seats permission. */
  awayPreview: (body: AwayPreviewInput) => api.post<AwayPreview>('/api/organization/away-preview', body),
  /** Another member's out-of-office; for the person's own, `myAway`. */
  memberAway: (userId: string) => api.get<AwayView>(`/api/organization/members/${userId}/away`),
  setMemberAway: (userId: string, body: AwayInput) => api.put<AwayView>(`/api/organization/members/${userId}/away`, body),
  myAway: (workspaceId: string) => api.get<AwayView>(`/api/me/org-profile/${workspaceId}`),
  setMyAway: (workspaceId: string, body: AwayInput) => api.put<AwayView>(`/api/me/org-profile/${workspaceId}`, body),

  jobs: (f: JobFilter) => {
    const q = new URLSearchParams({ status: f.status, limit: String(f.limit ?? 50), offset: String(f.offset ?? 0) })
    if (f.blueprintId) q.set('blueprintId', f.blueprintId)
    if (f.mine) q.set('mine', 'true')
    if (f.q?.trim()) q.set('q', f.q.trim())
    return api.get<JobPage>(`/api/organization/jobs?${q}`)
  },
  /** A job the person may not see answers 404, as if it were not there. */
  job: (id: string) => api.get<JobView>(`/api/organization/jobs/${id}`),
  postJob: (body: PostJobInput) => api.post<JobView>('/api/organization/jobs', body),
  /** Priority, wanted-by, or cancel with a reason. */
  updateJob: (id: string, body: UpdateJobInput) => api.put<JobView>(`/api/organization/jobs/${id}`, body),
  resendJob: (id: string, body: { title: string; brief: string; startValues: Record<string, unknown> }) =>
    api.post<JobView>(`/api/organization/jobs/${id}/resend`, body),
  reassignStage: (id: string, runId: string, seatId: string) =>
    api.post<JobView>(`/api/organization/jobs/${id}/stages/${runId}/reassign`, { seatId }),
  comment: (id: string, body: { body: string; stageRunId?: string | null; mentions?: string[] }) =>
    api.post<JobView>(`/api/organization/jobs/${id}/comments`, body),
  attachFile: (id: string, fileId: string, stageRunId?: string | null) =>
    api.post<JobView>(`/api/organization/jobs/${id}/files`, { fileId, stageRunId: stageRunId ?? null }),
  addParticipant: (id: string, userId: string) => api.post<JobView>(`/api/organization/jobs/${id}/participants`, { userId }),
  removeParticipant: (id: string, userId: string) => api.delete<JobView>(`/api/organization/jobs/${id}/participants/${userId}`),
  /** A finished ad-hoc job, copied into a draft blueprint (one stage for each pass). Nothing is published. */
  jobToBlueprint: (id: string, body: { name?: string; ownerUnitId?: string }) =>
    api.post<BlueprintDetail>(`/api/organization/jobs/${id}/to-blueprint`, { kind: 'team', ...body }),
  unitNotes: (unitId: string) => api.get<UnitNotePage>(`/api/organization/units/${unitId}/notes`),
  addUnitNote: (unitId: string, body: string) => api.post<UnitNote>(`/api/organization/units/${unitId}/notes`, { body }),
  deleteUnitNote: (unitId: string, noteId: string) => api.delete<void>(`/api/organization/units/${unitId}/notes/${noteId}`),
  unitQueue: (unitId: string) => api.get<QueueItem[]>(`/api/organization/units/${unitId}/queue`),
}

/** The stage actions on one job, inside the organization account. */
export function orgStageApi(jobId: string): StageApi {
  const at = (runId: string, action: string) => `/api/organization/jobs/${jobId}/stages/${runId}/${action}`
  return {
    passOn: (runId, to, note) => api.post<JobView>(at(runId, 'pass-on'), { ...to, note }),
    start: runId => api.post<JobView>(at(runId, 'start')),
    claim: runId => api.post<JobView>(at(runId, 'claim')),
    release: runId => api.post<JobView>(at(runId, 'release')),
    saveDraft: (runId, returns) => api.put<JobView>(at(runId, 'draft'), { returns }),
    handBack: (runId, returns) => api.post<JobView>(at(runId, 'hand-back'), { returns }),
    sendBack: (runId, target, reason) => api.post<JobView>(at(runId, 'send-back'), { target, reason }),
    decide: (runId, decision, comment, sendBackTo) => api.post<JobView>(at(runId, 'decide'), { decision, comment, sendBackTo }),
    askHelp: (runId, message) => api.post<JobView>(at(runId, 'ask-help'), { message }),
  }
}

/** Not a server permission: added to `access/me` while Organization mode is on, so its tabs show. */
export const ORG_MODE_MARK = 'org_mode'
