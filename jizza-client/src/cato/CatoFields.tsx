import { useQuery } from '@tanstack/react-query'
import { catoApi, type CatoFieldDef } from '@/api/cato'
import { CheckField, SelectField, TextField } from '@/portfolio/components/Fields'
import { fieldClass } from '@/components/ui/SlideOver'
import { choiceLabel, type FormValues } from './form'
import { catoKeys } from './queryKeys'

/** Fields shown wide (a whole row of the grid). */
const WIDE = new Set(['summary', 'bullets', 'note'])

/** The inputs for a Work form: one per field, by its type. A job reference lists the user's jobs. */
export function CatoFields({ fields, values, onChange }: {
  fields: CatoFieldDef[]
  values: FormValues
  onChange: (name: string, value: string | boolean) => void
}) {
  const needsJobs = fields.some(f => f.type === 'ref')
  const { data: jobs } = useQuery({ queryKey: catoKeys.list('positions'), queryFn: () => catoApi.list('positions'), enabled: needsJobs })
  return (
    <div className="grid gap-3 sm:grid-cols-2">
      {fields.map(f => {
        const label = f.required ? f.label : `${f.label} (optional)`
        const v = values[f.name]
        const wide = WIDE.has(f.name) || f.type === 'list'
        if (f.type === 'bool') {
          return <CheckField key={f.name} label={f.label} checked={v === true} onChange={x => onChange(f.name, x)} />
        }
        if (f.type === 'enum') {
          return <SelectField key={f.name} label={label} value={(v as string) ?? ''} onChange={x => onChange(f.name, x)}
            options={[{ value: '', label: 'Not set' }, ...(f.values ?? []).map(value => ({ value, label: choiceLabel(value) }))]} />
        }
        if (f.type === 'ref') {
          return <SelectField key={f.name} label={label} value={(v as string) ?? ''} onChange={x => onChange(f.name, x)}
            options={[{ value: '', label: 'None' }, ...(jobs ?? []).map(j => ({ value: j.id, label: `${String(j.title)} at ${String(j.employer)}` }))]} />
        }
        if (f.type === 'list' || f.name === 'summary') {
          const id = `cato-${f.name}`
          return (
            <div key={f.name} className="flex min-w-0 flex-col gap-1 sm:col-span-2">
              <label htmlFor={id} className="text-sm font-medium text-gray-700 dark:text-gray-300">{label}</label>
              <textarea id={id} rows={f.type === 'list' ? 3 : 4} className={fieldClass} value={(v as string) ?? ''}
                onChange={e => onChange(f.name, e.target.value)} />
              {f.type === 'list' && <span className="text-xs text-gray-500 dark:text-gray-400">One per line.</span>}
            </div>
          )
        }
        const type = f.type === 'date' ? 'date' : f.type === 'month' ? 'month' : 'text'
        return <TextField key={f.name} label={label} type={type} maxLength={f.max && f.type === 'text' ? f.max : 500}
          className={wide ? 'sm:col-span-2' : ''} value={(v as string) ?? ''} onChange={x => onChange(f.name, x)}
          placeholder={f.type === 'money' ? 'In rupees, e.g. 2400000' : f.type === 'url' ? 'https://' : f.type === 'month' ? 'YYYY-MM' : undefined} />
      })}
    </div>
  )
}
