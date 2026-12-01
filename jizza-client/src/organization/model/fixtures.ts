import { makeSnapshot } from '@/test/utils'
import type { WorkspaceRole } from '@/types'
import type { OrgAccessView, OrgLevel, OrgMember, OrgPosition, OrgSeat, OrgTree, OrgUnit } from '@/organization/types'

/** A small Acme Soft: Company > Engineering > Backend, plus a Guild; seats in every state. */
const unit = (id: string, name: string, parentId: string | null, kind: OrgUnit['kind'], extra: Partial<OrgUnit> = {}): OrgUnit => ({
  id, workspaceId: 'ws', parentId, kind, name, headSeatId: null, sort: 0, path: id, status: 'active', version: 0, ...extra,
})

export const LEVELS: OrgLevel[] = [
  { id: 'l1', rank: 1, name: 'Executive', startingScope: 'ORG' },
  { id: 'l3', rank: 3, name: 'Lead', startingScope: 'SUBTREE' },
  { id: 'l5', rank: 5, name: 'Member', startingScope: 'SEAT' },
]

export const POSITIONS: OrgPosition[] = [
  {
    id: 'p-ceo', name: 'CEO', levelId: 'l1', scope: 'ORG', status: 'active',
    grants: [{ permission: 'org_tree_view' }, { permission: 'blueprint_view' }, { permission: 'job_view_scope' }, { permission: 'job_manage_scope' }],
  },
  {
    id: 'p-lead', name: 'Team Head', levelId: 'l3', scope: 'SUBTREE', status: 'active',
    grants: [{ permission: 'org_tree_view' }, { permission: 'job_view_scope' }, { permission: 'org_seats_manage', scope: 'org' }],
  },
  { id: 'p-eng', name: 'Software Engineer', levelId: 'l5', scope: 'SEAT', status: 'active', grants: [{ permission: 'org_tree_view' }] },
]

export const seat = (id: string, unitId: string, title: string, extra: Partial<OrgSeat> = {}): OrgSeat => ({
  id, unitId, positionId: 'p-eng', title, reportsToSeatId: null, holderUserId: null, holderName: null, holderEmail: null,
  plannedHolderName: null, plannedHolderEmail: null, sort: 0, vacant: true, invited: false, ...extra,
})

const held = (id: string, unitId: string, title: string, userId: string, name: string, email: string, extra: Partial<OrgSeat> = {}) =>
  seat(id, unitId, title, { holderUserId: userId, holderName: name, holderEmail: email, vacant: false, ...extra })

export const MEMBERS: OrgMember[] = [
  { userId: 'u-asha', email: 'asha@acme.test', role: 'OWNER', displayName: 'Asha Rao', seats: 1 },
  { userId: 'u-ravi', email: 'ravi@acme.test', role: 'USER', displayName: 'Ravi Kumar', seats: 2 },
  { userId: 'u-nikhil', email: 'nikhil@acme.test', role: 'ADMIN', displayName: 'Nikhil Verma', seats: 0 },
]

export function acmeTree(extra: Partial<OrgTree> = {}): OrgTree {
  return {
    units: [
      unit('u-root', 'Acme Soft', null, 'COMPANY', { headSeatId: 's-ceo' }),
      unit('u-eng', 'Engineering', 'u-root', 'DIVISION', { sort: 1 }),
      unit('u-back', 'Backend', 'u-eng', 'TEAM'),
      unit('u-guild', 'Architecture guild', 'u-root', 'GUILD', { sort: 2 }),
    ],
    seats: [
      held('s-ceo', 'u-root', 'CEO', 'u-asha', 'Asha Rao', 'asha@acme.test', { positionId: 'p-ceo' }),
      held('s-lead', 'u-back', 'Team Head', 'u-ravi', 'Ravi Kumar', 'ravi@acme.test', { positionId: 'p-lead' }),
      held('s-arch', 'u-guild', 'Architect', 'u-ravi', 'Ravi Kumar', 'ravi@acme.test'),
      seat('s-vac', 'u-back', 'Backend Engineer'),
      seat('s-kav', 'u-back', 'QA Engineer', { plannedHolderName: 'Kavya', plannedHolderEmail: 'kavya@acme.test', invited: true }),
      seat('s-aar', 'u-back', 'UI Designer', { plannedHolderName: 'Aarav' }),
      seat('s-old', 'u-back', 'Tester', { plannedHolderName: 'Sunita', plannedHolderEmail: 'sunita@acme.test' }),
    ],
    levels: LEVELS,
    positions: POSITIONS,
    members: MEMBERS,
    ...extra,
  }
}

/** Permission names `access/me` lists for an Owner. */
export const OWNER_PERMISSIONS = ['org_tree_view', 'org_tree_manage', 'org_seats_manage', 'org_settings_manage', 'org_positions_manage']

export function accessView(extra: Partial<OrgAccessView> = {}): OrgAccessView {
  return {
    userId: 'u-asha', email: 'asha@acme.test', displayName: 'Asha Rao', role: 'OWNER', permissions: OWNER_PERMISSIONS,
    grants: [], blocked: [],
    seats: [{ id: 's-ceo', title: 'CEO', unitId: 'u-root', unitName: 'Acme Soft', positionName: 'CEO' }],
    ...extra,
  }
}

/** An Organization account's snapshot with the org permissions the session lists for the role. */
export function orgSnapshot(role: WorkspaceRole = 'OWNER') {
  const manage = role === 'OWNER' || role === 'ADMIN'
  const base = makeSnapshot('ORGANIZATION', role)
  return {
    ...base,
    permissions: [...base.permissions, 'org_tree_view', ...(manage ? ['org_tree_manage', 'org_seats_manage', 'org_settings_manage'] : [])],
  }
}
