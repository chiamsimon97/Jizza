import { useMemo, useState } from 'react'
import { Save, Send } from 'lucide-react'
import { Button } from '@/components/ui/Button'
import type { JobField } from '@/organization/jobTypes'
import { initialValues, missingRequired, toPayload, validate, type FormValues } from '@/organization/model/returns'
import { FieldInput, type UnitOption } from './FieldInput'

/**
 * The returns form of a stage (spec 2.7): the fields the stage must hand back. Hand back stays off until every
 * required one is filled and nothing filled is wrong; a draft can be saved at any point. What is typed is kept
 * when the stage changes under the person, so a refused hand-back loses nothing.
 */
export function ReturnsForm({ fields, saved, busy, onSaveDraft, onHandBack, units, idPrefix = 'returns', canSaveDraft = true, canHandBack = true, handBackLabel = 'Hand back' }: {
  fields: JobField[]
  /** The draft the server holds, or what was handed back before. */
  saved: Record<string, unknown> | null
  busy: boolean
  onSaveDraft: (returns: Record<string, unknown>) => void
  onHandBack: (returns: Record<string, unknown>) => void
  units?: UnitOption[]
  idPrefix?: string
  canSaveDraft?: boolean
  canHandBack?: boolean
  handBackLabel?: string
}) {
  const [values, setValues] = useState<FormValues>(() => initialValues(fields, saved))
  const errors = useMemo(() => validate(fields, values, false), [fields, values])
  const missing = useMemo(() => missingRequired(fields, values), [fields, values])
  const ready = missing.length === 0 && Object.keys(errors).length === 0
  const payload = () => toPayload(fields, values, saved)

  if (fields.length === 0) {
    return (
      <div className="space-y-2">
        <p className="text-sm text-gray-600 dark:text-gray-400">This stage has nothing to fill in. Hand it back when the work is done.</p>
        {canHandBack && <Button size="sm" loading={busy} onClick={() => onHandBack({})}><Send className="h-4 w-4" />{handBackLabel}</Button>}
      </div>
    )
  }
  return (
    <form className="space-y-3" onSubmit={e => { e.preventDefault(); if (ready && canHandBack) onHandBack(payload()) }} aria-label="What to hand back">
      {fields.map(f => (
        <FieldInput key={f.key} field={f} idPrefix={idPrefix} value={values[f.key] ?? ''} error={errors[f.key]} units={units}
          onChange={v => setValues(prev => ({ ...prev, [f.key]: v }))} />
      ))}
      {!ready && canHandBack && (
        <p role="note" className="text-xs text-gray-600 dark:text-gray-400">
          {handBackLabel} stays off until every required return is filled{missing.length > 0 ? `: ${missing.map(f => f.label).join(', ')}` : ''}.
        </p>
      )}
      <div className="flex flex-wrap gap-2">
        {canHandBack && <Button type="submit" size="sm" disabled={!ready} loading={busy}><Send className="h-4 w-4" />{handBackLabel}</Button>}
        {canSaveDraft && (
          <Button type="button" size="sm" variant="secondary" disabled={busy || Object.keys(errors).length > 0} onClick={() => onSaveDraft(payload())}>
            <Save className="h-4 w-4" />Save draft
          </Button>
        )}
      </div>
    </form>
  )
}
