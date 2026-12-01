import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { Dialog } from '@/components/ui/Dialog'
import { fieldClass } from '@/components/ui/SlideOver'
import { Spinner } from '@/components/ui/Spinner'
import { orgKeys } from '@/organization/queryKeys'
import { Problem } from './DialogParts'

export const NOTE_MAX = 1000

/** Notes pinned to a unit ("Releases freeze on the 25th"). People write them; agents may read them, and nothing learns from them. */
export function UnitNotesDialog({ unitId, unitName, onClose }: { unitId: string; unitName: string; onClose: () => void }) {
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const key = orgKeys.unitNotes(ws, unitId)
  const page = useQuery({ queryKey: key, queryFn: () => organizationApi.unitNotes(unitId), retry: false })
  const [body, setBody] = useState('')
  const refresh = () => void qc.invalidateQueries({ queryKey: key })
  const add = useMutation({ mutationFn: () => organizationApi.addUnitNote(unitId, body.trim()), onSuccess: () => { setBody(''); refresh() } })
  const remove = useMutation({ mutationFn: (id: string) => organizationApi.deleteUnitNote(unitId, id), onSuccess: refresh })
  const tooLong = body.trim().length > NOTE_MAX

  return (
    <Dialog open title={`Notes on ${unitName}`} onClose={onClose}>
      {page.isPending && <div className="flex justify-center py-6" role="status"><Spinner /><span className="sr-only">Loading notes</span></div>}
      {page.isError && <p role="alert" className="text-sm text-red-600 dark:text-red-400">You can read the notes of a unit you sit in or oversee.</p>}
      {page.data && (
        <div className="space-y-3">
          <p className="text-xs text-gray-500 dark:text-gray-400">Short facts about how this unit works. Jizza’s agents may read them when you ask them to help with work; they are never learned or remembered.</p>
          {page.data.notes.length === 0 && <p className="text-sm text-gray-600 dark:text-gray-400">No notes yet.</p>}
          <ul className="space-y-2">
            {page.data.notes.map(n => (
              <li key={n.id} className="flex items-start gap-2 rounded-lg border border-gray-200 p-2 text-sm dark:border-gray-700">
                <div className="min-w-0 flex-1">
                  <p className="whitespace-pre-wrap break-words text-gray-900 dark:text-gray-100">{n.body}</p>
                  <p className="text-xs text-gray-500 dark:text-gray-400">{n.authorName ?? 'Someone'} · {new Date(n.createdAt).toLocaleDateString()}</p>
                </div>
                {n.canDelete && <Button size="sm" variant="ghost" aria-label="Remove this note" loading={remove.isPending && remove.variables === n.id} onClick={() => remove.mutate(n.id)}>Remove</Button>}
              </li>
            ))}
          </ul>
          {page.data.canWrite && (
            <form className="space-y-2" onSubmit={e => { e.preventDefault(); if (body.trim() && !tooLong) add.mutate() }}>
              <label htmlFor="unit-note" className="text-sm font-medium text-gray-700 dark:text-gray-300">Add a note</label>
              <textarea id="unit-note" rows={3} className={fieldClass} value={body} onChange={e => setBody(e.target.value)} />
              <p className={`text-xs ${tooLong ? 'text-red-600 dark:text-red-400' : 'text-gray-500 dark:text-gray-400'}`}>{body.trim().length} of {NOTE_MAX}</p>
              <Button type="submit" size="sm" disabled={!body.trim() || tooLong} loading={add.isPending}>Add note</Button>
            </form>
          )}
          <Problem error={add.error ?? remove.error} />
          <div className="flex justify-end"><Button size="sm" variant="ghost" onClick={onClose}>Close</Button></div>
        </div>
      )}
    </Dialog>
  )
}
