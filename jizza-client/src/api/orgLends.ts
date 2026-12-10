import { api } from '@/lib/api'

/** Organization mode, phase 3: the organization's connections lent to job titles. */
export type LendKind = 'mcp' | 'api'

export interface LendSourceTool { name: string; label: string; sideEffecting: boolean }

export interface LendSource {
  kind: LendKind
  id: string
  name: string
  address: string | null
  ready: boolean
  tools: LendSourceTool[]
}

export interface Lend {
  id: string
  kind: LendKind
  sourceId: string
  sourceName: string
  positionId: string | null
  positionName: string
  /** Empty: every switched-on tool. */
  tools: string[]
  askFirst: boolean
  lentByName: string | null
  createdAt: string
  sourceMissing: boolean
}

export interface LendOverview {
  canLend: boolean
  lends: Lend[]
  sources: LendSource[]
  positions: { id: string; name: string }[]
}

export interface LendRequest {
  kind: LendKind
  sourceId: string
  positionId: string | null
  tools: string[]
  askFirst: boolean
}

export const orgLendsApi = {
  overview: () => api.get<LendOverview>('/api/organization/lends'),
  lend: (r: LendRequest) => api.post<Lend>('/api/organization/lends', r),
  takeBack: (id: string) => api.delete<void>(`/api/organization/lends/${id}`),
}

/** Plain words for what a lend covers. */
export function lendSummary(l: Pick<Lend, 'tools' | 'askFirst'>): string {
  const what = l.tools.length === 0 ? 'Every switched-on tool' : l.tools.join(', ')
  return `${what}. ${l.askFirst ? 'The person approves each change first.' : 'Changes run under the person’s own rules.'}`
}

/** How the organization's Jobs reached apps lately (Organization mode, phase 5). */
export interface ReachSummary {
  days: number
  jobs: number
  byMethod: Record<string, number>
  apps: { app: string; method: string; calls: number }[]
  lentUses: number
  lentFailures: number
}

export const reachSummaryApi = {
  get: (days = 7) => api.get<ReachSummary>(`/api/organization/reach-summary?days=${days}`),
}
