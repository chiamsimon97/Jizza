import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Pencil, Trash2 } from 'lucide-react'
import { SlideOver } from '@/components/ui/SlideOver'
import { Button } from '@/components/ui/Button'
import { Spinner } from '@/components/ui/Spinner'
import { daysApi, type DayNote } from '@/api/days'

const KEY = ['memory', 'days']

/**
 * G7: Memory › Days. Each night Jizza writes a few lines about the day: what you asked, what ran,
 * what you decided. Jizza is reminded of the latest two. An entry you edit is never rewritten.
 */
export function DaysPanel({ open, onClose }: { open: boolean; onClose: () => void }) {
  const qc = useQueryClient()
  const { data, isLoading } = useQuery({ queryKey: KEY, queryFn: () => daysApi.list(), enabled: open })
  const [note, setNote] = useState<string | null>(null)
  const write = useMutation({
    mutationFn: () => daysApi.writeToday(),
    onSuccess: r => { setNote(r.day ? null : 'Nothing has happened today yet.'); void qc.invalidateQueries({ queryKey: KEY }) },
  })
  return (
    <SlideOver open={open} onClose={onClose} title="Days" description="A few lines about each day, written each night. Jizza is reminded of the latest two.">
      <div className="mb-4 flex items-center gap-3">
        <Button size="sm" variant="secondary" loading={write.isPending} onClick={() => write.mutate()}>Write today so far</Button>
        {note && <span role="status" className="text-xs text-gray-500">{note}</span>}
      </div>
      {isLoading && <div className="flex justify-center py-8"><Spinner /></div>}
      {data && data.length === 0 && <p className="text-sm text-gray-500">No days yet. The first one is written tonight.</p>}
      <ul className="space-y-4">
        {data?.map(d => <DayItem key={d.id} day={d} />)}
      </ul>
    </SlideOver>
  )
}

function DayItem({ day }: { day: DayNote }) {
  const qc = useQueryClient()
  const [editing, setEditing] = useState(false)
  const [text, setText] = useState(day.text)
  const done = () => void qc.invalidateQueries({ queryKey: KEY })
  const save = useMutation({ mutationFn: () => daysApi.edit(day.id, text), onSuccess: () => { setEditing(false); done() } })
  const remove = useMutation({ mutationFn: () => daysApi.remove(day.id), onSuccess: done })
  const label = new Date(`${day.day}T12:00:00`).toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'long' })
  return (
    <li className="rounded-xl border border-gray-200 p-3 dark:border-gray-800">
      <div className="mb-1 flex items-center gap-2">
        <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{label}</h3>
        {day.edited && <span className="text-xs text-gray-400">edited by you</span>}
        <span className="ml-auto flex gap-1">
          <Button size="sm" variant="ghost" aria-label={`Edit ${label}`} onClick={() => setEditing(e => !e)}><Pencil className="h-3.5 w-3.5" /></Button>
          <Button size="sm" variant="ghost" aria-label={`Delete ${label}`} loading={remove.isPending} onClick={() => remove.mutate()}><Trash2 className="h-3.5 w-3.5" /></Button>
        </span>
      </div>
      {editing ? (
        <div className="space-y-2">
          <textarea aria-label={`Entry for ${label}`} rows={5} value={text} onChange={e => setText(e.target.value)}
            className="w-full rounded-lg border border-gray-300 bg-white px-3 py-2 text-sm dark:border-gray-700 dark:bg-gray-900" />
          {save.error && <p role="alert" className="text-xs text-red-600">{(save.error as Error).message}</p>}
          <Button size="sm" loading={save.isPending} onClick={() => save.mutate()}>Save</Button>
        </div>
      ) : (
        <p className="whitespace-pre-line text-sm text-gray-700 dark:text-gray-300">{day.text}</p>
      )}
    </li>
  )
}
