import {
  AlignLeft, AlertTriangle, BarChart3, CalendarDays, Columns3, FileText, Filter, FormInput, Gauge, GitBranch,
  LayoutGrid, List, MousePointerClick, PanelTop, Rows3, Table2, type LucideIcon,
} from 'lucide-react'
import type { Component, ComponentKind } from './types'

export interface KindInfo {
  kind: ComponentKind
  label: string
  about: string
  icon: LucideIcon
  family: Family
  /** Design name → plain label. The first is the default. */
  variants: Record<string, string>
  /** Shows rows from a source. */
  data: boolean
  width: number
  defaults?: Partial<Component>
}

export type Family = 'many' | 'one' | 'numbers' | 'act' | 'layout'

export const FAMILIES: { id: Family; label: string; about: string }[] = [
  { id: 'many', label: 'Show many', about: 'Rows from a tool, with search, filters, groups and sort' },
  { id: 'one', label: 'Show one', about: 'One record in detail' },
  { id: 'numbers', label: 'Numbers', about: 'Totals, targets and charts' },
  { id: 'act', label: 'Ask and act', about: 'Forms and buttons that send to a tool' },
  { id: 'layout', label: 'Words and layout', about: 'Headings, notes and alerts' },
]

export const KINDS: KindInfo[] = [
  { kind: 'table', label: 'Table', about: 'Rows and columns; sort by any column', icon: Table2, family: 'many', data: true, width: 12,
    variants: { compact: 'Compact', comfortable: 'Comfortable', striped: 'Striped', borderless: 'Borderless' },
    defaults: { helpers: { search: true, filters: [], groupBy: null, sort: { field: null, dir: 'asc' }, views: ['table', 'cards', 'list'], pageSize: 25 } } },
  { kind: 'cards', label: 'Cards', about: 'A grid of tiles, one per row', icon: LayoutGrid, family: 'many', data: true, width: 12,
    variants: { tile: 'Tile', media: 'With picture', stat: 'Big number', compact: 'Compact' },
    defaults: { helpers: { search: true, filters: [], groupBy: null, sort: { field: null, dir: 'asc' }, views: ['cards', 'table', 'list'] } } },
  { kind: 'list', label: 'List', about: 'A simple list with a title and details', icon: List, family: 'many', data: true, width: 6,
    variants: { plain: 'Plain', avatar: 'With initials', badge: 'With badge', 'two-line': 'Two lines', timeline: 'Timeline' },
    defaults: { helpers: { search: true, filters: [], groupBy: null, sort: { field: null, dir: 'asc' } } } },
  { kind: 'kanban', label: 'Board', about: 'Columns by status; see work move along', icon: Columns3, family: 'many', data: true, width: 12,
    variants: { plain: 'Plain', counts: 'With counts' } },
  { kind: 'calendar', label: 'Calendar', about: 'Rows on their dates', icon: CalendarDays, family: 'many', data: true, width: 12,
    variants: { agenda: 'Agenda', month: 'Month' } },
  { kind: 'tree', label: 'Tree', about: 'Rows inside their parents', icon: GitBranch, family: 'many', data: true, width: 6,
    variants: { indented: 'Indented', outline: 'Outline' } },
  { kind: 'detail', label: 'Detail', about: 'One record, field by field', icon: FileText, family: 'one', data: true, width: 6,
    variants: { 'two-column': 'Two columns', sections: 'Sections', single: 'Single column' } },
  { kind: 'keyvalue', label: 'Facts', about: 'Label and value pairs', icon: Rows3, family: 'one', data: true, width: 4,
    variants: { plain: 'Plain', boxed: 'Boxed' } },
  { kind: 'stat', label: 'Number', about: 'A total, an average or a target', icon: Gauge, family: 'numbers', data: true, width: 3,
    variants: { number: 'Big number', ring: 'Ring', meter: 'Meter' }, defaults: { options: { measure: 'count' } } },
  { kind: 'chart', label: 'Chart', about: 'Line, bars or donut from your rows', icon: BarChart3, family: 'numbers', data: true, width: 6,
    variants: { bar: 'Bars', hbar: 'Side bars', line: 'Line', area: 'Area', donut: 'Donut' }, defaults: { variant: 'bar', options: { measure: 'count' } } },
  { kind: 'form', label: 'Form', about: 'Ask for details, then send them to a tool', icon: FormInput, family: 'act', data: false, width: 6,
    variants: { single: 'One page', steps: 'Steps', inline: 'In a row' } },
  { kind: 'button', label: 'Button', about: 'Runs a tool or a workflow', icon: MousePointerClick, family: 'act', data: false, width: 3,
    variants: { primary: 'Main', secondary: 'Quiet', danger: 'Careful' } },
  { kind: 'filterbar', label: 'Page filters', about: 'Chips that narrow every part of the page', icon: Filter, family: 'act', data: false, width: 12,
    variants: { chips: 'Chips', dropdowns: 'Dropdowns' } },
  { kind: 'section', label: 'Heading', about: 'A heading that starts a part of the page', icon: PanelTop, family: 'layout', data: false, width: 12,
    variants: { plain: 'Plain', card: 'Banner' } },
  { kind: 'text', label: 'Note', about: 'Words for whoever opens the page', icon: AlignLeft, family: 'layout', data: false, width: 6,
    variants: { plain: 'Plain', callout: 'Callout' } },
  { kind: 'alert', label: 'Alert', about: 'Shows only when rows match, such as stock below 10', icon: AlertTriangle, family: 'layout', data: true, width: 12,
    variants: { info: 'Note', warning: 'Warning', danger: 'Problem', success: 'Good news' } },
]

export const KIND: Record<ComponentKind, KindInfo> = Object.fromEntries(KINDS.map(k => [k.kind, k])) as Record<ComponentKind, KindInfo>

/** The kinds that show rows and may switch between each other on the live page. */
export const ROW_VIEWS = ['table', 'cards', 'list', 'kanban', 'calendar'] as const

/** A fresh component of a kind, ready to drop on the page. */
export function make(kind: ComponentKind, id: string): Component {
  const info = KIND[kind]
  const base: Component = {
    id, kind, variant: Object.keys(info.variants)[0], title: info.label, width: info.width,
    fields: [], actions: [], ...(info.data ? { source: { kind: 'none' } } : {}),
  }
  const d = info.defaults ?? {}
  const c: Component = { ...base, ...d, helpers: d.helpers ? structuredClone(d.helpers) : undefined, options: d.options ? { ...d.options } : undefined }
  if (kind === 'section') c.title = 'New section'
  if (kind === 'text') c.options = { body: 'Write a note for whoever opens this page.' }
  if (kind === 'alert') { c.title = 'Heads up'; c.options = { body: '{{count}} rows need a look', when: 'any' } }
  if (kind === 'button') c.actions = [{ id: 'run', label: 'Run', on: 'button', style: 'primary', confirm: true, target: { kind: 'none' }, inputs: {}, after: ['toast'] }]
  if (kind === 'form') {
    c.title = 'Add something'
    c.fields = [{ field: 'name', label: 'Name', format: 'text' }]
    c.actions = [{ id: 'submit', label: 'Send', on: 'submit', style: 'primary', confirm: true, target: { kind: 'none' }, inputs: { name: '{{ form.name }}' }, after: ['toast', 'reset', 'refresh'] }]
  }
  return c
}

/** Ready starts for a new page. Each is just a definition; the person changes anything after. */
export const STARTERS: { id: string; label: string; about: string; kinds: ComponentKind[] }[] = [
  { id: 'blank', label: 'Blank page', about: 'Start empty and drag parts in', kinds: [] },
  { id: 'list', label: 'List with numbers', about: 'Three numbers on top, a searchable table below', kinds: ['stat', 'stat', 'stat', 'table'] },
  { id: 'dashboard', label: 'Dashboard', about: 'Numbers, a chart and a board', kinds: ['stat', 'stat', 'chart', 'chart', 'kanban'] },
  { id: 'tracker', label: 'Tracker with a form', about: 'Add rows with a form; see them as cards', kinds: ['form', 'cards'] },
]
