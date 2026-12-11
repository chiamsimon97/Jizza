import { useQuery } from '@tanstack/react-query'
import { LayoutTemplate } from 'lucide-react'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { LoadError } from '@/components/ui/EmptyState'
import { PageHeader } from '@/components/ui/PageHeader'
import { Spinner } from '@/components/ui/Spinner'
import { ImportCard } from '@/organization/components/templates/ImportCard'
import { PackCard } from '@/organization/components/templates/PackCard'
import { orgKeys } from '@/organization/queryKeys'

/** Blueprints > Templates (spec 7.10): the two packs, and for an Organization account the people import. */
export function Templates() {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const q = useQuery({ queryKey: orgKeys.templates(ws), queryFn: organizationApi.templates, retry: false })

  if (q.isError) return <div className="page"><LoadError what="the templates" onRetry={() => void q.refetch()} /></div>
  if (q.isPending) return <div className="page flex justify-center py-16" role="status"><Spinner /><span className="sr-only">Loading templates</span></div>

  const listing = q.data
  return (
    <div className="page space-y-4">
      <PageHeader icon={LayoutTemplate} title="Ready-made blueprints" description="Start from a ready-made set of teams, job titles and blueprints, and change anything after. Nobody is invited or told." />
      <div className="grid gap-4 lg:grid-cols-2">
        {/* Only the packs this account can install; a greyed-out pack for another plan is just noise. */}
        {(listing.packs.some(p => p.fitsThisAccount) ? listing.packs.filter(p => p.fitsThisAccount) : listing.packs)
          .map(p => <PackCard key={p.key} pack={p} listing={listing} />)}
      </div>
      {listing.accountPlan === 'organization'
        ? <ImportCard />
        : <p className="text-sm text-gray-600 dark:text-gray-400">A family assigns people one at a time, from the org chart.</p>}
    </div>
  )
}
