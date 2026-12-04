import { api } from '@/lib/api'

/** One stored row of Cato's Work record, camelCase as the server sends it. */
export type CatoRow = Record<string, unknown> & { id: string; source?: string; sourceRef?: string | null; createdAt?: string }

export type CatoFieldType = 'text' | 'enum' | 'date' | 'month' | 'int' | 'money' | 'bool' | 'url' | 'list' | 'ref'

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

export interface CatoHome {
  profile: CatoRow | Record<string, unknown>
  currentJobs: CatoRow[]
  experienceMonths: number
  topSkills: CatoRow[]
  expiringCertifications: (CatoRow & { daysLeft: number })[]
  counts: { positions: number; education: number; skills: number; certifications: number }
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
  value: number | boolean
  defaultValue: number | boolean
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
  putConfig: (key: string, value: number | boolean) => api.put<CatoConfigItem>(`/api/cato/config/${encodeURIComponent(key)}`, { value }),
  resetConfig: (key: string) => api.delete<CatoConfigItem>(`/api/cato/config/${encodeURIComponent(key)}`),
}
