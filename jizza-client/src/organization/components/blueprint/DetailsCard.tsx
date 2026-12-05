import { fieldClass } from '@/components/ui/SlideOver'
import type { StartRule } from '@/organization/blueprintTypes'
import { Check } from './FieldsEditor'
import { PickList } from './StepPanel'
import { activeUnits, type OrgChoices } from './TargetEditor'

export interface BlueprintDetails {
  name: string
  description: string
  numberPrefix: string
  startRule: StartRule
  allowConfidential: boolean
}

export const PREFIX_OK = /^[A-Z][A-Z0-9]{1,7}$/
export const emptyStartRule = (): StartRule => ({ positions: [], units: [], everyoneInScope: false })

/** Who may start a blueprint: everyone who may post jobs, or the people in the chosen positions and units. */
export function StartRuleEditor({ value, onChange, org, readOnly }: { value: StartRule; onChange: (r: StartRule) => void; org: OrgChoices; readOnly?: boolean }) {
  const some = !value.everyoneInScope
  const radio = 'mt-0.5 h-4 w-4 border-gray-300 text-brand-600 focus:ring-brand-500'
  return (
    <div className="space-y-2" role="group" aria-label="Who can start">
      <label className="flex items-start gap-2 text-sm text-gray-800 dark:text-gray-200">
        <input type="radio" className={radio} checked={value.everyoneInScope} disabled={readOnly} onChange={() => onChange({ ...value, everyoneInScope: true })} />
        <span>Everyone who may post jobs<span className="block text-xs text-gray-500 dark:text-gray-400">Anyone whose job title allows posting jobs.</span></span>
      </label>
      <label className="flex items-start gap-2 text-sm text-gray-800 dark:text-gray-200">
        <input type="radio" className={radio} checked={some} disabled={readOnly} onChange={() => onChange({ ...value, everyoneInScope: false })} />
        <span>Only some job titles or teams</span>
      </label>
      {some && (
        <div className="ml-6 grid gap-3 rounded-lg border border-gray-200 p-3 dark:border-gray-800 sm:grid-cols-2">
          <div>
            <p className="mb-1 text-xs font-medium text-gray-600 dark:text-gray-400">These job titles</p>
            <PickList label="Start job titles" options={org.positions.filter(p => p.status === 'active').map(p => ({ id: p.id, label: p.name }))} chosen={value.positions}
              readOnly={readOnly} empty="There are no job titles yet." onChange={positions => onChange({ ...value, positions })} />
          </div>
          <div>
            <p className="mb-1 text-xs font-medium text-gray-600 dark:text-gray-400">Anyone in these teams</p>
            <PickList label="Start teams" options={activeUnits(org.units).map(u => ({ id: u.id, label: u.name }))} chosen={value.units}
              readOnly={readOnly} empty="There are no teams yet." onChange={units => onChange({ ...value, units })} />
          </div>
          {value.positions.length === 0 && value.units.length === 0 && (
            <p className="text-xs text-warn sm:col-span-2">Pick at least one job title or team. Until then, only the Owner can start it.</p>
          )}
        </div>
      )}
    </div>
  )
}

/** The details of a blueprint: its name, what it is for, the job number prefix, who may start it, and whether jobs may be confidential. */
export function DetailsCard({ value, onChange, org, readOnly }: { value: BlueprintDetails; onChange: (d: BlueprintDetails) => void; org: OrgChoices; readOnly?: boolean }) {
  const prefixBad = !PREFIX_OK.test(value.numberPrefix)
  const nameBad = !value.name.trim()
  return (
    <section aria-label="Details" className="space-y-3 rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
      <h2 className="font-semibold text-gray-900 dark:text-gray-100">Details</h2>
      <div className="grid gap-3 sm:grid-cols-2">
        <label className="flex flex-col gap-1 text-sm font-medium text-gray-700 dark:text-gray-300">Name
          <input className={`${fieldClass} ${nameBad ? 'border-red-400' : ''}`} value={value.name} disabled={readOnly} maxLength={80}
            onChange={e => onChange({ ...value, name: e.target.value })} />
          {nameBad && <span role="alert" className="text-xs font-normal text-red-500">A blueprint needs a name. Until it has one, the old name is kept.</span>}
        </label>
        <label className="flex flex-col gap-1 text-sm font-medium text-gray-700 dark:text-gray-300">Job number prefix
          <input className={`${fieldClass} font-mono ${prefixBad ? 'border-red-400' : ''}`} value={value.numberPrefix} disabled={readOnly} maxLength={8}
            onChange={e => onChange({ ...value, numberPrefix: e.target.value.toUpperCase() })} />
          <span className={`text-xs font-normal ${prefixBad ? 'text-red-500' : 'text-gray-400'}`}>
            {prefixBad ? 'Two to eight capital letters or digits, starting with a letter. Until it is right, the old prefix is kept.' : `Jobs are numbered ${value.numberPrefix}-1, ${value.numberPrefix}-2 and so on.`}
          </span>
        </label>
      </div>
      <label className="flex flex-col gap-1 text-sm font-medium text-gray-700 dark:text-gray-300">What it is for
        <textarea className={fieldClass} rows={2} value={value.description} disabled={readOnly} maxLength={500}
          onChange={e => onChange({ ...value, description: e.target.value })} />
      </label>
      <div>
        <h3 className="mb-1 text-sm font-medium text-gray-700 dark:text-gray-300">Who can start it</h3>
        <StartRuleEditor value={value.startRule} onChange={startRule => onChange({ ...value, startRule })} org={org} readOnly={readOnly} />
      </div>
      <Check label="Jobs may be confidential" checked={value.allowConfidential} disabled={readOnly} onChange={v => onChange({ ...value, allowConfidential: v })} />
    </section>
  )
}
