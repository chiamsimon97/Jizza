import type { AuthorizationSnapshot } from '@/types'

/** The pages Jizza can open, keyed the way the backend's app_navigate tool names them. */
export const PAGES: Record<string, { path: string; label: string; aliases: string[] }> = {
  home:          { path: '/home',          label: 'Home',          aliases: ['home', 'start', 'overview', 'dashboard'] },
  waiting:       { path: '/tasks/waiting', label: 'Waiting for me', aliases: ['waiting for me', 'what is waiting', 'what needs me', 'pending'] },
  chat:          { path: '/chat',          label: 'Chat',          aliases: ['chat'] },
  conversations: { path: '/chat',          label: 'History',       aliases: ['history', 'conversations', 'past chats', 'chat history'] },
  notifications: { path: '/notifications', label: 'Inbox',         aliases: ['inbox', 'notifications', 'alerts', 'approvals'] },
  agents:        { path: '/agents',        label: 'Agents',        aliases: ['agents', 'team', 'specialists'] },
  memory:        { path: '/memory',        label: 'Memory',        aliases: ['memory', 'memories', 'what you know', 'my files', 'documents'] },
  tasks:         { path: '/tasks',         label: 'Routines',      aliases: ['routines', 'tasks', 'schedule', 'scheduled tasks', 'my work'] },
  connections:   { path: '/connectors',    label: 'Connectors',    aliases: ['connectors', 'connector', 'services', 'connections', 'integrations', 'apps'] },
  workflows:     { path: '/workflows',     label: 'Workflows',     aliases: ['workflows', 'workflow', 'automations'] },
  procedures:    { path: '/procedures',    label: 'Procedures',    aliases: ['procedures', 'reviews', 'proposals'] },
  guardrails:    { path: '/guardrails',    label: 'Guardrails',    aliases: ['guardrails', 'autonomy', 'kill switch', 'rules', 'permissions', 'approvals'] },
  activity:      { path: '/activity',      label: 'Activity',      aliases: ['activity', 'activity log', 'logs', 'audit'] },
  runs:          { path: '/runs',          label: 'Routine runs',  aliases: ['routine runs', 'run history', 'runs', 'workflow runs', 'executions', 'task history', 'run log'] },
  recordings:    { path: '/recordings',    label: 'Recordings',    aliases: ['recordings', 'recording', 'recorded tasks', 'web recordings'] },
  functions:     { path: '/functions',     label: 'Functions',     aliases: ['functions', 'function', 'scripts', 'script functions'] },
  forms:         { path: '/forms',         label: 'Forms',         aliases: ['forms', 'form', 'form builder', 'public forms', 'submissions'] },
  devices:       { path: '/settings/devices', label: 'Devices',     aliases: ['devices', 'device', 'agents on my computer', 'paired devices', 'browsers', 'phones'] },
  add_work:      { path: '/add-work',      label: 'Add a kind of work', aliases: ['add work', 'add a kind of work', 'new kind of work', 'add the work i do'] },
  ways_in:       { path: '/settings/apps', label: 'Ways into apps', aliases: ['ways into apps', 'reach ladder', 'how jizza reaches apps'] },
  welcome:       { path: '/welcome',       label: 'Get Jizza ready', aliases: ['get started', 'getting started', 'welcome', 'setup', 'set up jizza', 'onboarding'] },
  health:        { path: '/health',        label: 'Health',        aliases: ['health', 'health record', 'medical records', 'vita'] },
  money:         { path: '/money',         label: 'Money',         aliases: ['money', 'portfolio', 'finance', 'investments', 'net worth', 'kai'] },
  help:          { path: '/help',          label: 'Help',          aliases: ['help', 'guides', 'docs', 'how to'] },
  usage:         { path: '/usage',         label: 'Spending',      aliases: ['spending', 'usage', 'cost', 'costs', 'spend', 'billing', 'tokens'] },
  my_medicines:  { path: '/my-medicines',  label: 'My medicines',  aliases: ['my medicines', 'my medicines today', 'my tablets', 'my doses'] },
  members:       { path: '/members',       label: 'Members',       aliases: ['members', 'member', 'people', 'organization members', 'membership requests'] },
  // Organization Blueprints (also a Family's household jobs). Before the redesign Jizza could not open
  // these by name, and "jobs" went to Tasks.
  jobs:          { path: '/work/jobs',     label: 'Jobs',          aliases: ['jobs', 'all jobs', 'job list', 'household jobs'] },
  work:          { path: '/work/panel',    label: 'Jobs overview',          aliases: ['work', 'blueprint panel', 'where work waits', 'metro map'] },
  post_job:      { path: '/work/post',     label: 'Post a job',    aliases: ['post a job', 'new job', 'start a job'] },
  org_chart:     { path: '/people/chart',  label: 'Org chart',     aliases: ['org chart', 'teams', 'units', 'seats', 'out of office'] },
  job_titles:    { path: '/people/access', label: 'Roles and access', aliases: ['roles and access', 'roles', 'job titles and access', 'job titles', 'positions', 'positions and access', 'levels'] },
  lent_apps:     { path: '/people/apps',   label: 'Shared apps', aliases: ['shared apps', 'lend apps', 'lent apps', 'apps for job titles', 'organization connections'] },
  blueprints:    { path: '/blueprints',    label: 'Blueprints',    aliases: ['blueprints', 'blueprint', 'routes'] },
  starter_packs: { path: '/blueprints/templates', label: 'Ready-made blueprints', aliases: ['ready-made blueprints', 'starter packs', 'templates', 'blueprint templates', 'import people'] },
}

/** The Blueprints pages, which only shared accounts have (and only while Blueprints is available). */
const BLUEPRINT_PAGES = ['jobs', 'work', 'post_job', 'org_chart', 'job_titles', 'blueprints', 'starter_packs']

/** Pages that need a permission before they can be opened. */
const PAGE_PERMISSION: Record<string, string> = {
  connections: 'connector_view',
  members: 'members_view',
}

/** The only pages an Organization account has; the rest belong to the Individual account. */
const ORGANIZATION_PAGES = new Set(['members', 'connections', 'notifications', ...BLUEPRINT_PAGES])

/** A Family account's pages: its members, its inbox and its household jobs. */
const FAMILY_PAGES = new Set(['members', 'notifications', ...BLUEPRINT_PAGES])

/**
 * Whether Jizza may open this page for the active account and role. Without a snapshot yet, only
 * personal pages that need no permission are allowed; the server still checks every request.
 */
export function canOpenPage(key: string, snapshot: AuthorizationSnapshot | undefined): boolean {
  if (!PAGES[key]) return false
  const type = snapshot?.activeWorkspace.type
  const allowed = type === 'ORGANIZATION' ? ORGANIZATION_PAGES : type === 'FAMILY' ? FAMILY_PAGES : null
  if (allowed ? !allowed.has(key) : key === 'members' || BLUEPRINT_PAGES.includes(key)) return false
  const needed = PAGE_PERMISSION[key]
  return !needed || (snapshot?.permissions.includes(needed) ?? false)
}

/** {@link PAGES} narrowed to what the active account and role can open. */
export function pagesFor(snapshot: AuthorizationSnapshot | undefined): Record<string, (typeof PAGES)[string]> {
  return Object.fromEntries(Object.entries(PAGES).filter(([key]) => canOpenPage(key, snapshot)))
}

/** Which page a form lives on, so opening a form also brings its page up. */
export const FORM_PAGE: Record<string, string> = {
  new_workflow: 'workflows',
  new_task: 'tasks',
}

export function pageForPath(pathname: string): string | undefined {
  return Object.entries(PAGES).find(([, p]) => pathname.startsWith(p.path))?.[0]
}
