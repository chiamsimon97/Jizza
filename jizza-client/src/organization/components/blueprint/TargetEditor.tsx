import { Plus, X } from 'lucide-react'
import { fieldClass } from '@/components/ui/SlideOver'
import type { BlueprintField, BlueprintTarget, TargetKind, TargetRow } from '@/organization/blueprintTypes'
import { TARGET_KINDS, type KnownField } from '@/organization/model/blueprint'
import type { OrgPosition, OrgSeat, OrgUnit } from '@/organization/types'
import { Check } from './FieldsEditor'

/** The units, seats and positions a blueprint can name. */
export interface OrgChoices { units: OrgUnit[]; seats: OrgSeat[]; positions: OrgPosition[] }

export const activeUnits = (units: OrgUnit[]) => units.filter(u => u.status === 'active')

const FIELD_FOR: Partial<Record<TargetKind, BlueprintField['type']>> = {
  unit_in_field: 'unit', person_in_field: 'person', manager_of_person_in_field: 'person',
}

const seatLabel = (s: OrgSeat, units: OrgUnit[]) => `${s.title}${units.find(u => u.id === s.unitId) ? `, ${units.find(u => u.id === s.unitId)!.name}` : ''}`

/** Picks one unit; a unit that is gone is said so, and "Choose a unit" is the answer until another is picked. */
export function UnitSelect({ value, onChange, units, label, disabled }: {
  value: string | undefined; onChange: (id: string) => void; units: OrgUnit[]; label: string; disabled?: boolean
}) {
  const active = activeUnits(units)
  const gone = !!value && !active.some(u => u.id === value)
  return (
    <div className="space-y-1">
      <select aria-label={label} className={`${fieldClass} ${gone ? 'border-red-400' : ''}`} disabled={disabled}
        value={gone ? '' : value ?? ''} onChange={e => onChange(e.target.value)}>
        <option value="">Choose a unit</option>
        {active.map(u => <option key={u.id} value={u.id}>{u.name}</option>)}
      </select>
      {gone && <p role="alert" className="text-xs text-red-600 dark:text-red-400">This unit no longer exists. Choose a unit.</p>}
    </div>
  )
}

export function SeatSelect({ value, onChange, seats, units, label, disabled }: {
  value: string | undefined; onChange: (id: string) => void; seats: OrgSeat[]; units: OrgUnit[]; label: string; disabled?: boolean
}) {
  const gone = !!value && !seats.some(s => s.id === value)
  return (
    <div className="space-y-1">
      <select aria-label={label} className={`${fieldClass} ${gone ? 'border-red-400' : ''}`} disabled={disabled}
        value={gone ? '' : value ?? ''} onChange={e => onChange(e.target.value)}>
        <option value="">Choose a seat</option>
        {seats.map(s => <option key={s.id} value={s.id}>{seatLabel(s, units)}</option>)}
      </select>
      {gone && <p role="alert" className="text-xs text-red-600 dark:text-red-400">This seat no longer exists. Choose a seat.</p>}
    </div>
  )
}

/** One routing row's destination: a unit or a seat. */
function Destination({ row, onChange, org, label, disabled }: { row: TargetRow; onChange: (r: TargetRow) => void; org: OrgChoices; label: string; disabled?: boolean }) {
  const toSeat = row.seatId !== undefined
  return (
    <div className="flex min-w-0 flex-1 gap-1.5">
      <select aria-label={`${label} goes to`} className={`${fieldClass} w-24 shrink-0`} disabled={disabled} value={toSeat ? 'seat' : 'unit'}
        onChange={e => onChange(e.target.value === 'seat' ? { value: row.value, seatId: '' } : { value: row.value, unitId: '' })}>
        <option value="unit">Unit</option>
        <option value="seat">Seat</option>
      </select>
      <div className="min-w-0 flex-1">
        {toSeat
          ? <SeatSelect label={`${label} seat`} value={row.seatId} seats={org.seats} units={org.units} disabled={disabled} onChange={id => onChange({ ...row, seatId: id })} />
          : <UnitSelect label={`${label} unit`} value={row.unitId} units={org.units} disabled={disabled} onChange={id => onChange({ ...row, unitId: id })} />}
      </div>
    </div>
  )
}

interface Props {
  value: BlueprintTarget | null
  onChange: (t: BlueprintTarget) => void
  org: OrgChoices
  /** Fields a target can read. */
  fields: KnownField[]
  /** The kinds offered; all seven for a stage, a seat or a unit for a Notify step. */
  kinds?: TargetKind[]
  /** Names the controls ("Target", "Tell"). */
  label?: string
  /** For a Notify step: a unit's head seat only. */
  headOption?: boolean
  readOnly?: boolean
}

/** The target of a stage (spec 2.8): a seat, a unit, the poster's manager, a field of the job, or a routing table. */
export function TargetEditor({ value, onChange, org, fields, kinds, label = 'Target', headOption, readOnly }: Props) {
  const offered = kinds ? TARGET_KINDS.filter(k => kinds.includes(k.value)) : TARGET_KINDS
  const kind = value?.kind
  const need = kind ? FIELD_FOR[kind] : undefined
  const fieldChoices = fields.filter(k => (need ? k.field.type === need : true) && k.field.required)
  const set = (patch: Partial<BlueprintTarget>) => onChange({ ...(value ?? { kind: 'unit' }), ...patch })

  const changeKind = (k: TargetKind) => {
    if (k === 'routing_table') onChange({ kind: k, field: '', rows: [], default: { value: '', unitId: '' } })
    else onChange({ kind: k })
  }

  const rows = value?.rows ?? []
  const setRow = (i: number, r: TargetRow) => set({ rows: rows.map((x, j) => (j === i ? r : x)) })
  const routingField = fields.find(k => k.field.key === value?.field)?.field

  return (
    <div className="space-y-2" role="group" aria-label={label}>
      <select aria-label={`${label}: who it is for`} className={fieldClass} disabled={readOnly} value={kind ?? ''}
        onChange={e => changeKind(e.target.value as TargetKind)}>
        {!kind && <option value="">Choose who it is for</option>}
        {offered.map(k => <option key={k.value} value={k.value}>{k.label}</option>)}
      </select>

      {kind === 'seat' && (
        <SeatSelect label={`${label}: seat`} value={value?.seatId} seats={org.seats} units={org.units} disabled={readOnly} onChange={id => set({ seatId: id })} />
      )}
      {kind === 'unit' && (
        <>
          <UnitSelect label={`${label}: unit`} value={value?.unitId} units={org.units} disabled={readOnly} onChange={id => set({ unitId: id })} />
          <div className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-gray-700 dark:text-gray-300">
            <Check label="and the units below it" checked={!!value?.includeBelow} disabled={readOnly} onChange={v => set({ includeBelow: v || undefined })} />
            {headOption && <Check label="the head seat only" checked={!!value?.headOnly} disabled={readOnly} onChange={v => set({ headOnly: v || undefined })} />}
          </div>
        </>
      )}
      {need && (
        <label className="flex flex-col gap-0.5 text-xs font-medium text-gray-600 dark:text-gray-400">
          {need === 'unit' ? 'Field that holds the unit' : 'Field that holds the person'}
          <select aria-label={`${label}: field`} className={fieldClass} disabled={readOnly} value={value?.field ?? ''} onChange={e => set({ field: e.target.value })}>
            <option value="">Choose a field</option>
            {fieldChoices.map(k => <option key={k.field.key} value={k.field.key}>{k.field.label || k.field.key} ({k.from})</option>)}
          </select>
          {fieldChoices.length === 0 && <span className="font-normal text-gray-500">No required {need} field yet. Add one to the start form or to a stage’s returns.</span>}
        </label>
      )}
      {kind === 'routing_table' && (
        <div className="space-y-2 rounded-lg border border-gray-200 p-2.5 dark:border-gray-700">
          <label className="flex flex-col gap-0.5 text-xs font-medium text-gray-600 dark:text-gray-400">Look at the field
            <select aria-label={`${label}: routing field`} className={fieldClass} disabled={readOnly} value={value?.field ?? ''} onChange={e => set({ field: e.target.value })}>
              <option value="">Choose a field</option>
              {fields.filter(k => k.field.required).map(k => <option key={k.field.key} value={k.field.key}>{k.field.label || k.field.key} ({k.from})</option>)}
            </select>
          </label>
          <p className="text-xs text-gray-500 dark:text-gray-400">The last row that matches wins. The last line is for every other value.</p>
          {rows.map((r, i) => (
            <div key={i} className="flex items-start gap-1.5" role="group" aria-label={`Row ${i + 1}`}>
              {routingField?.type === 'choice' && routingField.choices?.length
                ? (
                  <select aria-label={`Row ${i + 1} value`} className={`${fieldClass} w-28 shrink-0`} disabled={readOnly} value={r.value} onChange={e => setRow(i, { ...r, value: e.target.value })}>
                    <option value="">Value</option>
                    {routingField.choices.map(c => <option key={c} value={c}>{c}</option>)}
                  </select>
                )
                : <input aria-label={`Row ${i + 1} value`} className={`${fieldClass} w-28 shrink-0`} placeholder="Value" disabled={readOnly} value={r.value} onChange={e => setRow(i, { ...r, value: e.target.value })} />}
              <Destination label={`Row ${i + 1}`} row={r} org={org} disabled={readOnly} onChange={x => setRow(i, x)} />
              {!readOnly && (
                <button type="button" aria-label={`Remove row ${i + 1}`} onClick={() => set({ rows: rows.filter((_, j) => j !== i) })}
                  className="mt-2 text-gray-400 hover:text-red-600"><X className="h-4 w-4" /></button>
              )}
            </div>
          ))}
          {!readOnly && (
            <button type="button" onClick={() => set({ rows: [...rows, { value: '', unitId: '' }] })}
              className="inline-flex items-center gap-1.5 text-xs font-medium text-gray-700 hover:text-brand-700 dark:text-gray-300">
              <Plus className="h-3.5 w-3.5" />Add a row
            </button>
          )}
          <div className="flex items-start gap-1.5" role="group" aria-label="Default row">
            <span className="mt-2 w-28 shrink-0 text-xs font-medium text-gray-600 dark:text-gray-400">Everything else</span>
            <Destination label="Default row" row={value?.default ?? { value: '', unitId: '' }} org={org} disabled={readOnly} onChange={x => set({ default: { ...x, value: '' } })} />
          </div>
        </div>
      )}
    </div>
  )
}
