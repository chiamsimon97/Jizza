import { type KeyboardEvent, type ReactNode, useRef } from 'react'
import type { LucideIcon } from 'lucide-react'

export interface TabItem<T extends string> {
  value: T
  label: ReactNode
  icon?: LucideIcon
  /** A small count after the label, such as items waiting. */
  count?: number
}

interface TabsProps<T extends string> {
  items: TabItem<T>[]
  value: T
  onChange: (value: T) => void
  /** Names the tab list for screen readers. */
  label: string
  className?: string
}

/**
 * Tabs switch between pages of one area. The underline marks the current one; arrow keys, Home and End
 * move between them. For switching views of the same data, use Segmented instead.
 */
export function Tabs<T extends string>({ items, value, onChange, label, className = '' }: TabsProps<T>) {
  const refs = useRef<(HTMLButtonElement | null)[]>([])
  const onKey = (e: KeyboardEvent, i: number) => {
    const last = items.length - 1
    const next = e.key === 'ArrowRight' ? (i === last ? 0 : i + 1)
      : e.key === 'ArrowLeft' ? (i === 0 ? last : i - 1)
      : e.key === 'Home' ? 0 : e.key === 'End' ? last : -1
    if (next < 0) return
    e.preventDefault()
    refs.current[next]?.focus()
    onChange(items[next].value)
  }
  return (
    <div role="tablist" aria-label={label} className={`flex gap-1 overflow-x-auto border-b border-gray-200 dark:border-gray-800 ${className}`}>
      {items.map((t, i) => {
        const on = t.value === value
        const Icon = t.icon
        return (
          <button key={t.value} ref={el => { refs.current[i] = el }} type="button" role="tab" aria-selected={on} tabIndex={on ? 0 : -1}
            onClick={() => onChange(t.value)} onKeyDown={e => onKey(e, i)}
            className={`-mb-px inline-flex items-center gap-2 whitespace-nowrap border-b-2 px-3 py-2 text-sm transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-500 ${on
              ? 'border-brand-500 font-semibold text-gray-900 dark:text-gray-100'
              : 'border-transparent text-gray-500 hover:text-gray-900 dark:text-gray-400 dark:hover:text-gray-100'}`}>
            {Icon && <Icon className="h-4 w-4" />}
            {t.label}
            {t.count != null && <span className="rounded-full bg-gray-100 px-1.5 text-xs font-semibold text-gray-600 dark:bg-gray-800 dark:text-gray-300">{t.count}</span>}
          </button>
        )
      })}
    </div>
  )
}

interface SegmentedProps<T extends string> {
  items: { value: T; label: ReactNode }[]
  value: T
  onChange: (value: T) => void
  label: string
  className?: string
}

/** Switches between views of the same data, such as List and Map. */
export function Segmented<T extends string>({ items, value, onChange, label, className = '' }: SegmentedProps<T>) {
  return (
    <div role="group" aria-label={label} className={`inline-flex gap-0.5 rounded-control bg-gray-100 p-0.5 dark:bg-gray-800 ${className}`}>
      {items.map(t => (
        <button key={t.value} type="button" aria-pressed={t.value === value} onClick={() => onChange(t.value)}
          className={`rounded-[5px] px-2.5 py-1 text-sm font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-500 ${t.value === value
            ? 'bg-white text-gray-900 shadow-sm dark:bg-gray-950 dark:text-gray-100'
            : 'text-gray-500 hover:text-gray-900 dark:text-gray-400 dark:hover:text-gray-100'}`}>
          {t.label}
        </button>
      ))}
    </div>
  )
}
