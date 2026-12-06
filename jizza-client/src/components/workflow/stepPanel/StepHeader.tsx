import type { ReactNode } from 'react'
import { Cpu, Quote, X, type LucideIcon } from 'lucide-react'
import { CATEGORIES, type Category } from './categories'
import { RISKS, type Risk } from './risk'
import { SlotHost } from './PanelSection'

/**
 * The top of every step's panel: the step's family and kind, its name (edited in place), what it
 * can do to the world, and one sentence that says what it will do with the values it has now.
 */
export function StepHeader({ category, icon: Icon, typeLabel, name, readOnly, onName, risk, summary, jizza, onClose }: {
  category: Category; icon: LucideIcon; typeLabel: string; name: string; readOnly: boolean
  onName: (name: string) => void
  risk?: Risk; summary: string
  /** The Set up with Jizza button, where Jizza can set this kind of step. */
  jizza?: ReactNode
  onClose: () => void
}) {
  const cat = CATEGORIES[category]
  return (
    <header className={`flex flex-col gap-2 rounded-xl border border-gray-200 p-3 dark:border-gray-800 ${cat.soft}`}>
      <div className="flex min-w-0 items-start gap-3">
        <span className={`grid h-10 w-10 shrink-0 place-items-center rounded-xl shadow-sm ${cat.tile}`} aria-hidden><Icon className="h-5 w-5" /></span>
        <div className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span className={`truncate text-[11px] font-semibold uppercase tracking-wide ${cat.text}`}>
            {cat.label}{cat.label !== typeLabel && <span className="font-medium normal-case tracking-normal text-gray-500"> · {typeLabel}</span>}
          </span>
          <input aria-label="Name" value={name} disabled={readOnly} onChange={e => onName(e.target.value)}
            className="min-w-0 rounded-md border border-transparent bg-transparent px-1 py-0.5 -mx-1 text-base font-semibold text-gray-900 hover:border-gray-300 focus:border-brand-500 focus:bg-white focus:outline-none disabled:hover:border-transparent dark:text-gray-100 dark:focus:bg-gray-900" />
        </div>
        <div className="flex shrink-0 items-center gap-1">
          {jizza}
          <button type="button" onClick={onClose} aria-label="Close step settings"
            className="grid h-7 w-7 place-items-center rounded-md text-gray-500 hover:bg-white/80 dark:hover:bg-gray-800"><X className="h-4 w-4" /></button>
        </div>
      </div>
      <div className="flex min-w-0 items-start gap-2">
        <Quote className={`mt-0.5 h-3.5 w-3.5 shrink-0 opacity-70 ${cat.text}`} aria-hidden />
        <p className="min-w-0 flex-1 text-[13px] leading-snug text-gray-800 dark:text-gray-200" data-testid="step-summary">{summary}</p>
        {risk && (
          <span title={RISKS[risk].hint} className={`shrink-0 whitespace-nowrap rounded-full px-2 py-0.5 text-[11px] font-semibold ${RISKS[risk].className}`}>
            {RISKS[risk].label}
          </span>
        )}
      </div>
    </header>
  )
}

const RUNS_ON_DEFAULT: Partial<Record<Category, string>> = {
  start: 'Jizza starts the run here, when its trigger fires or you run it.',
  apps: 'Jizza calls the service from its server.',
  ai: 'Jizza runs this on its server.',
}

/** Where the step runs: a browser, a device, an MCP server or an agent; Jizza itself otherwise. */
export function RunsOn({ category, element, filled }: { category: Category; element: HTMLElement; filled: boolean }) {
  return (
    <section aria-label="Runs on" className="min-w-0 overflow-hidden rounded-xl border border-slate-300 bg-white dark:border-slate-700 dark:bg-gray-900">
      <div className="flex items-center gap-2.5 bg-slate-800 px-3 py-2 text-white dark:bg-slate-950">
        <span className="grid h-7 w-7 shrink-0 place-items-center rounded-lg bg-white/15" aria-hidden><Cpu className="h-3.5 w-3.5" /></span>
        <span className="flex min-w-0 flex-col">
          <span className="text-[13px] font-semibold">Runs on</span>
          <span className="truncate text-[11px] text-slate-300">
            {filled ? 'Where this step does its work' : RUNS_ON_DEFAULT[category] ?? 'Jizza runs this step itself. Nothing to set up here.'}
          </span>
        </span>
      </div>
      <div className={filled ? 'p-3' : 'hidden'}><SlotHost element={element} /></div>
    </section>
  )
}
