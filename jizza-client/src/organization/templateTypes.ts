/** Template packs, the people import and repeating jobs, as the server answers (spec 2.11, 5.9, 5.12). */

export interface TemplatePack {
  key: string
  version: number
  plan: 'organization' | 'family'
  name: string
  description: string
  units: number
  levels: number
  positions: number
  seats: number
  blueprints: number
  fitsThisAccount: boolean
  installedBefore: boolean
}

export interface TemplateListing { packs: TemplatePack[]; accountIsEmpty: boolean; accountPlan: 'organization' | 'family' }

export type InstallMode = 'empty' | 'merge'

export interface InstallReport {
  pack: string
  version: number
  mode: InstallMode
  at: string
  created: {
    units: number; levels: number; positions: number; seats: number; blueprints: number
    companyBlueprints: number; teamBlueprints: number; published: number; drafts: number; repeats: number
  }
  skipped: { kind: string; name: string; reason: string }[]
  chooseUnit: { blueprint?: string; stage?: string }[]
  notPublished: { blueprint: string; reason: string }[]
  invitationsSent: number
  holidaysAdded: number
}

export interface ImportRowError { line: number; column: string | null; message: string }

export interface ImportResult {
  applied: boolean
  unitsToCreate: number
  seatsToCreate: number
  seatsToFill: number
  unchanged: number
  errors: ImportRowError[]
  notes: ImportRowError[]
}

export interface InviteProgress { state: 'none' | 'running' | 'waiting' | 'done'; total: number; sent: number; skipped: number }

export type RepeatEvery = 'daily' | 'weekly' | 'monthly'

export interface RepeatSchedule { every: RepeatEvery; day?: number }

export interface BlueprintRepeat {
  id: string
  blueprintId: string
  title: string
  startValues: Record<string, unknown>
  fromSeatId: string
  fromSeatTitle: string | null
  fromHolder: string | null
  schedule: RepeatSchedule
  nextAt: string | null
  on: boolean
  lastPostedAt: string | null
  templateOrigin: string | null
  createdAt: string
}

export interface RepeatInput {
  title: string
  startValues: Record<string, unknown>
  fromSeatId: string
  schedule: RepeatSchedule
  on: boolean
}

export interface SettingsInput {
  calendar: { tz: string; days: number[]; start: string; end: string }
  escalation: { queueUnclaimedPct: number; reminderPct: number; pastDuePct: number; upPct: number }
  membersAgentsMayRead: boolean
  membersAgentsMayRemember: boolean
  jobPrefix: string
}
