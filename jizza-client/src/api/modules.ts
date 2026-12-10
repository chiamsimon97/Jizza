import { api } from '@/lib/api'
import type { PageDef, Row, Source, Theme } from '@/modules/types'

/** The Module Builder (M4): pages a person builds inside one of their agents' areas. */

export interface PageSummary {
  slug: string
  title: string
  position: number
  published: boolean
  publishedVersion: number
  publishedAt: string | null
  /** The draft differs from what is published (or nothing is published yet). */
  draftChanged: boolean
}

export type OrgStatus = 'pending' | 'approved' | 'rejected' | null

export interface ModuleView {
  id: string
  agentId: string
  agentName: string
  agentKey: string | null
  name: string
  icon: string | null
  theme: Theme
  orgId: string | null
  orgName: string | null
  orgStatus: OrgStatus
  orgNote: string | null
  builtBy: 'user' | 'jizza'
  mine: boolean
  ownerName: string | null
  pages: PageSummary[]
  updatedAt: string
}

export interface ModulesList { mine: ModuleView[]; shared: ModuleView[] }

export interface PageView {
  moduleId: string
  slug: string
  title: string
  canEdit: boolean
  draft: PageDef | null
  published: PageDef | null
  publishedVersion: number
  publishedAt: string | null
  updatedAt: string
  module: ModuleView
}

export interface VersionView { version: number; publishedAt: string; current: boolean }

export interface OrgReview { module: ModuleView; requestedBy: string; requestedAt: string; note: string | null }

export interface DataResult { componentId: string; rows: Row[]; fetchedAt: string; cached: boolean; error: string | null }

export interface ActionResult {
  status: 'done' | 'confirm' | 'blocked'
  message: string
  /** READ, DRAFT, CREATE, UPDATE, DELETE, SEND or MONEY. */
  risk: string
  sent: Record<string, unknown> | null
  output: unknown
  runId: string | null
}

export interface ToolOption { name: string; label: string; description: string | null; actionType: string; reads: boolean; inputSchema?: unknown }
export interface McpSource { serverId: string; name: string; slug: string; ready: boolean; tools: ToolOption[] }
export interface ApiAction { actionId: string; name: string; label: string; description: string | null; reads: boolean }
export interface ApiSource { serviceId: string; name: string; actions: ApiAction[] }
export interface RecordTypeRef { id: string; name: string; storesRows: boolean; rows: number }
export interface WorkflowRef { id: string; name: string }
export interface Sources { mcp: McpSource[]; api: ApiSource[]; recordTypes: RecordTypeRef[]; workflows: WorkflowRef[] }

export interface FieldGuess { name: string; label: string; kind: string; format: string; tags: string[] }
export interface Preview { rows: Row[]; fields: FieldGuess[]; lists: { path: string; count: number }[]; path: string; fetchedAt: string; truncated: boolean }

export type FieldKind = 'text' | 'longtext' | 'number' | 'money' | 'percent' | 'date' | 'datetime' | 'boolean' | 'choice'
  | 'email' | 'url' | 'phone' | 'reference' | 'list' | 'object' | 'empty'

export interface RecordField {
  name: string
  label: string
  kind: FieldKind
  required?: boolean
  unit?: string
  currency?: string
  meaning?: string
  format?: string
  options?: string[]
  tags?: string[]
}

export interface RecordType {
  id: string
  agentId: string
  agentName: string
  name: string
  description: string | null
  fields: RecordField[]
  keyFields: string[]
  tags: string[]
  classification: 'PUBLIC' | 'INTERNAL' | 'CONFIDENTIAL' | 'RESTRICTED'
  source: unknown
  storesRows: boolean
  rows: number
  updatedAt: string
}

export interface SaveRecordType {
  agentId?: string
  name?: string
  description?: string | null
  fields?: RecordField[]
  keyFields?: string[]
  tags?: string[]
  classification?: RecordType['classification']
  storesRows?: boolean
}

export interface CreateModule {
  agentId: string
  name: string
  icon?: string | null
  theme?: Theme
  firstPage?: string
  definition?: PageDef
}

const page = (moduleId: string, slug: string) => `/api/modules/${moduleId}/pages/${encodeURIComponent(slug)}`

export interface ToolPick { serverId: string; tool: string }
export interface GenerateRequest { agentId?: string; moduleId?: string; slug?: string; prompt: string; tools?: ToolPick[] }
export interface Wire { componentId: string; title: string; kind: string; role: 'reads' | 'sends'; serverName: string; tool: string; fields: string[] }
export interface GenerateResult {
  moduleId: string; slug: string; title: string; link: string; changed: boolean
  notes: string[]; wires: Wire[]; notReadyToKeep: string | null
}
export interface ToolUse {
  kind: 'mcp' | 'api' | 'records' | 'workflow' | 'record'; serverId: string | null; tool: string | null; target: string | null
  moduleId: string; moduleName: string; slug: string; pageTitle: string; componentId: string; componentTitle: string
  role: 'reads' | 'sends'; actionLabel: string | null; fields: string[]
}

export const modulesApi = {
  status: () => api.get<{ enabled: boolean }>('/api/modules/status'),
  list: (agentId?: string) => api.get<ModulesList>(`/api/modules${agentId ? `?agentId=${agentId}` : ''}`),
  get: (id: string) => api.get<ModuleView>(`/api/modules/${id}`),
  create: (body: CreateModule) => api.post<ModuleView>('/api/modules', body),
  update: (id: string, body: { name?: string; icon?: string | null; theme?: Theme; position?: number }) =>
    api.patch<ModuleView>(`/api/modules/${id}`, body),
  remove: (id: string) => api.delete<void>(`/api/modules/${id}`),

  addPage: (id: string, body: { title: string; draft?: PageDef }) => api.post<PageView>(`/api/modules/${id}/pages`, body),
  page: (id: string, slug: string) => api.get<PageView>(page(id, slug)),
  savePage: (id: string, slug: string, body: { title?: string; position?: number; draft?: PageDef }) =>
    api.patch<PageView>(page(id, slug), body),
  removePage: (id: string, slug: string) => api.delete<void>(page(id, slug)),
  publish: (id: string, slug: string) => api.post<PageView>(`${page(id, slug)}/publish`, {}),
  versions: (id: string, slug: string) => api.get<VersionView[]>(`${page(id, slug)}/versions`),
  restore: (id: string, slug: string, version: number) =>
    api.post<PageView>(`${page(id, slug)}/versions/${version}/restore`, {}),

  data: (id: string, slug: string, body: { componentId: string; draft?: boolean; filters?: Record<string, unknown>; fresh?: boolean }) =>
    api.post<DataResult>(`${page(id, slug)}/data`, body),
  act: (id: string, slug: string, body: {
    componentId: string; actionId: string; row?: Row | null; form?: Record<string, unknown> | null;
    rows?: Row[] | null; filters?: Record<string, unknown>; draft?: boolean; confirmed?: boolean
  }) => api.post<ActionResult>(`${page(id, slug)}/actions`, body),

  requestOrg: (id: string, orgId: string, note?: string) => api.post<ModuleView>(`/api/modules/${id}/org`, { orgId, note }),
  leaveOrg: (id: string) => api.delete<ModuleView>(`/api/modules/${id}/org`),
  reviews: () => api.get<OrgReview[]>('/api/modules/org-reviews'),
  review: (id: string, approve: boolean, note?: string) =>
    api.post<ModuleView>(`/api/modules/org-reviews/${id}`, { approve, note }),

  sources: () => api.get<Sources>('/api/modules/sources'),
  generate: (body: GenerateRequest) => api.post<GenerateResult>('/api/modules/generate', body),
  toolUses: () => api.get<ToolUse[]>('/api/modules/tool-uses'),
  preview: (source: Source) => api.post<Preview>('/api/modules/sources/preview', { source }),
}

export const recordTypesApi = {
  list: () => api.get<RecordType[]>('/api/record-types'),
  get: (id: string) => api.get<RecordType>(`/api/record-types/${id}`),
  create: (body: SaveRecordType) => api.post<RecordType>('/api/record-types', body),
  update: (id: string, body: SaveRecordType) => api.put<RecordType>(`/api/record-types/${id}`, body),
  remove: (id: string) => api.delete<void>(`/api/record-types/${id}`),
  rows: (id: string) => api.get<Row[]>(`/api/record-types/${id}/rows`),
  addRow: (id: string, row: Row) => api.post<Row>(`/api/record-types/${id}/rows`, row),
  updateRow: (id: string, rowId: string, row: Row) => api.patch<Row>(`/api/record-types/${id}/rows/${rowId}`, row),
  removeRow: (id: string, rowId: string) => api.delete<void>(`/api/record-types/${id}/rows/${rowId}`),
}
