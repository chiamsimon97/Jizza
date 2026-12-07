import { ArrowDown, Check, IterationCcw, Split, Zap, type LucideIcon } from 'lucide-react'
import { WIRE_KINDS, subWireModeNote, wireKindBlock, wireKindIn, type CanvasGraph, type ExitKey, type WireKind } from './canvasModel'

/** Each wire kind's icon, colour and one line on who waits for it: the same in the menu and on the toolbar. */
export const WIRE_KIND_LOOK: Record<WireKind, { icon: LucideIcon; name: string; line: string; color: string }> = {
  main: { icon: ArrowDown, name: 'Main wire', line: 'Each step waits for the one before it.', color: 'rgb(var(--wire-main))' },
  sync: { icon: IterationCcw, name: 'Sync sub wire', line: 'The step waits for it, then carries on.', color: 'rgb(var(--wire-sync))' },
  async: { icon: Zap, name: 'Async sub wire', line: 'Nothing waits for it; the run goes on.', color: 'rgb(var(--wire-async))' },
  choice: { icon: Split, name: 'Choice wire', line: 'Taken only when its choice is made.', color: 'rgb(var(--wire-choice))' },
}

/** The icon of a wire's kind, in its colour. */
export function WireKindIcon({ kind, className = 'h-4 w-4' }: { kind: WireKind; className?: string }) {
  const look = WIRE_KIND_LOOK[kind]
  const Icon = look.icon
  return <Icon className={className} style={{ color: look.color }} aria-hidden />
}

/**
 * The four wire kinds, to change what a wire does. The wire's own kind is ticked; a kind it can't
 * become is shown greyed with the reason underneath, so the person sees why rather than nothing.
 */
export function WireKindMenu({ graph, from, branch, readOnly, onPick }: {
  graph: CanvasGraph; from: string; branch: ExitKey; readOnly?: boolean; onPick: (kind: WireKind) => void
}) {
  const now = wireKindIn(graph.nodes.find(n => n.id === from), branch)
  const note = typeof branch === 'string' ? subWireModeNote(graph, from, branch, 'async') : null
  return (
    <div role="menu" aria-label="Wire behaviour" data-testid="wire-kind-menu" className="flex w-full flex-col gap-0.5">
      {WIRE_KINDS.map(kind => {
        const look = WIRE_KIND_LOOK[kind]
        const on = kind === now
        const why = on ? null : wireKindBlock(graph, from, branch, kind)
        const off = readOnly || (!on && !!why)
        return (
          <button key={kind} type="button" role="menuitemradio" aria-checked={on} disabled={off && !on} data-kind={kind}
            onClick={() => { if (!on && !off) onPick(kind) }}
            className={`flex items-start gap-2.5 rounded-lg px-2 py-1.5 text-left text-xs transition-colors ${on ? 'bg-gray-50 dark:bg-gray-800/70' : off ? 'cursor-not-allowed' : 'hover:bg-gray-50 dark:hover:bg-gray-800/70'}`}>
            <span className={`mt-0.5 grid h-6 w-6 shrink-0 place-items-center rounded-md border ${off && !on ? 'opacity-45' : ''}`}
              style={{ borderColor: look.color }}><WireKindIcon kind={kind} className="h-3.5 w-3.5" /></span>
            <span className="min-w-0 flex-1">
              <span className={`flex items-center gap-1.5 font-semibold ${off && !on ? 'text-gray-400 dark:text-gray-500' : ''}`} style={off && !on ? undefined : { color: look.color }}>
                {look.name}{on && <Check className="h-3.5 w-3.5" aria-label="now" />}
              </span>
              <span className={`block ${off && !on ? 'text-gray-400 dark:text-gray-500' : 'text-gray-600 dark:text-gray-300'}`}>
                {kind === 'main' && now !== 'main' ? 'Its steps move onto the main line, right after this step.' : look.line}
              </span>
              {why && !readOnly && <span data-testid="wire-kind-reason" className="mt-0.5 block text-[11px] text-gray-500 dark:text-gray-400">{why}</span>}
              {kind === 'async' && !why && note && <span data-testid="wire-kind-note" className="mt-0.5 block text-[11px] text-gray-500 dark:text-gray-400">{note}</span>}
            </span>
          </button>
        )
      })}
    </div>
  )
}

/** The next kind the wire can become, in menu order after its own; null when it can become none. */
export function nextWireKind(graph: CanvasGraph, from: string, branch: ExitKey): WireKind | null {
  const now = wireKindIn(graph.nodes.find(n => n.id === from), branch)
  const at = WIRE_KINDS.indexOf(now)
  for (let i = 1; i < WIRE_KINDS.length; i++) {
    const kind = WIRE_KINDS[(at + i) % WIRE_KINDS.length]
    if (!wireKindBlock(graph, from, branch, kind)) return kind
  }
  return null
}

/**
 * The wire kinds as a small list under the toolbar's behaviour icon, shown while it is hovered:
 * a click on one changes the wire at once. A kind it can't become is greyed; hovering it says why.
 */
export function WireKindFlyout({ graph, from, branch, onPick }: {
  graph: CanvasGraph; from: string; branch: ExitKey; onPick: (kind: WireKind) => void
}) {
  const now = wireKindIn(graph.nodes.find(n => n.id === from), branch)
  return (
    <div role="menu" aria-label="Change the wire to" data-testid="wire-kind-flyout"
      className="flex w-52 flex-col gap-0.5 rounded-lg border border-gray-200 bg-white p-1 text-xs shadow-lg animate-fade-in dark:border-gray-700 dark:bg-gray-900">
      {WIRE_KINDS.map(kind => {
        const look = WIRE_KIND_LOOK[kind]
        const on = kind === now
        const why = on ? null : wireKindBlock(graph, from, branch, kind)
        return (
          <button key={kind} type="button" role="menuitemradio" aria-checked={on} disabled={!on && !!why} data-kind={kind}
            title={why ?? (on ? `It is a ${look.name.toLowerCase()}` : `${look.name}: ${look.line}`)}
            onClick={() => { if (!on && !why) onPick(kind) }}
            className={`flex items-center gap-2 rounded-md px-2 py-1.5 text-left ${on ? 'bg-gray-50 font-semibold dark:bg-gray-800/70' : why ? 'cursor-not-allowed opacity-45' : 'hover:bg-gray-50 dark:hover:bg-gray-800/70'}`}>
            <WireKindIcon kind={kind} className="h-3.5 w-3.5 shrink-0" />
            <span className="flex-1" style={on || !why ? { color: look.color } : undefined}>{look.name}</span>
            {on && <Check className="h-3.5 w-3.5" style={{ color: look.color }} aria-label="now" />}
          </button>
        )
      })}
    </div>
  )
}
