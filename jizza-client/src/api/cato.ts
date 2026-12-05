import { api } from '@/lib/api'

/** One stored row of Cato's Work record, camelCase as the server sends it. */
export type CatoRow = Record<string, unknown> & { id: string; source?: string; sourceRef?: string | null; createdAt?: string }

export type CatoFieldType = 'text' | 'enum' | 'date' | 'month' | 'int' | 'money' | 'bool' | 'url' | 'list' | 'ref' | 'datetime'

export interface CatoFieldDef {
  name: string
  label: string
  type: CatoFieldType
  required: boolean
  max?: number
  values?: string[]
}

export interface CatoFormDef {
  label: string
  noun: string
  single: boolean
  fields: CatoFieldDef[]
}

/** The lists of the Work record, by the path the API uses. */
export type CatoPath = 'profile' | 'positions' | 'compensation' | 'education' | 'skills' | 'certifications'
  | 'projects' | 'achievements' | 'goals' | 'goal-milestones' | 'goal-checkins' | 'learning' | 'reviews'
  | 'contacts' | 'applications' | 'application-events' | 'cv-versions' | 'documents' | 'contact-touches' | 'meetings'

export interface CatoImportRow { key: string; kind: string; label: string; keep: boolean; inRecord?: boolean; values: Record<string, unknown> }

export interface CatoImport {
  id: string
  kind: 'linkedin' | 'cv_file' | 'json_resume'
  filename?: string
  status: 'review' | 'saved' | 'discarded'
  rows: CatoImportRow[]
  notes: string[]
  result?: { saved: number; updated: number; same: number; skipped: number; problems: string[] } | null
}

export interface ActionItem { id: string; text: string; due?: string; done: boolean; taskId?: string }

export interface MeetingPrep {
  meeting: { id: string; title: string; startsAt: string }
  people: { name: string; known: boolean; contactId?: string; company?: string; role?: string; relation?: string; lastContactOn?: string; lastNote?: { on?: string; note: string } }[]
  openActionItems: { text: string; from: string; due?: string }[]
  project?: { name: string; role?: string; outcome?: string }
}

/** A CV version's content: lines copied from the record (spec 5.3), edited by the user. */
export interface CvContent {
  header?: { headline?: string; location?: string; links?: string[]; languages?: string[] }
  summary?: string
  experience?: { positionId?: string; employer: string; title: string; from?: string; to?: string; location?: string; bullets: string[] }[]
  projects?: { projectId?: string; name: string; role?: string; outcome?: string; description?: string; skills?: string[] }[]
  achievements?: { achievementId?: string; title: string; metricText?: string; onDate?: string }[]
  skills?: string[]
  education?: { institute: string; degree?: string; field?: string; startYear?: number; endYear?: number; gradeText?: string }[]
  certifications?: { name: string; issuer?: string; issuedOn?: string; expiresOn?: string }[]
  match?: JobMatch
}

export interface JobMatch {
  backed: { item: string; by: string[] }[]
  notBacked: string[]
  rule: string
}

export interface StarStory {
  from: 'project' | 'achievement'
  id: string
  title: string
  situation: string
  task: string
  action: string
  result: string
  skills?: string[]
}

export interface InterviewPrep {
  application: { id: string; company: string; role: string; stage: string | null }
  match?: JobMatch
  noDescription?: string
  stories: StarStory[]
  rounds: { kind: string; onDate?: string; stage?: string; roundName?: string; interviewer?: string; mode?: string; prepNotes?: string; outcome?: string }[]
  people: { id: string; name: string; company?: string; role?: string; relation?: string }[]
  rule: string
}

export interface CatoHome {
  profile: CatoRow | Record<string, unknown>
  currentJobs: CatoRow[]
  experienceMonths: number
  topSkills: CatoRow[]
  expiringCertifications: (CatoRow & { daysLeft: number })[]
  counts: { positions: number; education: number; skills: number; certifications: number }
  openApplications?: Record<string, number>
  nextMeetings?: { id: string; title: string; startsAt: string }[]
  setup: { hidden: boolean; steps: { key: 'profile' | 'experience' | 'skills' | 'certifications'; done: boolean }[] }
}

/** A Work form Cato put in the chat; Save posts it to the list (or the row) itself. */
export interface CatoFormCardData {
  id: string
  path: CatoPath
  noun: string
  title: string
  intro?: string
  rowId?: string
  single?: boolean
  values: Record<string, unknown>
  fields: CatoFieldDef[]
}

export interface SkillsMapEntry {
  name: string
  skillId: string | null
  level?: string | null
  top?: boolean
  months: number
  years: number
  lastUsed?: string
  evidence: { kind: 'position' | 'project' | 'certification' | 'learning'; id: string; label: string }[]
  noEvidence: boolean
}

export interface GoalGap {
  goal: CatoRow
  needLevel: string
  have: number
  total: number
  skills: { name: string; state: 'have' | 'partial' | 'missing'; level: string | null; months: number; learning: { id: string; title: string; status: string }[] }[]
}

export interface AppraisalPack {
  from: string
  to: string
  achievements: CatoRow[]
  projects: CatoRow[]
  certifications: CatoRow[]
  learning: CatoRow[]
  feedback: CatoRow[]
  goalsMet: CatoRow[]
  text: string
}

export interface CatoConfigItem {
  key: string
  label: string
  value: number | boolean | string
  defaultValue: number | boolean | string
  changed: boolean
}

const list = (path: CatoPath) => `/api/cato/${path}`

/**
 * Cato's Work page (spec 4). Every /api/cato path answers 404 while the server's professional
 * switch is off.
 */
export const catoApi = {
  status: () => api.get<{ enabled: boolean }>('/api/cato/status'),
  forms: () => api.get<Record<CatoPath, CatoFormDef>>('/api/cato/forms'),
  home: () => api.get<CatoHome>('/api/cato/home'),
  profile: () => api.get<CatoRow>('/api/cato/profile'),
  saveProfile: (body: Record<string, unknown>) => api.put<CatoRow>('/api/cato/profile', body),
  setupMarks: (body: Record<string, boolean>) => api.put<CatoHome>('/api/cato/setup-marks', body),
  list: (path: CatoPath) => api.get<CatoRow[]>(list(path)),
  create: (path: CatoPath, body: Record<string, unknown>) => api.post<CatoRow>(list(path), body),
  update: (path: CatoPath, id: string, body: Record<string, unknown>) =>
    api.patch<CatoRow>(`${list(path)}/${encodeURIComponent(id)}`, body),
  remove: (path: CatoPath, id: string) => api.delete<void>(`${list(path)}/${encodeURIComponent(id)}`),
  skillsMap: () => api.get<{ skills: SkillsMapEntry[] }>('/api/cato/skills-map'),
  gap: (goalId: string) => api.get<GoalGap>(`/api/cato/goals/${encodeURIComponent(goalId)}/gap`),
  appraisal: (from: string, to: string) =>
    api.get<AppraisalPack>(`/api/cato/appraisal?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`),
  config: () => api.get<CatoConfigItem[]>('/api/cato/config'),
  putConfig: (key: string, value: number | boolean | string) => api.put<CatoConfigItem>(`/api/cato/config/${encodeURIComponent(key)}`, { value }),
  buildCv: (body: { name?: string; target?: string; description?: string }) => api.post<CatoRow>('/api/cato/cv-versions/build', body),
  saveCv: (id: string, content: CvContent) => api.put<CatoRow>(`/api/cato/cv-versions/${encodeURIComponent(id)}/content`, content),
  cvText: (id: string) => api.get<{ text: string }>(`/api/cato/cv-versions/${encodeURIComponent(id)}/text`),
  prep: (applicationId: string) => api.get<InterviewPrep>(`/api/cato/applications/${encodeURIComponent(applicationId)}/prep`),
  uploadDocument: (file: File, details: Record<string, unknown>) => {
    const form = new FormData()
    form.append('file', file)
    form.append('details', JSON.stringify(details))
    return api.upload<CatoRow>('/api/cato/documents', form)
  },
  syncMeetings: () => api.post<{ calendars: number; added: number; updated: number; problems: string[] }>('/api/cato/meetings/sync', {}),
  meetingPrep: (id: string) => api.get<MeetingPrep>(`/api/cato/meetings/${encodeURIComponent(id)}/prep`),
  addActionItem: (id: string, body: { text: string; due?: string }) => api.post<CatoRow>(`/api/cato/meetings/${encodeURIComponent(id)}/action-items`, body),
  updateActionItem: (id: string, itemId: string, body: Partial<ActionItem>) =>
    api.patch<CatoRow>(`/api/cato/meetings/${encodeURIComponent(id)}/action-items/${encodeURIComponent(itemId)}`, body),
  removeActionItem: (id: string, itemId: string) => api.delete<CatoRow>(`/api/cato/meetings/${encodeURIComponent(id)}/action-items/${encodeURIComponent(itemId)}`),
  actionItemTask: (id: string, itemId: string) => api.post<CatoRow>(`/api/cato/meetings/${encodeURIComponent(id)}/action-items/${encodeURIComponent(itemId)}/task`, {}),
  startImport: (kind: CatoImport['kind'], file: File, connections: boolean) => {
    const form = new FormData()
    form.append('file', file)
    form.append('kind', kind)
    form.append('connections', String(connections))
    return api.upload<CatoImport>('/api/cato/imports', form)
  },
  importRow: (id: string, key: string, body: { keep?: boolean; values?: Record<string, unknown> }) =>
    api.patch<CatoImport>(`/api/cato/imports/${encodeURIComponent(id)}/rows/${encodeURIComponent(key)}`, body),
  saveImport: (id: string) => api.post<CatoImport>(`/api/cato/imports/${encodeURIComponent(id)}/save`, {}),
  discardImport: (id: string) => api.delete<CatoImport>(`/api/cato/imports/${encodeURIComponent(id)}`),
  exportUrl: (what: 'json-resume' | 'full') => `/api/cato/export/${what}`,
  documentUrl: (id: string) => `/api/cato/documents/${encodeURIComponent(id)}/file`,
  resetConfig: (key: string) => api.delete<CatoConfigItem>(`/api/cato/config/${encodeURIComponent(key)}`),
}
