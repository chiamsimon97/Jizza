import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { BriefcaseBusiness, Check } from 'lucide-react'
import { Link } from 'react-router-dom'
import { catoApi, type CatoFormCardData } from '@/api/cato'
import { Button } from '@/components/ui/Button'
import { CatoFields } from '@/cato/CatoFields'
import { bodyOf, missing, startValues, type FormValues } from '@/cato/form'
import { catoKeys } from '@/cato/queryKeys'
import { VIEW_OF_PATH } from '@/cato/nav'
import { errorText } from '@/vita/data'

const read = (key: string): boolean => {
  try { return localStorage.getItem(key) === '1' } catch { return false }
}

/**
 * A Work form Cato put in the chat (pay, or a row the user wanted to fill in themselves): they check
 * it and save it through the Work page's own endpoint with their own session. Nothing is saved
 * until they press Save. A profile card shows only the fields Cato filled in, so Save never clears
 * something already recorded.
 */
export function CatoFormCard({ card }: { card: CatoFormCardData }) {
  const qc = useQueryClient()
  const key = `jizza.catoform.${card.id}`
  const filled = card.single ? card.fields.filter(f => card.values && f.name in card.values) : card.fields
  const shown = filled.length ? filled : card.fields
  const [values, setValues] = useState<FormValues>(() => startValues(shown, card.values))
  const [done, setDone] = useState(() => read(key))
  const save = useMutation({
    mutationFn: () => {
      const body = bodyOf(shown, values)
      if (card.single) return catoApi.saveProfile(body)
      return card.rowId ? catoApi.update(card.path, card.rowId, body) : catoApi.create(card.path, body)
    },
    onSuccess: () => {
      try { localStorage.setItem(key, '1') } catch { /* the card just won't remember after a reload */ }
      setDone(true)
      qc.invalidateQueries({ queryKey: catoKeys.all })
    },
  })
  const needed = missing(shown, values)
  const view = VIEW_OF_PATH[card.path] ?? 'home'

  return (
    <section aria-label={card.title} className="mt-2 flex flex-col gap-3 rounded-xl border border-gray-200 border-l-4 border-l-[rgb(var(--agent-professional))] bg-white p-3 dark:border-gray-700 dark:border-l-[rgb(var(--agent-professional))] dark:bg-gray-900">
      <header className="flex flex-wrap items-center gap-2">
        <BriefcaseBusiness className="h-4 w-4 text-[rgb(var(--agent-professional))]" aria-hidden />
        <h3 className="text-sm font-semibold text-gray-900 dark:text-gray-100">{card.title}</h3>
      </header>
      {card.intro && <p className="text-sm text-gray-600 dark:text-gray-300">{card.intro}</p>}
      {done ? (
        <p role="status" className="flex flex-wrap items-center gap-1.5 text-sm font-medium text-green-700 dark:text-green-400">
          <Check className="h-4 w-4" aria-hidden />Saved to Work.
          <Link to={`/career?view=${view}`} className="font-normal text-brand-600 hover:underline dark:text-brand-300">Open</Link>
        </p>
      ) : (
        <>
          <p className="text-xs text-gray-500 dark:text-gray-400">Not saved yet. Check it, then press Save.</p>
          <CatoFields fields={shown} values={values} onChange={(n, v) => setValues(prev => ({ ...prev, [n]: v }))} />
          <div className="flex flex-wrap items-center gap-2">
            <Button size="sm" loading={save.isPending} disabled={needed.length > 0} onClick={() => save.mutate()}>Save</Button>
            {needed.length > 0 && <span className="text-xs text-gray-500 dark:text-gray-400">Still needed: {needed.join(', ')}</span>}
          </div>
          {save.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(save.error, 'Could not save. Check the values and try again.')}</p>}
        </>
      )}
    </section>
  )
}
