import type { BlueprintDetail, BlueprintField, BlueprintSummary } from '@/organization/blueprintTypes'
import type { OrgSeatRef } from '@/organization/types'
import type { JobField, PostJobInput, Priority } from '@/organization/jobTypes'
import { blank, toPayload, validate, type FormValues } from './returns'

export const TITLE_MAX = 200
export const BRIEF_MAX = 10_000

/** The blueprints the person may start: published, and `canStart` says the server agrees. */
export const startable = (list: BlueprintSummary[] | undefined) =>
  (list ?? []).filter(b => b.canStart && b.status !== 'archived' && b.currentVersion !== null)

/** The start form of a blueprint's published version. */
export const startFormOf = (detail: BlueprintDetail | undefined): JobField[] =>
  (detail?.published?.startForm ?? []).map((f: BlueprintField) => ({ ...f }))

export interface PostForm {
  blueprintId: string
  fromSeatId: string
  title: string
  brief: string
  priority: Priority
  wantedBy: string
  confidential: boolean
  values: FormValues
  /** Files added to the job once it is posted (the ids of files already stored). */
  fileIds: string[]
}

export const emptyPost = (blueprintId = '', fromSeatId = ''): PostForm => ({
  blueprintId, fromSeatId, title: '', brief: '', priority: 'normal', wantedBy: '', confidential: false, values: {}, fileIds: [],
})

/** Today as 2026-12-31, in the browser's own time. */
export function today(now = new Date()): string {
  const p = (n: number) => String(n).padStart(2, '0')
  return `${now.getFullYear()}-${p(now.getMonth() + 1)}-${p(now.getDate())}`
}

/**
 * Which seat a job is posted from. One seat is taken without asking; several must be chosen; none is fine for the
 * Owner, who may post without a seat, and the server refuses anyone else.
 */
export function seatToPostFrom(seats: OrgSeatRef[], chosen: string): { seatId: string | null; mustChoose: boolean } {
  if (seats.length === 0) return { seatId: null, mustChoose: false }
  if (seats.length === 1) return { seatId: seats[0].id, mustChoose: false }
  return { seatId: seats.some(s => s.id === chosen) ? chosen : null, mustChoose: true }
}

export interface PostErrors {
  title?: string
  brief?: string
  wantedBy?: string
  seat?: string
  fields: Record<string, string>
}

export function postErrors(form: PostForm, fields: JobField[], seats: OrgSeatRef[], now = new Date()): PostErrors {
  const errors: PostErrors = { fields: validate(fields, form.values, true) }
  const title = form.title.trim()
  if (!title) errors.title = 'Give the job a title.'
  else if (title.length > TITLE_MAX) errors.title = `Keep the title to ${TITLE_MAX} characters.`
  if (form.brief.trim().length > BRIEF_MAX) errors.brief = `The brief is limited to ${BRIEF_MAX} characters.`
  if (!blank(form.wantedBy) && form.wantedBy < today(now)) errors.wantedBy = 'Wanted by can’t be a day that has passed.'
  if (seatToPostFrom(seats, form.fromSeatId).mustChoose && !seatToPostFrom(seats, form.fromSeatId).seatId) errors.seat = 'Choose which seat you post from.'
  return errors
}

export const hasErrors = (e: PostErrors) => !!(e.title || e.brief || e.wantedBy || e.seat || Object.keys(e.fields).length)

/** What is sent to post. Confidential is sent only when the blueprint allows it. */
export function postPayload(form: PostForm, fields: JobField[], seats: OrgSeatRef[], allowConfidential: boolean): PostJobInput {
  return {
    blueprintId: form.blueprintId,
    title: form.title.trim(),
    brief: form.brief.trim(),
    priority: form.priority,
    wantedBy: blank(form.wantedBy) ? null : form.wantedBy,
    confidential: allowConfidential && form.confidential,
    startValues: toPayload(fields, form.values),
    fromSeatId: seatToPostFrom(seats, form.fromSeatId).seatId,
  }
}
