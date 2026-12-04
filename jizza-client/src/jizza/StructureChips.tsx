import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'
import { Check, Undo2 } from 'lucide-react'
import { structuresApi, type StructureChip } from '@/api/structures'

/**
 * "Saved to Cato · Certifications: AWS Solutions Architect": facts from the user's message that
 * went straight into an agent's record, each with Undo and a link to where it now lives.
 */
export function StructureChips({ chips }: { chips: StructureChip[] }) {
  if (!chips.length) return null
  return (
    <div className="mt-2 flex flex-col gap-1.5" data-testid="structure-chips">
      {chips.map(chip => <Chip key={chip.token} chip={chip} />)}
    </div>
  )
}

function Chip({ chip }: { chip: StructureChip }) {
  const qc = useQueryClient()
  const [state, setState] = useState<'idle' | 'busy' | 'undone' | 'error'>('idle')
  const [error, setError] = useState('')
  const undo = async () => {
    setState('busy')
    try {
      await structuresApi.undo(chip.token)
      setState('undone')
      void qc.invalidateQueries({ queryKey: [chip.agentKey === 'professional' ? 'cato' : chip.agentKey] })
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not undo it')
      setState('error')
    }
  }
  const verb = chip.status === 'updated' ? 'Updated in' : 'Saved to'
  return (
    <div className="inline-flex max-w-full flex-wrap items-center gap-x-2 gap-y-1 self-start rounded-lg border border-brand-200 bg-brand-50/60 px-2.5 py-1.5 text-xs text-gray-700 dark:border-brand-800 dark:bg-brand-900/20 dark:text-gray-200">
      <Check className="h-3.5 w-3.5 shrink-0 text-brand-600 dark:text-brand-300" aria-hidden />
      <span className={state === 'undone' ? 'line-through opacity-60' : ''}>
        {verb} {chip.agentName} · {chip.summary}
      </span>
      {state === 'undone' ? (
        <span className="font-medium text-gray-500">Undone</span>
      ) : (
        <>
          <button type="button" onClick={undo} disabled={state === 'busy'}
            className="inline-flex items-center gap-1 font-medium text-brand-700 hover:underline disabled:opacity-50 dark:text-brand-300">
            <Undo2 className="h-3 w-3" aria-hidden /> Undo
          </button>
          {chip.screen && (
            <Link to={chip.screen} className="font-medium text-brand-700 hover:underline dark:text-brand-300">Open</Link>
          )}
        </>
      )}
      {state === 'error' && <span className="w-full text-red-600 dark:text-red-400">{error}</span>}
    </div>
  )
}
