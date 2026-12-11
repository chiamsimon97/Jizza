import { describe, expect, it } from 'vitest'
import {
  addGrant, alsoChanged, buildMatrix, checkRows, dependentsOf, grantsProblem, isCeilingLimited, ORG_PERMISSIONS,
  parseGrants, powersFor, removeGrant, requirementsOf, rolesLine, serializeGrants, setGrantScope, toScope, type Grant,
} from './access'
import { LEVELS, POSITIONS, seat } from './fixtures'
import type { AccessBlocked, AccessGrant, OrgPosition } from '@/organization/types'

describe('the permission list', () => {
  it('has the fourteen Blueprints permissions, and no Confidential jobs column', () => {
    expect(ORG_PERMISSIONS).toHaveLength(14)
    expect(ORG_PERMISSIONS.map(p => p.label.toLowerCase()).join('|')).not.toContain('confidential')
  })

  it('knows which account roles may hold each, so a ceiling-limited grant can be starred', () => {
    expect(isCeilingLimited('org_seats_manage')).toBe(true)
    expect(isCeilingLimited('job_post')).toBe(false)
    expect(rolesLine(['OWNER', 'ADMIN'])).toBe('Owner and Admin')
    expect(rolesLine(['OWNER', 'ADMIN', 'DEVELOPER', 'USER'])).toBe('Owner, Admin, Developer and User')
  })
})

describe('buildMatrix', () => {
  const seats = [seat('s1', 'u', 'A', { positionId: 'p-eng' }), seat('s2', 'u', 'B', { positionId: 'p-eng' }), seat('s3', 'u', 'C', { positionId: 'p-ceo' })]
  const { rows, levels } = buildMatrix(LEVELS, POSITIONS, seats)

  it('orders job titles by the rank of their level', () => {
    expect(rows.map(r => r.position.name)).toEqual(['CEO', 'Team Head', 'Software Engineer'])
    expect(rows.map(r => r.level?.rank)).toEqual([1, 3, 5])
  })

  it('gives a grant the job title\'s scope unless it names its own', () => {
    const lead = rows[1]
    expect(lead.cells.org_tree_view).toEqual({ scope: 'SUBTREE', own: false, limited: false })
    expect(lead.cells.org_seats_manage).toEqual({ scope: 'ORG', own: true, limited: true })
    expect(lead.cells.job_post).toBeUndefined()
  })

  it('counts the roles on each job title and the job titles on each level', () => {
    expect(rows.map(r => r.seats)).toEqual([1, 0, 2])
    expect(levels.map(l => [l.level.name, l.positions])).toEqual([['Executive', 1], ['Lead', 1], ['Member', 1]])
  })

  it('leaves out removed job titles, and lists a level nothing uses with no job titles', () => {
    const removed: OrgPosition = { ...POSITIONS[0], id: 'gone', status: 'archived' }
    const m = buildMatrix([...LEVELS, { id: 'l9', rank: 9, name: 'Guest', startingScope: 'SEAT' }], [...POSITIONS, removed], [])
    expect(m.rows.map(r => r.position.id)).not.toContain('gone')
    expect(m.levels.at(-1)).toEqual({ level: expect.objectContaining({ name: 'Guest' }), positions: 0 })
  })

  it('shows the wider scope when a permission is granted twice', () => {
    const p: OrgPosition = { ...POSITIONS[1], grants: [{ permission: 'job_view_scope', scope: 'unit' }, { permission: 'job_view_scope', scope: 'org' }] }
    expect(buildMatrix(LEVELS, [p], []).rows[0].cells.job_view_scope.scope).toBe('ORG')
  })

  it('copes with a job title that has no grants or an unknown level', () => {
    const p: OrgPosition = { ...POSITIONS[0], levelId: 'nope', grants: null }
    const row = buildMatrix(LEVELS, [p], []).rows[0]
    expect(row.level).toBeNull()
    expect(row.cells).toEqual({})
  })
})

describe('grants', () => {
  it('reads the server\'s lower-case scopes and sends them back the same way', () => {
    const grants = parseGrants([{ permission: 'job_post' }, { permission: 'org_seats_manage', scope: 'org' }])
    expect(grants).toEqual([{ permission: 'job_post', scope: null }, { permission: 'org_seats_manage', scope: 'ORG' }])
    expect(serializeGrants(grants)).toEqual([{ permission: 'job_post' }, { permission: 'org_seats_manage', scope: 'org' }])
    expect(toScope('Subtree')).toBe('SUBTREE')
    expect(toScope('everywhere')).toBeNull()
    expect(parseGrants(undefined)).toEqual([])
  })

  it('follows what each permission needs', () => {
    expect(requirementsOf('job_manage_scope')).toEqual(['job_view_scope', 'org_tree_view'])
    expect(dependentsOf('job_view_scope').sort()).toEqual(['job_manage_scope', 'org_insights_view'])
  })

  it('brings in what a tick needs, and takes away what cannot stand without it', () => {
    const added = addGrant([], 'job_manage_scope')
    expect(added.map(g => g.permission)).toEqual(['org_tree_view', 'job_view_scope', 'job_manage_scope'])
    expect(alsoChanged([], added, 'job_manage_scope')).toEqual(['See the org chart', 'See jobs in scope'])
    const removed = removeGrant(added, 'job_view_scope')
    expect(removed.map(g => g.permission)).toEqual(['org_tree_view'])
    expect(addGrant(added, 'job_manage_scope')).toEqual(added)
  })

  it('sets a grant\'s own scope, or goes back to the job title\'s', () => {
    const grants: Grant[] = [{ permission: 'org_tree_view', scope: null }]
    expect(setGrantScope(grants, 'org_tree_view', 'ORG')[0].scope).toBe('ORG')
    expect(setGrantScope(setGrantScope(grants, 'org_tree_view', 'ORG'), 'org_tree_view', null)[0].scope).toBeNull()
  })

  it('names the problems the server would refuse', () => {
    expect(grantsProblem([{ permission: 'job_manage_scope', scope: null }])).toBe("'job_manage_scope' needs 'job_view_scope' as well.")
    expect(grantsProblem([{ permission: 'org_tree_view', scope: null }, { permission: 'org_tree_view', scope: null }])).toBe("'org_tree_view' is granted twice at the same scope.")
    expect(grantsProblem([{ permission: 'members_view', scope: null }])).toBe("'members_view' is not a permission a job title can grant.")
    expect(grantsProblem([{ permission: 'org_tree_view', scope: null }, { permission: 'org_tree_view', scope: 'ORG' }])).toBeNull()
  })
})

describe('checkRows', () => {
  const grant = (over: Partial<AccessGrant>): AccessGrant => ({
    permission: 'org_tree_view', label: 'See the org chart', scope: 'ORG', source: 'POSITION', positionName: 'CEO',
    seatId: 's', seatTitle: 'CEO', unitId: 'u', unitName: 'Acme', ...over,
  })
  const blocked: AccessBlocked = {
    permission: 'org_seats_manage', label: 'Manage roles', scope: 'ORG', positionName: 'HR Head', seatTitle: 'HR Head',
    role: 'USER', reason: 'The account role user does not allow this permission, so the job title cannot give it.',
  }

  it('lists all fourteen: granted, blocked with the server\'s reason, and not given', () => {
    const rows = checkRows([grant({}), grant({ permission: 'job_post', source: 'OWNER', positionName: 'Owner', seatTitle: null })], [blocked])
    expect(rows).toHaveLength(14)
    expect(rows.find(r => r.permission === 'org_tree_view')).toMatchObject({ state: 'granted', givenBy: 'CEO (role CEO)' })
    expect(rows.find(r => r.permission === 'job_post')).toMatchObject({ state: 'granted', givenBy: 'Owner, without a job title' })
    expect(rows.find(r => r.permission === 'org_seats_manage')).toMatchObject({ state: 'blocked', reason: blocked.reason })
    expect(rows.find(r => r.permission === 'blueprint_view')).toMatchObject({ state: 'none', givenBy: '' })
  })

  it('keeps a person\'s grants of one permission from two roles as two lines', () => {
    const rows = checkRows([grant({}), grant({ seatTitle: 'Architect', positionName: 'Architect' })], [])
    expect(rows.filter(r => r.permission === 'org_tree_view')).toHaveLength(2)
  })
})

describe('powersFor', () => {
  it('gives a Developer the connector powers and not the member ones', () => {
    const dev = powersFor('DEVELOPER')
    expect(dev).toContain('See connectors, and add, edit and remove them')
    expect(dev).not.toContain('Add members, change roles and remove members')
    expect(powersFor('USER')).not.toContain('See connectors, and add, edit and remove them')
    expect(powersFor('OWNER')).toContain('Add members, change roles and remove members')
  })
})

describe('accessSummary', () => {
  it('says the strongest thing a job title does with jobs, blueprints and people, in one sentence', async () => {
    const { accessSummary } = await import('./access')
    expect(accessSummary(new Set(['job_post', 'job_view_scope', 'job_manage_scope', 'blueprint_view', 'blueprint_design', 'blueprint_publish', 'org_tree_view'])))
      .toBe('Starts and manages jobs, publishes blueprints and sees the org chart.')
    expect(accessSummary(new Set(['job_post', 'blueprint_view']))).toBe('Starts jobs and sees blueprints.')
    expect(accessSummary(new Set())).toBe("Can't do anything here yet.")
  })
})
