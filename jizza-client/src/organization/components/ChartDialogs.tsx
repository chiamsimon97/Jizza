import { type FormEvent, useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Dialog } from '@/components/ui/Dialog'
import { Field, fieldClass } from '@/components/ui/SlideOver'
import {
  CHOOSABLE_KINDS, kindLabel, moveTargets, type Chart, type SeatEntry, type UnitNode,
} from '@/organization/model/chart'
import type { OrgMember, OrgPosition, UnitKind } from '@/organization/types'
import { useOrgActions } from '@/organization/useOrgActions'
import { useAuthorization } from '@/auth/useAuthorization'
import { ROLE_LABELS } from '@/lib/permissions'
import type { WorkspaceRole } from '@/types'
import { AwayDialog } from './AwayDialog'
import { UnitNotesDialog } from './UnitNotesDialog'
import { Actions, Problem } from './DialogParts'
import { SeatNotice } from './SeatNotice'

/** What a chart dialog is open for. */
export type ChartDialog =
  | { kind: 'addUnit'; node: UnitNode }
  | { kind: 'renameUnit'; node: UnitNode }
  | { kind: 'moveUnit'; node: UnitNode }
  | { kind: 'archiveUnit'; node: UnitNode }
  | { kind: 'addSeat'; node: UnitNode }
  | { kind: 'seatPerson'; entry: SeatEntry }
  | { kind: 'handOver'; entry: SeatEntry }
  /** Out of office for the holder of a seat, or for the viewer when the person is given. */
  | { kind: 'notes'; node: UnitNode }
  | { kind: 'away'; person: { userId: string; name: string }; self: boolean }

interface Common {
  chart: Chart
  members: OrgMember[]
  positions: OrgPosition[]
  onClose: () => void
  /** A line to show on the page after a change that was sent. */
  onDone: (message: string) => void
}

/** The dialog for whatever the person chose on the chart; nothing while none is open. */
export function ChartDialogs({ dialog, ...common }: Common & { dialog: ChartDialog | null }) {
  if (!dialog) return null
  switch (dialog.kind) {
    case 'addUnit': return <AddUnit node={dialog.node} {...common} />
    case 'renameUnit': return <RenameUnit node={dialog.node} {...common} />
    case 'moveUnit': return <MoveUnit node={dialog.node} {...common} />
    case 'archiveUnit': return <ArchiveUnit node={dialog.node} {...common} />
    case 'addSeat': return <AddSeat node={dialog.node} {...common} />
    case 'seatPerson': return <SeatPerson entry={dialog.entry} {...common} />
    case 'handOver': return <HandOver entry={dialog.entry} {...common} />
    case 'notes': return <UnitNotesDialog unitId={dialog.node.unit.id} unitName={dialog.node.unit.name} onClose={common.onClose} />
    case 'away': return <AwayDialog person={dialog.person} self={dialog.self} members={common.members} onClose={common.onClose} onDone={common.onDone} />
  }
}

function AddUnit({ node, onClose, onDone }: Common & { node: UnitNode }) {
  const { createUnit } = useOrgActions()
  const [name, setName] = useState('')
  const [kind, setKind] = useState<UnitKind>('TEAM')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    createUnit.mutate({ parentId: node.unit.id, kind, name: name.trim() }, {
      onSuccess: () => { onDone(`Added ${name.trim()} under ${node.unit.name}.`); onClose() },
    })
  }
  return (
    <Dialog open title={`Add a unit under ${node.unit.name}`} onClose={onClose}>
      <form onSubmit={submit} className="space-y-3">
        <Field label="Name"><input className={fieldClass} value={name} onChange={e => setName(e.target.value)} autoFocus required maxLength={80} /></Field>
        <Field label="Kind" hint="A label for the chart. Every kind behaves the same.">
          <select className={fieldClass} value={kind} onChange={e => setKind(e.target.value as UnitKind)}>
            {CHOOSABLE_KINDS.map(k => <option key={k} value={k}>{kindLabel(k)}</option>)}
          </select>
        </Field>
        <Problem error={createUnit.error} />
        <Actions onClose={onClose} label="Add unit" pending={createUnit.isPending} disabled={!name.trim()} />
      </form>
    </Dialog>
  )
}

function RenameUnit({ node, onClose, onDone }: Common & { node: UnitNode }) {
  const { updateUnit } = useOrgActions()
  const [name, setName] = useState(node.unit.name)
  const submit = (e: FormEvent) => {
    e.preventDefault()
    updateUnit.mutate({ id: node.unit.id, patch: { name: name.trim() } }, {
      onSuccess: () => { onDone(`Renamed ${node.unit.name} to ${name.trim()}.`); onClose() },
    })
  }
  return (
    <Dialog open title={`Rename ${node.unit.name}`} onClose={onClose}>
      <form onSubmit={submit} className="space-y-3">
        <Field label="Name"><input className={fieldClass} value={name} onChange={e => setName(e.target.value)} autoFocus required maxLength={80} /></Field>
        <Problem error={updateUnit.error} />
        <Actions onClose={onClose} label="Rename" pending={updateUnit.isPending} disabled={!name.trim() || name.trim() === node.unit.name} />
      </form>
    </Dialog>
  )
}

function MoveUnit({ node, chart, onClose, onDone }: Common & { node: UnitNode }) {
  const { updateUnit } = useOrgActions()
  const targets = moveTargets(chart, node)
  const [parentId, setParentId] = useState(targets[0]?.unit.id ?? '')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    const target = targets.find(t => t.unit.id === parentId)
    updateUnit.mutate({ id: node.unit.id, patch: { parentId } }, {
      onSuccess: () => { onDone(`Moved ${node.unit.name} under ${target?.unit.name ?? 'its new parent'}.`); onClose() },
    })
  }
  return (
    <Dialog open title={`Move ${node.unit.name}`} onClose={onClose}
      description="Its seats and the units below it move with it. Open jobs keep their holders.">
      {targets.length === 0 ? (
        <>
          <p className="text-sm text-gray-500 dark:text-gray-400">There is no other unit to move it under.</p>
          <div className="mt-5 flex justify-end"><Button size="sm" variant="ghost" onClick={onClose}>Close</Button></div>
        </>
      ) : (
        <form onSubmit={submit} className="space-y-3">
          <Field label="Move under" hint="A unit can't go under itself or one of its own units.">
            <select className={fieldClass} value={parentId} onChange={e => setParentId(e.target.value)}>
              {targets.map(t => <option key={t.unit.id} value={t.unit.id}>{'– '.repeat(t.depth)}{t.unit.name}</option>)}
            </select>
          </Field>
          <Problem error={updateUnit.error} />
          <Actions onClose={onClose} label="Move" pending={updateUnit.isPending} disabled={!parentId} />
        </form>
      )}
    </Dialog>
  )
}

function ArchiveUnit({ node, onClose, onDone }: Common & { node: UnitNode }) {
  const { archiveUnit } = useOrgActions()
  const inUse = node.seats.length + node.children.length
  const submit = (e: FormEvent) => {
    e.preventDefault()
    archiveUnit.mutate(node.unit.id, { onSuccess: () => { onDone(`Archived ${node.unit.name}.`); onClose() } })
  }
  return (
    <Dialog open title={`Archive ${node.unit.name}`} onClose={onClose}>
      <form onSubmit={submit}>
        {inUse > 0 ? (
          <p className="text-sm text-gray-600 dark:text-gray-300">
            {node.unit.name} still has {node.seats.length} {node.seats.length === 1 ? 'seat' : 'seats'} and {node.children.length} {node.children.length === 1 ? 'unit' : 'units'} under it.
            Move or archive them first.
          </p>
        ) : (
          <p className="text-sm text-gray-600 dark:text-gray-300">
            {node.unit.name} leaves the chart. Its history stays. A unit that a published blueprint uses can't be archived.
          </p>
        )}
        <Problem error={archiveUnit.error} />
        <div className="mt-5 flex justify-end gap-2">
          <Button type="button" variant="ghost" size="sm" onClick={onClose}>Cancel</Button>
          <Button type="submit" size="sm" variant="danger" loading={archiveUnit.isPending} disabled={inUse > 0}>Archive unit</Button>
        </div>
      </form>
    </Dialog>
  )
}

function AddSeat({ node, chart, positions, onClose, onDone }: Common & { node: UnitNode }) {
  const { createSeat } = useOrgActions()
  const active = positions.filter(p => p.status === 'active')
  const [title, setTitle] = useState('')
  const [positionId, setPositionId] = useState(active[0]?.id ?? '')
  const [reportsTo, setReportsTo] = useState('')
  const [planned, setPlanned] = useState('')
  const [plannedEmail, setPlannedEmail] = useState('')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    createSeat.mutate({
      unitId: node.unit.id, positionId, title: title.trim(), reportsToSeatId: reportsTo || null,
      plannedHolderName: planned.trim() || null, plannedHolderEmail: plannedEmail.trim() || null,
    }, { onSuccess: () => { onDone(`Added the ${title.trim()} seat to ${node.unit.name}.`); onClose() } })
  }
  return (
    <Dialog open title={`Add a seat to ${node.unit.name}`} onClose={onClose}
      description="A seat is a place for one person. It starts vacant; seat someone after.">
      <form onSubmit={submit} className="space-y-3">
        <Field label="Seat title"><input className={fieldClass} value={title} onChange={e => setTitle(e.target.value)} autoFocus required maxLength={80} /></Field>
        <Field label="Position" hint="The job title the seat belongs to. It sets the level and what the seat may do.">
          <select className={fieldClass} value={positionId} onChange={e => setPositionId(e.target.value)}>
            {active.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
          </select>
        </Field>
        <Field label="Reports to" hint="Leave as it is for the unit's head seat.">
          <select className={fieldClass} value={reportsTo} onChange={e => setReportsTo(e.target.value)}>
            <option value="">The unit's head seat</option>
            {[...chart.entries.values()].map(s => <option key={s.seat.id} value={s.seat.id}>{s.seat.title}{s.holderLabel ? `, ${s.holderLabel}` : ''}</option>)}
          </select>
        </Field>
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Planned holder (optional)"><input className={fieldClass} value={planned} onChange={e => setPlanned(e.target.value)} maxLength={80} /></Field>
          <Field label="Their email (optional)"><input type="email" className={fieldClass} value={plannedEmail} onChange={e => setPlannedEmail(e.target.value)} /></Field>
        </div>
        <Problem error={createSeat.error} />
        <Actions onClose={onClose} label="Add seat" pending={createSeat.isPending} disabled={!title.trim() || !positionId} />
      </form>
    </Dialog>
  )
}

function MemberChoice({ members, value, onChange, query }: { members: OrgMember[]; value: string; onChange: (m: OrgMember) => void; query: string }) {
  const q = query.trim().toLowerCase()
  const shown = members.filter(m => !q || `${m.displayName ?? ''} ${m.email}`.toLowerCase().includes(q))
  if (shown.length === 0) return <p className="py-3 text-sm text-gray-500 dark:text-gray-400">No member matches. Invite them by email instead.</p>
  return (
    <ul role="radiogroup" aria-label="Members" className="max-h-48 divide-y divide-gray-100 overflow-y-auto rounded-lg border border-gray-200 dark:divide-gray-800 dark:border-gray-800">
      {shown.map(m => (
        <li key={m.userId}>
          <label className="flex cursor-pointer items-center gap-3 px-3 py-2 hover:bg-gray-50 dark:hover:bg-gray-800/60">
            <input type="radio" name="member" checked={value === m.userId} onChange={() => onChange(m)} />
            <span className="min-w-0 flex-1">
              <span className="block truncate text-sm font-medium text-gray-900 dark:text-gray-100">{m.displayName ?? m.email}</span>
              <span className="block truncate text-xs text-gray-500 dark:text-gray-400">{m.email}</span>
            </span>
            <span className="shrink-0 text-xs text-gray-500 dark:text-gray-400">{m.seats === 0 ? 'No seat yet' : `${m.seats} ${m.seats === 1 ? 'seat' : 'seats'}`}</span>
          </label>
        </li>
      ))}
    </ul>
  )
}

function SeatPerson({ entry, members, onClose, onDone }: Common & { entry: SeatEntry }) {
  const { assignSeat, inviteForSeat } = useOrgActions()
  const { data: snapshot } = useAuthorization()
  const orgName = snapshot?.activeWorkspace.name ?? 'The organization'
  const roles = snapshot?.assignableRoles ?? []
  const seat = entry.seat
  const [mode, setMode] = useState<'member' | 'invite'>('member')
  const [query, setQuery] = useState('')
  const [userId, setUserId] = useState('')
  const [name, setName] = useState(seat.plannedHolderName ?? '')
  const [email, setEmail] = useState(seat.plannedHolderEmail ?? '')
  const [role, setRole] = useState<WorkspaceRole>(roles.includes('USER') ? 'USER' : roles[0] ?? 'USER')
  const pending = assignSeat.isPending || inviteForSeat.isPending
  const error = mode === 'member' ? assignSeat.error : inviteForSeat.error

  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (mode === 'member') {
      assignSeat.mutate({ id: seat.id, userId, displayName: name.trim() }, {
        onSuccess: () => { onDone(`${name.trim()} now holds ${seat.title}.`); onClose() },
      })
    } else {
      inviteForSeat.mutate({ id: seat.id, email: email.trim(), displayName: name.trim(), role }, {
        onSuccess: () => { onDone(`Request sent to ${email.trim()}. The seat shows "for ${name.trim()}, invitation sent" until they accept.`); onClose() },
      })
    }
  }
  const canSubmit = mode === 'member' ? !!userId && !!name.trim() : !!email.trim() && !!name.trim()
  return (
    <Dialog open size="lg" title={`Seat a person in ${seat.title}`} onClose={onClose}
      description={seat.plannedHolderName ? `Planned holder: ${seat.plannedHolderName}.` : undefined}>
      <form onSubmit={submit} className="space-y-3">
        <div role="group" aria-label="How to seat them" className="inline-flex rounded-lg border border-gray-200 p-0.5 dark:border-gray-700">
          {([['member', 'A member'], ['invite', 'Invite by email']] as const).map(([id, label]) => (
            <button key={id} type="button" aria-pressed={mode === id} onClick={() => setMode(id)}
              className={`rounded-md px-3 py-1 text-sm font-medium ${mode === id ? 'bg-brand-100/70 text-brand-700 dark:bg-brand-500/20 dark:text-brand-300' : 'text-gray-600 dark:text-gray-400'}`}>
              {label}
            </button>
          ))}
        </div>
        {mode === 'member' ? (
          <>
            <Field label="Search members"><input className={fieldClass} value={query} onChange={e => setQuery(e.target.value)} placeholder="Name or email" /></Field>
            <MemberChoice members={members} value={userId} query={query}
              onChange={m => { setUserId(m.userId); if (m.displayName) setName(m.displayName) }} />
            <Field label="Name in the organization" hint="What lists and job history call them.">
              <input className={fieldClass} value={name} onChange={e => setName(e.target.value)} maxLength={80} />
            </Field>
          </>
        ) : (
          <>
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Email"><input type="email" className={fieldClass} value={email} onChange={e => setEmail(e.target.value)} /></Field>
              <Field label="Name in the organization"><input className={fieldClass} value={name} onChange={e => setName(e.target.value)} maxLength={80} /></Field>
            </div>
            <Field label="Account role" hint="What they can do in the account itself. The seat's position decides the rest.">
              <select className={fieldClass} value={role} onChange={e => setRole(e.target.value as WorkspaceRole)}>
                {roles.map(r => <option key={r} value={r}>{ROLE_LABELS[r]}</option>)}
              </select>
            </Field>
            <p className="text-xs text-gray-500 dark:text-gray-400">An invitation is sent only when you press the button. Accepting it seats them at once. You may be asked for your password.</p>
          </>
        )}
        <SeatNotice orgName={orgName} forOther />
        <Problem error={error} />
        <Actions onClose={onClose} label={mode === 'member' ? 'Seat them' : 'Send invitation'} pending={pending} disabled={!canSubmit} />
      </form>
    </Dialog>
  )
}

function HandOver({ entry, members, onClose, onDone }: Common & { entry: SeatEntry }) {
  const { handOverSeat } = useOrgActions()
  const { data: snapshot } = useAuthorization()
  const seat = entry.seat
  const candidates = members.filter(m => m.userId !== seat.holderUserId)
  const [userId, setUserId] = useState('')
  const [name, setName] = useState('')
  const [note, setNote] = useState('')
  const [query, setQuery] = useState('')
  const submit = (e: FormEvent) => {
    e.preventDefault()
    handOverSeat.mutate({ id: seat.id, userId, displayName: name.trim(), note: note.trim() }, {
      onSuccess: () => { onDone(`${seat.title} now belongs to ${name.trim()}.`); onClose() },
    })
  }
  return (
    <Dialog open size="lg" title={`Hand over ${seat.title}`} onClose={onClose}
      description={`Now held by ${entry.holderLabel ?? 'someone'}.`}>
      <form onSubmit={submit} className="space-y-3">
        <Field label="Search members"><input className={fieldClass} value={query} onChange={e => setQuery(e.target.value)} placeholder="Name or email" /></Field>
        <MemberChoice members={candidates} value={userId} query={query}
          onChange={m => { setUserId(m.userId); setName(m.displayName ?? '') }} />
        <Field label="Name in the organization"><input className={fieldClass} value={name} onChange={e => setName(e.target.value)} maxLength={80} /></Field>
        <Field label="Hand-over note" hint="What the next person needs to know. It stays on the seat's open stages.">
          <textarea className={`${fieldClass} min-h-[5rem]`} value={note} onChange={e => setNote(e.target.value)} maxLength={1000} />
        </Field>
        <p className="text-xs text-gray-500 dark:text-gray-400">
          Open stages that have not started move to the new holder. {entry.holderLabel ?? 'The person who leaves'} stays in history as “{entry.holderLabel ?? 'Name'} (left)”.
        </p>
        <SeatNotice orgName={snapshot?.activeWorkspace.name ?? 'The organization'} forOther />
        <Problem error={handOverSeat.error} />
        <Actions onClose={onClose} label="Hand over" pending={handOverSeat.isPending} disabled={!userId || !name.trim() || !note.trim()} />
      </form>
    </Dialog>
  )
}
