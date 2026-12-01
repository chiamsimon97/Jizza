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
  health: (ws: string | undefined, id: string) => ['organization', ws ?? 'none', 'blueprints', id, 'health'] as const,
  panel: (ws: string | undefined) => ['organization', ws ?? 'none', 'panel'] as const,
  insights: (ws: string | undefined) => ['organization', ws ?? 'none', 'insights'] as const,
  holidays: (ws: string | undefined) => ['organization', ws ?? 'none', 'settings', 'holidays'] as const,
  templates: (ws: string | undefined) => ['organization', ws ?? 'none', 'templates'] as const,
  invitePlanned: (ws: string | undefined) => ['organization', ws ?? 'none', 'import', 'invite-planned'] as const,
  repeats: (ws: string | undefined, id: string) => ['organization', ws ?? 'none', 'blueprints', id, 'repeats'] as const,
  unitNotes: (ws: string | undefined, unitId: string) => ['organization', ws ?? 'none', 'unit-notes', unitId] as const,
  away: (ws: string | undefined, userId: string) => ['organization', ws ?? 'none', 'away', userId] as const,
  jobs: (ws: string | undefined) => ['organization', ws ?? 'none', 'jobs'] as const,
  jobLists: (ws: string | undefined) => ['organization', ws ?? 'none', 'jobs', 'list'] as const,
  jobList: (ws: string | undefined, filter: unknown) => ['organization', ws ?? 'none', 'jobs', 'list', filter] as const,
  job: (ws: string | undefined, id: string) => ['organization', ws ?? 'none', 'jobs', id] as const,
}

/**
 * My work lives in the Individual account and names each shared account in the path, so its keys do not
 * carry the active account: `['org-work', …]`.
 */
export const workKeys = {
  all: ['org-work'] as const,
  status: ['org-work', 'status'] as const,
  list: ['org-work', 'list'] as const,
  job: (workspaceId: string, jobId: string) => ['org-work', 'job', workspaceId, jobId] as const,
}

/** "Whose memory is whose" is the person's own, across accounts: `['org-memory']`. */
export const memoryKeys = {
  all: ['org-memory'] as const,
}
