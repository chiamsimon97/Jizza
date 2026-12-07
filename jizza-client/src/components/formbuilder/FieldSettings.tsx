import { useState } from 'react'
import { Check, Copy, GripVertical, Inbox, Link2, LogOut, Plus, Trash2, Workflow as WorkflowIcon, X } from 'lucide-react'
import type { FormDto, LinkedWorkflow } from '@/api/forms'
import { Button } from '@/components/ui/Button'
import { Switch } from '@/components/ui/Switch'
import type { WorkflowDto } from '@/types'
import { inputClass } from './FieldInput'
import {
  CHOICE_TYPES, COMPUTED_TYPES, LAYOUT_TYPES, SPEC_BY_TYPE, flatten, linkNameOf,
  type FormField, type FormSettings, type SubformColumn,
} from './formModel'
import {
  Banner, Destination, Fact, FoldCard, FormIcon, PanelFooter, PanelHeader, Row,
} from './panelParts'
import { fieldStatus, fieldSummary, fillsText, formSummary, problemSection, typeLabel, valueKind } from './summary'

const NUMBER_TYPES = new Set(['number', 'decimal', 'percent', 'currency'])
const PLACEHOLDER_TYPES = new Set(['single_line', 'multi_line', 'email', 'phone', 'url', 'number', 'decimal', 'percent', 'currency', 'qr_code'])
const CURRENCIES = ['USD', 'EUR', 'GBP', 'INR', 'SGD', 'MYR', 'AUD', 'CAD', 'JPY', 'AED']

/** The step layout a field made from a workflow step sits in. */
function layoutOf(fields: FormField[], id: string): FormField | undefined {
  return fields.find(f => f.type === 'step_layout' && f.children?.some(c => c.id === id))
}

interface Props {
  field: FormField
  fields: FormField[]
  forms: FormDto[] | undefined
  currentFormId?: string
  /** The workflows this form starts. */
  linked?: LinkedWorkflow[]
  problem?: string
  onChange: (patch: Partial<FormField>) => void
  onClose?: () => void
  onKeep?: () => void
  onRemove?: () => void
  /** Missing for a step layout's fields, which stay with their step. */
  onDuplicate?: () => void
}

/**
 * The selected field's panel: header with a summary sentence, a banner for a suggestion or a
 * problem, where the answer goes, then Question, Answer, Rules, Gives back and More, always in
 * that order, and the status in words. Only the screen changes: every setting is the same key.
 */
export function FieldSettings({ field, fields, forms, currentFormId, linked = [], problem, onChange, onClose, onKeep, onRemove, onDuplicate }: Props) {
  const spec = SPEC_BY_TYPE[field.type]
  const t = field.type
  const input = !LAYOUT_TYPES.has(t)
  const computed = COMPUTED_TYPES.has(t)
  const startInput = field.binding?.mode === 'input'
  const layout = layoutOf(fields, field.id)
  const stepLabel = layout?.stepLabel
  const workflowName = layout?.workflowName
  const attention = problemSection(field, problem)
  const renameWithLabel = (label: string) => {
    // A new field's saved-as name follows its label until the person sets one themselves.
    const follows = field.name === linkNameOf(field.label) || !field.name
    onChange(follows && !startInput && input ? { label, name: linkNameOf(label) } : { label })
  }
  const labelWord = t === 'decision' ? 'Words beside the box' : t === 'section' || t === 'note' ? 'Heading' : computed ? 'Label' : 'Question'
  const answer = answerSettings(field, fields, forms?.filter(f => f.id !== currentFormId), onChange, problem)
  const hasRules = input && !computed
  const family = field.pending ? 'suggested' : spec?.group ?? 'text'

  return (
    <div className="flex flex-col gap-3" data-testid="field-panel">
      <PanelHeader family={family} icon={spec?.icon ?? WorkflowIcon} typeLabel={typeLabel(t)} title={field.label}
        summary={fieldSummary(field, stepLabel)} onClose={onClose} closeLabel="Close field settings" />

      {field.pending && (
        <Banner tone="warn" title="Suggested by Jizza">
          <p>Made from the step {stepLabel ? `“${stepLabel}”` : 'it fills'}. People won’t see it until you keep it.</p>
          <div className="flex flex-wrap gap-2">
            {onKeep && <Button size="sm" onClick={onKeep}><Check className="h-4 w-4" />Keep on the form</Button>}
            {onRemove && <Button size="sm" variant="secondary" onClick={onRemove}>Remove</Button>}
          </div>
        </Banner>
      )}
      {problem && !field.pending && <Banner tone="bad" title="Needs one thing before you can save"><p>{problem}</p></Banner>}

      {input && (field.binding && !startInput
        ? <Destination kicker="Answer fills" icon={LogOut} title={fillsText(field, stepLabel) ?? 'A step setting'}
            sub={`${workflowName ?? 'Its workflow'} · for that run only, as plain text`} live />
        : linked.length
          ? <Destination kicker="Answer goes to" icon={WorkflowIcon} title={linked.length === 1 ? linked[0].name : `${linked[0].name} and ${linked.length - 1} more`}
              sub={`${linked.every(w => w.enabled) ? 'On' : linked.some(w => w.enabled) ? 'Some on' : 'Off'} · ${startInput ? 'fills its start input ' : 'reads it as '}input.${field.name ?? ''}`}
              live={linked.some(w => w.enabled)} />
          : <Destination kicker="Answer goes to" icon={Inbox} title="Saved with each response" sub="No workflow starts from this form yet" />)}

      <FoldCard id="question">
        <Row label={labelWord}>
          <input className={inputClass} value={field.label} onChange={e => renameWithLabel(e.target.value)} />
        </Row>
        {(t === 'section' || t === 'note') && (
          <Row label={t === 'note' ? 'Text' : 'Subtitle'}>
            <textarea className={inputClass} rows={t === 'note' ? 5 : 2} value={field.content ?? ''} onChange={e => onChange({ content: e.target.value || undefined })} />
          </Row>
        )}
        {computed && <p className="text-[11px] text-gray-500">People see “Worked out when the form is sent” here.</p>}
        {PLACEHOLDER_TYPES.has(t) && (
          <Row label="Example in the box" hint="Shown in grey until people type.">
            <input className={inputClass} value={field.placeholder ?? ''} onChange={e => onChange({ placeholder: e.target.value || undefined })} />
          </Row>
        )}
        {input && (
          <Row label="Help under the question">
            <textarea className={inputClass} rows={2} placeholder="A line that helps people answer" value={field.help ?? ''} onChange={e => onChange({ help: e.target.value || undefined })} />
          </Row>
        )}
      </FoldCard>

      {answer && <FoldCard id="answer" attention={attention === 'answer'}>{answer}</FoldCard>}

      {hasRules && (
        <FoldCard id="rules">
          <div className="flex items-center gap-3">
            <span className="flex min-w-0 flex-1 flex-col">
              <span className="text-[13px] font-medium text-gray-900 dark:text-gray-100">Must be answered</span>
              <span className="text-[11px] text-gray-500">{field.required ? 'People can’t send the form without it' : 'People can leave it empty'}</span>
            </span>
            <Switch checked={field.required === true} label="Must be answered" onChange={v => onChange({ required: v || undefined })} />
          </div>
          {NUMBER_TYPES.has(t) && (
            <div className="grid grid-cols-2 gap-2">
              <Row label="At least"><input type="number" className={inputClass} placeholder="No limit" value={field.min ?? ''} onChange={e => onChange({ min: e.target.value === '' ? undefined : Number(e.target.value) })} /></Row>
              <Row label="At most"><input type="number" className={inputClass} placeholder="No limit" value={field.max ?? ''} onChange={e => onChange({ max: e.target.value === '' ? undefined : Number(e.target.value) })} /></Row>
            </div>
          )}
          {t === 'single_line' && (
            <Row label="Most characters"><input type="number" min={1} max={10000} className={inputClass} placeholder="No limit" value={field.maxLength ?? ''} onChange={e => onChange({ maxLength: e.target.value === '' ? undefined : Number(e.target.value) })} /></Row>
          )}
        </FoldCard>
      )}

      {input && (
        <FoldCard id="out" attention={attention === 'out'} summary={`Saved as ${field.name || '(no name)'} · ${valueKind(t).toLowerCase()}`}>
          <Row label="Saved as" hint={startInput
            ? 'It keeps the start input’s name so the workflow can read it.'
            : <>Workflows read it as <code className="font-mono">input.{field.name || 'name'}</code>. Changing it stops workflows that use the old name from finding it.</>}>
            <input aria-label="Saved as" className={`${inputClass} font-mono ${attention === 'out' ? '!border-red-400' : ''}`} value={field.name ?? ''} disabled={startInput}
              onChange={e => onChange({ name: e.target.value.replace(/[^A-Za-z0-9_]/g, '') })} />
          </Row>
          {attention === 'out' && <span className="-mt-2 text-[11px] text-red-600">{problem}</span>}
          <Fact label="Gives">{valueKind(t)}</Fact>
          {field.binding && !startInput && <Fact label="Fills">{fillsText(field, stepLabel)}</Fact>}
          {field.stepValue && <Fact label="The step has now" mono>{field.stepValue}</Fact>}
        </FoldCard>
      )}

      <FoldCard id="more" summary={`${typeLabel(t)} · ID ${field.id}`}>
        <Fact label="Field type">{typeLabel(t)}</Fact>
        <Fact label="Field ID" mono>{field.id}</Fact>
        <div className="flex flex-wrap gap-2">
          {onDuplicate && <Button size="sm" variant="secondary" onClick={onDuplicate}><Copy className="h-4 w-4" />Duplicate</Button>}
          {onRemove && <Button size="sm" variant="secondary" onClick={onRemove}><Trash2 className="h-4 w-4 text-red-600" />Remove field</Button>}
        </div>
      </FoldCard>

      <PanelFooter status={fieldStatus(field, problem)}>
        {field.pending && onKeep
          ? <Button size="sm" onClick={onKeep}>Keep</Button>
          : onClose && <Button size="sm" onClick={onClose}>Done</Button>}
      </PanelFooter>
    </div>
  )
}

/** The Answer section's settings for this type, or null when it has none. */
function answerSettings(field: FormField, fields: FormField[], forms: FormDto[] | undefined, onChange: (p: Partial<FormField>) => void, problem?: string) {
  const t = field.type
  if (CHOICE_TYPES.has(t)) return <Choices choices={field.choices ?? []} problem={/choice/i.test(problem ?? '')} onChange={choices => onChange({ choices })} />
  if (t === 'currency') return (
    <Row label="Currency">
      <select className={inputClass} value={field.currency ?? 'USD'} onChange={e => onChange({ currency: e.target.value })}>
        {CURRENCIES.map(c => <option key={c}>{c}</option>)}
      </select>
    </Row>
  )
  if (t === 'decimal') return (
    <Row label="Decimal places"><input type="number" min={0} max={6} className={inputClass} value={field.decimals ?? 2} onChange={e => onChange({ decimals: Math.max(0, Math.min(6, Number(e.target.value) || 0)) })} /></Row>
  )
  if (t === 'auto_number') return (
    <Row label="Start at" hint="The first response gets this number, the next one more."><input type="number" min={0} className={inputClass} value={field.startAt ?? 1} onChange={e => onChange({ startAt: Number(e.target.value) || 1 })} /></Row>
  )
  if (t === 'formula') return <Formula field={field} fields={fields} onChange={onChange} />
  if (t === 'subform') return <Columns columns={field.columns ?? []} problem={/column/i.test(problem ?? '')} onChange={columns => onChange({ columns })} />
  if (t === 'lookup') return <LookupSettings field={field} forms={forms} onChange={onChange} />
  return null
}

/** One box per choice, with Add a choice. Saved as the same list of strings. */
function Choices({ choices, problem, onChange }: { choices: string[]; problem: boolean; onChange: (c: string[]) => void }) {
  const [drag, setDrag] = useState<number | null>(null)
  const edit = (i: number, v: string) => onChange(choices.map((c, j) => (j === i ? v : c)))
  const move = (from: number, to: number) => {
    if (from === to) return
    const next = [...choices]
    const [m] = next.splice(from, 1)
    next.splice(to, 0, m)
    onChange(next)
  }
  return (
    <div className="flex flex-col gap-1.5">
      <span className="text-xs font-medium text-gray-700 dark:text-gray-300">Choices</span>
      <ul className="flex flex-col gap-1.5">
        {choices.map((c, i) => (
          <li key={i} className="flex items-center gap-1.5" onDragOver={e => { if (drag !== null) e.preventDefault() }}
            onDrop={e => { e.preventDefault(); if (drag !== null) move(drag, i); setDrag(null) }}>
            <span draggable aria-hidden onDragStart={() => setDrag(i)} onDragEnd={() => setDrag(null)} title="Drag to reorder" className="cursor-grab text-gray-300 hover:text-gray-500">
              <GripVertical className="h-4 w-4" />
            </span>
            <input aria-label={`Choice ${i + 1}`} className={`${inputClass} py-1.5`} value={c} onChange={e => edit(i, e.target.value)}
              onKeyDown={e => { if (e.key === 'Enter') { e.preventDefault(); onChange([...choices.slice(0, i + 1), '', ...choices.slice(i + 1)]) } }} />
            <button type="button" aria-label={`Remove choice ${i + 1}`} onClick={() => onChange(choices.filter((_, j) => j !== i))}
              className="rounded p-1 text-gray-400 hover:text-red-600"><X className="h-4 w-4" /></button>
          </li>
        ))}
      </ul>
      <button type="button" onClick={() => onChange([...choices, `Option ${choices.length + 1}`])}
        className="inline-flex w-fit items-center gap-1 rounded-lg border border-dashed border-gray-300 px-2.5 py-1 text-xs font-medium text-brand-600 hover:border-brand-400 dark:border-gray-700">
        <Plus className="h-3.5 w-3.5" />Add a choice
      </button>
      <span className={`text-[11px] ${problem ? 'text-red-600' : 'text-gray-500'}`}>{problem ? 'Add at least one choice.' : 'People see them in this order. Drag to reorder; Enter adds one below.'}</span>
    </div>
  )
}

function Formula({ field, fields, onChange }: { field: FormField; fields: FormField[]; onChange: (p: Partial<FormField>) => void }) {
  const others = flatten(fields).filter(f => f.id !== field.id && f.name && !LAYOUT_TYPES.has(f.type)).slice(0, 12)
  const add = (name: string) => onChange({ formula: `${field.formula ? `${field.formula.trimEnd()} ` : ''}input.${name}` })
  return (
    <div className="flex flex-col gap-1.5">
      <Row label="Work it out as" hint={`Same formulas as in workflows. Answers are input.<saved as>, e.g. ${exampleFormula(fields)}`}>
        <textarea className={`${inputClass} font-mono`} rows={3} value={field.formula ?? ''} onChange={e => onChange({ formula: e.target.value || undefined })} />
      </Row>
      {others.length > 0 && (
        <div className="flex flex-wrap items-center gap-1">
          <span className="text-[11px] text-gray-500">Use an answer:</span>
          {others.map(f => (
            <button key={f.id} type="button" onClick={() => add(f.name!)} title={`Adds input.${f.name}`}
              className="rounded-full border border-violet-200 bg-violet-50 px-2 py-0.5 text-[11px] text-violet-700 hover:bg-violet-100 dark:border-violet-500/30 dark:bg-violet-500/10 dark:text-violet-200">{f.label}</button>
          ))}
        </div>
      )}
    </div>
  )
}

function exampleFormula(fields: FormField[]): string {
  const numbers = flatten(fields).filter(f => NUMBER_TYPES.has(f.type) && f.name).map(f => f.name!)
  return numbers.length >= 2 ? `input.${numbers[0]} * input.${numbers[1]}` : 'input.price * input.quantity'
}

function Columns({ columns, problem, onChange }: { columns: SubformColumn[]; problem: boolean; onChange: (c: SubformColumn[]) => void }) {
  const edit = (i: number, patch: Partial<SubformColumn>) => onChange(columns.map((c, j) => (j === i ? { ...c, ...patch } : c)))
  return (
    <div className="space-y-2">
      <p className="text-xs font-medium text-gray-700 dark:text-gray-300">Columns</p>
      {columns.map((c, i) => (
        <div key={i} className="flex gap-1.5">
          <input aria-label={`Column ${i + 1} label`} className={`${inputClass} py-1`} value={c.label}
            onChange={e => edit(i, { label: e.target.value, ...(c.name === linkNameOf(c.label) ? { name: linkNameOf(e.target.value) } : {}) })} />
          <select aria-label={`Column ${i + 1} type`} className={`${inputClass} w-28 py-1`} value={c.type} onChange={e => edit(i, { type: e.target.value as SubformColumn['type'] })}>
            <option value="single_line">Text</option><option value="multi_line">Long text</option><option value="number">Number</option>
            <option value="email">Email</option><option value="date">Date</option><option value="decision">Yes/no</option>
          </select>
          <button type="button" aria-label={`Remove column ${i + 1}`} onClick={() => onChange(columns.filter((_, j) => j !== i))} className="rounded p-1 text-gray-400 hover:text-red-600"><Trash2 className="h-4 w-4" /></button>
        </div>
      ))}
      {columns.length < 20 && (
        <button type="button" onClick={() => onChange([...columns, { name: `column${columns.length + 1}`, label: `Column ${columns.length + 1}`, type: 'single_line' }])}
          className="inline-flex items-center gap-1 text-xs font-medium text-brand-600"><Plus className="h-3.5 w-3.5" />Add a column</button>
      )}
      {problem && <p className="text-[11px] text-red-600">Add at least one column.</p>}
    </div>
  )
}

function LookupSettings({ field, forms, onChange }: { field: FormField; forms?: FormDto[]; onChange: (p: Partial<FormField>) => void }) {
  const source = forms?.find(f => f.id === field.lookup?.formId)
  const sourceFields = source ? flatten(source.fields).filter(f => f.name && !LAYOUT_TYPES.has(f.type)) : []
  return (
    <div className="space-y-2">
      <Row label="Pick from answers to" hint="People pick from what was sent to that form. Those answers are shown on this form’s public page.">
        <select className={inputClass} value={field.lookup?.formId ?? ''} onChange={e => onChange({ lookup: e.target.value ? { formId: e.target.value, field: '' } : undefined })}>
          <option value="">Choose a form…</option>
          {forms?.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}
        </select>
      </Row>
      {source && (
        <Row label="Question">
          <select className={inputClass} value={field.lookup?.field ?? ''} onChange={e => onChange({ lookup: { formId: source.id, field: e.target.value } })}>
            <option value="">Choose a question…</option>
            {sourceFields.map(f => <option key={f.id} value={f.name}>{f.label}</option>)}
          </select>
        </Row>
      )}
    </div>
  )
}

export interface FormPanelChange { name?: string; description?: string; submitLabel?: string; successMessage?: string }

/**
 * The form's own panel, shown while no field is selected: About this form, After sending,
 * Starts workflows and More, with the same header, dark card and footer as a field.
 */
export function FormSettingsPanel({ form, name, description, settings, fields, url, published, status, workflows, busy, onChange, onLink, onToggle, onUnpublish, onCopy, copied, footer }: {
  form: FormDto; name: string; description: string; settings: FormSettings; fields: FormField[]
  url: string | null; published: boolean; status: { text: string; tone: 'ok' | 'warn' | 'bad' }
  workflows?: WorkflowDto[]; busy: boolean
  onChange: (patch: FormPanelChange) => void
  onLink: (ids: string[]) => void
  onToggle: (id: string, on: boolean) => void
  onUnpublish: () => void
  onCopy: () => void
  copied: boolean
  footer?: React.ReactNode
}) {
  const linked = form.workflows
  return (
    <div className="flex flex-col gap-3" data-testid="form-panel">
      <PanelHeader family="form" icon={FormIcon} typeLabel="Settings" title={name}
        summary={formSummary(fields, published, linked.map(w => w.name))} closeLabel="" />

      {published && url
        ? <Destination kicker="Shared at" icon={Link2} title={url.replace(/^https?:\/\//, '')} sub={`Published · ${form.submissionCount} response${form.submissionCount === 1 ? '' : 's'}`} live
            action={<button type="button" onClick={onCopy} className="shrink-0 rounded-md border border-white/25 px-2.5 py-1 text-xs font-medium text-white hover:bg-white/10">{copied ? 'Copied' : 'Copy link'}</button>} />
        : <Destination kicker="Shared at" icon={Link2} title="Not shared yet" sub="Publish to get a link anyone can open" />}

      <FoldCard id="about">
        <Row label="Form name"><input className={inputClass} value={name} onChange={e => onChange({ name: e.target.value })} /></Row>
        <Row label="Intro under the title"><textarea className={inputClass} rows={3} value={description} onChange={e => onChange({ description: e.target.value })} /></Row>
      </FoldCard>

      <FoldCard id="after">
        <Row label="Button words"><input className={inputClass} placeholder="Submit" value={settings.submitLabel ?? ''} onChange={e => onChange({ submitLabel: e.target.value })} /></Row>
        <Row label="Thank-you message"><textarea className={inputClass} rows={2} placeholder="Thank you. Your response was sent." value={settings.successMessage ?? ''} onChange={e => onChange({ successMessage: e.target.value })} /></Row>
      </FoldCard>

      <FoldCard id="starts" summary={linked.length ? `${linked.length} workflow${linked.length === 1 ? '' : 's'}` : 'None yet'}>
        <StartsWorkflows form={form} workflows={workflows} busy={busy} onLink={onLink} onToggle={onToggle} />
      </FoldCard>

      <FoldCard id="more" summary={`Form ID ${form.id}${published ? ', take offline' : ''}`}>
        <Fact label="Form ID" mono>{form.id}</Fact>
        {published && <>
          <div><Button size="sm" variant="secondary" onClick={onUnpublish}><X className="h-4 w-4 text-red-600" />Take the form offline</Button></div>
          <p className="text-[11px] text-gray-500">Taking it offline keeps the link; publishing again brings it back.</p>
        </>}
      </FoldCard>

      <PanelFooter status={status}>{footer}</PanelFooter>
      <p className="text-center text-[11px] text-gray-500">Select a field on the form to change it.</p>
    </div>
  )
}

/** The workflows a response starts, each with its on/off switch, and a picker for another one. */
function StartsWorkflows({ form, workflows, busy, onLink, onToggle }: {
  form: FormDto; workflows?: WorkflowDto[]; busy: boolean; onLink: (ids: string[]) => void; onToggle: (id: string, on: boolean) => void
}) {
  const linkedIds = form.workflows.map(w => w.id)
  const byId = new Map((workflows ?? []).map(w => [w.id, w]))
  const others = (workflows ?? []).filter(w => !linkedIds.includes(w.id))
  return (
    <div className="flex flex-col gap-2">
      <p className="text-[11px] text-gray-500">Each response starts these with the answers as their input. A workflow starts only while it is on.</p>
      {form.workflows.length === 0 && <p className="text-xs text-gray-600 dark:text-gray-300">No workflow starts from this form yet.</p>}
      <ul className="flex flex-col gap-1.5">
        {form.workflows.map(l => {
          const on = byId.get(l.id)?.enabled ?? l.enabled
          return (
            <li key={l.id} className="flex items-center gap-2 rounded-lg border border-gray-200 px-2.5 py-2 dark:border-gray-800">
              <WorkflowIcon className="h-4 w-4 shrink-0 text-pink-600" aria-hidden />
              <span className="flex min-w-0 flex-1 flex-col">
                <span className="truncate text-sm text-gray-900 dark:text-gray-100">{l.name}</span>
                <span className={`text-[11px] ${on ? 'text-emerald-700 dark:text-emerald-300' : 'text-gray-500'}`}>{on ? 'On · gets the answers as its input' : 'Off · turn it on to let it start'}</span>
              </span>
              <Switch checked={!!on} disabled={busy} label={`Turn ${l.name} ${on ? 'off' : 'on'}`} onChange={v => onToggle(l.id, v)} />
              <button type="button" disabled={busy} aria-label={`Stop starting ${l.name}`} title="Stop starting it from this form"
                onClick={() => onLink(linkedIds.filter(x => x !== l.id))} className="rounded p-1 text-gray-400 hover:text-red-600"><X className="h-4 w-4" /></button>
            </li>
          )
        })}
      </ul>
      {!workflows ? null : others.length > 0
        ? (
          <label className="flex flex-col gap-1">
            <span className="sr-only">Start another workflow</span>
            <select aria-label="Start another workflow" disabled={busy} value="" className={`${inputClass} py-1.5 text-brand-700 dark:text-brand-300`}
              onChange={e => { if (e.target.value) onLink([...linkedIds, e.target.value]) }}>
              <option value="">+ Start another workflow…</option>
              {others.map(w => (
                <option key={w.id} value={w.id}>{w.name}{w.formId && w.formId !== form.id ? ' (starts from another form now)' : ''}</option>
              ))}
            </select>
          </label>
        )
        : !workflows.length && <p className="text-xs text-gray-500">You have no workflows yet.</p>}
    </div>
  )
}
