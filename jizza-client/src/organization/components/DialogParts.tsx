import { Button } from '@/components/ui/Button'
import { errorText } from '@/organization/useOrgActions'

export function Actions({ onClose, label, pending, disabled }: { onClose: () => void; label: string; pending: boolean; disabled?: boolean }) {
  return (
    <div className="mt-5 flex justify-end gap-2">
      <Button type="button" variant="ghost" size="sm" onClick={onClose}>Cancel</Button>
      <Button type="submit" size="sm" loading={pending} disabled={disabled}>{label}</Button>
    </div>
  )
}

export function Problem({ error }: { error: unknown }) {
  return error ? <p role="alert" className="mt-3 text-sm text-red-500">{errorText(error)}</p> : null
}
