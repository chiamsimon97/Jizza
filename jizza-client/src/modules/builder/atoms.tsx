import type { ReactNode } from 'react'

export const inputCls = 'w-full rounded-lg border border-gray-200 bg-white px-2.5 py-1.5 text-sm text-gray-900 outline-none transition placeholder-gray-400 hover:border-gray-300 focus:border-brand-500 focus:ring-2 focus:ring-brand-500/20 dark:border-gray-700 dark:bg-gray-900 dark:text-gray-100'

export function Labelled({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return (
    <label className="block">
      <span className="mb-1 block text-xs font-medium text-gray-600 dark:text-gray-300">{label}</span>
      {children}
      {hint && <span className="mt-1 block text-[11px] text-gray-400">{hint}</span>}
    </label>
  )
}

export function Seg<T extends string | number>({ value, options, onChange, label }: { value: T; options: { value: T; label: ReactNode; title?: string }[]; onChange: (v: T) => void; label: string }) {
  return (
    <div role="radiogroup" aria-label={label} className="flex rounded-lg bg-gray-100 p-0.5 dark:bg-gray-800">
      {options.map(o => (
        <button key={String(o.value)} type="button" role="radio" aria-checked={value === o.value} title={o.title} onClick={() => onChange(o.value)}
          className={`flex-1 rounded-md px-2 py-1 text-xs font-medium transition ${value === o.value ? 'bg-white text-brand-700 shadow-sm dark:bg-gray-900 dark:text-brand-300' : 'text-gray-500 hover:text-gray-800 dark:hover:text-gray-200'}`}>
          {o.label}
        </button>
      ))}
    </div>
  )
}

export function Toggle({ checked, onChange, label, hint }: { checked: boolean; onChange: (v: boolean) => void; label: string; hint?: string }) {
  return (
    <button type="button" role="switch" aria-checked={checked} onClick={() => onChange(!checked)} className="flex w-full items-start gap-3 py-1 text-left">
      <span className={`relative mt-0.5 h-5 w-9 shrink-0 rounded-full transition ${checked ? 'bg-brand-500' : 'bg-gray-200 dark:bg-gray-700'}`}>
        <span className={`absolute top-0.5 h-4 w-4 rounded-full bg-white shadow transition-all ${checked ? 'left-[18px]' : 'left-0.5'}`} />
      </span>
      <span>
        <span className="block text-sm text-gray-800 dark:text-gray-200">{label}</span>
        {hint && <span className="block text-[11px] text-gray-400">{hint}</span>}
      </span>
    </button>
  )
}

export function Section({ title, children, action }: { title: string; children: ReactNode; action?: ReactNode }) {
  return (
    <section className="border-b border-gray-100 px-4 py-4 last:border-0 dark:border-gray-800">
      <div className="mb-2.5 flex items-center justify-between">
        <h4 className="text-[11px] font-semibold uppercase tracking-wide text-gray-400">{title}</h4>
        {action}
      </div>
      <div className="space-y-3">{children}</div>
    </section>
  )
}

export function FieldSelect({ value, fields, onChange, label, empty = 'None', hint }: {
  value: string | undefined; fields: { name: string; label: string }[]; onChange: (v: string | undefined) => void; label: string; empty?: string; hint?: string
}) {
  return (
    <Labelled label={label} hint={hint}>
      <select value={value ?? ''} onChange={e => onChange(e.target.value || undefined)} className={inputCls}>
        <option value="">{empty}</option>
        {fields.map(f => <option key={f.name} value={f.name}>{f.label}</option>)}
        {value && !fields.some(f => f.name === value) && <option value={value}>{value}</option>}
      </select>
    </Labelled>
  )
}
