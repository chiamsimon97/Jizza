import { ChevronDown, ChevronRight } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import { Avatar, Pill, colourFor } from '@/components/ui/blocks'
import { levelLabel, type SeatEntry, type UnitNode } from '@/organization/model/chart'
import type { ChartActions } from './actions'
import { AwayBadge, SeatStatus } from './SeatParts'

/** The head of a unit, as a short line: "Asha Rao (CEO)", "Seat vacant (Team Head)" or "none". */
export function headLine(node: UnitNode): string {
  if (!node.head) return 'none'
  return `${node.head.holderLabel ?? 'vacant'} (${node.head.seat.title})`
}

function SeatRow({ entry, node, actions }: { entry: SeatEntry; node: UnitNode; actions: ChartActions }) {
  const { seat } = entry
  const isHead = node.unit.headSeatId === seat.id
  const holder = entry.state === 'filled' ? seat.holderUserId : null
  const mine = !!holder && holder === actions.meUserId
  const awayOk = !!holder && !!actions.setAway && !!actions.today && (mine || actions.canSeats)
  return (
    <li className="flex flex-wrap items-center gap-x-3 gap-y-2 py-2.5">
      <Avatar name={entry.holderLabel} open={entry.state !== 'filled'} size="md" />
      <div className="min-w-[10rem] flex-1 leading-tight">
        {entry.state === 'filled' ? (
          <p className="truncate text-sm font-semibold text-gray-900 dark:text-gray-100" title={seat.holderEmail ?? undefined}>{entry.holderLabel}</p>
        ) : (
          <p className="text-sm font-semibold text-warn">Open role</p>
        )}
        <p className="truncate text-[0.8rem] text-gray-600 dark:text-gray-400" title={entry.level ? levelLabel(entry.level) : undefined}>{seat.title}</p>
      </div>
      <div className="flex flex-wrap items-center gap-2 text-sm text-gray-600 dark:text-gray-300">
        {entry.state !== 'filled' && <SeatStatus seat={seat} state={entry.state} />}
        {isHead && <Pill tone="brand">Leads</Pill>}
        {holder && awayOk && <AwayBadge userId={holder} today={actions.today!} enabled />}
      </div>
      {(actions.canSeats || actions.canTree || awayOk) && (
        <div className="ml-auto flex flex-wrap gap-1.5">
          {awayOk && (
            <Button size="sm" variant="ghost" aria-label={mine ? `Set my out of office for ${seat.title}` : `Set out of office for ${entry.holderLabel ?? seat.title}`}
              onClick={() => actions.setAway!(entry)}>Away…</Button>
          )}
          {actions.canSeats && entry.state !== 'filled' && (
            <Button size="sm" variant="secondary" aria-label={`Assign someone to ${seat.title}`} onClick={() => actions.seatPerson(entry)}>
              Assign
            </Button>
          )}
          {actions.canSeats && entry.state === 'filled' && (
            <Button size="sm" variant="secondary" aria-label={`Hand over ${seat.title}`} onClick={() => actions.handOver(entry)}>Hand over</Button>
          )}
          {actions.canTree && !isHead && (
            <Button size="sm" variant="ghost" aria-label={`Make ${seat.title} the head of ${node.unit.name}`} onClick={() => actions.makeHead(node, entry)}>Make team lead</Button>
          )}
        </div>
      )}
    </li>
  )
}

function UnitSection({ node, collapsed, toggle, actions }: {
  node: UnitNode; collapsed: Set<string>; toggle: (id: string) => void; actions: ChartActions
}) {
  const { unit } = node
  const open = !collapsed.has(unit.id)
  const Chevron = open ? ChevronDown : ChevronRight
  const isRoot = unit.parentId === null
  return (
    <section id={`unit-${unit.id}`} aria-label={unit.name} className="rounded-[14px] border border-gray-200 bg-white dark:border-gray-800 dark:bg-gray-900">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2.5">
        <button type="button" aria-expanded={open} aria-label={`${open ? 'Collapse' : 'Expand'} ${unit.name}`} onClick={() => toggle(unit.id)}
          className="grid h-7 w-7 place-items-center rounded-md text-gray-500 hover:bg-gray-100 dark:hover:bg-gray-800">
          <Chevron className="h-4 w-4" />
        </button>
        <span aria-hidden="true" className={`h-2.5 w-2.5 rounded-[3px] ${colourFor(unit.name).dot}`} />
        <h3 className="font-bold text-gray-900 dark:text-gray-100">{unit.name}</h3>
        <span className="text-xs text-gray-500 dark:text-gray-400">{node.seats.length} {node.seats.length === 1 ? 'role' : 'roles'}{node.children.length > 0 ? ` · ${node.children.length} ${node.children.length === 1 ? 'team' : 'teams'} inside` : ''}</span>
        {actions.notes && (
          <Button size="sm" variant="ghost" className="ml-auto" aria-label={`Notes on ${unit.name}`} onClick={() => actions.notes?.(node)}>Notes</Button>
        )}
      </div>
      {open && (
        <div className="border-t border-gray-100 px-3 pb-3 dark:border-gray-800">
          {node.seats.length > 0 && (
            <ul className="divide-y divide-gray-100 dark:divide-gray-800">
              {node.seats.map(s => <SeatRow key={s.seat.id} entry={s} node={node} actions={actions} />)}
            </ul>
          )}
          {node.seats.length === 0 && <p className="py-3 text-sm text-gray-500 dark:text-gray-400">Nobody in this team yet.</p>}
          {(actions.canSeats || actions.canTree) && (
            <div className="flex flex-wrap gap-1.5 pt-1">
              {actions.canSeats && <Button size="sm" variant="secondary" aria-label={`Add a role to ${unit.name}`} onClick={() => actions.addSeat(node)}>Add role</Button>}
              {actions.canTree && <Button size="sm" variant="secondary" aria-label={`Add a team under ${unit.name}`} onClick={() => actions.addUnit(node)}>Add team</Button>}
              {actions.canTree && <Button size="sm" variant="ghost" aria-label={`Rename ${unit.name}`} onClick={() => actions.renameUnit(node)}>Rename</Button>}
              {actions.canTree && !isRoot && <Button size="sm" variant="ghost" aria-label={`Move ${unit.name}`} onClick={() => actions.moveUnit(node)}>Move</Button>}
              {actions.canTree && !isRoot && <Button size="sm" variant="ghost" aria-label={`Archive ${unit.name}`} onClick={() => actions.archiveUnit(node)}>Archive</Button>}
            </div>
          )}
          {node.children.length > 0 && (
            <div className="mt-3 space-y-2 border-l-2 border-gray-100 pl-3 dark:border-gray-800">
              {node.children.map(c => <UnitSection key={c.unit.id} node={c} collapsed={collapsed} toggle={toggle} actions={actions} />)}
            </div>
          )}
        </div>
      )}
    </section>
  )
}

/** The collapsible tree: each unit with its kind, head, seat count and seats. */
export function ChartTree({ roots, collapsed, toggle, actions }: {
  roots: UnitNode[]; collapsed: Set<string>; toggle: (id: string) => void; actions: ChartActions
}) {
  return (
    <div className="space-y-2">
      {roots.map(r => <UnitSection key={r.unit.id} node={r} collapsed={collapsed} toggle={toggle} actions={actions} />)}
    </div>
  )
}
