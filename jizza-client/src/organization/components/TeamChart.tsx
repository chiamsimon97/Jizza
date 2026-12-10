import { useMemo, useState } from 'react'
import { ChevronRight, MoreHorizontal, Plus, StickyNote } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import { AvatarStack, Eyebrow, MiniStat, PersonRow, Pill, SidePanel, colourFor } from '@/components/ui/blocks'
import { flatten, seatStateLine, type SeatEntry, type UnitNode } from '@/organization/model/chart'
import type { ChartActions } from './actions'
import { AwayBadge } from './SeatParts'

/** People in a unit and every unit below it (each person once). */
export function peopleIn(node: UnitNode): string[] {
  const names = new Set<string>()
  for (const n of flatten([node])) for (const s of n.seats) if (s.state === 'filled' && s.holderLabel) names.add(s.holderLabel)
  return [...names]
}

/** Open roles in a unit and every unit below it. */
export function openRolesIn(node: UnitNode): number {
  return flatten([node]).reduce((n, u) => n + u.seats.filter(s => s.state !== 'filled').length, 0)
}

/** The line under an open role: who it is planned for, or that nobody is. */
const openLine = (entry: SeatEntry) => (entry.state === 'vacant' ? 'nobody yet' : seatStateLine(entry.seat))

function TeamDot({ name, className = '' }: { name: string; className?: string }) {
  return <span aria-hidden="true" className={`h-2.5 w-2.5 shrink-0 rounded-[3px] ${colourFor(name).dot} ${className}`} />
}

/** One team as a card: its lead, the faces in it and what needs filling. */
function TeamCard({ node, selected, onSelect }: { node: UnitNode; selected: boolean; onSelect: () => void }) {
  const people = peopleIn(node)
  const open = openRolesIn(node)
  const lead = node.head
  return (
    <button type="button" onClick={onSelect} aria-pressed={selected} aria-label={`${node.unit.name}, ${people.length} ${people.length === 1 ? 'person' : 'people'}`}
      className={`flex min-w-0 flex-col gap-3 rounded-[14px] border bg-white p-3.5 text-left transition-all hover:-translate-y-px hover:shadow-card focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-500 dark:bg-gray-900 ${selected
        ? 'border-brand-500 ring-1 ring-brand-500 shadow-glow'
        : 'border-gray-200 dark:border-gray-800'}`}>
      <span className="flex items-center gap-2">
        <TeamDot name={node.unit.name} />
        <span className="truncate text-[0.95rem] font-bold text-gray-900 dark:text-gray-100">{node.unit.name}</span>
        {node.children.length > 0 && (
          <span className="ml-auto shrink-0 whitespace-nowrap text-xs text-gray-500 dark:text-gray-400">{node.children.length} {node.children.length === 1 ? 'team' : 'teams'}</span>
        )}
      </span>
      {lead && lead.state === 'filled' && lead.holderLabel
        ? <PersonRow name={lead.holderLabel} line={lead.seat.title} size="sm" />
        : lead
          ? <PersonRow name="Open role" line={`${lead.seat.title} · ${openLine(lead)}`} size="sm" open />
          : <p className="text-[0.8rem] text-gray-500 dark:text-gray-400">No team lead yet</p>}
      <span className="mt-auto flex items-center justify-between gap-2">
        {people.length > 0 ? <AvatarStack names={people.filter(p => p !== lead?.holderLabel)} max={4} /> : <span />}
        {open > 0
          ? <Pill tone="warn">{open} open {open === 1 ? 'role' : 'roles'}</Pill>
          : <span className="whitespace-nowrap text-xs text-gray-600 dark:text-gray-400">{people.length} {people.length === 1 ? 'person' : 'people'}</span>}
      </span>
    </button>
  )
}

/** One role in the side panel: the person (or the open role), what they do, and what may be done. */
function RoleRow({ entry, node, actions }: { entry: SeatEntry; node: UnitNode; actions: ChartActions }) {
  const { seat } = entry
  const isLead = node.unit.headSeatId === seat.id
  const holder = entry.state === 'filled' ? seat.holderUserId : null
  const mine = !!holder && holder === actions.meUserId
  const awayOk = !!holder && !!actions.setAway && !!actions.today && (mine || actions.canSeats)
  const [more, setMore] = useState(false)
  const filled = entry.state === 'filled'
  const extra = (awayOk || (actions.canSeats && filled) || (actions.canTree && !isLead))
  return (
    <li className={`rounded-xl ${filled ? '' : 'border border-dashed border-warn/40 bg-warn-soft/40 p-2'}`}>
      <PersonRow
        name={filled ? (entry.holderLabel ?? seat.title) : 'Open role'}
        line={filled ? seat.title : `${seat.title} · ${openLine(entry)}`}
        open={!filled}
        trailing={(
          <span className="flex shrink-0 items-center gap-1.5">
            {isLead && <Pill tone="brand">Leads</Pill>}
            {holder && actions.today && (mine || actions.canSeats) && <AwayBadge userId={holder} today={actions.today} enabled />}
            {actions.canSeats && !filled && (
              <Button size="sm" variant="secondary" aria-label={`Assign someone to ${seat.title}`} onClick={() => actions.seatPerson(entry)}>Assign</Button>
            )}
            {extra && (
              <button type="button" aria-expanded={more} aria-label={`More for ${filled ? entry.holderLabel ?? seat.title : seat.title}`} onClick={() => setMore(m => !m)}
                className="grid h-7 w-7 place-items-center rounded-md text-gray-500 hover:bg-gray-100 dark:hover:bg-gray-800">
                <MoreHorizontal className="h-4 w-4" />
              </button>
            )}
          </span>
        )} />
      {more && (
        <div className="mt-2 flex flex-wrap gap-1.5 pl-11">
          {awayOk && (
            <Button size="sm" variant="ghost" aria-label={mine ? `Set my out of office for ${seat.title}` : `Set out of office for ${entry.holderLabel ?? seat.title}`}
              onClick={() => actions.setAway!(entry)}>Away…</Button>
          )}
          {actions.canSeats && filled && <Button size="sm" variant="ghost" aria-label={`Hand over ${seat.title}`} onClick={() => actions.handOver(entry)}>Hand over</Button>}
          {actions.canTree && !isLead && <Button size="sm" variant="ghost" aria-label={`Make ${seat.title} the head of ${node.unit.name}`} onClick={() => actions.makeHead(node, entry)}>Make team lead</Button>}
          {seat.holderEmail && filled && <span className="self-center text-xs text-gray-500 dark:text-gray-400">{seat.holderEmail}</span>}
        </div>
      )}
    </li>
  )
}

/** The selected team: who is in it, its open roles, the teams inside it and what may be changed. */
function TeamPanel({ node, parent, onSelect, actions, openJobs }: {
  node: UnitNode; parent: UnitNode | null; onSelect: (id: string) => void; actions: ChartActions; openJobs?: (node: UnitNode) => void
}) {
  const people = peopleIn(node)
  const open = openRolesIn(node)
  const isRoot = node.unit.parentId === null
  return (
    <SidePanel label={`${node.unit.name} details`}>
      <div>
        {parent && (
          <button type="button" onClick={() => onSelect(parent.unit.id)} className="mb-1 inline-flex items-center gap-1 text-xs font-semibold text-brand-700 hover:underline dark:text-brand-300">
            {parent.unit.name}<ChevronRight className="h-3 w-3" aria-hidden="true" />
          </button>
        )}
        <div className="flex items-center gap-2.5">
          <TeamDot name={node.unit.name} className="h-3 w-3" />
          <h2 className="truncate text-xl font-bold tracking-tight text-gray-900 dark:text-gray-50">{node.unit.name}</h2>
        </div>
      </div>
      <div className="flex gap-2">
        <MiniStat value={people.length} label={people.length === 1 ? 'person' : 'people'} />
        <MiniStat value={node.children.length} label={node.children.length === 1 ? 'team inside' : 'teams inside'} />
        <MiniStat value={open} label={open === 1 ? 'open role' : 'open roles'} tone={open > 0 ? 'warn' : 'neutral'} />
      </div>

      <div>
        <Eyebrow className="mb-2">In this team</Eyebrow>
        {node.seats.length === 0
          ? <p className="text-sm text-gray-500 dark:text-gray-400">Nobody is in this team yet{actions.canSeats ? '. Add a role to start.' : '.'}</p>
          : <ul className="flex flex-col gap-3">{node.seats.map(s => <RoleRow key={s.seat.id} entry={s} node={node} actions={actions} />)}</ul>}
      </div>

      {node.children.length > 0 && (
        <div>
          <Eyebrow className="mb-2">Teams inside</Eyebrow>
          <div className="flex flex-wrap gap-1.5">
            {node.children.map(c => (
              <button key={c.unit.id} type="button" onClick={() => onSelect(c.unit.id)}
                className={`rounded-full px-3 py-1 text-[0.8rem] font-semibold transition-opacity hover:opacity-80 ${colourFor(c.unit.name).soft}`}>
                {c.unit.name} · {peopleIn(c).length}
              </button>
            ))}
          </div>
        </div>
      )}

      <div className="flex flex-wrap gap-1.5 border-t border-gray-100 pt-4 dark:border-gray-800">
        {actions.notes && <Button size="sm" variant="secondary" aria-label={`Notes on ${node.unit.name}`} onClick={() => actions.notes?.(node)}><StickyNote className="h-4 w-4" />Team notes</Button>}
        {openJobs && <Button size="sm" variant="secondary" onClick={() => openJobs(node)}>Jobs for this team</Button>}
        {actions.canSeats && <Button size="sm" variant="secondary" aria-label={`Add a role to ${node.unit.name}`} onClick={() => actions.addSeat(node)}><Plus className="h-4 w-4" />Add role</Button>}
        {actions.canTree && <Button size="sm" variant="secondary" aria-label={`Add a team under ${node.unit.name}`} onClick={() => actions.addUnit(node)}><Plus className="h-4 w-4" />Team inside</Button>}
        {actions.canTree && <Button size="sm" variant="ghost" aria-label={`Rename ${node.unit.name}`} onClick={() => actions.renameUnit(node)}>Rename</Button>}
        {actions.canTree && !isRoot && <Button size="sm" variant="ghost" aria-label={`Move ${node.unit.name}`} onClick={() => actions.moveUnit(node)}>Move</Button>}
        {actions.canTree && !isRoot && <Button size="sm" variant="ghost" aria-label={`Archive ${node.unit.name}`} onClick={() => actions.archiveUnit(node)}>Archive</Button>}
      </div>
    </SidePanel>
  )
}

/**
 * The org chart as people see one (redesign 2026-12): the organization's lead on top, its teams as cards
 * with faces, and the selected team in a panel beside it. Teams inside a team open from that panel, so the
 * chart never needs to scroll sideways. Every change the tree offered is in the panel.
 */
export function TeamChart({ roots, actions, initial, openJobs }: {
  roots: UnitNode[]; actions: ChartActions; initial?: string; openJobs?: (node: UnitNode) => void
}) {
  const all = useMemo(() => flatten(roots), [roots])
  const byId = useMemo(() => new Map(all.map(n => [n.unit.id, n])), [all])
  const root = roots[0]
  const [selectedId, setSelectedId] = useState<string | undefined>(initial ?? root?.children[0]?.unit.id ?? root?.unit.id)
  // The team whose teams are drawn as cards. Opening a team inside (from the panel) moves it down a level.
  const [focusId, setFocusId] = useState<string | undefined>(root?.unit.id)
  const selected = (selectedId && byId.get(selectedId)) || root
  if (!root || !selected) return null
  const parent = selected.unit.parentId ? byId.get(selected.unit.parentId) ?? null : null
  const branch = (focusId && byId.get(focusId)) || root
  const cards = branch.children
  const lead = branch.head
  // Selecting a team that is not on the cards (a team inside, or a parent) moves the chart to show it.
  const select = (id: string) => {
    const n = byId.get(id)
    setSelectedId(id)
    if (!n) return
    const onCards = n === branch || branch.children.includes(n)
    if (!onCards) setFocusId(n.unit.parentId ?? root.unit.id)
  }

  return (
    <div className="flex flex-col gap-5 xl:flex-row xl:items-start">
      <section aria-label="Org chart" className="flex min-w-0 flex-1 flex-col items-center rounded-[20px] border border-gray-200 bg-white px-4 py-6 dark:border-gray-800 dark:bg-gray-900 sm:px-6">
        {branch !== root && (
          <button type="button" onClick={() => { setFocusId(branch.unit.parentId ?? root.unit.id); setSelectedId(branch.unit.id) }}
            className="mb-3 self-start text-sm font-semibold text-brand-700 hover:underline dark:text-brand-300">
            ← Back to {byId.get(branch.unit.parentId ?? '')?.unit.name ?? root.unit.name}
          </button>
        )}
        <button type="button" onClick={() => setSelectedId(branch.unit.id)} aria-pressed={selected === branch}
          className={`flex items-center gap-3 rounded-2xl border-2 bg-gray-50 px-4 py-3 text-left transition-colors dark:bg-gray-800/60 ${selected === branch ? 'border-brand-500' : 'border-gray-200 hover:border-brand-300 dark:border-gray-700'}`}>
          {lead && lead.state === 'filled' && lead.holderLabel
            ? <PersonRow name={lead.holderLabel} line={`${lead.seat.title} · ${branch.unit.name}`} size="lg" />
            : <PersonRow name={branch.unit.name} line={lead ? `${lead.seat.title} · open role` : 'No lead yet'} size="lg" open={!!lead} />}
        </button>
        {cards.length > 0 && (
          <>
            <span aria-hidden="true" className="h-5 w-0.5 bg-gray-200 dark:bg-gray-700" />
            <span aria-hidden="true" className="h-0.5 w-[86%] bg-gray-200 dark:bg-gray-700" />
            <div className="mt-5 grid w-full grid-cols-1 gap-3.5 sm:grid-cols-2 lg:grid-cols-3 min-[1900px]:grid-cols-4">
              {cards.map(c => <TeamCard key={c.unit.id} node={c} selected={selected === c} onSelect={() => setSelectedId(c.unit.id)} />)}
              {actions.canTree && (
                <button type="button" onClick={() => actions.addUnit(branch)}
                  className="grid min-h-[8rem] place-items-center rounded-[14px] border-[1.5px] border-dashed border-gray-300 bg-gray-50 text-sm font-semibold text-gray-600 hover:border-brand-400 hover:text-brand-700 dark:border-gray-700 dark:bg-gray-800/40 dark:text-gray-300">
                  <span className="flex items-center gap-1.5"><Plus className="h-4 w-4" />Add a team</span>
                </button>
              )}
            </div>
            <p className="mt-5 text-[0.8rem] text-gray-500 dark:text-gray-400">Click a team to see everyone in it. Teams inside a team open from the panel.</p>
          </>
        )}
        {cards.length === 0 && <p className="mt-5 text-sm text-gray-500 dark:text-gray-400">No teams inside {branch.unit.name} yet.</p>}
      </section>
      <TeamPanel node={selected} parent={parent} onSelect={select} actions={actions} openJobs={openJobs} />
    </div>
  )
}
