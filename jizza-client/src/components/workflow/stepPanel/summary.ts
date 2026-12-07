import type { CanvasNode } from '../canvasModel'
import { casesOf, fromDuration } from '../canvasModel'

/**
 * The sentences a step's panel shows: one under the step's name that says what the step will do
 * with the values it has now, and one beside each folded section that says what it holds. They read
 * the step's config only (the same keys the engine reads), so they change as the person types.
 */

/** What the panel knows besides the step itself, such as names behind the ids it holds. */
export interface SummaryContext {
  agentName?: string
  toolLabel?: string
  workflowName?: string
  functionName?: string
  serverName?: string
  browserName?: string
  deviceName?: string
  /** The catalog title of a device or web action. */
  actionTitle?: string
}

const str = (v: unknown) => (typeof v === 'string' ? v.trim() : '')
const obj = (v: unknown): Record<string, unknown> => (v && typeof v === 'object' && !Array.isArray(v) ? v as Record<string, unknown> : {})

/** "{{ nodes.read.price }}" reads as "price"; plain text is kept, cut short. */
export function plain(value: unknown, max = 48): string {
  const text = typeof value === 'number' || typeof value === 'boolean' ? String(value) : str(value)
  const read = text.replace(/\{\{\s*([^}]*?)\s*\}\}/g, (_m, expr: string) => {
    const parts = expr.split(/[.\s()]+/).filter(Boolean)
    return parts.length ? parts[parts.length - 1] : 'a value'
  }).replace(/\s+/g, ' ')
  return read.length > max ? `${read.slice(0, max - 1).trimEnd()}…` : read
}

/** What a picked element is called: its recorded name, else its text, else "the element". */
export function elementName(element: unknown): string {
  if (typeof element === 'string') return element.includes('{{') ? 'a mapped element' : element ? 'the element' : ''
  const e = obj(element)
  const label = str(e.label)
  if (label) return `“${plain(label, 40)}”`
  const text = str(obj(e.fingerprint).text)
  if (text) return `“${plain(text, 40)}”`
  return Object.keys(e).length ? 'the element' : ''
}

const quoted = (v: unknown, max = 48) => (plain(v, max) ? `“${plain(v, max)}”` : '')
const lowerFirst = (s: string) => (s ? s[0].toLowerCase() + s.slice(1) : s)

function webSummary(node: CanvasNode, ctx: SummaryContext): string {
  const action = str(node.config.action)
  const inputs = obj(node.config.inputs)
  const el = elementName(inputs.element)
  const on = el ? ` ${el}` : ''
  const value = quoted(inputs.value ?? inputs.text)
  let what: string
  switch (action) {
    case 'browser.open': what = inputs.url ? `Opens ${plain(inputs.url, 60)}` : 'Opens a web page (no address yet)'; break
    case 'browser.click': what = el ? `Clicks${on}` : 'Clicks an element (pick it under Target)'; break
    case 'browser.clickItem': what = `Chooses ${quoted(inputs.item) || 'an item'} from the list${el ? ` with${on}` : ''}`; break
    case 'browser.hover': what = `Points at${on || ' an element'}`; break
    case 'browser.setText': what = `Types ${value || 'text'} into${on || ' a box'}`; break
    case 'browser.typeInto': what = `Types ${value || 'text'} key by key into${on || ' a box'}`; break
    case 'browser.getText': what = `Reads the text of${on || ' an element'}`; break
    case 'browser.setCheckbox': what = `${inputs.checked === false ? 'Unticks' : 'Ticks'}${on || ' a checkbox'}`; break
    case 'browser.selectOption': what = `Chooses ${quoted(inputs.item) || 'an item'} in${on || ' a dropdown'}`; break
    case 'browser.selectItem': what = `Chooses ${quoted(inputs.item) || 'an item'}${el ? ` in${on}` : ''}`; break
    case 'browser.setDate': case 'browser.pickDate': what = `Sets the date ${quoted(inputs.value) || ''}${el ? ` in${on}` : ''}`.replace(/\s+/g, ' ').trim(); break
    case 'browser.scroll': what = `Scrolls ${inputs.to === 'bottom' ? 'to the bottom' : inputs.to === 'top' ? 'to the top' : el ? `to${on}` : 'the page'}`; break
    case 'browser.wait': what = 'Waits before the next step'; break
    case 'browser.refresh': what = 'Refreshes the page'; break
    case 'browser.back': what = 'Goes back a page'; break
    case 'browser.forward': what = 'Goes forward a page'; break
    case 'browser.close': what = 'Closes the browser'; break
    case 'browser.screenshot': what = el ? `Takes a picture of${on}` : 'Takes a picture of the page'; break
    case 'browser.fillForm': what = `Fills ${countWord(Array.isArray(inputs.fields) ? inputs.fields.length : 0, 'field', 'fields')}`; break
    case 'browser.fillLayer': what = 'Fills the whole form, then clicks one of its buttons'; break
    case 'browser.uploadFile': what = `Uploads a file${el ? ` to${on}` : ''}`; break
    case 'browser.download': what = 'Downloads a file'; break
    case 'browser.assert': what = 'Checks the page shows what you expect'; break
    case 'browser.exists': what = `Checks${on || ' an element'} is on the page`; break
    default: what = ctx.actionTitle ? `${ctx.actionTitle}${on}` : `Runs a web step${on}`
  }
  const where = ctx.browserName ? ` in ${ctx.browserName}` : str(node.config.target) === 'any' ? ' in any browser' : ' in the same browser as earlier steps'
  return `${what}${where}.`
}

function countWord(n: number, one: string, many: string): string {
  return n === 0 ? `no ${many} yet` : `${n} ${n === 1 ? one : many}`
}

/** The sentence under the step's name: what it will do with the values it has now. */
export function stepSummary(node: CanvasNode, ctx: SummaryContext = {}): string {
  const c = node.config
  switch (node.type) {
    case 'TRIGGER': return 'Where the workflow begins. The run’s inputs are listed under Gives back.'
    case 'END': return Array.isArray(c.outputs) && c.outputs.length ? `Finishes the run and gives back ${countWord(c.outputs.length, 'value', 'values')}.` : 'Finishes the run.'
    case 'AGENT_STEP': return `Asks ${ctx.agentName ?? 'an agent'} to ${lowerFirst(plain(c.instruction, 70)) || 'do a task (say what under What to do)'}${/[.!?]$/.test(plain(c.instruction, 70)) ? '' : '.'}`
    case 'HUMAN_INTERVENTION': return c.prompt ? `Pauses and asks you: ${quoted(c.prompt, 70)}.` : 'Pauses and asks you before it carries on.'
    case 'CONNECTOR_TOOL': return ctx.toolLabel || str(c.toolName) ? `Runs ${ctx.toolLabel || str(c.toolName)} on your connected service.` : 'Runs an action on a connected service (choose one).'
    case 'MCP_TOOL': return str(c.tool) ? `Calls ${str(c.toolLabel) || str(c.tool)} on ${ctx.serverName || str(c.serverName) || 'its MCP server'}.` : 'Calls a tool on an MCP server you added (choose one).'
    case 'HTTP_REQUEST': return c.url ? `Sends a ${str(c.method) || 'POST'} request to ${plain(c.url, 60)}.` : 'Calls a web address (no address yet).'
    case 'TRANSFORM': return c.expression ? `Works out ${plain(c.expression, 60)} for later steps.` : 'Works out a value for later steps (write the formula).'
    case 'BRANCH': return c.condition ? `Goes the Yes way when ${plain(c.condition, 60)}, else the No way.` : 'Splits the run yes or no (write the condition).'
    case 'FILTER': return c.condition ? `Carries on only if ${plain(c.condition, 60)}; otherwise this path stops.` : 'Carries on only when a condition is true (write it).'
    case 'SWITCH': { const n = casesOf(c).length; return `Picks the first of ${countWord(n, 'path', 'paths')} whose condition is true${c.defaultLabel || n ? ', else the Otherwise path' : ''}.` }
    case 'PARALLEL': return 'Runs every connected path at the same time.'
    case 'JOIN': return str(c.timeout) === 'none' ? 'Waits for every path to arrive, however long it takes, then carries on.' : `Waits for every path to arrive, ${durationWords(str(c.timeout) || 'PT1H')} at most, then carries on.`
    case 'WAIT': return c.until ? `Waits until ${plain(c.until, 40)}, then carries on.` : `Waits ${durationWords(str(c.duration) || 'PT1H')}, then carries on.`
    case 'SUB_WORKFLOW': return `Runs ${ctx.workflowName || str(c.workflowName) || 'another workflow (choose one)'} as one step.`
    case 'FOR_EACH': return `Runs ${ctx.workflowName || str(c.workflowName) || 'a workflow'} once for each item in ${plain(c.items, 40) || 'a list'}.`
    case 'APPROVAL': return c.prompt ? `Waits for you to approve ${quoted(c.prompt, 60)}.` : 'Waits for you to approve or reject.'
    case 'SCRIPT': return ctx.functionName || c.functionName ? `Runs your function ${ctx.functionName || str(c.functionName)}.` : 'Runs a script you write.'
    case 'SET_VARIABLE': return `Keeps ${countWord(Array.isArray(c.variables) ? c.variables.length : 0, 'value', 'values')} for later steps.`
    case 'STORAGE': return storageSummary(str(c.action) || 'get', quoted(c.key) || 'a value')
    case 'NOTIFY': return `Sends you ${quoted(c.title || c.message, 60) || 'a notification'}${str(c.channel) === 'email' ? ' by email' : str(c.channel) === 'both' ? ' in the app and by email' : ' in the app'}.`
    case 'ORG_JOB': return 'Works on the job that reached you, as your agent would.'
    case 'DEVICE_ACTION':
      if (c.preset === 'web') return webSummary(node, ctx)
      return `${ctx.actionTitle || str(c.actionTitle) || 'Runs an action'}${ctx.deviceName || str(c.deviceName) ? ` on ${ctx.deviceName || str(c.deviceName)}` : ' on one of your devices'}.`
  }
  return ''
}

function storageSummary(action: string, key: string): string {
  switch (action) {
    case 'set': return `Remembers ${key} for later runs.`
    case 'delete': return `Forgets ${key}.`
    case 'increment': return `Adds to the number kept as ${key}.`
    case 'append': return `Adds to the list kept as ${key}.`
    default: return `Reads ${key}, kept from earlier runs.`
  }
}

/** "PT1H" → "1 hour", "P2D" → "2 days". */
export function durationWords(iso: string): string {
  const d = fromDuration(iso)
  if (!d) return iso
  const unit = d.unit.replace(/s$/, '')
  return `${d.amount} ${d.amount === 1 ? unit : `${unit}s`}`
}

/** "1500" ms → "1.5 s", "60000" → "1 min". */
export function secondsWords(seconds: number): string {
  if (seconds >= 60 && seconds % 60 === 0) return `${seconds / 60} min`
  return `${Math.round(seconds * 10) / 10} s`
}

/** The folded Timing & reliability line: tries, the wait between them and any time limit. */
export function timingSummary(config: Record<string, unknown>, extra: { timeLimitSeconds?: number; withTries?: boolean; more?: string[] } = {}): string {
  const retry = obj(config.retry)
  const parts: string[] = []
  if (extra.withTries !== false) {
    const tries = typeof retry.maxAttempts === 'number' ? retry.maxAttempts : 3
    const gap = typeof retry.backoffMillis === 'number' ? retry.backoffMillis / 1000 : 1
    parts.push(tries <= 1 ? 'No retries' : `${tries} tries, ${secondsWords(gap)} apart`)
  }
  if (extra.timeLimitSeconds !== undefined) parts.push(`${secondsWords(extra.timeLimitSeconds)} limit`)
  parts.push(...(extra.more ?? []))
  return parts.join(' · ')
}

/** The folded If it fails line. */
export function failSummary(config: Record<string, unknown>): string {
  if (config.onFailure === 'dead_letter') return 'Stop the run'
  const late = config.ifNoAnswer === 'skip' ? 'skip it' : config.ifNoAnswer === 'retry' ? 'try again' : 'stop'
  return `Ask me; if I don't answer, ${late}`
}

/** The folded More line. */
export function moreSummary(config: Record<string, unknown>): string {
  const parts = [str(config.note) ? 'Has a note' : 'No note']
  if (config.allowBack === true) parts.push('can go back')
  return parts.join(' · ')
}
