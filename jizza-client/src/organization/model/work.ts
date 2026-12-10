import type { MyWork, WorkItem } from '@/organization/jobTypes'

/** One card of My work: an open stage, or a stage waiting in a queue the person may claim from. */
export interface WorkCard extends WorkItem {
  /** Waiting in a team queue, not yet claimed by the person. */
  claimable: boolean
}

/** The cards of one shared account (an organization or a family), with the person's seat there. */
export interface AccountGroup {
  workspaceId: string
  account: string
  initial: string
  seatTitle: string | null
  /** The name to show: two accounts with the same name are told apart by a short code (review C-19). */
  label: string
  cards: WorkCard[]
}

const time = (iso: string | null) => (iso ? Date.parse(iso) : Number.POSITIVE_INFINITY)

/** Soonest due first; stages with no clock after those, oldest first; gates before stages at a tie. */
export function byDue(a: WorkItem, b: WorkItem): number {
  const ta = time(a.dueAt)
  const tb = time(b.dueAt)
  if (ta !== tb) return ta < tb ? -1 : 1
  const entered = Date.parse(a.enteredAt) - Date.parse(b.enteredAt)
  if (entered !== 0) return entered
  return Number(b.gate) - Number(a.gate) || a.jobNumber.localeCompare(b.jobNumber)
}

/** My work as the screen draws it: cards grouped by account (by account id, never by name), each sorted by due time. */
export function groupWork(work: MyWork | undefined): AccountGroup[] {
  if (!work) return []
  const groups = work.groups
    .map(g => ({
      workspaceId: g.workspaceId,
      account: g.account,
      initial: g.initial,
      seatTitle: g.seatTitle,
      cards: [
        ...g.assigned.map<WorkCard>(i => ({ ...i, claimable: false })),
        ...g.claimable.map<WorkCard>(i => ({ ...i, claimable: true })),
      ].sort(byDue),
    }))
    .filter(g => g.cards.length > 0)
  const names = new Map<string, number>()
  for (const g of groups) names.set(g.account, (names.get(g.account) ?? 0) + 1)
  return groups
    .sort((a, b) => byDue(a.cards[0], b.cards[0]) || a.account.localeCompare(b.account))
    .map(g => ({ ...g, label: (names.get(g.account) ?? 0) > 1 ? `${g.account} (${g.workspaceId.slice(0, 4)})` : g.account }))
}

/** Stages assigned to the person: the number on the Tasks badge. Stages only waiting in a queue are not counted. */
export const openCount = (work: MyWork | undefined) => work?.open ?? 0

/** "7", or "99+" when there are more than will fit on a badge. */
export const badgeText = (n: number) => (n > 99 ? '99+' : String(n))

/** The seat line of a group: "Your seat: Senior Software Engineer", or a line for someone who holds no seat. */
export const seatLine = (g: { seatTitle: string | null }) => (g.seatTitle ? `Your role: ${g.seatTitle}` : 'You have no role here yet')
