import { useId, type ReactNode } from 'react'
import { fieldClass } from '@/components/ui/SlideOver'

/** A field with its label above, its hint below, and "Required" when a mandatory one is empty. */
export function Labelled({ label, hint, required, missing, group, children }: {
  label: string; hint?: string
  /** Wraps a mapped field: not a <label>, whose clicks would go to the field's insert button. */
  group?: boolean
  /** A mandatory field: marked with *, and Save waits for it. */
  required?: boolean
  /** Whether a mandatory field is still empty or unusable. */
  missing?: boolean
  children: ReactNode
}) {
  const Wrapper = group ? 'div' : 'label'
  return (
    <Wrapper className="flex min-w-0 flex-col gap-1">
      <span className="text-xs font-medium text-gray-700 dark:text-gray-300">
        {label}{required && <span className="ml-0.5 text-red-500" aria-hidden>*</span>}
        {required && <span className="sr-only"> (required)</span>}
      </span>
      {children}
      {hint && <span className="text-[11px] text-gray-500 dark:text-gray-400">{hint}</span>}
      {missing && <span className="text-[11px] text-red-500">Required</span>}
    </Wrapper>
  )
}

/**
 * A number of seconds, kept in the unit its config key uses: {@code scale} 1000 for a key in
 * milliseconds, 1 for one in seconds. Empty means the step's default.
 */
export function SecondsField({ label, value, scale = 1, min = 0, max = 3600, placeholder, hint, onChange }: {
  label: string; value: unknown; scale?: number; min?: number; max?: number; placeholder?: string; hint?: string
  onChange: (value: number | undefined) => void
}) {
  const shown = typeof value === 'number' ? Math.round((value / scale) * 100) / 100 : ''
  return (
    <Labelled label={label} hint={hint}>
      <div className="flex items-center gap-1.5">
        <input type="number" aria-label={label} min={min} max={max} step="any" placeholder={placeholder} className={`${fieldClass} w-28`}
          value={shown}
          onChange={e => onChange(e.target.value === '' ? undefined : Math.round(Math.max(min, Math.min(max, Number(e.target.value) || 0)) * scale))} />
        <span className="text-xs text-gray-500">seconds</span>
      </div>
    </Labelled>
  )
}

/** Two to four short choices side by side; the picked one is highlighted. */
export function ChoiceField<T extends string>({ label, value, options, hint, onChange }: {
  label: string; value: T; options: { value: T; label: string }[]; hint?: string; onChange: (value: T) => void
}) {
  const id = useId()
  return (
    <div className="flex min-w-0 flex-col gap-1" role="radiogroup" aria-labelledby={id}>
      <span id={id} className="text-xs font-medium text-gray-700 dark:text-gray-300">{label}</span>
      <div className="inline-flex flex-wrap gap-1 self-start rounded-lg bg-gray-100 p-0.5 dark:bg-gray-800">
        {options.map(o => (
          <button key={o.value} type="button" role="radio" aria-checked={o.value === value} onClick={() => onChange(o.value)}
            className={`rounded-md px-2.5 py-1 text-xs font-medium transition-colors ${o.value === value
              ? 'bg-white text-gray-900 shadow-sm dark:bg-gray-700 dark:text-white'
              : 'text-gray-600 hover:text-gray-900 dark:text-gray-400 dark:hover:text-gray-100'}`}>
            {o.label}
          </button>
        ))}
      </div>
      {hint && <span className="text-[11px] text-gray-500 dark:text-gray-400">{hint}</span>}
    </div>
  )
}

/** An on/off setting with its words beside the box, and an optional line under it. */
export function SwitchField({ label, checked, hint, onChange }: { label: string; checked: boolean; hint?: string; onChange: (on: boolean) => void }) {
  return (
    <div className="flex flex-col gap-0.5">
      <label className="flex items-center gap-2 text-xs text-gray-700 dark:text-gray-300">
        <input type="checkbox" checked={checked} onChange={e => onChange(e.target.checked)} />
        {label}
      </label>
      {hint && <p className="pl-5 text-[11px] text-gray-500 dark:text-gray-400">{hint}</p>}
    </div>
  )
}
