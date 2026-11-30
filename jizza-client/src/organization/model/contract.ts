import type { BlueprintField, BpGraph } from '@/organization/blueprintTypes'
import { returnsOf } from './blueprint'

/**
 * A team blueprint's contract (spec 2.7): a company stage that opens it passes its needs in and takes the
 * team blueprint's hand-back as its own returns. So the team blueprint must hand back every field those
 * stages promise. This is drawn from the blueprints that use it.
 */

export interface ParentUse {
  blueprintId: string
  blueprintName: string
  version: number
  /** The stage's name. */
  stage: string
  /** What that stage promises to return; null when the parent could not be read. */
  returns: BlueprintField[] | null
}

export interface MustLine {
  key: string
  label: string
  required: boolean
  /** The stages that rely on it. */
  by: string[]
  /** The draft's hand-back has it. */
  met: boolean
  /** The draft has it, but optional, where a stage needs it. */
  weaker: boolean
}

/** The stage of a published graph with this name (its label, else its id), and what it returns. */
export function stageReturns(graph: BpGraph | null | undefined, stage: string): BlueprintField[] | null {
  const node = graph?.nodes.find(n => n.kind === 'stage' && (n.label || n.id) === stage)
  return node ? returnsOf(node) : null
}

export function mustHandBack(uses: ParentUse[], draft: BlueprintField[]): MustLine[] {
  const lines = new Map<string, MustLine>()
  const mine = new Map(draft.map(f => [f.key, f]))
  for (const use of uses) {
    for (const f of use.returns ?? []) {
      const line = lines.get(f.key) ?? { key: f.key, label: f.label || f.key, required: false, by: [], met: mine.has(f.key), weaker: false }
      line.required = line.required || f.required
      const who = `${use.blueprintName} v${use.version}, ${use.stage}`
      if (!line.by.includes(who)) line.by.push(who)
      lines.set(f.key, line)
    }
  }
  for (const line of lines.values()) line.weaker = line.met && line.required && mine.get(line.key)?.required === false
  return [...lines.values()]
}

/** The lines the draft no longer meets. */
export const brokenLines = (lines: MustLine[]) => lines.filter(l => !l.met)
