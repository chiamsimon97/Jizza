/**
 * A page as the server stores it (PageDefinitions.java). Everything here is plain data: the page
 * runs the same built-in steps every time, nothing is decided by a model at run time.
 */

export type Row = Record<string, unknown>

export type ComponentKind =
  | 'list' | 'table' | 'cards' | 'kanban' | 'calendar' | 'tree'
  | 'detail' | 'keyvalue' | 'form'
  | 'stat' | 'chart'
  | 'button' | 'alert' | 'text' | 'section' | 'filterbar'

export type Format = 'text' | 'number' | 'money' | 'percent' | 'date' | 'datetime' | 'relative' | 'boolean'
  | 'url' | 'email' | 'badge' | 'image'

export type SourceKind = 'none' | 'mcp' | 'api' | 'records' | 'sample'

export interface Source {
  kind: SourceKind
  serverId?: string
  tool?: string
  serviceId?: string
  actionId?: string
  recordTypeId?: string
  recordTypeName?: string
  /** Where the list is inside the tool's answer, such as "data.holdings". */
  path?: string
  /** The tool's inputs; may use {{ filter.x }}. */
  args?: Record<string, unknown>
  refreshSeconds?: number
  rows?: Row[]
}

export interface FieldRef {
  field: string
  label: string
  format: Format
  /** Where a field sits on a card or list item: title, subtitle, meta, badge, image, value. */
  slot?: string
  hidden?: boolean
  currency?: string
  color?: string
}

export interface Helpers {
  search?: boolean
  /** Fields people can narrow the rows by, as chips. */
  filters?: string[]
  groupBy?: string | null
  sort?: { field: string | null; dir: 'asc' | 'desc' }
  /** Other designs people may switch to on the live page. */
  views?: string[]
  pageSize?: number
  /** Rows can be ticked for bulk buttons. */
  select?: boolean
}

export type TargetKind = 'mcp' | 'api' | 'workflow' | 'record' | 'none'

export interface ActionTarget {
  kind: TargetKind
  serverId?: string
  tool?: string
  serviceId?: string
  actionId?: string
  workflowId?: string
  recordTypeId?: string
  op?: 'create' | 'update' | 'delete'
  pageSlug?: string
}

export type ActionPlace = 'row' | 'header' | 'submit' | 'bulk' | 'button'

export interface Action {
  id: string
  label: string
  on: ActionPlace
  style: 'primary' | 'secondary' | 'danger'
  confirm: boolean
  successMessage?: string
  confirmText?: string
  target: ActionTarget
  /** Name of the tool input → a template such as "{{ row.symbol }}". */
  inputs: Record<string, string>
  after: ('refresh' | 'toast' | 'close' | 'reset')[]
}

export interface Component {
  id: string
  kind: ComponentKind
  variant: string
  title: string
  description?: string
  /** 1-12 columns. */
  width: number
  source?: Source
  fields: FieldRef[]
  helpers?: Helpers
  options?: Record<string, unknown>
  visibleWhen?: { filter?: string; equals?: unknown; notEmpty?: string }
  actions: Action[]
}

export interface PageFilter { field: string; label: string }

export interface PageDef {
  components: Component[]
  filters: PageFilter[]
  notes?: string
}

export interface Theme {
  accent?: string
  density?: 'compact' | 'cozy' | 'roomy'
  radius?: 'sharp' | 'soft' | 'round'
  font?: 'system' | 'rounded' | 'serif' | 'mono'
  palette?: 'brand' | 'ocean' | 'forest' | 'sunset' | 'mono'
  surface?: 'card' | 'flat' | 'glass'
}

export const emptyPage = (): PageDef => ({ components: [], filters: [] })
