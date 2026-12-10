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

/** One of an organization's locked rules: what it covers ("*:send", a tool or "*") and the rule. */
export interface OrgRule { toolRef: string; rule: 'allow' | 'ask' | 'jizza' | 'deny' }

/** A connection an organization lends the person, for its Jobs (Organization mode). */
export interface LentToMe {
  orgId: string
  orgName: string
  kind: 'mcp' | 'api'
  sourceId: string
  sourceName: string
  method: string
  tools: string[]
  askFirst: boolean
  /** Who in the organization lent it. */
  lentBy: string[]
  /** The positions it is lent through, or "Everyone". */
  through: string[]
  /** The person's agents that may use it. */
  agentIds: string[]
  /** False until the person chooses: then only their Jizza may use it. */
  chosen: boolean
  orgRules: OrgRule[]
}

export const lentApi = {
  mine: () => api.get<LentToMe[]>('/api/apps/lent'),
  chooseAgents: (l: Pick<LentToMe, 'orgId' | 'kind' | 'sourceId'>, agentIds: string[]) =>
    api.put<LentToMe>('/api/apps/lent/agents', { orgId: l.orgId, kind: l.kind, sourceId: l.sourceId, agentIds }),
}

/**
 * The state of a way into an app in plain words (Blueprint 14.2): connected, connected but no agent
 * uses it, restricted by the organization, not working right now, or not connected.
 */
export type WayState = 'connected' | 'unused' | 'restricted' | 'down' | 'none'

export const WAY_STATE: Record<WayState, { label: string; variant: 'success' | 'warning' | 'danger' | 'default' | 'info' }> = {
  connected: { label: 'Connected', variant: 'success' },
  unused: { label: 'Connected, but no agent uses it', variant: 'info' },
  restricted: { label: 'Restricted by your organization', variant: 'danger' },
  down: { label: 'Not working right now', variant: 'warning' },
  none: { label: 'Not connected', variant: 'default' },
}

/** A lent app's state: restricted when the organization never lets anything through, unused with no agent. */
export function lentState(l: LentToMe): WayState {
  if (l.orgRules.some((r) => r.rule === 'deny' && (r.toolRef === '*' || r.toolRef === ''))) return 'restricted'
  return l.agentIds.length === 0 ? 'unused' : 'connected'
}
