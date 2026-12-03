import { Plus, X } from 'lucide-react'
import { fieldClass } from '@/components/ui/SlideOver'
import type { BlueprintField, FieldType } from '@/organization/blueprintTypes'

export const FIELD_TYPES: { value: FieldType; label: string }[] = [
  { value: 'text', label: 'Text' },
  { value: 'long_text', label: 'Long text' },
  { value: 'number', label: 'Number' },
  { value: 'money', label: 'Money' },
  { value: 'date', label: 'Date' },
  { value: 'link', label: 'Link' },
  { value: 'file', label: 'File' },
  { value: 'choice', label: 'Choice' },
  { value: 'person', label: 'Person' },
  { value: 'unit', label: 'Team' },
  { value: 'text_list', label: 'List of text' },
]

/** A key is lower-case letters, digits and underscores, starting with a letter. */
export const slug = (label: string) => label.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^[^a-z]+/, '').replace(/_+$/, '').slice(0, 40)
export const KEY_OK = /^[a-z][a-z0-9_]{0,39}$/

interface Props {
  /** What the list is, in a few words: "Start form", "Hand-back contract", "Returns". */
  label: string
  fields: BlueprintField[]
  onChange: (fields: BlueprintField[]) => void
  readOnly?: boolean
  /** The steps whose holders a field can be limited to (field visibility). Leave out for no such option. */
  steps?: { id: string; label: string }[]
  addLabel?: string
  empty?: string
}

/** The editor of a list of fields: a start form, a hand-back contract, or the returns of one stage. */
export function FieldsEditor({ label, fields, onChange, readOnly, steps, addLabel = 'Add a field', empty = 'No fields yet.' }: Props) {
  const set = (i: number, patch: Partial<BlueprintField>) => onChange(fields.map((f, j) => (j === i ? clean({ ...f, ...patch }) : f)))
  const add = () => {
    const taken = new Set(fields.map(f => f.key))
    let n = fields.length + 1
    while (taken.has(`field_${n}`)) n++
    onChange([...fields, { key: `field_${n}`, label: '', type: 'text', required: true }])
  }
  return (
    <div className="space-y-2" role="group" aria-label={label}>
      {fields.length === 0 && <p className="text-xs text-gray-500 dark:text-gray-400">{empty}</p>}
      {fields.map((f, i) => {
        const keyBad = !KEY_OK.test(f.key) || fields.some((o, j) => j !== i && o.key === f.key)
        const name = f.label || f.key
        return (
          <div key={i} className="space-y-2 rounded-lg border border-gray-200 p-2.5 dark:border-gray-700" role="group" aria-label={`Field ${name}`}>
            <div className="grid grid-cols-2 gap-2">
              <label className="flex flex-col gap-0.5 text-xs font-medium text-gray-600 dark:text-gray-400">Label
                <input className={fieldClass} value={f.label} disabled={readOnly} maxLength={80}
                  onChange={e => set(i, { label: e.target.value, ...(f.key === slug(f.label) || /^field_\d+$/.test(f.key) ? { key: slug(e.target.value) || f.key } : {}) })} />
              </label>
              <label className="flex flex-col gap-0.5 text-xs font-medium text-gray-600 dark:text-gray-400">Key
                <input className={`${fieldClass} font-mono ${keyBad ? 'border-red-400' : ''}`} value={f.key} disabled={readOnly} maxLength={40}
                  aria-invalid={keyBad} onChange={e => set(i, { key: e.target.value })} />
              </label>
            </div>
            {keyBad && <p role="alert" className="text-xs text-red-500">A key is lower-case letters, digits and underscores, starting with a letter, and no two fields share one.</p>}
            <div className="grid grid-cols-2 items-end gap-2">
              <label className="flex flex-col gap-0.5 text-xs font-medium text-gray-600 dark:text-gray-400">Type
                <select className={fieldClass} value={f.type} disabled={readOnly} onChange={e => set(i, { type: e.target.value as FieldType })}>
                  {FIELD_TYPES.map(t => <option key={t.value} value={t.value}>{t.label}</option>)}
                </select>
              </label>
              <div className="flex flex-wrap gap-x-3 gap-y-1 pb-2 text-xs text-gray-700 dark:text-gray-300">
                <Check label="Required" checked={f.required} disabled={readOnly} onChange={v => set(i, { required: v })} />
                <Check label="Sensitive" checked={!!f.sensitive} disabled={readOnly} onChange={v => set(i, { sensitive: v })} />
                {f.type === 'person' && <Check label="The job is about them" checked={!!f.subject} disabled={readOnly} onChange={v => set(i, { subject: v })} />}
              </div>
            </div>
            {f.type === 'choice' && (
              <label className="flex flex-col gap-0.5 text-xs font-medium text-gray-600 dark:text-gray-400">Choices, one per line
                <textarea className={fieldClass} rows={3} disabled={readOnly} value={(f.choices ?? []).join('\n')}
                  onChange={e => set(i, { choices: e.target.value.split('\n').map(c => c.trim()).filter(Boolean) })} />
              </label>
            )}
            {steps && steps.length > 0 && (
              <fieldset className="text-xs text-gray-700 dark:text-gray-300">
                <legend className="mb-0.5 font-medium text-gray-600 dark:text-gray-400">Who sees it</legend>
                <Check label="Everyone with the job" checked={!f.onlyStages?.length} disabled={readOnly}
                  onChange={v => set(i, { onlyStages: v ? undefined : [steps[0].id] })} />
                {!!f.onlyStages?.length && (
                  <div className="mt-1 flex flex-wrap gap-x-3 gap-y-1 pl-1">
                    {steps.map(s => (
                      <Check key={s.id} label={s.label} checked={f.onlyStages!.includes(s.id)} disabled={readOnly}
                        onChange={v => {
                          const only = v ? [...f.onlyStages!, s.id] : f.onlyStages!.filter(x => x !== s.id)
                          set(i, { onlyStages: only.length ? only : undefined })
                        }} />
                    ))}
                  </div>
                )}
              </fieldset>
            )}
            {!readOnly && (
              <button type="button" onClick={() => onChange(fields.filter((_, j) => j !== i))} aria-label={`Remove field ${name}`}
                className="inline-flex items-center gap-1 text-xs text-gray-500 hover:text-red-600 dark:text-gray-400 dark:hover:text-red-400">
                <X className="h-3.5 w-3.5" />Remove
              </button>
            )}
          </div>
        )
      })}
      {!readOnly && (
        <button type="button" onClick={add}
          className="inline-flex items-center gap-1.5 rounded-lg border border-dashed border-gray-300 px-2.5 py-1.5 text-xs font-medium text-gray-700 hover:border-brand-400 hover:text-brand-700 dark:border-gray-600 dark:text-gray-300 dark:hover:text-brand-300">
          <Plus className="h-3.5 w-3.5" />{addLabel}
        </button>
      )}
    </div>
  )
}

/** A field with the settings that do not apply to its type, and the empty ones, left out of what is saved. */
function clean(f: BlueprintField): BlueprintField {
  const out: BlueprintField = { key: f.key, label: f.label, type: f.type, required: f.required }
  if (f.sensitive) out.sensitive = true
  if (f.subject && f.type === 'person') out.subject = true
  if (f.type === 'choice') out.choices = f.choices ?? []
  if (f.onlyStages?.length) out.onlyStages = f.onlyStages
  return out
}

export function Check({ label, checked, onChange, disabled }: { label: string; checked: boolean; onChange: (v: boolean) => void; disabled?: boolean }) {
  return (
    <label className="inline-flex items-center gap-1.5">
      <input type="checkbox" className="h-3.5 w-3.5 rounded border-gray-300 text-brand-600 focus:ring-brand-500" checked={checked} disabled={disabled}
        onChange={e => onChange(e.target.checked)} />
      {label}
    </label>
  )
}
