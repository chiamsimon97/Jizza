/**
 * React Query keys for Organization Blueprints: ['organization', workspaceId, area]. The account is in
 * every key so a switch of account never shows another account's chart; a change invalidates the
 * whole account with `workspace(id)`.
 */
export const orgKeys = {
  all: ['organization'] as const,
  workspace: (ws: string | undefined) => ['organization', ws ?? 'none'] as const,
  status: (ws: string | undefined) => ['organization', ws ?? 'none', 'status'] as const,
  access: (ws: string | undefined) => ['organization', ws ?? 'none', 'access'] as const,
  person: (ws: string | undefined, userId: string) => ['organization', ws ?? 'none', 'access', userId] as const,
  tree: (ws: string | undefined) => ['organization', ws ?? 'none', 'tree'] as const,
  settings: (ws: string | undefined) => ['organization', ws ?? 'none', 'settings'] as const,
  blueprints: (ws: string | undefined) => ['organization', ws ?? 'none', 'blueprints'] as const,
  blueprintLists: (ws: string | undefined) => ['organization', ws ?? 'none', 'blueprints', 'list'] as const,
  blueprintList: (ws: string | undefined, archived: boolean) => ['organization', ws ?? 'none', 'blueprints', 'list', archived] as const,
  blueprint: (ws: string | undefined, id: string) => ['organization', ws ?? 'none', 'blueprints', id] as const,
  versions: (ws: string | undefined, id: string) => ['organization', ws ?? 'none', 'blueprints', id, 'versions'] as const,
  usedBy: (ws: string | undefined, id: string) => ['organization', ws ?? 'none', 'blueprints', id, 'used-by'] as const,
}
