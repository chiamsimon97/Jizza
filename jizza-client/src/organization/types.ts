import type { WorkspaceRole } from '@/types'

/** The shapes of `/api/organization` (Organization Blueprints, phase 0 and 1). */
export type UnitKind = 'COMPANY' | 'HOUSEHOLD' | 'DIVISION' | 'DEPARTMENT' | 'TEAM' | 'SQUAD' | 'FUNCTION' | 'GUILD'
export type GrantScope = 'ORG' | 'SUBTREE' | 'UNIT' | 'SEAT'

export interface OrgStatus {
  server: boolean
  /** Blueprints is turned on for the active account. */
  organization: boolean
}

export interface OrgUnit {
  id: string
  workspaceId: string
  parentId: string | null
  kind: UnitKind
  name: string
  headSeatId: string | null
  sort: number
  path: string
  status: string
  version: number
}

export interface OrgSeat {
  id: string
  unitId: string
  positionId: string
  title: string
  reportsToSeatId: string | null
  holderUserId: string | null
  holderName: string | null
  holderEmail: string | null
  plannedHolderName: string | null
  plannedHolderEmail: string | null
  sort: number
  vacant: boolean
  /** A request to join for this seat is waiting. */
  invited: boolean
  /** Not sent by the server yet; a seat whose request ran out would carry it. */
  invitationExpired?: boolean
}

export interface OrgLevel {
  id: string
  rank: number
  name: string
  startingScope: GrantScope
}

export interface OrgPosition {
  id: string
  name: string
  levelId: string
  scope: GrantScope
  status: string
}

export interface OrgMember {
  userId: string
  email: string
  role: WorkspaceRole
  displayName: string | null
  /** How many seats they hold. */
  seats: number
}

export interface OrgTree {
  units: OrgUnit[]
  seats: OrgSeat[]
  levels: OrgLevel[]
  positions: OrgPosition[]
  members: OrgMember[]
}

export interface OrgSettings {
  workspaceId: string
  enabledAt: string | null
  jobPrefix: string
  agentsMayRead: boolean
  agentsMayRemember: boolean
}

export interface OrgSeatRef {
  id: string
  title: string
  unitId: string
  unitName: string | null
  positionName: string | null
}

/** What `access/me` answers: the person's own grants, from which buttons and menus are drawn. */
export interface OrgAccessView {
  userId: string
  email: string
  displayName: string | null
  role: WorkspaceRole
  permissions: string[]
  seats: OrgSeatRef[]
}

export interface UnitInput { parentId: string; kind: UnitKind; name: string }
export interface UnitPatch {
  name?: string
  kind?: UnitKind
  parentId?: string
  headSeatId?: string
}
export interface SeatInput {
  unitId: string
  positionId: string
  title: string
  reportsToSeatId?: string | null
  plannedHolderName?: string | null
  plannedHolderEmail?: string | null
}
