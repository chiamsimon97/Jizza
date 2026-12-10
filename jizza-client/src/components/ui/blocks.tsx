import { type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { ArrowRight, Check } from 'lucide-react'

/**
 * Shared building blocks of the 2026-12 redesign (canvas "Jizza redesign: direction and first screens"):
 * pills, faces, team colours, a segmented switch, numbers that filter, routes and the side panel.
 * Every page uses these so the app reads as one product.
 */

export type Tone = 'neutral' | 'brand' | 'ok' | 'warn' | 'bad'

const TONES: Record<Tone, string> = {
  neutral: 'bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300',
  brand: 'bg-brand-50 text-brand-700 dark:bg-brand-500/15 dark:text-brand-300',
  ok: 'bg-ok-soft text-ok',
  warn: 'bg-warn-soft text-warn',
  bad: 'bg-bad-soft text-bad',
}

/** A short status or fact, always words (and an icon where it helps), never colour alone. */
export function Pill({ tone = 'neutral', children, className = '', title }: { tone?: Tone; children: ReactNode; className?: string; title?: string }) {
  return (
    <span title={title} className={`inline-flex shrink-0 items-center gap-1 whitespace-nowrap rounded-full px-2.5 py-0.5 text-xs font-semibold ${TONES[tone]} ${className}`}>
      {children}
    </span>
  )
}

/** Six team colours, picked from a name so a team keeps its colour everywhere (chart, routes, faces). */
export const TEAM_COLOURS = [
  { dot: 'bg-[#1D5F8C]', soft: 'bg-[#E3F1FB] text-[#1D5F8C] dark:bg-[#1D5F8C]/25 dark:text-[#8CC4EC]', face: 'bg-[#1D5F8C]' },
  { dot: 'bg-[#1A6B48]', soft: 'bg-[#E2F3EC] text-[#1A6B48] dark:bg-[#1A6B48]/25 dark:text-[#7FD3AC]', face: 'bg-[#1A6B48]' },
  { dot: 'bg-[#965009]', soft: 'bg-[#FDEEDC] text-[#965009] dark:bg-[#965009]/25 dark:text-[#F2B46B]', face: 'bg-[#965009]' },
  { dot: 'bg-[#A3264F]', soft: 'bg-[#FBE7EE] text-[#A3264F] dark:bg-[#A3264F]/25 dark:text-[#F29BB8]', face: 'bg-[#A3264F]' },
  { dot: 'bg-[#0E6A72]', soft: 'bg-[#E6F4F5] text-[#0E6A72] dark:bg-[#0E6A72]/25 dark:text-[#7DD0D7]', face: 'bg-[#0E6A72]' },
  { dot: 'bg-[#4B2FD6]', soft: 'bg-[#EEE9FF] text-[#4B2FD6] dark:bg-[#4B2FD6]/25 dark:text-[#B7A8FF]', face: 'bg-[#4B2FD6]' },
] as const

export function colourFor(key: string | null | undefined) {
  let h = 0
  for (const c of key ?? '') h = (h * 31 + c.charCodeAt(0)) >>> 0
  return TEAM_COLOURS[h % TEAM_COLOURS.length]
}

export function initials(name: string | null | undefined): string {
  const words = (name ?? '').replace(/@.*/, '').split(/[\s._-]+/).filter(Boolean)
  if (words.length === 0) return '?'
  return (words[0][0] + (words.length > 1 ? words[words.length - 1][0] : '')).toUpperCase()
}

const SIZES = { xs: 'h-6 w-6 text-[10px]', sm: 'h-8 w-8 text-xs', md: 'h-9 w-9 text-xs', lg: 'h-11 w-11 text-sm' } as const

/** A person's face: initials on a colour that follows their name. `open` draws an empty dashed circle. */
export function Avatar({ name, size = 'sm', open = false, className = '' }: { name?: string | null; size?: keyof typeof SIZES; open?: boolean; className?: string }) {
  if (open) {
    return <span aria-hidden="true" className={`grid shrink-0 place-items-center rounded-full border-[1.5px] border-dashed border-warn/60 bg-warn-soft font-bold text-warn ${SIZES[size]} ${className}`}>+</span>
  }
  return (
    <span aria-hidden="true" className={`grid shrink-0 place-items-center rounded-full font-bold text-white ${colourFor(name).face} ${SIZES[size]} ${className}`}>
      {initials(name)}
    </span>
  )
}

/** A few overlapping faces and "+N" for the rest. */
export function AvatarStack({ names, max = 4 }: { names: string[]; max?: number }) {
  const shown = names.slice(0, max)
  const rest = names.length - shown.length
  return (
    <span className="flex pl-1.5">
      {shown.map((n, i) => <Avatar key={`${n}-${i}`} name={n} size="xs" className="-ml-1.5 ring-2 ring-white dark:ring-gray-900" />)}
      {rest > 0 && <span className="-ml-1.5 grid h-6 min-w-6 place-items-center rounded-full bg-gray-200 px-1 text-[10px] font-bold text-gray-700 ring-2 ring-white dark:bg-gray-700 dark:text-gray-200 dark:ring-gray-900">+{rest}</span>}
    </span>
  )
}

/** A name with its role under it, and the face beside it. */
export function PersonRow({ name, line, size = 'md', trailing, open }: { name: string; line?: ReactNode; size?: keyof typeof SIZES; trailing?: ReactNode; open?: boolean }) {
  return (
    <div className="flex min-w-0 items-center gap-2.5">
      <Avatar name={name} size={size} open={open} />
      <div className="min-w-0 flex-1 leading-tight">
        <p className="truncate text-sm font-semibold text-gray-900 dark:text-gray-100">{name}</p>
        {line && <p className="truncate text-[0.8rem] text-gray-600 dark:text-gray-400">{line}</p>}
      </div>
      {trailing}
    </div>
  )
}

/** A two-to-four way switch (views, filters). */
export function Segmented<T extends string>({ label, options, value, onChange }: {
  label: string; options: { id: T; label: ReactNode }[]; value: T; onChange: (v: T) => void
}) {
  return (
    <div role="group" aria-label={label} className="inline-flex rounded-[9px] bg-gray-200/70 p-[3px] text-sm font-semibold dark:bg-gray-800">
      {options.map(o => (
        <button key={o.id} type="button" aria-pressed={value === o.id} onClick={() => onChange(o.id)}
          className={`rounded-[7px] px-3.5 py-1.5 transition-colors ${value === o.id
            ? 'bg-white text-gray-900 shadow-sm dark:bg-gray-700 dark:text-gray-50'
            : 'text-gray-600 hover:text-gray-900 dark:text-gray-400 dark:hover:text-gray-100'}`}>
          {o.label}
        </button>
      ))}
    </div>
  )
}

/** A big number that is also a filter or a link. */
export function NumberTile({ value, label, sub, tone = 'neutral', active, onClick, to }: {
  value: ReactNode; label: string; sub?: ReactNode; tone?: Tone; active?: boolean; onClick?: () => void; to?: string
}) {
  const colour = tone === 'bad' ? 'text-bad' : tone === 'ok' ? 'text-ok' : tone === 'warn' ? 'text-warn' : 'text-gray-900 dark:text-gray-50'
  const cls = `flex min-w-0 flex-col rounded-[14px] border bg-white px-4 py-3 text-left transition-colors dark:bg-gray-900 ${active
    ? 'border-brand-500 ring-1 ring-brand-500'
    : 'border-gray-200 hover:border-brand-300 dark:border-gray-800 dark:hover:border-brand-700'}`
  const body = (
    <>
      <span className={`text-[1.7rem] font-extrabold leading-none tracking-tight ${colour}`}>{value}</span>
      <span className="mt-1.5 text-sm font-semibold text-gray-900 dark:text-gray-100">{label}</span>
      {sub && <span className="truncate text-xs text-gray-500 dark:text-gray-400">{sub}</span>}
    </>
  )
  if (to) return <Link to={to} className={cls}>{body}</Link>
  return <button type="button" aria-pressed={onClick ? !!active : undefined} onClick={onClick} className={cls}>{body}</button>
}

export type RouteStepState = 'done' | 'now' | 'late' | 'next'

/** A route as chips: Support → Engineering → QA. Done ticks, the current step is filled. */
export function RouteChips({ steps, className = '' }: { steps: { label: string; state?: RouteStepState; colourKey?: string }[]; className?: string }) {
  return (
    <span className={`flex flex-wrap items-center gap-1 text-xs ${className}`}>
      {steps.map((s, i) => {
        const cls = s.state === 'done' ? 'bg-ok text-white'
          : s.state === 'now' ? 'bg-brand-600 text-white'
            : s.state === 'late' ? 'bg-bad text-white'
              : s.state === 'next' ? 'bg-gray-100 text-gray-600 dark:bg-gray-800 dark:text-gray-300'
                : s.colourKey ? colourFor(s.colourKey).soft : 'bg-brand-50 text-brand-700 dark:bg-brand-500/15 dark:text-brand-300'
        return (
          <span key={`${s.label}-${i}`} className="flex items-center gap-1">
            {i > 0 && <ArrowRight className="h-3 w-3 text-gray-400" aria-hidden="true" />}
            <span className={`inline-flex items-center gap-1 whitespace-nowrap rounded-full px-2.5 py-1 font-semibold ${cls}`}>
              {s.state === 'done' && <Check className="h-3 w-3" aria-hidden="true" />}
              {s.label}
              {s.state === 'now' && <span className="sr-only"> (now)</span>}
              {s.state === 'late' && <span className="sr-only"> (late)</span>}
            </span>
          </span>
        )
      })}
    </span>
  )
}

/** Thin progress bars, one per step, for a job row. */
export function StepBars({ total, done, current }: { total: number; done: number; current?: 'now' | 'late' | 'you' }) {
  return (
    <span className="flex items-center gap-1" aria-hidden="true">
      {Array.from({ length: Math.max(total, 1) }, (_, i) => {
        const cls = i < done ? 'bg-ok'
          : i === done && current ? (current === 'late' ? 'bg-bad' : current === 'you' ? 'bg-warn' : 'bg-brand-600')
            : 'bg-gray-200 dark:bg-gray-700'
        return <i key={i} className={`h-1.5 w-5 rounded-full ${cls}`} />
      })}
    </span>
  )
}

/** The right-hand panel that shows the selected item, next to a list. */
export function SidePanel({ label, children, className = '' }: { label: string; children: ReactNode; className?: string }) {
  return (
    <aside aria-label={label}
      className={`flex w-full flex-col gap-4 rounded-[20px] border border-gray-200 bg-white p-5 dark:border-gray-800 dark:bg-gray-900 xl:sticky xl:top-4 xl:w-[400px] xl:shrink-0 ${className}`}>
      {children}
    </aside>
  )
}

/** A small caps label above a group. */
export function Eyebrow({ children, className = '' }: { children: ReactNode; className?: string }) {
  return <p className={`text-[11.5px] font-bold uppercase tracking-[0.06em] text-gray-500 dark:text-gray-400 ${className}`}>{children}</p>
}

/** A grey box with a number and a word, inside a panel. */
export function MiniStat({ value, label, tone = 'neutral' }: { value: ReactNode; label: string; tone?: Tone }) {
  const cls = tone === 'bad' ? 'bg-bad-soft text-bad' : tone === 'warn' ? 'bg-warn-soft text-warn' : 'bg-gray-50 text-gray-900 dark:bg-gray-800 dark:text-gray-100'
  return (
    <div className={`flex-1 rounded-xl px-3 py-2.5 ${cls}`}>
      <p className="text-xl font-bold leading-none">{value}</p>
      <p className={`mt-1 text-xs ${tone === 'neutral' ? 'text-gray-600 dark:text-gray-400' : ''}`}>{label}</p>
    </div>
  )
}
