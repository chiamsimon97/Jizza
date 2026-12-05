import { describe, expect, it } from 'vitest'
import type { RecordWithJizzaMedia, RecordedStep } from '@/api/web'
import { canApprove, canRecordPath, clock, counts, frameFor, nextOpen, pathChip, pathChoices, pathDepths, pathFields, remaining, segmentAt, shownInputs, stepState, waysOf } from './jizzaReview'

const step = (seq: number, over: Partial<RecordedStep['step']> = {}, deleted = false): RecordedStep =>
  ({ seq, position: seq, deleted, step: { action: 'browser.click', version: 2, label: `Step ${seq}`, input: { element: { label: 'Go', strategies: [{ by: 'role', role: 'button', name: 'Go' }] } }, ...over } })

const media = {
  recordingId: 'r1', status: 'ready', maxMinutes: 15, durationMs: 60000, videoBytes: 1,
  segments: [{ idx: 0, startMs: 0, endMs: 10000, bytes: 1 }, { idx: 1, startMs: 20000, endMs: 30000, bytes: 1 }],
  frames: [{ idx: 0, seq: 3, kind: 'before', videoMs: 900 }, { idx: 1, seq: 3, kind: 'after', videoMs: 1200 }, { idx: 2, seq: 4, kind: 'after' }],
  suggestions: [], leftOut: [],
} as RecordWithJizzaMedia

describe('Record with Jizza review rules', () => {
  it('needs every step accepted, changed or deleted, and nothing unmapped or unpicked', () => {
    const steps = [
      step(0, { meta: { review: 'accepted' } }),
      step(1, { meta: { review: 'edited' } }),
      step(2, { meta: { ai: { unmapped: true } } }),
      step(3, { input: {}, meta: { ai: { needsPick: true } } }),
      step(4),
      step(5, {}, true),
    ]
    expect(steps.map(stepState)).toEqual(['accepted', 'edited', 'unmapped', 'pick', 'pending', 'deleted'])
    expect(remaining(steps)).toBe(3)
    expect(canApprove(steps)).toBe(false)
    expect(nextOpen(steps, 3)).toBe(4)
    expect(nextOpen(steps, 4)).toBe(2)
    const done = steps.map(s => ({ ...s, deleted: s.deleted || s.seq >= 2 }))
    expect(canApprove(done)).toBe(true)
    expect(canApprove([step(0, {}, true)])).toBe(false)
    expect(counts(steps)).toMatchObject({ accepted: 1, edited: 1, deleted: 1, kept: 5 })
  })

  it('a picked element clears the pick flag', () => {
    expect(stepState(step(1, { meta: { ai: { needsPick: true }, review: 'edited' } }))).toBe('edited')
  })

  it('finds the picture and video moment of a step', () => {
    const s = step(9, { meta: { ai: { events: [3] }, videoMs: 1000 } })
    expect(frameFor(media, s, 'before')).toBe(0)
    expect(frameFor(media, s, 'after')).toBe(1)
    expect(frameFor(media, step(1, { meta: { ai: { events: [7] } } }), 'after')).toBeUndefined()
    expect(segmentAt(media, 25000)).toEqual({ idx: 1, offsetMs: 5000 })
    expect(segmentAt(media, 15000)).toEqual({ idx: 1, offsetMs: 0 })
    expect(segmentAt(media, 99000)).toEqual({ idx: 1, offsetMs: 10000 })
    expect(clock(84000)).toBe('1:24')
    expect(clock(null)).toBe('–')
  })

  it('never shows a sensitive value, and shows run inputs by name', () => {
    expect(shownInputs(step(1, { input: { text: 'hunter2' }, meta: { sensitive: true } }))).toEqual([{ field: 'text', value: 'hidden', input: undefined }])
    expect(shownInputs(step(1, { input: { text: '2345', element: {} }, mappings: { text: { name: 'amount', type: 'number' } } })))
      .toEqual([{ field: 'text', value: '2345', input: 'amount' }])
    expect(waysOf(step(1))).toEqual(['role "button" "Go"'])
  })
})

describe('branch paths in the walkthrough', () => {
  const form = step(0, { action: 'browser.fillRows', input: { columns: [{ key: 'food', label: 'Food preference' }], rows: [{ food: 'Veg' }, { food: 'Non Veg' }] } })
  const ok = step(1, { meta: { path: { parent: 0, field: 'food', value: 'Non Veg' } } })
  const confirm = step(2, { meta: { path: { parent: 1 } } })
  const pick = step(3, { action: 'browser.clickOneOf', input: { options: [{ name: 'Insurance' }, { name: 'No insurance' }] } })
  const nominee = step(4, { meta: { path: { parent: 3, choice: 'Insurance' } } })
  const all = [form, ok, confirm, pick, nominee]

  it('names each path step by its field and value, or its choice', () => {
    expect(pathChip(ok, all)).toEqual({ kind: 'side', text: 'Side path · Food preference = Non Veg' })
    expect(pathChip(confirm, all)).toEqual({ kind: 'side', text: 'Side path' })
    expect(pathChip(nominee, all)).toEqual({ kind: 'choice', text: 'Insurance' })
    expect(pathChip(pick, all)).toBeNull()
  })

  it('indents a path step one level under its step, and offers Record a path on forms and choices only', () => {
    expect(pathDepths(all)).toEqual([0, 1, 2, 0, 1])
    expect(all.map(canRecordPath)).toEqual([true, false, false, true, false])
    expect(pathFields(form)).toEqual([{ key: 'food', label: 'Food preference', options: ['Veg', 'Non Veg'] }])
    expect(pathChoices(pick)).toEqual(['Insurance', 'No insurance'])
  })
})
