import { useMemo } from 'react'
import { useQuery } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { orgKeys } from './queryKeys'
import type { OrgChoices } from './components/blueprint/TargetEditor'
import type { OrgNames } from './model/blueprint'

/**
 * The units, seats and positions of the organization, for the pickers of the designer, and the names to put to
 * the ids a blueprint holds. A person who may not read the org chart still gets the designer: then ids are
 * taken as they are, and no stage is called "choose a unit" by mistake.
 */
export function useOrgChoices() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const tree = useQuery({ queryKey: orgKeys.tree(ws), queryFn: organizationApi.tree, retry: false })
  const org = useMemo<OrgChoices>(() => ({
    units: tree.data?.units ?? [], seats: tree.data?.seats ?? [], positions: tree.data?.positions ?? [],
  }), [tree.data])
  const names = useMemo<OrgNames>(() => {
    if (!tree.data) {
      return { unit: () => ({ name: 'a unit', active: true }), seat: () => ({ title: 'a seat', unitName: null }) }
    }
    const units = new Map(tree.data.units.map(u => [u.id, u]))
    const seats = new Map(tree.data.seats.map(s => [s.id, s]))
    return {
      unit: id => { const u = units.get(id); return u ? { name: u.name, active: u.status === 'active' } : undefined },
      seat: id => { const s = seats.get(id); return s ? { title: s.title, unitName: units.get(s.unitId)?.name ?? null } : undefined },
    }
  }, [tree.data])
  return { org, names, loaded: !!tree.data, tree }
}
