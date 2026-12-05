import { type FormEvent, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { isFamily, useAuthorization } from '@/auth/useAuthorization'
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
  const family = isFamily(snapshot)
  const defaultPrefix = settings.data?.jobPrefix ?? (family ? 'FAM' : 'JOB')
  const shownPrefix = prefix || defaultPrefix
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
      description="Name it and say who can start it. You'll draw its steps on the next screen; it starts with Start and Result.">
      <form onSubmit={submit} className="space-y-4">
        <Field label="Name">
          <input className={fieldClass} value={name} onChange={e => setName(e.target.value)} autoFocus required maxLength={80}
            placeholder={family ? 'For example: Monthly bills' : 'For example: Leave request'} />
        </Field>
        <Field label="What it is for">
          <textarea className={fieldClass} rows={2} value={description} onChange={e => setDescription(e.target.value)} maxLength={500}
            placeholder={family ? 'One line people will see when they pick it, such as “Paying a bill on time”.' : 'One line people will see when they pick it, such as “Time off, approved by your manager”.'} />
        </Field>
        <fieldset>
          <legend className="mb-1.5 text-sm font-medium text-gray-700 dark:text-gray-300">Who it belongs to</legend>
          <div className="grid gap-2 sm:grid-cols-2">
            <KindCard checked={kind === 'company'} disabled={!canCompany} onChange={() => setKind('company')}
              title={family ? 'The whole household' : 'The whole company'}
              text={family ? 'Anyone allowed can start it.' : 'Anyone allowed can post a job on it.'}
              locked={canCompany ? undefined : 'You can’t make these.'} />
            <KindCard checked={kind === 'team'} disabled={!canTeam} onChange={() => setKind('team')}
              title="One team"
              text="A team runs it. Other blueprints can hand a step to it."
              locked={canTeam ? undefined : 'You can’t make these.'} />
          </div>
        </fieldset>
        {kind === 'team' && (
          <Field label="Which team">
            <select className={fieldClass} value={unit} onChange={e => setUnit(e.target.value)} required>
              <option value="">Choose a team</option>
              {units.map(u => <option key={u.id} value={u.id}>{u.name}</option>)}
            </select>
          </Field>
        )}
        <div>
          <h3 className="mb-1.5 text-sm font-medium text-gray-700 dark:text-gray-300">Who can start it</h3>
          <StartRuleEditor value={rule} onChange={setRule} org={org} />
        </div>
        <details className="rounded-lg border border-gray-200 px-3 py-2 dark:border-gray-800" open={prefixBad}>
          <summary className="cursor-pointer text-sm text-gray-600 dark:text-gray-300">
            Job numbers: <span className="font-mono">{PREFIX_OK.test(shownPrefix) ? `${shownPrefix}-1, ${shownPrefix}-2…` : '…'}</span>
          </summary>
          <div className="mt-2">
            <Field label="Job number prefix" hint={prefixBad ? undefined : `Leave empty to use ${defaultPrefix}.`}>
              <input className={`${fieldClass} font-mono ${prefixBad ? 'border-red-400' : ''}`} value={prefix} maxLength={8}
                onChange={e => setPrefix(e.target.value.toUpperCase())} placeholder={defaultPrefix} />
            </Field>
            {prefixBad && <p role="alert" className="mt-1 text-xs text-red-500">Two to eight capital letters or digits, starting with a letter.</p>}
          </div>
        </details>
        <Problem error={create.error} />
        <Actions onClose={onClose} label="Create blueprint" pending={create.isPending} disabled={!ready} />
      </form>
    </Dialog>
  )
}

function KindCard({ checked, disabled, onChange, title, text, locked }: {
  checked: boolean; disabled: boolean; onChange: () => void; title: string; text: string; locked?: string
}) {
  return (
    <label className={`flex cursor-pointer items-start gap-2.5 rounded-lg border p-3 text-sm transition-colors ${
      checked ? 'border-brand-400 bg-brand-50/60 dark:border-brand-600 dark:bg-brand-950/30' : 'border-gray-200 hover:border-gray-300 dark:border-gray-800'
    } ${disabled ? 'cursor-not-allowed opacity-60' : ''}`}>
      <input type="radio" name="kind" className="mt-0.5 h-4 w-4 text-brand-600" checked={checked} disabled={disabled} onChange={onChange} />
      <span>
        <span className="block font-medium text-gray-900 dark:text-gray-100">{title}</span>
        <span className="block text-xs text-gray-500 dark:text-gray-400">{text}{locked ? ` ${locked}` : ''}</span>
      </span>
    </label>
  )
}
