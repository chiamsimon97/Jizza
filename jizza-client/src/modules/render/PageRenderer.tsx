import type { ReactNode } from 'react'
import type { Component, PageDef, Theme } from '../types'
import { KIND } from '../catalogue'
import { surfaceClass, themeStyle } from '../theme'
import { PageProvider, usePage, type Mode } from './context'
import { Collection } from './Collection'
import { AlertPart, ButtonPart, Chart, Detail, FilterBar, Form, Section, Stat, TextPart } from './Parts'

const ROWS = new Set(['table', 'cards', 'list', 'kanban', 'calendar', 'tree'])
/** Parts drawn without a panel around them. */
const BARE = new Set(['section', 'alert', 'button', 'filterbar'])

export function ComponentBody({ c, def, editing = false }: { c: Component; def: PageDef; editing?: boolean }) {
  if (ROWS.has(c.kind)) return <Collection c={c} />
  switch (c.kind) {
    case 'stat': return <Stat c={c} />
    case 'chart': return <Chart c={c} />
    case 'detail':
    case 'keyvalue': return <Detail c={c} />
    case 'form': return <Form c={c} />
    case 'button': return <ButtonPart c={c} />
    case 'filterbar': return <FilterBar c={c} defs={def.filters} />
    case 'section': return <Section c={c} />
    case 'text': return <TextPart c={c} />
    case 'alert': return <AlertPart c={c} editing={editing} />
    default: return <p className="text-sm text-gray-400">This part can't be shown.</p>
  }
}

/** The panel around one part, in the page's theme. */
export function Frame({ c, children, className = '' }: { c: Component; children: ReactNode; className?: string }) {
  const { theme } = usePage()
  const bare = BARE.has(c.kind) || (c.kind === 'text' && c.variant === 'plain')
  const showTitle = !bare && c.title && c.kind !== 'stat'
  return (
    <section aria-label={c.title || KIND[c.kind]?.label}
      className={`h-full min-w-0 ${bare ? '' : `${surfaceClass(theme)} rounded-[var(--mb-radius)] p-[var(--mb-pad)]`} ${className}`}>
      {showTitle && (
        <header className="mb-3">
          <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{c.title}</h3>
          {c.description && <p className="text-xs text-gray-500">{c.description}</p>}
        </header>
      )}
      {c.kind === 'stat' && c.title && <p className="mb-1 text-xs font-medium uppercase tracking-wide text-gray-500">{c.title}</p>}
      {children}
    </section>
  )
}

export function visible(c: Component, filters: Record<string, unknown>): boolean {
  const w = c.visibleWhen
  if (!w) return true
  if (w.notEmpty) return filters[w.notEmpty] != null && filters[w.notEmpty] !== ''
  if (w.filter) return w.equals === undefined ? filters[w.filter] != null : String(filters[w.filter] ?? '') === String(w.equals)
  return true
}

export function span(width: number, narrow: boolean): string {
  return narrow ? 'span 12 / span 12' : `span ${Math.max(1, Math.min(12, width))} / span ${Math.max(1, Math.min(12, width))}`
}

function Grid({ def }: { def: PageDef }) {
  const { filters, narrow } = usePage()
  return (
    <div className="grid grid-cols-12 gap-[var(--mb-gap)]">
      {def.components.filter(c => visible(c, filters)).map(c => (
        <div key={c.id} style={{ gridColumn: span(c.width, narrow) }} className="min-w-0 animate-fade-in max-md:![grid-column:span_12/span_12]">
          <Frame c={c}><ComponentBody c={c} def={def} /></Frame>
        </div>
      ))}
    </div>
  )
}

/** A page as people use it: every part live, buttons confirm before they change anything. */
export function PageRenderer({ moduleId, slug, def, theme, mode, narrow = false }: {
  moduleId: string; slug: string; def: PageDef; theme: Theme; mode: Mode; narrow?: boolean
}) {
  return (
    <div style={themeStyle(theme)}>
      <PageProvider moduleId={moduleId} slug={slug} mode={mode} theme={theme} narrow={narrow}>
        {def.components.length ? <Grid def={def} />
          : <p className="rounded-xl border border-dashed border-gray-300 py-16 text-center text-sm text-gray-500 dark:border-gray-700">This page is empty.</p>}
      </PageProvider>
    </div>
  )
}
