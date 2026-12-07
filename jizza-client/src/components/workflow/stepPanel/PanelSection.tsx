import { createContext, useCallback, useContext, useId, useLayoutEffect, useMemo, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { ChevronDown, ChevronRight } from 'lucide-react'
import { Attention, useFold } from '../MoreOptions'
import { SECTIONS, SECTION_ORDER, type SectionId } from './sections'

/**
 * The panel's places: its sections, plus the Runs on card, the banner under the header and the
 * footer. A step's fields put each part where it belongs with {@link InSection}, wherever they are
 * written, so every step's panel comes out in the same order.
 */
export type SlotId = SectionId | 'runsOn' | 'banner' | 'footer'

const SLOT_IDS: SlotId[] = [...SECTION_ORDER, 'runsOn', 'banner', 'footer']

interface Slots { target: (id: SlotId) => HTMLElement; register: (id: SlotId) => () => void }

const SlotsContext = createContext<Slots | null>(null)

/**
 * The panel's places, as elements made once and moved into the cards when they mount. Being there
 * from the first render, a field put into one is never mounted twice, and a focus or a pick in
 * progress is never lost. {@code filled} says which places something was put in.
 */
export function usePanelSlots() {
  const elements = useMemo(() => Object.fromEntries(SLOT_IDS.map(id => {
    const el = document.createElement('div')
    el.className = id === 'footer' ? 'flex flex-wrap items-center gap-2' : 'flex min-w-0 flex-col gap-3'
    el.dataset.slot = id
    return [id, el]
  })) as unknown as Record<SlotId, HTMLElement>, [])
  const [counts, setCounts] = useState<Partial<Record<SlotId, number>>>({})
  const register = useCallback((id: SlotId) => {
    setCounts(c => ({ ...c, [id]: (c[id] ?? 0) + 1 }))
    return () => setCounts(c => ({ ...c, [id]: Math.max(0, (c[id] ?? 1) - 1) }))
  }, [])
  const slots = useMemo<Slots>(() => ({ target: id => elements[id], register }), [elements, register])
  return { slots, elements, filled: (id: SlotId) => (counts[id] ?? 0) > 0 }
}

export function PanelSlots({ slots, children }: { slots: Slots; children: ReactNode }) {
  return <SlotsContext.Provider value={slots}>{children}</SlotsContext.Provider>
}

/** Puts its children in one of the panel's places. Outside a panel it renders them where it is. */
export function InSection({ id, children }: { id: SlotId; children: ReactNode }) {
  const slots = useContext(SlotsContext)
  useLayoutEffect(() => slots?.register(id), [slots, id])
  return slots ? createPortal(children, slots.target(id)) : <>{children}</>
}

/** Whether the fields are inside a step panel, which gives them its sections. */
export function useInPanel(): boolean {
  return useContext(SlotsContext) !== null
}

/** Mounts a place's element inside a card. */
export function SlotHost({ element, className }: { element: HTMLElement; className?: string }) {
  return <div className={className} ref={n => { if (n && element.parentNode !== n) n.appendChild(element) }} />
}

/**
 * One section of the panel: an icon tile in the section's colour, its title and what it is for.
 * Sections with rarely changed details fold, with a one-line summary of what they hold; folded
 * content stays mounted (class "hidden", never the hidden attribute next to a display class).
 */
export function PanelSection({ id, element, shown, summary, attention, defaultOpen }: {
  id: SectionId; element: HTMLElement; shown: boolean
  /** What the folded section holds, in a few words. */
  summary?: string
  /** Something inside needs fixing: opens the section, and badges it while folded. */
  attention?: boolean
  defaultOpen?: boolean
}) {
  const meta = SECTIONS[id]
  const [open, setOpen] = useFold(attention, defaultOpen ?? !meta.folds)
  const bodyId = useId()
  const Icon = meta.icon
  const Chevron = open ? ChevronDown : ChevronRight
  const heading = <>
    <span className={`grid h-7 w-7 shrink-0 place-items-center rounded-lg ${meta.tile}`} aria-hidden><Icon className="h-3.5 w-3.5" /></span>
    <span className="flex min-w-0 flex-1 flex-col text-left">
      <span className="text-[13px] font-semibold text-gray-900 dark:text-gray-100">{meta.title}</span>
      <span className={`truncate text-[11px] ${!open && summary ? 'text-gray-600 dark:text-gray-300' : meta.kickerText}`}>
        {!open && summary ? summary : meta.kicker}
      </span>
    </span>
  </>
  return (
    <section aria-label={meta.title} data-section={id}
      className={shown ? `min-w-0 overflow-hidden rounded-xl border bg-white dark:bg-gray-900 ${meta.card}` : 'hidden'}>
      {meta.folds
        ? <button type="button" aria-expanded={open} aria-controls={bodyId} onClick={() => setOpen(v => !v)}
            className={`flex w-full min-w-0 items-center gap-2.5 px-3 py-2 ${meta.head}`}>
            {heading}
            {!open && attention && <Attention />}
            <Chevron className="h-4 w-4 shrink-0 text-gray-400" aria-hidden />
          </button>
        : <div className={`flex min-w-0 items-center gap-2.5 px-3 py-2 ${meta.head}`}>{heading}</div>}
      <div id={bodyId} className={open ? 'p-3' : 'hidden'}>
        <SlotHost element={element} />
      </div>
    </section>
  )
}
