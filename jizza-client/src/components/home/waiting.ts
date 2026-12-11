import type { NotificationDto } from '@/types'
import type { MyWork } from '@/organization/jobTypes'
import { isFailedStep, isOpen, isSnoozed } from '@/components/notifications/inbox'

/**
 * One thing waiting on the person (Blueprint 8.5): an approval, a question, a review, an action handed
 * to them by a "You do it" rule, a failed step, or a stage of an organization's Job.
 */
export type WaitKind = 'approval' | 'question' | 'review' | 'handoff' | 'failed' | 'stage'

export interface WaitItem {
  id: string
  kind: WaitKind
  title: string
  /** Why it waits, in the words the server gave. */
  why: string | null
  /** The specialist or account that asked. */
  who: string | null
  to: string
  at: string
  urgent: boolean
}

export const WAIT_LABEL: Record<WaitKind, string> = {
  approval: 'Waiting for your approval',
  question: 'Jizza has a question',
  review: 'Waiting for your review',
  handoff: 'For you to do',
  failed: 'A step failed',
  stage: 'Your step in a Job',
}

const text = (v: unknown) => (typeof v === 'string' && v.trim() ? v.trim() : null)

/** The notifications that wait on the person, newest first; answered, archived and snoozed ones are left out. */
export function waitingFromNotifications(list: NotificationDto[] | undefined, now: number): WaitItem[] {
  const out: WaitItem[] = []
  for (const n of list ?? []) {
    if (n.archivedAt || isSnoozed(n, now)) continue
    const handOff = n.kind === 'INFO' && n.context?.handOff === true
    if (!handOff && !isOpen(n)) continue
    const kind: WaitKind = handOff ? 'handoff'
      : isFailedStep(n) ? 'failed'
        : n.kind === 'PERMISSION_REQUEST' ? 'approval'
          : n.kind === 'WORKFLOW_REVIEW' ? 'review' : 'question'
    out.push({
      id: `n:${n.id}`, kind, title: text(n.body) ?? WAIT_LABEL[kind],
      why: text(n.context?.reason) ?? text(n.context?.why),
      who: text(n.sourceAgentName), to: '/notifications', at: n.createdAt, urgent: n.priority === 'URGENT',
    })
  }
  return out.sort((a, b) => Number(b.urgent) - Number(a.urgent) || b.at.localeCompare(a.at))
}

/**
 * The Job stages assigned to the person across their shared accounts. `orgLinks` (inside an Organization or
 * Family account) opens each job's own page; otherwise they open Tasks › My work in the Individual account.
 */
export function waitingFromWork(work: MyWork | undefined, orgLinks = false): WaitItem[] {
  const out: WaitItem[] = []
  for (const g of work?.groups ?? []) {
    for (const w of g.assigned) {
      out.push({
        id: `s:${w.runId}`, kind: 'stage', title: w.jobTitle,
        why: w.gate ? `${w.stage}: a decision for you` : `${w.stage} is with you`,
        who: g.account, to: orgLinks ? `/work/jobs/${w.jobId}` : '/tasks/my-work', at: w.enteredAt, urgent: w.priority === 'urgent',
      })
    }
  }
  return out
}
