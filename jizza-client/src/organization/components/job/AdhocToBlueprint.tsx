import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import { Workflow } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { Button } from '@/components/ui/Button'
import { fieldClass } from '@/components/ui/SlideOver'
import type { JobView } from '@/organization/jobTypes'
import { orgKeys } from '@/organization/queryKeys'
import { errorText } from '@/organization/useOrgActions'
import type { UnitOption } from './FieldInput'
import { SectionCard } from './parts'

/** A finished ad-hoc job, copied into a draft team blueprint: one stage for each pass. Nothing is published. */
export function AdhocToBlueprint({ view, units }: { view: JobView; units: UnitOption[] }) {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const [name, setName] = useState(`From ${view.number}: ${view.title}`.slice(0, 100))
  const [owner, setOwner] = useState('')
  const make = useMutation({
    mutationFn: () => organizationApi.jobToBlueprint(view.id, { name: name.trim(), ...(owner ? { ownerUnitId: owner } : {}) }),
    onSuccess: detail => {
      void qc.invalidateQueries({ queryKey: orgKeys.blueprintLists(ws) })
      navigate(`/blueprints/${detail.summary.id}`)
    },
  })
  return (
    <SectionCard title="Make this a blueprint" hint="Next time, the same route runs by itself. It opens as a draft for you to check; nothing is published.">
      <form className="space-y-2" onSubmit={e => { e.preventDefault(); if (name.trim()) make.mutate() }}>
        <div className="grid gap-2 sm:grid-cols-2">
          <div className="flex flex-col gap-1">
            <label htmlFor="adhoc-name" className="text-sm font-medium text-gray-700 dark:text-gray-300">Name</label>
            <input id="adhoc-name" className={fieldClass} value={name} maxLength={100} onChange={e => setName(e.target.value)} />
          </div>
          <div className="flex flex-col gap-1">
            <label htmlFor="adhoc-owner" className="text-sm font-medium text-gray-700 dark:text-gray-300">Owned by</label>
            <select id="adhoc-owner" className={fieldClass} value={owner} onChange={e => setOwner(e.target.value)}>
              <option value="">The first team it went to</option>
              {units.map(u => <option key={u.id} value={u.id}>{u.name}</option>)}
            </select>
          </div>
        </div>
        <Button type="submit" size="sm" variant="secondary" disabled={!name.trim()} loading={make.isPending}><Workflow className="h-4 w-4" />Make a draft blueprint</Button>
        {make.error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(make.error)}</p>}
      </form>
    </SectionCard>
  )
}
