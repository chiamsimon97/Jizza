import { api } from '@/lib/api'

/** A way Jizza reaches an app, in the order it tries them. */
export type ReachMethod = 'MCP' | 'API' | 'RPA'

export interface ReachWay {
  method: ReachMethod
  kind: 'mcp' | 'api' | 'recording'
  ref: string
  name: string
  address: string | null
  ready: boolean
  count: number
  runRef: string | null
}

export interface ReachPin { method: ReachMethod; only: boolean }

export interface ReachApp {
  key: string
  name: string
  ways: ReachWay[]
  /** The ready ways in the order Jizza tries them. */
  order: ReachMethod[]
  chosen: ReachMethod | null
  pin: ReachPin | null
}

export interface RpaAgent { id: string; name: string; platform: string; online: boolean }

export interface ReachInventory { apps: ReachApp[]; rpaAgents: RpaAgent[] }

export const METHOD_LABEL: Record<ReachMethod, string> = {
  MCP: 'MCP connector',
  API: 'API connector',
  RPA: 'RPA agent',
}

export const appReachApi = {
  list: () => api.get<ReachInventory>('/api/apps'),
  pin: (key: string, method: ReachMethod, only: boolean) =>
    api.put<ReachApp>(`/api/apps/${encodeURIComponent(key)}/pin`, { method, only }),
  clear: (key: string) => api.delete<ReachInventory>(`/api/apps/${encodeURIComponent(key)}/pin`),
}

/** Plain words for a paired RPA agent's kind. */
export function rpaKind(platform: string): string {
  switch (platform) {
    case 'browser': return 'Browser extension'
    case 'windows': return 'Windows agent'
    case 'macos': return 'Mac agent'
    case 'android': return 'Android phone'
    case 'ios': return 'iPhone'
    default: return 'Device'
  }
}

/** A connection an organization lends the person, for its Jobs (Organization mode). */
export interface LentToMe {
  orgId: string
  orgName: string
  sourceName: string
  method: string
  tools: string[]
  askFirst: boolean
}

export const lentApi = {
  mine: () => api.get<LentToMe[]>('/api/apps/lent'),
}
