import type { Component, ComponentKind, PageDef } from '../types'
import { make } from '../catalogue'
import { newId } from '../logic'

/** The builder's working copy, with undo and redo. Every change is a plain step on the definition. */
export interface BuilderState {
  def: PageDef
  title: string
  selected: string | null
  past: { def: PageDef; title: string }[]
  future: { def: PageDef; title: string }[]
  /** Bumped by every change, so autosave knows there is something to send. */
  rev: number
  /** What the last change typed into, so a run of keystrokes is one undo step. */
  lastKey: string | null
}

export type BuilderAction =
  | { type: 'load'; def: PageDef; title: string }
  | { type: 'select'; id: string | null }
  | { type: 'title'; title: string }
  | { type: 'add'; kind: ComponentKind; index?: number }
  | { type: 'insert'; component: Component; index?: number }
  | { type: 'update'; id: string; patch: Partial<Component>; key?: string }
  | { type: 'remove'; id: string }
  | { type: 'duplicate'; id: string }
  | { type: 'move'; id: string; to: number }
  | { type: 'page'; patch: Partial<PageDef> }
  | { type: 'replace'; def: PageDef }
  | { type: 'undo' }
  | { type: 'redo' }

export const initialBuilder = (def: PageDef, title: string): BuilderState =>
  ({ def, title, selected: null, past: [], future: [], rev: 0, lastKey: null })

const LIMIT = 100

function commit(s: BuilderState, def: PageDef, title = s.title, selected = s.selected, key: string | null = null): BuilderState {
  // Typing in one box makes many small changes; the same key folds them into one undo step.
  const past = key && s.lastKey === key && s.past.length ? s.past : [...s.past, { def: s.def, title: s.title }].slice(-LIMIT)
  return { def, title, selected, past, future: [], rev: s.rev + 1, lastKey: key }
}

function ids(def: PageDef): string[] {
  return def.components.map(c => c.id)
}

export function builderReducer(s: BuilderState, a: BuilderAction): BuilderState {
  switch (a.type) {
    case 'load': return initialBuilder(a.def, a.title)
    case 'select': return { ...s, selected: a.id, lastKey: null }
    case 'title': return commit(s, s.def, a.title, s.selected, 'title')
    case 'add': {
      const c = make(a.kind, newId(a.kind, ids(s.def)))
      return builderReducer(s, { type: 'insert', component: c, index: a.index })
    }
    case 'insert': {
      const list = [...s.def.components]
      const at = a.index == null ? list.length : Math.max(0, Math.min(list.length, a.index))
      const c = ids(s.def).includes(a.component.id) ? { ...a.component, id: newId(a.component.kind, ids(s.def)) } : a.component
      list.splice(at, 0, c)
      return commit(s, { ...s.def, components: list }, s.title, c.id)
    }
    case 'update': {
      const list = s.def.components.map(c => (c.id === a.id ? { ...c, ...a.patch } : c))
      return commit(s, { ...s.def, components: list }, s.title, s.selected, a.key ? `${a.id}:${a.key}` : null)
    }
    case 'remove': {
      const i = s.def.components.findIndex(c => c.id === a.id)
      if (i < 0) return s
      const list = s.def.components.filter(c => c.id !== a.id)
      const next = list[Math.min(i, list.length - 1)]?.id ?? null
      return commit(s, { ...s.def, components: list }, s.title, s.selected === a.id ? next : s.selected)
    }
    case 'duplicate': {
      const i = s.def.components.findIndex(c => c.id === a.id)
      if (i < 0) return s
      const src = s.def.components[i]
      const copy: Component = { ...structuredClone(src), id: newId(src.kind, ids(s.def)), title: src.title ? `${src.title} (copy)` : src.title }
      return builderReducer(s, { type: 'insert', component: copy, index: i + 1 })
    }
    case 'move': {
      const from = s.def.components.findIndex(c => c.id === a.id)
      if (from < 0) return s
      const list = [...s.def.components]
      const [c] = list.splice(from, 1)
      const to = Math.max(0, Math.min(list.length, a.to > from ? a.to - 1 : a.to))
      if (to === from) return s
      list.splice(to, 0, c)
      return commit(s, { ...s.def, components: list })
    }
    case 'page': return commit(s, { ...s.def, ...a.patch }, s.title, s.selected, 'page')
    // A whole new definition (Jizza changed the page): one undo step brings the old one back.
    case 'replace': return commit(s, a.def, s.title, a.def.components.some(c => c.id === s.selected) ? s.selected : null)
    case 'undo': {
      const prev = s.past[s.past.length - 1]
      if (!prev) return s
      const keep = prev.def.components.some(c => c.id === s.selected) ? s.selected : null
      return { def: prev.def, title: prev.title, selected: keep, past: s.past.slice(0, -1), future: [{ def: s.def, title: s.title }, ...s.future], rev: s.rev + 1, lastKey: null }
    }
    case 'redo': {
      const next = s.future[0]
      if (!next) return s
      const keep = next.def.components.some(c => c.id === s.selected) ? s.selected : null
      return { def: next.def, title: next.title, selected: keep, past: [...s.past, { def: s.def, title: s.title }], future: s.future.slice(1), rev: s.rev + 1, lastKey: null }
    }
  }
}
