import type { ConditionCheck, EditOp, NumberCompare, RecordedStep, RecordingInput } from '@/api/web'

/** Fields of a step that hold a typed value a person might want to change on each run.
 *  `item` and `within.item` are what a "Choose from a list" step chooses (the movie, and the
 *  theatre whose showtimes it chooses among); `check.text` and `check.number` what a condition
 *  on the page expects. */
const VALUE_FIELDS = ['text', 'url', 'value', 'keys', 'query', 'item', 'within.item', 'items', 'date', 'state', 'promptText', 'check.text', 'check.number'] as const

/** A field of a step's input, where `within.item` is field `item` of object `within`. */
function valueAt(input: Record<string, unknown>, field: string): unknown {
  let node: unknown = input
  for (const part of field.split('.')) {
    if (typeof node !== 'object' || node === null) return undefined
    node = (node as Record<string, unknown>)[part]
  }
  return node
}

/** The steps still in the recording, in the order they will run. */
export const liveSteps = (steps: RecordedStep[] | undefined): RecordedStep[] =>
  [...(steps ?? [])].filter(s => !s.deleted).sort((a, b) => a.position - b.position)

/** A pop-up answered with typed text that looked secret: nothing was kept, and each run asks for it. */
export const isSecretPrompt = (s: RecordedStep): boolean => s.step.action === 'browser.handleDialog'
  && s.step.meta?.sensitive === true && s.step.input?.answer !== 'dismiss' && s.step.input?.answer !== 'off'

export const isPassword = (s: RecordedStep): boolean => s.step.meta?.sensitive === true && !isSecretPrompt(s)

/** A box typed into that is not a password (a username box): it can type a saved login's username. */
export const isUsernameBox = (s: RecordedStep): boolean =>
  !isPassword(s) && (s.step.action === 'browser.setText' || s.step.action === 'browser.typeInto')

/** The values in a step that can become an input. A password never can; it takes a saved login. */
export function mappableFields(s: RecordedStep): { field: string; value: string }[] {
  if (isSecretPrompt(s)) return [{ field: 'promptText', value: '' }]
  if (isPassword(s) || s.step.secretRef) return []
  const input = s.step.input ?? {}
  // A form step (browser agent 0.8.0+): each field's value.
  const form = (Array.isArray(input.fields) ? input.fields : []).flatMap((f, i) => {
    const v = (f as { value?: unknown } | null)?.value
    return typeof v === 'string' && v !== '' ? [{ field: `fields.${i}.value`, value: v }] : []
  })
  return [...form, ...VALUE_FIELDS.flatMap(field => {
    let v = valueAt(input, field)
    // A dropdown's one chosen item (items: ["Sleeper"]) is a value too.
    if (Array.isArray(v) && v.length === 1) v = v[0]
    return typeof v === 'string' || typeof v === 'number' ? [{ field, value: String(v) }] : []
  })]
}

const FIELD_NAMES: Record<string, string> = { item: 'Item chosen', 'within.item': 'Chosen in', items: 'Option chosen', date: 'Date', state: 'Ticked or not', promptText: 'Answer typed', 'check.text': 'Expected text', 'check.number': 'Number to compare with' }

/** What a value of a step is called: a form field's label, or the names given to a marked list. */
export function fieldName(s: RecordedStep, field: string): string {
  const form = /^fields\.(\d+)\.value$/.exec(field)
  if (form) {
    const fields = s.step.input?.fields
    const label = Array.isArray(fields) ? (fields[Number(form[1])] as { label?: unknown } | undefined)?.label : undefined
    return typeof label === 'string' && label ? label : `Field ${Number(form[1]) + 1}`
  }
  const list = s.step.meta?.list
  if (list?.named && field === 'item' && list.title) return list.title
  if (list?.named && field === 'within.item' && list.withinTitle) return list.withinTitle
  if (s.step.action === 'browser.assert' && field === 'text') return 'Expected text'
  return FIELD_NAMES[field] ?? field
}

const CHECK_WORDS: Record<string, string> = {
  shown: 'is shown', gone: 'is gone', checked: 'is ticked', unchecked: 'is not ticked',
}
const MATCH_WORDS: Record<string, string> = { contains: 'contains', equals: 'is', matches: 'matches' }

/** A number check's comparison in words: "is at most". */
export const COMPARE_WORDS: Record<NumberCompare, string> = {
  lt: 'is less than', lte: 'is at most', eq: 'is', gte: 'is at least', gt: 'is more than',
}

/** What a check looks at, in words: "the text of Fare contains "x"", "Fare is at most 3000". */
export function checkInWords(check: Partial<ConditionCheck> & Record<string, unknown>): string {
  const element = typeof (check.element as { label?: unknown } | undefined)?.label === 'string'
    ? (check.element as { label: string }).label : 'the element'
  const kind = String(check.check ?? '')
  const how = MATCH_WORDS[String(check.match ?? 'contains')] ?? 'contains'
  if (CHECK_WORDS[kind]) return `${element} ${CHECK_WORDS[kind]}`
  if (kind === 'number') return `the number in ${element} ${COMPARE_WORDS[check.compare as NumberCompare] ?? 'is'} ${String(check.number ?? '')}`
  if (kind === 'url') return `the page address ${how} "${check.text ?? ''}"`
  if (kind === 'title') return `the page title ${how} "${check.text ?? ''}"`
  return `the ${kind === 'value' ? 'value' : 'text'} of ${element} ${how} "${check.text ?? ''}"`
}

/** A key as the person presses it: ControlOrMeta is Ctrl, or Cmd on a Mac. */
export const keysInWords = (keys: unknown): string =>
  (Array.isArray(keys) ? keys.map(String) : [String(keys ?? '')]).join(', ').replace(/ControlOrMeta/g, 'Ctrl (Cmd on a Mac)')

/** What a step of a kind whose label may not say it all does, in words; undefined for the rest. */
export function stepSummary(s: RecordedStep): string | undefined {
  const input = s.step.input ?? {}
  const element = typeof (input.element as { label?: unknown } | undefined)?.label === 'string' ? (input.element as { label: string }).label : 'the element'
  switch (s.step.action) {
    case 'browser.assert':
      return `Checks that ${checkInWords(input)}${input.soft === true ? '; if not, notes it and goes on' : '; if not, the run stops'}`
    case 'flow.if': {
      const check = input.check as Record<string, unknown> | undefined
      if (input.when !== 'check' || !check) return undefined
      // A value read earlier is named, not shown as what was recorded.
      const numberFrom = s.step.mappings?.['check.number']?.from
      const textFrom = s.step.mappings?.['check.text']?.from
      const what = checkInWords({ ...check,
        ...(numberFrom ? { number: `the value "${numberFrom.variable}"` } : {}),
        ...(textFrom ? { text: `{${textFrom.variable}}` } : {}) })
      return `The steps inside run only if ${what}`
    }
    case 'flow.each': {
      const list = s.step.meta?.list?.title ?? 'item'
      return `Goes through the "${list}" list one item at a time, at most ${Number(input.max ?? 50)} items. Each run of the steps inside gets the item as ${String(input.inputName ?? 'item')}.`
    }
    case 'browser.handleDialog': {
      const dialog = s.step.meta?.dialog
      const answer = input.answer === 'dismiss' ? 'Cancel' : 'OK'
      const asked = dialog?.message ? ` "${dialog.message}"` : ''
      const typed = isSecretPrompt(s) ? ', typing an answer asked on each run (it looked secret, so it was not kept)'
        : typeof input.promptText === 'string' ? `, typing "${input.promptText}"` : ''
      return `Answers the ${dialog?.type ?? 'pop-up'}${asked} with ${answer}${typed}, before the step that opens it`
    }
    case 'browser.sendKeys':
      return String(input.keys ?? '').includes('ControlOrMeta') ? `Presses ${keysInWords(input.keys)}` : undefined
    case 'browser.hover':
      return `Points at ${element} so the menu it opens shows`
    case 'browser.close':
      return input.what === 'tab' ? 'Closes this tab; the others stay open' : undefined
    default:
      return undefined
  }
}

/** The name an input gets by default: the last words of the step's label, as a lowercase word. */
export function suggestInputName(s: RecordedStep, field: string): string {
  const list = s.step.meta?.list
  const offered = field === 'item' ? list?.inputName : field === 'within.item' ? list?.withinInputName : undefined
  if (offered && /^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(offered)) return offered
  const quoted = field.startsWith('fields.') ? fieldName(s, field) : /"([^"]+)"/.exec(s.step.label ?? '')?.[1] ?? field
  const words = quoted.replace(/[^A-Za-z0-9]+/g, ' ').trim().split(' ').filter(Boolean)
  if (words.length === 0) return field
  return words.map((w, i) => (i === 0 ? w.toLowerCase() : w[0].toUpperCase() + w.slice(1).toLowerCase())).join('')
}

/** The edit for dragging or nudging a step to a new place among the live steps. */
export const moveOp = (s: RecordedStep, toIndex: number): EditOp => ({ op: 'move', seq: s.seq, toIndex })

/** Password steps that still have no saved login: the recording can't be saved until each has one. */
export const missingLogins = (steps: RecordedStep[] | undefined): RecordedStep[] =>
  liveSteps(steps).filter(s => isPassword(s) && !s.step.secretRef)

/** The host of a start page, or null while the address is not a full http(s) URL yet. */
export function hostOf(url: string): string | null {
  try {
    const parsed = new URL(url.trim())
    return /^https?:$/.test(parsed.protocol) && parsed.hostname ? parsed.hostname.toLowerCase() : null
  } catch {
    return null
  }
}

/** Whether a host is on a browser's allowed-sites list (`example.com` or `*.example.com`), as the extension checks it. */
export function siteAllowed(host: string, patterns: string[]): boolean {
  return patterns.some(raw => {
    const pattern = raw.trim().toLowerCase()
    if (pattern.startsWith('*.')) return host.endsWith(pattern.slice(1))
    return host === pattern
  })
}

/** Whether the step chooses an item from a list the page shows. */
export const isListChoice = (s: RecordedStep): boolean => s.step.action === 'browser.clickItem'

/**
 * The edits that make a recording reusable: each list choice's item (and the card it is chosen
 * in) not yet an input becomes one, named as the recording suggests and unique, with the recorded
 * item as its default. Run as is, the workflow does what was recorded; given other values, it
 * chooses another movie, date or showtime.
 */
export function reusableOps(steps: RecordedStep[] | undefined): EditOp[] {
  const live = liveSteps(steps)
  const used = new Set(live.flatMap(s => Object.values(s.step.mappings ?? {}).flatMap(m => m.name ? [m.name] : [])))
  const ops: EditOp[] = []
  for (const s of live) {
    if (!isListChoice(s) || choosesEachItem(live, s)) continue
    for (const { field, value } of mappableFields(s)) {
      if ((field !== 'item' && field !== 'within.item') || s.step.mappings?.[field]) continue
      const base = suggestInputName(s, field)
      let name = base
      for (let n = 2; used.has(name); n++) name = `${base}${n}`
      used.add(name)
      ops.push({ op: 'map', seq: s.seq, field, input: { name, type: 'text', default: value } })
    }
  }
  return ops
}

/** The live steps whose mappings use this input name (an input can feed several steps). */
export function stepsUsingInput(steps: RecordedStep[] | undefined, name: string): RecordedStep[] {
  return liveSteps(steps).filter(s =>
    Object.values(s.step.mappings ?? {}).some(m => m.name === name))
}

/** The edits that stop a field being an input: the recorded value stays and is used as is. */
export function unmapOps(targets: { step: RecordedStep; field: string }[]): EditOp[] {
  return targets.map(({ step, field }) => ({ op: 'map', seq: step.seq, field, input: null }))
}

/** List choices that follow the list this step chooses from (they would lose their anchor). */
export function dependentListChoices(steps: RecordedStep[] | undefined, s: RecordedStep): RecordedStep[] {
  const title = s.step.meta?.list?.title
  if (!title) return []
  return liveSteps(steps).filter(other => other.seq !== s.seq
    && other.step.meta?.list?.dependsOn?.title === title)
}

/** The page a step ran on (origin and path), for grouping; steps with no page inherit the previous one. */
function pageKey(s: RecordedStep): string | null {
  const url = s.step.meta?.url
  if (typeof url !== 'string' || !url) return null
  try {
    const parsed = new URL(url)
    return parsed.origin + parsed.pathname
  } catch {
    return url
  }
}

/**
 * Tidy up: steps grouped by the page they ran on, pages in the order first visited, the steps of
 * each page in their current relative order. Returns the new order of seqs and which moved, or
 * null when nothing changes or the recording has conditions (their blocks must not be split).
 */
export function pageArrangement(steps: RecordedStep[] | undefined):
  { order: number[]; moved: Set<number> } | { blocked: string } | null {
  const live = liveSteps(steps)
  if (live.some(isCondition) || live.some(isLoop)) {
    return { blocked: 'This recording has conditions or loops, and Tidy up does not reorder those yet.' }
  }
  const keys: string[] = []
  let last = ''
  for (const s of live) {
    const key = pageKey(s) ?? last
    keys.push(key)
    last = key
  }
  const pageOrder: string[] = []
  for (const key of keys) if (!pageOrder.includes(key)) pageOrder.push(key)
  const order = pageOrder.flatMap(page => live.filter((_, i) => keys[i] === page).map(s => s.seq))
  const moved = new Set(order.filter((seq, i) => live[i]?.seq !== seq))
  return moved.size === 0 ? null : { order, moved }
}

/** The move edits that take the live steps to the given seq order, as the server applies them. */
export function movesFor(steps: RecordedStep[] | undefined, order: number[]): EditOp[] {
  return movesBetween(liveSteps(steps).map(s => s.seq), order)
}

/** The move edits that turn one seq order into another. */
export function movesBetween(from: number[], order: number[]): EditOp[] {
  const current = [...from]
  const ops: EditOp[] = []
  for (let i = 0; i < order.length; i++) {
    if (current[i] === order[i]) continue
    const from = current.indexOf(order[i])
    current.splice(from, 1)
    current.splice(i, 0, order[i])
    ops.push({ op: 'move', seq: order[i], toIndex: i })
  }
  return ops
}

/** A condition's start (`flow.if`), its "Otherwise" (`flow.else`) or its end (`flow.endIf`). */
export function isCondition(step: RecordedStep): boolean {
  return step.step.action === 'flow.if' || step.step.action === 'flow.else' || step.step.action === 'flow.endIf'
}

/** A loop's start (`flow.each`, "Repeat for each …") or its end (`flow.endEach`). */
export function isLoop(step: RecordedStep): boolean {
  return step.step.action === 'flow.each' || step.step.action === 'flow.endEach'
}

/** How deep in conditions and loops each step is: their own steps are one deeper than they are. */
export function conditionDepths(steps: RecordedStep[]): number[] {
  let depth = 0
  return steps.map(s => {
    if (s.step.action === 'flow.endIf' || s.step.action === 'flow.endEach') { depth = Math.max(0, depth - 1); return depth }
    // "Otherwise" lines up with its condition; the steps after it are inside again.
    if (s.step.action === 'flow.else') return Math.max(0, depth - 1)
    const at = depth
    if (s.step.action === 'flow.if' || s.step.action === 'flow.each') depth += 1
    return at
  })
}

/** The loop (its `flow.each` step) a step is inside, if any. */
export function loopOf(steps: RecordedStep[], s: RecordedStep): RecordedStep | undefined {
  let open: RecordedStep | undefined
  for (const step of steps) {
    if (step.seq === s.seq) return open
    if (step.step.action === 'flow.each') open = step
    if (step.step.action === 'flow.endEach') open = undefined
  }
  return undefined
}

/** A list choice inside a loop over the same list: each run of the loop chooses its own item. */
export function choosesEachItem(steps: RecordedStep[], s: RecordedStep): boolean {
  if (!isListChoice(s)) return false
  const loop = loopOf(steps, s)
  const css = (loop?.step.input?.list as { itemCss?: unknown } | undefined)?.itemCss
  return typeof css === 'string' && css !== '' && css === s.step.input?.itemCss
}

/** A value an earlier "Read text" step read under a name, that a step may use instead of an input. */
export interface EarlierValue { variable: string; label: string; asValue: boolean }

/**
 * The named values read before a step, that it can use: those read outside any loop, and inside a
 * loop also those read earlier in the same loop. A value read inside a loop is never offered after
 * it (as the server allows; a value read before a loop is given to each item).
 */
export function earlierValues(steps: RecordedStep[], s: RecordedStep): EarlierValue[] {
  const live = liveSteps(steps)
  const here = loopOf(live, s)?.seq
  const out: EarlierValue[] = []
  for (const step of live) {
    if (step.seq === s.seq) break
    const variable = step.step.meta?.variable
    const readIn = loopOf(live, step)?.seq
    if (step.step.action !== 'browser.getText' || !variable || (readIn !== undefined && readIn !== here)) continue
    out.push({ variable, label: step.step.label ?? variable, asValue: !!step.step.meta?.readAs && step.step.meta.readAs.as !== 'text' })
  }
  return out
}

/** Whether a name can name a value: letters, numbers and underscores, starting with a letter. */
export const validValueName = (name: string): boolean => /^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(name) && name !== 'start' && name !== 'end'

/** Other live steps that already read a value under this name. */
export const valueNameTaken = (steps: RecordedStep[] | undefined, name: string, except: number): boolean =>
  liveSteps(steps).some(s => s.seq !== except && s.step.meta?.variable === name)

/**
 * Conditions and loops a save leaves out because nothing is inside them (straight followed by
 * their end, or by an "Otherwise" with nothing under it), as the server's step compiler does.
 * Their seqs.
 */
export function emptyConditions(steps: RecordedStep[]): number[] {
  const left = steps.map(s => ({ action: s.step.action, seq: s.seq }))
  const empty: number[] = []
  let removed = true
  while (removed) {
    removed = false
    let depth = 0
    for (let i = 0; i < left.length && !removed; i++) {
      const { action } = left[i]
      const next = left[i + 1]?.action ?? ''
      if (action === 'flow.if') depth++
      if (action === 'flow.endIf') depth = Math.max(0, depth - 1)
      if (action === 'flow.else' && (depth === 0 || next === 'flow.endIf' || next === 'flow.else')) {
        left.splice(i, 1); removed = true
      } else if ((action === 'flow.if' && next === 'flow.endIf') || (action === 'flow.each' && next === 'flow.endEach')) {
        empty.push(left[i].seq); left.splice(i, 2); removed = true
      }
    }
  }
  return empty
}

/** The optional details of an input as the Make-input dialog edits them: plain text boxes. */
export interface InputDetails {
  label: string
  group: string
  ask: '' | 'atStep' | 'ifMissing'
  options: string
  synonyms: string
  min: string
  max: string
  pattern: string
  patternHint: string
}

export function detailsOf(m: RecordingInput | undefined): InputDetails {
  return {
    label: m?.label ?? '',
    group: m?.group ?? '',
    ask: m?.ask === 'atStep' || m?.ask === 'ifMissing' ? m.ask : '',
    options: (m?.options ?? []).join('\n'),
    synonyms: Object.entries(m?.synonyms ?? {}).map(([k, v]) => `${k} = ${v}`).join('\n'),
    min: m?.min !== undefined ? String(m.min) : '',
    max: m?.max !== undefined ? String(m.max) : '',
    pattern: m?.pattern ?? '',
    patternHint: m?.patternHint ?? '',
  }
}

const lines = (text: string) => text.split('\n').map(l => l.trim()).filter(Boolean)

function synonymsOf(text: string): Record<string, string> {
  const out: Record<string, string> = {}
  for (const line of lines(text)) {
    const at = line.lastIndexOf('=')
    if (at > 0 && line.slice(at + 1).trim()) out[line.slice(0, at).trim()] = line.slice(at + 1).trim()
  }
  return out
}

/** What is wrong with the details as typed, or null. */
export function detailsProblem(d: InputDetails): string | null {
  const min = d.min.trim() ? Number(d.min) : undefined
  const max = d.max.trim() ? Number(d.max) : undefined
  if ((min !== undefined && !Number.isFinite(min)) || (max !== undefined && !Number.isFinite(max))) return 'The smallest and largest must be numbers'
  if (min !== undefined && max !== undefined && min > max) return "The smallest can't be above the largest"
  if (d.pattern.trim()) {
    try { new RegExp(d.pattern) } catch { return 'That pattern is not a valid regular expression' }
  }
  const options = new Set(lines(d.options))
  const unknown = Object.values(synonymsOf(d.synonyms)).find(v => !options.has(v))
  if (unknown) return `"${unknown}" is not one of the accepted values`
  return null
}

/** The details as the input's keys, leaving out what was left empty. */
export function detailsInput(d: InputDetails, type: string): Partial<RecordingInput> {
  const options = lines(d.options)
  const synonyms = synonymsOf(d.synonyms)
  return {
    ...(d.label.trim() ? { label: d.label.trim() } : {}),
    ...(d.group.trim() ? { group: d.group.trim() } : {}),
    ...(d.ask ? { ask: d.ask } : {}),
    ...(options.length ? { options } : {}),
    ...(options.length && Object.keys(synonyms).length ? { synonyms } : {}),
    ...(type === 'number' && d.min.trim() ? { min: Number(d.min) } : {}),
    ...(type === 'number' && d.max.trim() ? { max: Number(d.max) } : {}),
    ...(type === 'text' && !options.length && d.pattern.trim() ? { pattern: d.pattern.trim() } : {}),
    ...(type === 'text' && !options.length && d.pattern.trim() && d.patternHint.trim() ? { patternHint: d.patternHint.trim() } : {}),
  }
}
