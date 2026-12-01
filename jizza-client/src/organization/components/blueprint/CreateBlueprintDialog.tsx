import { type FormEvent, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Dialog } from '@/components/ui/Dialog'
import { Field, fieldClass } from '@/components/ui/SlideOver'
import type { BlueprintKind, StartRule } from '@/organization/blueprintTypes'
import { Actions, Problem } from '@/organization/components/DialogParts'
import { orgKeys } from '@/organization/queryKeys'
import { useBlueprintActions } from '@/organization/useBlueprintActions'
import { emptyStartRule, PREFIX_OK, StartRuleEditor } from './DetailsCard'
import { activeUnits, type OrgChoices } from './TargetEditor'

interface Props {
  org: OrgChoices
  /** What the person may design: a company blueprint needs the company permission, a team blueprint needs design in the unit. */
  canCompany: boolean
  canTeam: boolean
  /** A unit the dialog opens for, such as from a unit page. */
  unitId?: string
  onClose: () => void
  onCreated: (id: string) => void
}

/** Make a blueprint: its name, whether it is the company's or a team's, the unit that owns a team's, the number prefix and who may start it. */
export function CreateBlueprintDialog({ org, canCompany, canTeam, unitId, onClose, onCreated }: Props) {
  const { create } = useBlueprintActions()
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const settings = useQuery({ queryKey: orgKeys.settings(ws), queryFn: organizationApi.settings, retry: false })
  const [name, setName] = useState('')
  const [kind, setKind] = useState<BlueprintKind>(canCompany && !unitId ? 'company' : 'team')
  const [unit, setUnit] = useState(unitId ?? '')
  const [prefix, setPrefix] = useState('')
  const [description, setDescription] = useState('')
  const [rule, setRule] = useState<StartRule>(emptyStartRule())
  const units = activeUnits(org.units)
  const prefixBad = prefix !== '' && !PREFIX_OK.test(prefix)
  const ready = name.trim() !== '' && !prefixBad && (kind === 'company' || unit !== '')

  const submit = (e: FormEvent) => {
    e.preventDefault()
    create.mutate({
      name: name.trim(), description: description.trim() || undefined, kind,
      ownerUnitId: kind === 'team' ? unit : undefined,
      numberPrefix: prefix || undefined, startRule: rule,
    }, { onSuccess: d => { onCreated(d.summary.id); onClose() } })
  }

  return (
    <Dialog open title="New blueprint" size="lg" onClose={onClose}
      description="Draw the route on the board after it is made. It starts as Start leading to Hand back.">
      <form onSubmit={submit} className="space-y-3">
        <Field label="Name"><input className={fieldClass} value={name} onChange={e => setName(e.target.value)} autoFocus required maxLength={80} /></Field>
        <fieldset className="space-y-1">
          <legend className="text-sm font-medium text-gray-700 dark:text-gray-300">Kind</legend>
          <label className="flex items-start gap-2 text-sm text-gray-700 dark:text-gray-300">
            <input type="radio" name="kind" className="mt-1" checked={kind === 'company'} disabled={!canCompany} onChange={() => setKind('company')} />
            <span>Company blueprint <span className="block text-xs text-gray-500">Owned by the whole company. {canCompany ? '' : 'You can’t design these.'}</span></span>
          </label>
          <label className="flex items-start gap-2 text-sm text-gray-700 dark:text-gray-300">
            <input type="radio" name="kind" className="mt-1" checked={kind === 'team'} disabled={!canTeam} onChange={() => setKind('team')} />
            <span>Team blueprint <span className="block text-xs text-gray-500">Owned by one unit. A company stage can open it as a child job. {canTeam ? '' : 'You can’t design these.'}</span></span>
          </label>
        </fieldset>
        {kind === 'team' && (
          <Field label="Owner unit">
            <select className={fieldClass} value={unit} onChange={e => setUnit(e.target.value)} required>
              <option value="">Choose a unit</option>
              {units.map(u => <option key={u.id} value={u.id}>{u.name}</option>)}
            </select>
          </Field>
        )}
        <Field label="Job number prefix" hint={prefixBad ? undefined : `Leave empty to use ${settings.data?.jobPrefix ?? 'the organization’s prefix'}.`}>
          <input className={`${fieldClass} font-mono ${prefixBad ? 'border-red-400' : ''}`} value={prefix} maxLength={8}
            onChange={e => setPrefix(e.target.value.toUpperCase())} placeholder={settings.data?.jobPrefix ?? 'JOB'} />
        </Field>
        {prefixBad && <p role="alert" className="-mt-2 text-xs text-red-500">Two to eight capital letters or digits, starting with a letter.</p>}
        <Field label="What it is for"><textarea className={fieldClass} rows={2} value={description} onChange={e => setDescription(e.target.value)} maxLength={500} /></Field>
        <div>
          <h3 className="mb-1 text-sm font-medium text-gray-700 dark:text-gray-300">Who can start it</h3>
          <StartRuleEditor value={rule} onChange={setRule} org={org} />
        </div>
        <Problem error={create.error} />
        <Actions onClose={onClose} label="Create blueprint" pending={create.isPending} disabled={!ready} />
      </form>
    </Dialog>
  )
}
