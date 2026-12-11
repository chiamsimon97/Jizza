import { ROLE_LABELS } from '@/lib/permissions'
import type { WorkspaceRole } from '@/types'
import type {
  AccessBlocked, AccessGrant, GrantScope, OrgGrantEntry, OrgLevel, OrgPosition, OrgSeat,
} from '@/organization/types'

/**
 * The Blueprints permissions as the matrix shows them (permissions.json, module `org`). The labels, the
 * account roles that may hold each one (its ceiling) and what each needs are the server's file; the
 * server checks every change, so a drift here would show as its refusal, never as a wrong grant.
 */
export interface OrgPermission {
  name: string
  label: string
  /** The account roles that may hold it. A position cannot widen this. */
  roles: WorkspaceRole[]
  needs: string | null
}

const ALL: WorkspaceRole[] = ['OWNER', 'ADMIN', 'DEVELOPER', 'USER']
const MANAGERS: WorkspaceRole[] = ['OWNER', 'ADMIN']

export const ORG_PERMISSIONS: OrgPermission[] = [
  { name: 'org_tree_view', label: 'See the org chart', roles: ALL, needs: null },
  { name: 'org_tree_manage', label: 'Change the org chart', roles: MANAGERS, needs: 'org_tree_view' },
  { name: 'org_seats_manage', label: 'Manage roles', roles: MANAGERS, needs: 'org_tree_view' },
  { name: 'org_positions_manage', label: 'Manage job titles and access', roles: MANAGERS, needs: 'org_tree_view' },
  { name: 'org_settings_manage', label: 'Manage Blueprints settings', roles: MANAGERS, needs: 'org_tree_view' },
  { name: 'org_templates_install', label: 'Install template packs', roles: MANAGERS, needs: 'org_tree_view' },
  { name: 'blueprint_view', label: 'See blueprints', roles: ALL, needs: 'org_tree_view' },
  { name: 'blueprint_design', label: 'Design blueprints', roles: ALL, needs: 'blueprint_view' },
  { name: 'blueprint_publish', label: 'Publish blueprints', roles: ALL, needs: 'blueprint_design' },
  { name: 'blueprint_company_design', label: 'Design company blueprints', roles: MANAGERS, needs: 'blueprint_view' },
  { name: 'job_post', label: 'Post jobs', roles: ALL, needs: 'blueprint_view' },
  { name: 'job_view_scope', label: 'See jobs in scope', roles: ALL, needs: 'org_tree_view' },
  { name: 'job_manage_scope', label: 'Manage jobs in scope', roles: ALL, needs: 'job_view_scope' },
  { name: 'org_insights_view', label: 'See where work waits', roles: ALL, needs: 'job_view_scope' },
]

const BY_NAME = new Map(ORG_PERMISSIONS.map(p => [p.name, p]))

export const permissionLabel = (name: string) => BY_NAME.get(name)?.label ?? name

/** "Owner and Admin", "Owner, Admin, Developer and User". */
export function rolesLine(roles: WorkspaceRole[]): string {
  const words = ALL.filter(r => roles.includes(r)).map(r => ROLE_LABELS[r])
  return words.length < 2 ? words.join('') : `${words.slice(0, -1).join(', ')} and ${words[words.length - 1]}`
}

/** True when the ceiling leaves out some account roles, so a grant takes effect only for the others. */
export const isCeilingLimited = (permission: string) => (BY_NAME.get(permission)?.roles.length ?? ALL.length) < ALL.length

export const SCOPES: { value: GrantScope; label: string; covers: string }[] = [
  { value: 'ORG', label: 'Whole organization', covers: 'The whole tree' },
  { value: 'SUBTREE', label: 'Own team and below', covers: "The role's team and every team below it" },
  { value: 'UNIT', label: 'Own team', covers: "The role's team only" },
  { value: 'SEAT', label: 'Own role', covers: "Only jobs and steps on the person's own roles" },
]

/** A scope in a few words, for chips: "Whole organization" is too long beside a permission. */
export const SCOPE_SHORT: Record<GrantScope, string> = { ORG: 'Everywhere', SUBTREE: 'Team and below', UNIT: 'Own team', SEAT: 'Own role' }

/** What each permission lets a person do, in one plain line, for the job title editor. */
export const PERMISSION_HELP: Record<string, string> = {
  org_tree_view: 'Open the org chart and see who sits where.',
  org_tree_manage: 'Add, rename, move and archive teams.',
  org_seats_manage: 'Add roles, assign people and hand roles over.',
  org_positions_manage: 'Create job titles and change what they allow.',
  org_settings_manage: 'Working days, holidays, reminders and job numbers.',
  org_templates_install: 'Install starter packs and import people from a file.',
  blueprint_view: 'Open blueprints and see their steps.',
  blueprint_design: 'Draw and change team blueprints.',
  blueprint_publish: 'Make a blueprint live so jobs can follow it.',
  blueprint_company_design: 'Draw and change blueprints for the whole organization.',
  job_post: 'Start a job on a blueprint.',
  job_view_scope: 'See the jobs in the teams it reaches.',
  job_manage_scope: 'Reassign, reprioritise or cancel those jobs.',
  org_insights_view: 'See where work waits and how long steps take.',
}

/** The permissions in the groups the editor shows them in. */
export const PERMISSION_GROUPS: { title: string; names: string[] }[] = [
  { title: 'Jobs', names: ['job_post', 'job_view_scope', 'job_manage_scope', 'org_insights_view'] },
  { title: 'Blueprints', names: ['blueprint_view', 'blueprint_design', 'blueprint_publish', 'blueprint_company_design', 'org_templates_install'] },
  { title: 'Org chart and people', names: ['org_tree_view', 'org_tree_manage', 'org_seats_manage', 'org_positions_manage'] },
  { title: 'Settings', names: ['org_settings_manage'] },
]

/**
 * What a job title allows, in one short sentence: the strongest thing it can do with jobs, blueprints and
 * people. The full list stays one click away; this is what a person scans.
 */
export function accessSummary(granted: Set<string>): string {
  const has = (n: string) => granted.has(n)
  const parts: string[] = []
  if (has('job_manage_scope')) parts.push(has('job_post') ? 'starts and manages jobs' : 'manages jobs')
  else if (has('job_post')) parts.push(has('job_view_scope') ? 'starts and follows jobs' : 'starts jobs')
  else if (has('job_view_scope')) parts.push('follows jobs')
  if (has('blueprint_publish') || has('blueprint_company_design')) parts.push('publishes blueprints')
  else if (has('blueprint_design')) parts.push('designs blueprints')
  else if (has('blueprint_view')) parts.push('sees blueprints')
  if (has('org_positions_manage') || has('org_tree_manage')) parts.push('runs the org chart')
  else if (has('org_seats_manage')) parts.push('manages roles')
  else if (has('org_tree_view')) parts.push('sees the org chart')
  if (parts.length === 0) return "Can't do anything here yet."
  const line = parts.length === 1 ? parts[0] : `${parts.slice(0, -1).join(', ')} and ${parts[parts.length - 1]}`
  return `${line[0].toUpperCase()}${line.slice(1)}.`
}

/** The short word for a scope, as the server names it. */
export const SCOPE_WORD: Record<GrantScope, string> = { ORG: 'org', SUBTREE: 'subtree', UNIT: 'unit', SEAT: 'role' }
export const scopeLabel = (scope: GrantScope) => SCOPES.find(s => s.value === scope)?.label ?? scope

/** The scope the server stores or sends, in either case. */
export function toScope(raw: string | null | undefined): GrantScope | null {
  const up = raw?.toUpperCase()
  return up === 'ORG' || up === 'SUBTREE' || up === 'UNIT' || up === 'SEAT' ? up : null
}

/** A grant in a position's list; `scope` null means the position's own scope. */
export interface Grant { permission: string; scope: GrantScope | null }

export function parseGrants(raw: OrgGrantEntry[] | null | undefined): Grant[] {
  if (!Array.isArray(raw)) return []
  return raw.filter(g => g && typeof g.permission === 'string').map(g => ({ permission: g.permission, scope: toScope(g.scope) }))
}

/** The list the server takes: lower-case scopes, none where the position's own applies. */
export function serializeGrants(grants: Grant[]): OrgGrantEntry[] {
  return grants.map(g => (g.scope ? { permission: g.permission, scope: g.scope.toLowerCase() } : { permission: g.permission }))
}

export interface Cell {
  /** Where the grant applies: its own scope, else the position's. */
  scope: GrantScope
  /** The grant names a scope of its own. */
  own: boolean
  /** Only account roles in the ceiling can use it; the person's role may be outside it. */
  limited: boolean
}

export interface MatrixRow {
  position: OrgPosition
  level: OrgLevel | null
  grants: Grant[]
  cells: Record<string, Cell>
  /** Seats that use the position. */
  seats: number
}

export interface Matrix {
  rows: MatrixRow[]
  levels: LevelRow[]
}

export interface LevelRow {
  level: OrgLevel
  /** Positions on this level. */
  positions: number
}

/** Positions against permissions, ordered by the level's rank and then the name. */
export function buildMatrix(levels: OrgLevel[], positions: OrgPosition[], seats: OrgSeat[]): Matrix {
  const byLevel = new Map(levels.map(l => [l.id, l]))
  const seatCount = new Map<string, number>()
  for (const s of seats) seatCount.set(s.positionId, (seatCount.get(s.positionId) ?? 0) + 1)
  const rows = positions
    .filter(p => p.status === 'active')
    .map<MatrixRow>(position => {
      const grants = parseGrants(position.grants)
      const cells: Record<string, Cell> = {}
      for (const g of grants) {
        const prior = cells[g.permission]
        // Two grants of one permission at different scopes: the wider one is what the row shows.
        const scope = g.scope ?? position.scope
        if (prior && SCOPE_ORDER.indexOf(prior.scope) <= SCOPE_ORDER.indexOf(scope)) continue
        cells[g.permission] = { scope, own: g.scope != null, limited: isCeilingLimited(g.permission) }
      }
      return { position, level: byLevel.get(position.levelId) ?? null, grants, cells, seats: seatCount.get(position.id) ?? 0 }
    })
    .sort((a, b) => (a.level?.rank ?? 99) - (b.level?.rank ?? 99) || a.position.name.localeCompare(b.position.name))
  const levelRows = [...levels]
    .sort((a, b) => a.rank - b.rank)
    .map<LevelRow>(level => ({ level, positions: rows.filter(r => r.position.levelId === level.id).length }))
  return { rows, levels: levelRows }
}

const SCOPE_ORDER: GrantScope[] = ['ORG', 'SUBTREE', 'UNIT', 'SEAT']

/** Everything that has to be held with `permission`, nearest first (what it needs, and what that needs). */
export function requirementsOf(permission: string): string[] {
  const out: string[] = []
  for (let next = BY_NAME.get(permission)?.needs; next; next = BY_NAME.get(next)?.needs) out.push(next)
  return out
}

/** Every permission that cannot be held without `permission`. */
export function dependentsOf(permission: string): string[] {
  return ORG_PERMISSIONS.filter(p => requirementsOf(p.name).includes(permission)).map(p => p.name)
}

/** Ticking a permission brings in what it needs, so a list never fails for a missing one. */
export function addGrant(grants: Grant[], permission: string, scope: GrantScope | null = null): Grant[] {
  const have = new Set(grants.map(g => g.permission))
  const added = [permission, ...requirementsOf(permission)].filter(p => !have.has(p)).reverse()
  const next = [...grants]
  for (const p of added) next.push({ permission: p, scope: p === permission ? scope : null })
  return sortGrants(next)
}

/** Unticking a permission also takes away what cannot stand without it. */
export function removeGrant(grants: Grant[], permission: string): Grant[] {
  const gone = new Set([permission, ...dependentsOf(permission)])
  return grants.filter(g => !gone.has(g.permission))
}

export function setGrantScope(grants: Grant[], permission: string, scope: GrantScope | null): Grant[] {
  return grants.map(g => (g.permission === permission ? { ...g, scope } : g))
}

const sortGrants = (grants: Grant[]) =>
  [...grants].sort((a, b) => ORG_PERMISSIONS.findIndex(p => p.name === a.permission) - ORG_PERMISSIONS.findIndex(p => p.name === b.permission))

/** What would be added or removed along with a tick, for the line under the list. */
export function alsoChanged(before: Grant[], after: Grant[], permission: string): string[] {
  const b = new Set(before.map(g => g.permission))
  const a = new Set(after.map(g => g.permission))
  const names = new Set([...b, ...a])
  return [...names].filter(n => n !== permission && b.has(n) !== a.has(n)).map(permissionLabel)
}

/** The first problem the server would refuse the list for, in its words; null when it is fine. */
export function grantsProblem(grants: Grant[]): string | null {
  const seen = new Set<string>()
  const held = new Set(grants.map(g => g.permission))
  for (const g of grants) {
    if (!BY_NAME.has(g.permission)) return `'${g.permission}' is not a permission a job title can grant.`
    const key = `${g.permission}@${g.scope ?? ''}`
    if (seen.has(key)) return `'${g.permission}' is granted twice at the same scope.`
    seen.add(key)
  }
  for (const g of grants) {
    const needs = BY_NAME.get(g.permission)?.needs
    if (needs && !held.has(needs)) return `'${g.permission}' needs '${needs}' as well.`
  }
  return null
}

/** One line of "Check a person": what a permission came to for this person. */
export interface CheckRow {
  permission: string
  label: string
  state: 'granted' | 'blocked' | 'none'
  /** Where it applies, for a grant. */
  scope: GrantScope | null
  /** What gave it: "Owner", "Admin", or the position with the seat. */
  givenBy: string
  /** Why, for a blocked grant. */
  reason: string
}

export function givenBy(g: AccessGrant | AccessBlocked): string {
  if ('source' in g && g.source !== 'POSITION') return g.source === 'OWNER' ? 'Owner, without a job title' : 'Admin, without a job title'
  const seat = g.seatTitle ? ` (role ${g.seatTitle})` : ''
  return `${g.positionName ?? 'A job title'}${seat}`
}

/** All fourteen permissions for one person, grants first as the server lists them, then blocked, then not given. */
export function checkRows(grants: AccessGrant[], blocked: AccessBlocked[]): CheckRow[] {
  const rows: CheckRow[] = []
  for (const p of ORG_PERMISSIONS) {
    const mine = grants.filter(g => g.permission === p.name)
    const refused = blocked.filter(b => b.permission === p.name)
    for (const g of mine) rows.push({ permission: p.name, label: p.label, state: 'granted', scope: g.scope, givenBy: givenBy(g), reason: '' })
    for (const b of refused) rows.push({ permission: p.name, label: p.label, state: 'blocked', scope: b.scope, givenBy: givenBy(b), reason: b.reason })
    if (!mine.length && !refused.length) rows.push({ permission: p.name, label: p.label, state: 'none', scope: null, givenBy: '', reason: '' })
  }
  return rows
}

/**
 * What an account role gives by itself, apart from positions (permissions.json, the non-org entries of an
 * Organization account), grouped for reading. A position cannot add to or widen these.
 */
export const ACCOUNT_POWERS: { label: string; roles: WorkspaceRole[] }[] = [
  { label: 'Use connectors through agents', roles: ALL },
  { label: 'See connectors, and add, edit and remove them', roles: ['OWNER', 'ADMIN', 'DEVELOPER'] },
  { label: 'See members', roles: ALL },
  { label: 'Add members, change roles and remove members', roles: MANAGERS },
  { label: 'See the organization guardrails', roles: ALL },
  { label: 'Lock the organization guardrails', roles: MANAGERS },
  { label: 'Pair and use devices', roles: ALL },
  { label: "Manage the account's devices", roles: MANAGERS },
  { label: 'Manage the public listing and agent templates', roles: MANAGERS },
]

export const powersFor = (role: WorkspaceRole) => ACCOUNT_POWERS.filter(p => p.roles.includes(role)).map(p => p.label)
