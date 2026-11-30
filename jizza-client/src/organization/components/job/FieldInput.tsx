import { FileValueInput } from '@/components/ui/FileValueInput'
import { fieldClass } from '@/components/ui/SlideOver'
import type { JobField } from '@/organization/jobTypes'
import { display, kindOf } from '@/organization/model/returns'

export interface UnitOption { id: string; name: string }

/** One field of a start form or a returns form, drawn for its type. A value is the text typed; `toPayload` makes it a typed one. */
export function FieldInput({ field, value, onChange, error, disabled, units, idPrefix = 'f' }: {
  field: JobField
  value: string
  onChange: (value: string) => void
  error?: string
  disabled?: boolean
  /** The units a unit field may name, when the screen knows them. */
  units?: UnitOption[]
  idPrefix?: string
}) {
  const id = `${idPrefix}-${field.key}`
  const kind = kindOf(field)
  const common = { id, disabled, 'aria-invalid': !!error || undefined, 'aria-describedby': error ? `${id}-error` : undefined }
  let control
  switch (kind) {
    case 'long_text':
      control = <textarea {...common} rows={3} className={fieldClass} value={value} onChange={e => onChange(e.target.value)} />
      break
    case 'text_list':
      control = <textarea {...common} rows={3} className={fieldClass} value={value} onChange={e => onChange(e.target.value)} placeholder="One per line" />
      break
    case 'date':
      control = <input {...common} type="date" className={fieldClass} value={value} onChange={e => onChange(e.target.value)} />
      break
    case 'choice':
      control = (
        <select {...common} className={fieldClass} value={value} onChange={e => onChange(e.target.value)}>
          <option value="">Choose…</option>
          {(field.choices ?? []).map(c => <option key={c} value={c}>{c}</option>)}
        </select>
      )
      break
    case 'unit':
      control = units && units.length > 0
        ? (
          <select {...common} className={fieldClass} value={value} onChange={e => onChange(e.target.value)}>
            <option value="">Choose a unit…</option>
            {units.map(u => <option key={u.id} value={u.id}>{u.name}</option>)}
          </select>
        )
        : <input {...common} type="text" className={`${fieldClass} font-mono`} value={value} onChange={e => onChange(e.target.value)} placeholder="Unit id" />
      break
    case 'file':
      control = <FileValueInput id={id} label={field.label} value={value} onChange={onChange} invalid={!!error} />
      break
    case 'number': case 'money':
      control = <input {...common} type="text" inputMode="decimal" className={`${fieldClass} font-mono`} value={value} onChange={e => onChange(e.target.value)} placeholder={kind === 'money' ? 'Amount in rupees' : undefined} />
      break
    case 'link':
      control = <input {...common} type="url" className={fieldClass} value={value} onChange={e => onChange(e.target.value)} placeholder="https://" />
      break
    case 'person':
      control = <input {...common} type="text" className={fieldClass} value={value} onChange={e => onChange(e.target.value)} placeholder="Name <email@example.com>" />
      break
    default:
      control = <input {...common} type="text" className={fieldClass} value={value} onChange={e => onChange(e.target.value)} />
  }
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="text-sm font-medium text-gray-700 dark:text-gray-300">
        {field.label}
        {!field.required && <span className="ml-1 text-xs font-normal text-gray-500 dark:text-gray-400">(optional)</span>}
      </label>
      {control}
      {kind === 'person' && !error && <p className="text-xs text-gray-500 dark:text-gray-400">A name, and an email if they are not a member.</p>}
      {error && <p id={`${id}-error`} role="alert" className="text-xs text-red-600 dark:text-red-400">{error}</p>}
    </div>
  )
}

/** A value read back, with its label, for a form that is not editable. */
export function ReadOnlyValue({ field, value }: { field: { label: string; type: string; choices?: string[] }; value: unknown }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-gray-500 dark:text-gray-400">{field.label}</dt>
      <dd className="break-words text-sm text-gray-900 dark:text-gray-100">{display(field, value)}</dd>
    </div>
  )
}
