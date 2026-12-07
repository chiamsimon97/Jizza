/**
 * The words the field and form panels say about what they hold: the one-sentence summary under
 * the header, the status in the footer, and the folded sections' one-line summaries. Pure, so
 * they are always true to the settings and can be tested without rendering.
 */
import {
  CHOICE_TYPES, COMPUTED_TYPES, FILE_TYPES, LAYOUT_TYPES, SPEC_BY_TYPE, flatten, isInput,
  type FieldType, type FormField,
} from './formModel'
import { labelOf } from './stepFields'

/** What the field asks for, after "Asks for". */
const ASKS: Partial<Record<FieldType, string>> = {
  name: 'a first and last name', email: 'an email address', address: 'a postal address', phone: 'a phone number',
  single_line: 'a short answer', multi_line: 'a long answer', number: 'a number', date: 'a date', time: 'a time',
  rich_text: 'formatted text', url: 'a web address', image: 'a picture', percent: 'a percentage', decimal: 'a decimal number',
  datetime: 'a date and time', signature: 'a signature', file: 'a file', audio: 'a voice recording', video: 'a video',
  qr_code: 'a QR code or barcode', subform: 'rows in a table', lookup: 'one answer sent to another form',
}

/** The kind of value a workflow gets from the field, for Gives back. */
export function valueKind(type: FieldType): string {
  if (FILE_TYPES.has(type)) return 'A file, with its name and type'
  switch (type) {
    case 'number': case 'decimal': case 'percent': case 'currency': case 'auto_number': case 'formula': return 'A number'
    case 'decision': return 'Yes or no (true or false)'
    case 'multi_select': case 'checkbox': return 'A list of the chosen words'
    case 'dropdown': case 'radio': return 'The chosen words'
    case 'subform': return 'A list of rows, one value per column'
    case 'name': return 'First and last name'
    case 'address': return 'The address in parts'
    case 'date': return 'A date, like 2026-12-31'
    case 'time': return 'A time, like 14:30'
    case 'datetime': return 'A date and time'
    default: return 'Text'
  }
}

export const typeLabel = (type: FieldType): string => SPEC_BY_TYPE[type]?.label ?? type

const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`

function limits(f: FormField, unit = ''): string | null {
  const has = (v?: number) => typeof v === 'number' && !Number.isNaN(v)
  if (has(f.min) && has(f.max)) return `from ${f.min}${unit} to ${f.max}${unit}`
  if (has(f.min)) return `at least ${f.min}${unit}`
  if (has(f.max)) return `at most ${f.max}${unit}`
  return null
}

/** What the field fills when it was made from a workflow step: "Message in Tell finance". */
export function fillsText(field: FormField, stepLabel?: string): string | null {
  const b = field.binding
  if (!b) return null
  if (b.mode === 'input') return 'a start input of its workflow'
  const last = b.path[b.path.length - 1]
  const setting = last === 'value' && b.path.length > 2 ? field.label : labelOf(String(last))
  return stepLabel ? `${setting} in ${stepLabel}` : `${setting} in its step`
}

/** One sentence that reads the field's settings back. */
export function fieldSummary(field: FormField, stepLabel?: string): string {
  const t = field.type
  if (t === 'note') return 'Shows a note to people. There is nothing to answer.'
  if (t === 'section') return 'Starts a new part of the form with a heading. There is nothing to answer.'
  const saved = field.name ? ` Saved as ${field.name}.` : ''
  if (t === 'formula') return `Works out ${field.formula?.trim() || 'a value (no calculation yet)'} when the form is sent. People don’t fill it in.${saved}`
  if (t === 'auto_number') return `Numbers each response, starting at ${field.startAt ?? 1}. People don’t fill it in.${saved}`
  let asks: string
  if (CHOICE_TYPES.has(t)) {
    const n = (field.choices ?? []).filter(c => c.trim()).length
    const many = t === 'multi_select' || t === 'checkbox'
    asks = n === 0 ? `Asks people to pick ${many ? 'choices' : 'a choice'}, but it has no choices yet`
      : `Asks people to pick ${many ? 'any' : 'one'} of ${plural(n, 'choice')}${t === 'dropdown' ? ' from a list' : ''}`
  } else if (t === 'decision') {
    asks = 'Asks people to tick one box'
  } else if (t === 'currency') {
    asks = `Asks for an amount in ${field.currency ?? 'USD'}`
  } else if (t === 'lookup') {
    asks = field.lookup?.formId ? 'Asks people to pick an answer sent to another form' : 'Asks people to pick from another form, once you choose which'
  } else if (t === 'subform') {
    asks = `Asks for rows in a table with ${plural((field.columns ?? []).length, 'column')}`
  } else {
    asks = `Asks for ${ASKS[t] ?? 'an answer'}`
  }
  const fills = fillsText(field, stepLabel)
  if (fills && field.binding?.mode !== 'input') asks += ` that fills ${fills}`
  const range = limits(field, t === 'percent' ? '%' : '')
  if (range) asks += `, ${range}`
  if (t === 'single_line' && field.maxLength) asks += `, up to ${field.maxLength} characters`
  const must = field.required ? ' Must be answered.' : ' Optional.'
  return `${asks}.${must}${saved}`
}

export type Tone = 'ok' | 'warn' | 'bad'

/** The footer's status in words. */
export function fieldStatus(field: FormField, problem?: string): { text: string; tone: Tone } {
  if (problem) return { text: problem.replace(/\.$/, ''), tone: 'bad' }
  if (field.pending) return { text: 'Suggested, not on the form yet', tone: 'warn' }
  return { text: 'Ready', tone: 'ok' }
}

/** Which section a problem belongs to, so that section opens and shows the badge. */
export function problemSection(field: FormField, problem?: string): 'answer' | 'out' | null {
  if (!problem) return null
  if (/choice|column/i.test(problem) && (CHOICE_TYPES.has(field.type) || field.type === 'subform')) return 'answer'
  return 'out'
}

/** The form panel's summary sentence. */
export function formSummary(fields: FormField[], published: boolean, workflowNames: string[]): string {
  const questions = flatten(fields).filter(f => !f.pending && !LAYOUT_TYPES.has(f.type))
  const asked = questions.filter(isInput).length
  const worked = questions.filter(f => COMPUTED_TYPES.has(f.type)).length
  let s = asked ? `Asks ${plural(asked, 'question')}` : 'Asks nothing yet'
  if (worked) s += ` and works out ${plural(worked, 'value')}`
  s += published ? '. Published: anyone with the link can fill it in.' : '. Not published yet, so only you can see it.'
  if (workflowNames.length === 1) s += ` Each response starts ${workflowNames[0]}.`
  else if (workflowNames.length > 1) s += ` Each response starts ${plural(workflowNames.length, 'workflow')}.`
  else s += ' No workflow starts from it yet.'
  return s
}

/** The top bar's status in words. */
export function formStatus(published: boolean, dirty: boolean): { text: string; tone: Tone } {
  if (!published) return { text: dirty ? 'Draft, not published · changes not saved' : 'Draft, not published yet', tone: dirty ? 'warn' : 'ok' }
  return dirty ? { text: 'Published · changes not saved', tone: 'warn' } : { text: 'Published', tone: 'ok' }
}

/** One short fact for a field's card on the form. */
export function cardFact(field: FormField, stepLabel?: string): string {
  const t = field.type
  if (field.binding && field.binding.mode !== 'input') return `Fills ${fillsText(field, stepLabel)}`
  if (t === 'note' || t === 'section') return 'Nothing to answer'
  if (t === 'formula') return field.formula?.trim() ? `Works out ${field.formula.trim()}` : 'No calculation yet'
  if (t === 'auto_number') return `Starts at ${field.startAt ?? 1}`
  if (CHOICE_TYPES.has(t)) {
    const n = (field.choices ?? []).filter(c => c.trim()).length
    return `${n ? plural(n, 'choice') : 'No choices yet'}${field.required ? ' · must be answered' : ''}`
  }
  return field.required ? 'Must be answered' : 'Optional'
}
