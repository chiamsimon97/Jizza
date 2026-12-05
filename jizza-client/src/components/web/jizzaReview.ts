import type { RecordWithJizzaMedia, RecordedPath, RecordedStep } from '@/api/web'

/**
 * Record with Jizza's walkthrough, without React: what each suggested step still needs, whether
 * the workflow can be approved, and which video moment and picture belong to a step. The server
 * checks the same rules again when the workflow is saved.
 */

export type StepState = 'pending' | 'accepted' | 'edited' | 'deleted' | 'unmapped' | 'pick'

export function stepState(s: RecordedStep): StepState {
  if (s.deleted) return 'deleted'
  const meta = s.step.meta
  if (meta?.ai?.unmapped) return 'unmapped'
  if (meta?.ai?.needsPick && !isObject(s.step.input?.element)) return 'pick'
  if (meta?.review === 'accepted') return 'accepted'
  if (meta?.review === 'edited') return 'edited'
  return 'pending'
}

/** Done means nothing more is needed from the person for this step. */
export function isDone(state: StepState): boolean {
  return state === 'accepted' || state === 'edited' || state === 'deleted'
}

export function remaining(steps: RecordedStep[]): number {
  return steps.filter(s => !isDone(stepState(s))).length
}

export function canApprove(steps: RecordedStep[]): boolean {
  return steps.some(s => !s.deleted) && remaining(steps) === 0
}

/** The first step that still needs the person after {@code from}, wrapping round; -1 when none. */
export function nextOpen(steps: RecordedStep[], from: number): number {
  for (let k = 1; k <= steps.length; k++) {
    const i = (from + k) % steps.length
    if (!isDone(stepState(steps[i]))) return i
  }
  return -1
}

export const ORIGIN_LABEL: Record<string, string> = {
  recorded: 'Recorded',
  changed: 'Changed by Jizza',
  added: 'Added by Jizza',
  unmapped: 'Not mapped',
}

/** Counts for the approve screen, from the steps as they are now. */
export function counts(steps: RecordedStep[]) {
  let accepted = 0, edited = 0, deleted = 0, addedKept = 0
  for (const s of steps) {
    if (s.deleted) { deleted++; continue }
    if (s.step.meta?.review === 'accepted') accepted++
    if (s.step.meta?.review === 'edited') edited++
    if (s.step.meta?.ai?.origin === 'added') addedKept++
  }
  return { accepted, edited, deleted, addedKept, kept: steps.length - deleted }
}

/** The picture taken before or after the recorded step(s) a suggested step came from. */
export function frameFor(media: RecordWithJizzaMedia | undefined, s: RecordedStep, kind: 'before' | 'after'): number | undefined {
  if (!media) return undefined
  const events = s.step.meta?.ai?.events ?? []
  const wanted = kind === 'after' ? [...events].reverse() : events
  for (const seq of wanted) {
    const f = media.frames.find(x => x.seq === seq && x.kind === kind)
    if (f) return f.idx
  }
  const other = media.frames.find(x => events.includes(x.seq))
  return other?.idx
}

/** Which video segment holds {@code ms} into the video, and how far into that segment it is. */
export function segmentAt(media: RecordWithJizzaMedia | undefined, ms: number): { idx: number; offsetMs: number } | undefined {
  if (!media || media.segments.length === 0) return undefined
  const sorted = [...media.segments].sort((a, b) => a.startMs - b.startMs)
  for (const seg of sorted) {
    if (ms >= seg.startMs && ms <= seg.endMs) return { idx: seg.idx, offsetMs: ms - seg.startMs }
  }
  // In a cut or held part: the next segment after it, from its start.
  const after = sorted.find(seg => seg.startMs > ms)
  if (after) return { idx: after.idx, offsetMs: 0 }
  const last = sorted[sorted.length - 1]
  return { idx: last.idx, offsetMs: last.endMs - last.startMs }
}

export function clock(ms: number | null | undefined): string {
  if (ms == null || ms < 0) return '–'
  const s = Math.floor(ms / 1000)
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}

export function megabytes(bytes: number): string {
  return `${(bytes / (1024 * 1024)).toFixed(bytes < 10 * 1024 * 1024 ? 1 : 0)} MB`
}

/** A sentence for a media status, for drafts and the page header. */
export function statusText(status: string | null | undefined): string {
  switch (status) {
    case 'waiting': return 'Recording, video not sent yet'
    case 'received': return 'Video received'
    case 'analysing': return 'Suggesting workflows'
    case 'ready': return 'Suggestions ready'
    case 'empty': return 'Nothing to automate'
    case 'failed': return 'Suggestions failed'
    case 'steps_only': return 'Steps only, no video'
    case 'discarded': return 'Discarded'
    case 'deleted': return 'Video deleted'
    default: return ''
  }
}

/** The step's input values worth showing: what it types, chooses or checks. */
export function shownInputs(s: RecordedStep): { field: string; value: string; input?: string }[] {
  const input = (s.step.input ?? {}) as Record<string, unknown>
  const out: { field: string; value: string; input?: string }[] = []
  for (const [field, v] of Object.entries(input)) {
    if (field === 'element' || field === 'session' || field === 'list') continue
    if (v == null || typeof v === 'object') continue
    const mapping = s.step.mappings?.[field]
    out.push({ field, value: s.step.meta?.sensitive ? 'hidden' : String(v), input: mapping?.name })
  }
  if (s.step.meta?.sensitive && out.length === 0) out.push({ field: 'value', value: 'hidden' })
  return out
}

/** The ways the step finds its element, as short lines. */
export function waysOf(s: RecordedStep): string[] {
  const el = s.step.input?.element as { label?: string; strategies?: Record<string, unknown>[] } | undefined
  if (!isObject(el)) return []
  return (el.strategies ?? []).slice(0, 6).map(w => {
    const by = String(w.by ?? '')
    const rest = Object.entries(w).filter(([k]) => k !== 'by').map(([, v]) => (typeof v === 'string' ? `"${v}"` : JSON.stringify(v))).join(' ')
    return `${by} ${rest}`.trim()
  })
}

export function targetName(s: RecordedStep): string | undefined {
  const el = s.step.input?.element as { label?: string; strategies?: { value?: string; name?: string }[] } | undefined
  if (!isObject(el)) return undefined
  return el.label ?? el.strategies?.find(w => w.name || w.value)?.name ?? el.strategies?.find(w => w.value)?.value
}

function isObject(v: unknown): v is Record<string, unknown> {
  return typeof v === 'object' && v !== null && !Array.isArray(v)
}

// ---- Branch paths ----------------------------------------------------------------------------

/** Steps that choose one of several options; each choice can have a path of its own. */
const CHOICE_STEP_ACTIONS = ['browser.clickOneOf', 'browser.selectOption', 'browser.selectRadio', 'browser.chooseOption']

/** The path a step is on, if any. */
export function pathOf(s: RecordedStep): RecordedPath | null {
  const p = s.step.meta?.path
  return isObject(p) && typeof p.parent === 'number' ? p : null
}

/** The fields of a form step a side path can be on: fillRows columns by key, fillForm fields by index. */
export function pathFields(s: RecordedStep | undefined): { key: string; label: string; options?: string[] }[] {
  if (!s) return []
  const input = (s.step.input ?? {}) as Record<string, unknown>
  const list = (v: unknown) => (Array.isArray(v) ? v.filter(isObject) : [])
  const values = (vs: unknown[]) => {
    const out = [...new Set(vs.filter((v): v is string => typeof v === 'string' && !!v.trim() && !v.includes('{{')).map(v => v.trim()))]
    return out.length ? out : undefined
  }
  if (s.step.action === 'browser.fillRows') {
    const rows = list(input.rows)
    return list(input.columns).filter(c => typeof c.key === 'string' && c.key).map(c => {
      const options = values(rows.map(r => r[c.key as string]))
      return { key: String(c.key), label: typeof c.label === 'string' && c.label.trim() ? c.label.trim() : String(c.key), ...(options ? { options } : {}) }
    })
  }
  if (s.step.action === 'browser.fillForm') {
    return list(input.fields).map((f, i) => {
      const options = values([f.value])
      return { key: String(i), label: typeof f.label === 'string' && f.label.trim() ? f.label.trim() : `Field ${i + 1}`, ...(options ? { options } : {}) }
    })
  }
  return []
}

/** The choices of a choice step, by name. */
export function pathChoices(s: RecordedStep | undefined): string[] {
  if (!s || !CHOICE_STEP_ACTIONS.includes(s.step.action)) return []
  const options = Array.isArray(s.step.input?.options) ? s.step.input!.options as unknown[] : []
  const names = options.map(o => (typeof o === 'string' ? o : isObject(o) ? String(o.name ?? o.label ?? o.value ?? '') : '').trim()).filter(Boolean)
  const item = typeof s.step.input?.item === 'string' ? s.step.input.item.trim() : ''
  return [...new Set(item ? [...names, item] : names)]
}

/** Whether "Record a path" is offered on a step: a choice step, or a form that fills fields or rows. */
export function canRecordPath(s: RecordedStep | undefined): boolean {
  return !!s && !s.deleted && !pathOf(s)
    && (CHOICE_STEP_ACTIONS.includes(s.step.action) || s.step.action === 'browser.fillRows' || s.step.action === 'browser.fillForm')
}

/** The chip a path step shows: "Side path · Food preference" (amber) or the choice (teal). */
export function pathChip(s: RecordedStep, steps: RecordedStep[]): { kind: 'side' | 'choice'; text: string } | null {
  const p = pathOf(s)
  if (!p) return null
  if (p.choice) return { kind: 'choice', text: p.choice }
  const parent = steps.find(x => x.seq === p.parent)
  const field = p.field === undefined ? undefined : pathFields(parent).find(f => f.key === p.field)?.label ?? p.field
  const what = field ? `${field}${p.value ? ` = ${p.value}` : ''}` : p.value ?? ''
  return { kind: 'side', text: what ? `Side path · ${what}` : 'Side path' }
}

/** How far in a step sits: one level under its parent for each path it is on. */
export function pathDepths(steps: RecordedStep[]): number[] {
  const bySeq = new Map(steps.map(s => [s.seq, s]))
  return steps.map(s => {
    let depth = 0
    let at: RecordedStep | undefined = s
    const seen = new Set<number>()
    while (at && pathOf(at) && !seen.has(at.seq)) {
      seen.add(at.seq)
      depth++
      at = bySeq.get(pathOf(at)!.parent)
    }
    return depth
  })
}
