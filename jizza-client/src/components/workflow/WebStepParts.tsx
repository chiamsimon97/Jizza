import type { BrowserAgent, WaitOutcome } from '@/api/web'
import { fieldClass } from '@/components/ui/SlideOver'
import { WaitOutcomes } from '@/components/web/WaitOutcomes'
import { ASSERT_CHECKS, ASSERT_PAGE_CHECKS, ASSERT_TEXT_CHECKS, NUMBER_COMPARES } from './canvasModel'
import { ElementField, Labelled } from './CanvasInspector'
import { MappedField, type MappingContext } from './MappedField'

type Inputs = Record<string, unknown>

const EXPECTED: Record<string, string> = { text: 'Expected text', value: 'Expected value', url: 'Expected page address', title: 'Expected page title' }

/** The inputs "Check the page shows" edits itself, so the step's other fields leave them out. */
export const ASSERT_OWN_INPUTS = new Set(['check', 'text', 'match', 'ignoreCase', 'soft', 'message', 'timeoutMs', 'compare', 'number'])

/** "What to check": first, as it decides which of the other fields the check needs. */
export function AssertCheckField({ inputs, missing, setInputs }: {
  inputs: Inputs; missing?: boolean; setInputs: (patch: Inputs) => void
}) {
  const check = typeof inputs.check === 'string' ? inputs.check : ''
  return (
    <Labelled label="What to check" required missing={missing}>
      <select aria-label="What to check" className={fieldClass} value={check}
        onChange={e => setInputs({
          check: e.target.value || undefined,
          ...(ASSERT_TEXT_CHECKS.has(e.target.value) ? {} : { text: undefined, match: undefined, ignoreCase: undefined }),
          ...(e.target.value === 'number' ? {} : { compare: undefined, number: undefined }),
        })}>
        <option value="">Choose…</option>
        {ASSERT_CHECKS.map(c => <option key={c.value} value={c.value}>{c.label}</option>)}
      </select>
    </Labelled>
  )
}

/** What a check expects, what happens when it fails, and how long it keeps looking. */
export function AssertFields({ inputs, mapping, isMissing, setInputs }: {
  inputs: Inputs; mapping: MappingContext; isMissing: (field: string) => boolean
  setInputs: (patch: Inputs) => void
}) {
  const check = typeof inputs.check === 'string' ? inputs.check : ''
  const seconds = typeof inputs.timeoutMs === 'number' ? String(inputs.timeoutMs / 1000) : ''
  return <>
    {ASSERT_TEXT_CHECKS.has(check) && <>
      <Labelled group label={EXPECTED[check]} required missing={isMissing('inputs.text')}
        hint="Spaces at the ends and runs of spaces are ignored. Map it to check a run input or an earlier step's value.">
        <MappedField key={check} aria-label={EXPECTED[check]} mode="template" context={mapping}
          value={typeof inputs.text === 'string' ? inputs.text : ''} onChange={v => setInputs({ text: v })} />
      </Labelled>
      <div className="grid grid-cols-2 gap-2">
        <Labelled label="Match">
          <select aria-label="Match" className={fieldClass} value={inputs.match === 'equals' || inputs.match === 'matches' ? inputs.match : 'contains'}
            onChange={e => setInputs({ match: e.target.value === 'contains' ? undefined : e.target.value })}>
            <option value="contains">Contains</option>
            <option value="equals">Equals</option>
            <option value="matches">Matches pattern</option>
          </select>
        </Labelled>
        <label className="flex items-center gap-2 self-end pb-2 text-xs text-gray-700 dark:text-gray-300">
          <input type="checkbox" aria-label="Ignore case" checked={inputs.ignoreCase === true}
            onChange={e => setInputs({ ignoreCase: e.target.checked || undefined })} /> Ignore case
        </label>
      </div>
      {inputs.match === 'matches' && <p className="text-[11px] text-gray-500">A regular expression, without slashes, such as ^INV-\d+$.</p>}
    </>}
    {check === 'number' && <>
      <Labelled label="The number shown is" required missing={isMissing('inputs.compare')}
        hint="The first number in the element's text (a field: its value) is read; currency signs and thousands separators are ignored.">
        <select aria-label="Compare" className={fieldClass} value={typeof inputs.compare === 'string' ? inputs.compare : ''}
          onChange={e => setInputs({ compare: e.target.value || undefined })}>
          <option value="">Choose…</option>
          {NUMBER_COMPARES.map(c => <option key={c.value} value={c.value}>{c.label}</option>)}
        </select>
      </Labelled>
      <Labelled group label="Number to compare with" required missing={isMissing('inputs.number')}
        hint="Map it to compare with a run input or a number an earlier step read.">
        <MappedField aria-label="Number to compare with" mode="template" context={mapping}
          value={typeof inputs.number === 'number' ? String(inputs.number) : typeof inputs.number === 'string' ? inputs.number : ''}
          onChange={v => setInputs({ number: v.trim() !== '' && !v.includes('{{') && Number.isFinite(Number(v)) ? Number(v) : v })} />
      </Labelled>
    </>}
    {check && <>
      <Labelled label="If it fails"
        hint={inputs.soft === true ? 'The run goes on; the step\'s passed output is false, for a later step to use.' : 'The run stops at this step. A failed check is never tried again by itself.'}>
        <select aria-label="If it fails" className={fieldClass} value={inputs.soft === true ? 'soft' : 'stop'}
          onChange={e => setInputs({ soft: e.target.value === 'soft' ? true : undefined })}>
          <option value="stop">Stop the run</option>
          <option value="soft">Note it and go on</option>
        </select>
      </Labelled>
      <Labelled label="Message" hint="Said when the check fails, such as: The total is not what the invoice says.">
        <input aria-label="Message" className={fieldClass} maxLength={300} value={typeof inputs.message === 'string' ? inputs.message : ''}
          onChange={e => setInputs({ message: e.target.value })} />
      </Labelled>
      <Labelled label="Keep looking for (seconds)" hint={`Looks again until the check passes or this time is up, so it also waits. Empty: 5 seconds.${ASSERT_PAGE_CHECKS.has(check) || check === 'gone' ? '' : ' An element that never shows fails the check.'}`}>
        <input type="number" aria-label="Keep looking for (seconds)" min={0} max={120} className={fieldClass} value={seconds}
          onChange={e => {
            const n = Number(e.target.value)
            setInputs({ timeoutMs: e.target.value === '' || Number.isNaN(n) ? undefined : Math.round(Math.max(0, Math.min(120, n)) * 1000) })
          }} />
      </Labelled>
    </>}
  </>
}

/** The file an upload puts on the page: a run input that is a file, or a file an earlier step made. */
export function FileField({ value, mapping, required, missing, onChange }: {
  value: unknown; mapping: MappingContext; required?: boolean; missing?: boolean; onChange: (value: unknown) => void
}) {
  const files = mapping.sources.flatMap(s => s.fields
    .filter(f => f.type === 'file' || /^nodes\.[^.]+\.file$/.test(f.expr))
    .map(f => ({ value: `{{ ${f.expr} }}`, label: `${s.label}: ${f.label}` })))
  const current = typeof value === 'string' ? value : ''
  return (
    <Labelled group label="File" required={required} missing={missing}
      hint="Add a run input of type File on the start step to choose the file on each run, or use a file an earlier step downloaded.">
      {files.length > 0 && (
        <select aria-label="File from" className={fieldClass} value={files.some(f => f.value === current) ? current : ''}
          onChange={e => onChange(e.target.value || undefined)}>
          <option value="">Choose a file…</option>
          {files.map(f => <option key={f.value} value={f.value}>{f.label}</option>)}
        </select>
      )}
      <MappedField aria-label="File" mode="template" context={mapping} value={current} onChange={v => onChange(v)} />
    </Labelled>
  )
}

/**
 * "Wait until the page answers" in the builder: the outcomes the browser looks for are the step's
 * inputs, and what the run does with each (carry on, or stop with a message) is the step's own
 * rule, kept beside them as a recording keeps it.
 */
export function WaitForFields({ inputs, rules, browsers, deviceId, mapping, missing, onChange }: {
  inputs: Inputs; rules: unknown; browsers?: BrowserAgent[]; deviceId?: string; mapping: MappingContext; missing?: boolean
  onChange: (outcomes: WaitOutcome[], onOutcome: Inputs | undefined) => void
}) {
  const raw = Array.isArray(inputs.outcomes) ? inputs.outcomes as WaitOutcome[] : []
  const ruleOf = rules && typeof rules === 'object' && !Array.isArray(rules) ? rules as Record<string, { then?: string; message?: string }> : {}
  const shown: WaitOutcome[] = raw.map(o => ruleOf[o.name]?.then === 'stop'
    ? { ...o, then: 'stop', ...(ruleOf[o.name].message ? { message: ruleOf[o.name].message } : {}) } : o)
  const save = (next: WaitOutcome[]) => {
    const onOutcome: Inputs = {}
    const outcomes = next.map(({ then, message, ...o }) => {
      if (then === 'stop') onOutcome[o.name] = { then: 'stop', ...(message ? { message } : {}) }
      return o
    })
    onChange(outcomes, Object.keys(onOutcome).length > 0 ? onOutcome : undefined)
  }
  const names = new Set(raw.map(o => o.name))
  return (
    <Labelled group label="What can happen next" required missing={missing}
      hint="The first one the page shows is the outcome; later steps can read its name as outcome.">
      <WaitOutcomes outcomes={shown} onChange={save} />
      {raw.length < 8 && (
        <ElementField label="Add an element it waits for" value={undefined} deviceId={deviceId} browsers={browsers}
          hasEarlierOpen mapping={mapping} onChange={value => {
            if (!value || typeof value !== 'object') return
            const label = typeof (value as { label?: unknown }).label === 'string' ? ((value as { label: string }).label).trim().slice(0, 60) : ''
            let name = label || `Outcome ${raw.length + 1}`
            for (let n = 2; names.has(name); n++) name = `${label || 'Outcome'} ${n}`
            save([...shown, { name, element: value as Record<string, unknown> }])
          }} />
      )}
    </Labelled>
  )
}
