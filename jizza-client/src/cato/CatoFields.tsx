import { useQuery } from '@tanstack/react-query'
import { catoApi, type CatoFieldDef } from '@/api/cato'
import { CheckField, SelectField, TextField } from '@/portfolio/components/Fields'
import { fieldClass } from '@/components/ui/SlideOver'
import { choiceLabel, type FormValues } from './form'
import { catoKeys } from './queryKeys'

/** Fields shown wide (a whole row of the grid). */
const WIDE = new Set(['summary', 'bullets', 'note', 'title', 'description', 'outcome', 'detail', 'why', 'strengths', 'toImprove', 'notes'])

/** The inputs for a Work form: one per field, by its type. A job reference lists the user's jobs. */
export function CatoFields({ fields, values, onChange }: {
  fields: CatoFieldDef[]
  values: FormValues
  onChange: (name: string, value: string | boolean) => void
}) {
  const refs = new Set(fields.filter(f => f.type === 'ref').map(f => f.name))
  const { data: jobs } = useQuery({ queryKey: catoKeys.list('positions'), queryFn: () => catoApi.list('positions'), enabled: refs.has('positionId') })
  const { data: projects } = useQuery({ queryKey: catoKeys.list('projects'), queryFn: () => catoApi.list('projects'), enabled: refs.has('projectId') })
  const { data: goals } = useQuery({ queryKey: catoKeys.list('goals'), queryFn: () => catoApi.list('goals'), enabled: refs.has('goalId') })
  const { data: apps } = useQuery({ queryKey: catoKeys.list('applications'), queryFn: () => catoApi.list('applications'), enabled: refs.has('applicationId') })
  const { data: cvs } = useQuery({ queryKey: catoKeys.list('cv-versions'), queryFn: () => catoApi.list('cv-versions'), enabled: refs.has('cvVersionId') })
  const { data: people } = useQuery({ queryKey: catoKeys.list('contacts'), queryFn: () => catoApi.list('contacts'), enabled: refs.has('referrerContactId') || refs.has('contactId') })
  const { data: certs } = useQuery({ queryKey: catoKeys.list('certifications'), queryFn: () => catoApi.list('certifications'), enabled: refs.has('certificationId') })
  const optionsFor = (name: string) => name === 'projectId' ? (projects ?? []).map(p => ({ value: p.id, label: String(p.name) }))
    : name === 'goalId' ? (goals ?? []).map(g => ({ value: g.id, label: String(g.title) }))
    : name === 'applicationId' ? (apps ?? []).map(a => ({ value: a.id, label: `${String(a.role)} at ${String(a.company)}` }))
    : name === 'cvVersionId' ? (cvs ?? []).map(c => ({ value: c.id, label: String(c.name) }))
    : name === 'referrerContactId' || name === 'contactId' ? (people ?? []).map(c => ({ value: c.id, label: c.company ? `${String(c.name)} (${String(c.company)})` : String(c.name) }))
    : name === 'certificationId' ? (certs ?? []).map(c => ({ value: c.id, label: String(c.name) }))
    : (jobs ?? []).map(j => ({ value: j.id, label: `${String(j.title)} at ${String(j.employer)}` }))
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
            options={[{ value: '', label: 'None' }, ...optionsFor(f.name)]} />
        }
        if (f.type === 'list' || (f.type === 'text' && (f.max ?? 0) > 1000)) {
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
        const type = f.type === 'date' ? 'date' : f.type === 'month' ? 'month' : f.type === 'datetime' ? 'datetime-local' : 'text'
        return <TextField key={f.name} label={label} type={type} maxLength={f.max && f.type === 'text' ? f.max : 500}
          className={wide ? 'sm:col-span-2' : ''} value={(v as string) ?? ''} onChange={x => onChange(f.name, x)}
          placeholder={f.type === 'money' ? 'In rupees, e.g. 2400000' : f.type === 'url' ? 'https://' : f.type === 'month' ? 'YYYY-MM' : undefined} />
      })}
    </div>
  )
}
