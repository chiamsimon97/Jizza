import { type FormEvent, useState } from 'react'
import { Button } from '@/components/ui/Button'
import { Dialog } from '@/components/ui/Dialog'
import { Field, fieldClass } from '@/components/ui/SlideOver'
import {
  addGrant, alsoChanged, isCeilingLimited, ORG_PERMISSIONS, parseGrants, permissionLabel, PERMISSION_GROUPS, PERMISSION_HELP,
  removeGrant, SCOPES, scopeLabel, serializeGrants, setGrantScope, toScope, type Grant, type LevelRow, type MatrixRow,
} from '@/organization/model/access'
import type { GrantScope, OrgLevel } from '@/organization/types'
import { useOrgActions } from '@/organization/useOrgActions'
import { Actions, Problem } from './DialogParts'

export type PositionDialog =
  | { kind: 'addPosition' }
  | { kind: 'editPosition'; row: MatrixRow }
  | { kind: 'removePosition'; row: MatrixRow }
  | { kind: 'addLevel' }
  | { kind: 'editLevel'; row: LevelRow }
  | { kind: 'removeLevel'; row: LevelRow }

interface Common {
  levels: OrgLevel[]
  onClose: () => void
  /** A line to show on the page after a change that was sent. */
  onDone: (message: string) => void
}

/** The dialog for whatever the person chose on the screen; nothing while none is open. */
export function PositionDialogs({ dialog, ...common }: Common & { dialog: PositionDialog | null }) {
  if (!dialog) return null
  switch (dialog.kind) {
    case 'addPosition': return <PositionForm {...common} />
    case 'editPosition': return <PositionForm row={dialog.row} {...common} />
    case 'removePosition': return <RemovePosition row={dialog.row} {...common} />
    case 'addLevel': return <LevelForm {...common} />
    case 'editLevel': return <LevelForm row={dialog.row} {...common} />
    case 'removeLevel': return <RemoveLevel row={dialog.row} {...common} />
  }
}

function ScopeOptions() {
  return <>{SCOPES.map(s => <option key={s.value} value={s.value}>{s.label}</option>)}</>
}

function PositionForm({ row, levels, onClose, onDone }: Common & { row?: MatrixRow }) {
  const { createPosition, updatePosition } = useOrgActions()
  const sorted = [...levels].sort((a, b) => a.rank - b.rank)
  const [name, setName] = useState(row?.position.name ?? '')
  const [levelId, setLevelId] = useState(row?.position.levelId ?? sorted[0]?.id ?? '')
  const [scope, setScope] = useState<GrantScope>(row?.position.scope ?? sorted[0]?.startingScope ?? 'SEAT')
  const [scopeChosen, setScopeChosen] = useState(row != null)
  const [grants, setGrants] = useState<Grant[]>(row ? parseGrants(row.position.grants) : [])
  const [also, setAlso] = useState('')
  const mutation = row ? updatePosition : createPosition

  const pickLevel = (id: string) => {
    setLevelId(id)
    // A level gives a new position its starting scope, until someone picks one.
    const start = levels.find(l => l.id === id)?.startingScope
    if (!scopeChosen && start) setScope(start)
  }
  const toggle = (permission: string, on: boolean) => {
    const next = on ? addGrant(grants, permission) : removeGrant(grants, permission)
    const changed = alsoChanged(grants, next, permission)
    setAlso(changed.length ? `${on ? 'Also added' : 'Also taken away'}: ${changed.join(', ')}.` : '')
    setGrants(next)
  }

  const submit = (e: FormEvent) => {
    e.preventDefault()
    const body = { name: name.trim(), levelId, scope, grants: serializeGrants(grants) }
    const done = () => { onDone(row ? `Saved ${body.name}.` : `Added the ${body.name} job title.`); onClose() }
    if (row) updatePosition.mutate({ id: row.position.id, patch: body }, { onSuccess: done })
    else createPosition.mutate(body, { onSuccess: done })
  }

  return (
    <Dialog open size="lg" title={row ? `Edit ${row.position.name}` : 'Add a job title'} onClose={onClose}
      description="Every seat with this job title gets what you tick here. It never goes beyond the person's account role.">
      <form onSubmit={submit} className="space-y-4">
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Name"><input className={fieldClass} value={name} onChange={e => setName(e.target.value)} autoFocus required maxLength={80} /></Field>
          <Field label="Level">
            <select className={fieldClass} value={levelId} onChange={e => pickLevel(e.target.value)} required>
              {sorted.map(l => <option key={l.id} value={l.id}>L{l.rank} {l.name}</option>)}
            </select>
          </Field>
          <Field label="How far it reaches" hint="Where what it allows applies. Each permission can reach further or less.">
            <select className={fieldClass} value={scope} onChange={e => { setScope(e.target.value as GrantScope); setScopeChosen(true) }}>
              <ScopeOptions />
            </select>
          </Field>
        </div>

        <fieldset className="space-y-3">
          <legend className="mb-1 text-sm font-medium text-gray-700 dark:text-gray-300">What it lets a person do</legend>
          {PERMISSION_GROUPS.map(group => (
            <div key={group.title}>
              <p className="mb-1 text-xs font-semibold uppercase tracking-wider text-gray-500 dark:text-gray-400">{group.title}</p>
              <ul className="divide-y divide-gray-100 rounded-lg border border-gray-200 dark:divide-gray-800 dark:border-gray-800">
                {group.names.map(name => ORG_PERMISSIONS.find(p => p.name === name)!).map(p => {
                  const grant = grants.find(g => g.permission === p.name)
                  return (
                    <li key={p.name} className={`flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2 ${grant ? 'bg-brand-50/40 dark:bg-brand-950/20' : ''}`}>
                      <label className="flex min-w-0 flex-1 items-start gap-2.5 text-sm text-gray-900 dark:text-gray-100">
                        <input type="checkbox" checked={!!grant} onChange={e => toggle(p.name, e.target.checked)}
                          className="mt-0.5 h-4 w-4 rounded border-gray-300 text-brand-500 focus:ring-brand-500" />
                        <span>
                          {p.label}
                          {isCeilingLimited(p.name) && <span className="ml-1.5 rounded-full bg-gray-100 px-1.5 py-0.5 text-[11px] text-gray-600 dark:bg-gray-800 dark:text-gray-300">Owner or Admin only</span>}
                          <span className="block text-xs text-gray-500 dark:text-gray-400">
                            {PERMISSION_HELP[p.name]}{p.needs ? ` Comes with “${permissionLabel(p.needs)}”.` : ''}
                          </span>
                        </span>
                      </label>
                      {grant && (
                        <select aria-label={`How far ${p.label} reaches`} className={`${fieldClass} !w-auto !py-1 text-xs`}
                          value={grant.scope ?? ''} onChange={e => setGrants(setGrantScope(grants, p.name, toScope(e.target.value)))}>
                          <option value="">Same as the job title ({scopeLabel(scope)})</option>
                          <ScopeOptions />
                        </select>
                      )}
                    </li>
                  )
                })}
              </ul>
            </div>
          ))}
          {also && <p role="status" className="mt-2 text-xs text-gray-500 dark:text-gray-400">{also}</p>}
        </fieldset>

        <Problem error={mutation.error} />
        <Actions onClose={onClose} label={row ? 'Save job title' : 'Add job title'} pending={mutation.isPending} disabled={!name.trim() || !levelId} />
      </form>
    </Dialog>
  )
}

function RemovePosition({ row, onClose, onDone }: Common & { row: MatrixRow }) {
  const { deletePosition } = useOrgActions()
  const submit = (e: FormEvent) => {
    e.preventDefault()
    deletePosition.mutate(row.position.id, { onSuccess: () => { onDone(`Removed the ${row.position.name} job title.`); onClose() } })
  }
  return (
    <Dialog open title={`Remove ${row.position.name}`} onClose={onClose}>
      <form onSubmit={submit}>
        <p className="text-sm text-gray-600 dark:text-gray-300">
          The job title leaves the list. If seats or blueprints still use it, it can't be removed and the reason shows here.
        </p>
        <Problem error={deletePosition.error} />
        <div className="mt-5 flex justify-end gap-2">
          <Button type="button" variant="ghost" size="sm" onClick={onClose}>Cancel</Button>
          <Button type="submit" size="sm" variant="danger" loading={deletePosition.isPending}>Remove job title</Button>
        </div>
      </form>
    </Dialog>
  )
}

function LevelForm({ row, levels, onClose, onDone }: Common & { row?: LevelRow }) {
  const { createLevel, updateLevel } = useOrgActions()
  const [name, setName] = useState(row?.level.name ?? '')
  const [rank, setRank] = useState(String(row?.level.rank ?? Math.min(20, Math.max(0, ...levels.map(l => l.rank)) + 1)))
  const [startingScope, setStartingScope] = useState<GrantScope>(row?.level.startingScope ?? 'SEAT')
  const mutation = row ? updateLevel : createLevel
  const submit = (e: FormEvent) => {
    e.preventDefault()
    const body = { name: name.trim(), rank: Number(rank), startingScope }
    const done = () => { onDone(row ? `Saved the ${body.name} level.` : `Added the ${body.name} level.`); onClose() }
    if (row) updateLevel.mutate({ id: row.level.id, patch: body }, { onSuccess: done })
    else createLevel.mutate(body, { onSuccess: done })
  }
  return (
    <Dialog open title={row ? `Rename ${row.level.name}` : 'Add a level'} onClose={onClose}
      description="Levels are the organization's ladder. They are for display and sorting, and give a new job title its starting scope.">
      <form onSubmit={submit} className="space-y-3">
        <Field label="Name"><input className={fieldClass} value={name} onChange={e => setName(e.target.value)} autoFocus required maxLength={80} /></Field>
        <Field label="Rank" hint="1 is the highest. Each level has its own rank, 1 to 20.">
          <input className={fieldClass} type="number" min={1} max={20} value={rank} onChange={e => setRank(e.target.value)} required />
        </Field>
        <Field label="Starting scope" hint="What a new job title on this level starts with.">
          <select className={fieldClass} value={startingScope} onChange={e => setStartingScope(e.target.value as GrantScope)}><ScopeOptions /></select>
        </Field>
        <Problem error={mutation.error} />
        <Actions onClose={onClose} label={row ? 'Save level' : 'Add level'} pending={mutation.isPending} disabled={!name.trim() || !rank} />
      </form>
    </Dialog>
  )
}

function RemoveLevel({ row, onClose, onDone }: Common & { row: LevelRow }) {
  const { deleteLevel } = useOrgActions()
  const submit = (e: FormEvent) => {
    e.preventDefault()
    deleteLevel.mutate(row.level.id, { onSuccess: () => { onDone(`Removed the ${row.level.name} level.`); onClose() } })
  }
  return (
    <Dialog open title={`Remove ${row.level.name}`} onClose={onClose}>
      <form onSubmit={submit}>
        <p className="text-sm text-gray-600 dark:text-gray-300">
          A level that job titles use can't be removed until they move to another level; the reason shows here if so.
        </p>
        <Problem error={deleteLevel.error} />
        <div className="mt-5 flex justify-end gap-2">
          <Button type="button" variant="ghost" size="sm" onClick={onClose}>Cancel</Button>
          <Button type="submit" size="sm" variant="danger" loading={deleteLevel.isPending}>Remove level</Button>
        </div>
      </form>
    </Dialog>
  )
}
