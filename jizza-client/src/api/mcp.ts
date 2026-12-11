import { api } from '@/lib/api'
import type { ActionType, McpCatalog, McpServer, McpServerInput, ToolRunResult } from '@/types'

const base = (id: string) => `/api/mcp-servers/${id}`

/** Remote MCP servers added as connectors: their sign-in, tools and agents. */
export const mcpApi = {
  list: () => api.get<McpServer[]>('/api/mcp-servers'),
  /** Ready-made servers to install with one click. */
  catalog: () => api.get<McpCatalog>('/api/mcp-servers/catalog'),
  get: (id: string) => api.get<McpServer>(base(id)),
  create: (body: McpServerInput) => api.post<McpServer>('/api/mcp-servers', body),
  update: (id: string, body: McpServerInput) => api.patch<McpServer>(base(id), body),
  remove: (id: string) => api.delete<void>(base(id)),
  refresh: (id: string) => api.post<McpServer>(`${base(id)}/refresh`),
  updateTool: (id: string, tool: string, body: { enabled?: boolean; actionType?: ActionType }) =>
    api.patch<McpServer>(`${base(id)}/tools/${encodeURIComponent(tool)}`, body),
  /** Asks for step-up. The review after adding a server: several tools' types at once. */
  updateToolTypes: (id: string, types: Record<string, ActionType>) =>
    api.put<McpServer>(`${base(id)}/tool-types`, { types }),
  testTool: (id: string, tool: string, args: unknown) =>
    api.post<ToolRunResult>(`${base(id)}/tools/${encodeURIComponent(tool)}/test`, args ?? {}),
  authorize: (id: string) => api.post<{ url: string }>(`${base(id)}/authorize`),
  signOut: (id: string) => api.post<McpServer>(`${base(id)}/sign-out`),
}

/** G27: a "when something new arrives" check on one of an MCP server's reading tools. */
export interface McpTrigger {
  id: string
  serverId: string
  serverName: string
  label: string
  tool: string
  arguments: Record<string, unknown>
  itemsPath?: string | null
  idField?: string | null
  pollIntervalMinutes: number
  enabled: boolean
  lastPolledAt?: string | null
  lastError?: string | null
  lastFound: number
  workflowIds: string[]
}
export interface McpTriggerInput {
  serverId?: string
  label?: string
  tool?: string
  arguments?: Record<string, unknown>
  itemsPath?: string
  idField?: string
  pollIntervalMinutes?: number
  enabled?: boolean
}
export interface McpTriggerCheck { ok: boolean; error?: string | null; items: number; fresh: number; sample: unknown[]; runsStarted: number }

export const mcpTriggersApi = {
  list: () => api.get<McpTrigger[]>('/api/mcp-triggers'),
  create: (body: McpTriggerInput) => api.post<McpTrigger>('/api/mcp-triggers', body),
  update: (id: string, body: McpTriggerInput) => api.patch<McpTrigger>(`/api/mcp-triggers/${id}`, body),
  remove: (id: string) => api.delete<void>(`/api/mcp-triggers/${id}`),
  test: (id: string) => api.post<McpTriggerCheck>(`/api/mcp-triggers/${id}/test`),
}
