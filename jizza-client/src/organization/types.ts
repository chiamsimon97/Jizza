import type { WorkspaceRole } from '@/types'

/** The shapes of `/api/organization` (Organization Blueprints, phase 0 and 1). */
export type UnitKind = 'COMPANY' | 'HOUSEHOLD' | 'DIVISION' | 'DEPARTMENT' | 'TEAM' | 'SQUAD' | 'FUNCTION' | 'GUILD'
export type GrantScope = 'ORG' | 'SUBTREE' | 'UNIT' | 'SEAT'

export interface OrgStatus {
  server: boolean
  /** Blueprints is turned on for the active account. */
  organization: boolean
}

/** A short note on a unit that Jizza's agents may read before they route work to it. */
export interface UnitNote {
  id: string
  unitId: string
  body: string
  authorName: string | null
  createdAt: string
  canDelete: boolean
}

export interface UnitNotePage {
  unitId: string
  unitName: string
  /** The person may add and remove notes here: the unit's head, or whoever manages its jobs. */
  canWrite: boolean
  notes: UnitNote[]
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

/** One grant in a position's list, as the server stores it: a lower-case scope, or none for the position's own. */
export interface OrgGrantEntry {
  permission: string
  scope?: string | null
}

export interface OrgPosition {
  id: string
  name: string
  levelId: string
  scope: GrantScope
  status: string
  grants?: OrgGrantEntry[] | null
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

/** The account's working calendar: days are numbers from 1 (Monday) to 7 (Sunday); start and end are "09:30". */
export interface OrgCalendar { tz: string; days: number[]; start: string; end: string }

/** When a stage's clock speaks, as a share of the time from entering it to its due time. */
export interface OrgEscalation { queueUnclaimedPct: number; reminderPct: number; pastDuePct: number; upPct: number }

export interface OrgSettings {
  workspaceId: string
  enabledAt: string | null
  jobPrefix: string
  agentsMayRead: boolean
  agentsMayRemember: boolean
  calendar?: OrgCalendar
  escalation?: OrgEscalation
}

export interface OrgHoliday { id: string; workspaceId: string; day: string; name: string }

/** Out-of-office dates and a stand-in, as the server answers for one person. */
export interface AwayView {
  userId: string
  name: string | null
  awayFrom: string | null
  awayTo: string | null
  standInUserId: string | null
  standInName: string | null
  moveUnstarted: boolean
}

export interface AwayInput {
  awayFrom: string | null
  awayTo: string | null
  standInUserId: string | null
  moveUnstarted: boolean
}

export interface AwayPreviewInput { userId?: string; awayFrom: string | null; awayTo: string | null; standInUserId: string | null }

/** What a leave would do, before it is saved. */
export interface AwayPreview {
  person: string
  standIn: string | null
  newStagesGoTo: { seatId: string; seat: string; unit: string; goesTo: string }[]
  couldMove: number
  startedStay: number
  gatesReturning: { jobId: string; number: string; stage: string; movesTo: string }[]
  warnings: string[]
}

export interface OrgSeatRef {
  id: string
  title: string
  unitId: string
  unitName: string | null
  positionName: string | null
}

/** Where a grant came from: the Owner or an Admin hold some without a position. */
export type GrantSource = 'OWNER' | 'ADMIN' | 'POSITION'

export interface AccessGrant {
  permission: string
  label: string
  scope: GrantScope
  source: GrantSource
  positionName: string | null
  seatId: string | null
  seatTitle: string | null
  unitId: string | null
  unitName: string | null
}

/** A grant a position makes that the account role does not allow, with the server's reason. */
export interface AccessBlocked {
  permission: string
  label: string
  scope: GrantScope
  positionName: string | null
  seatTitle: string | null
  role: WorkspaceRole
  reason: string
}

/** What `access/me` and `access/{userId}` answer: the grants, from which buttons and menus are drawn. */
export interface OrgAccessView {
  userId: string
  email: string
  displayName: string | null
  role: WorkspaceRole
  permissions: string[]
  grants: AccessGrant[]
  blocked: AccessBlocked[]
  seats: OrgSeatRef[]
  /** Organization mode's switch on the server (absent from older servers). */
  orgMode?: boolean
}

export interface LevelInput { name: string; rank?: number; startingScope: GrantScope }
export interface PositionInput {
  name: string
  levelId: string
  scope: GrantScope
  grants: OrgGrantEntry[]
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
