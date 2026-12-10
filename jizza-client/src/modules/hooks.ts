import { useQuery } from '@tanstack/react-query'
import { modulesApi } from '@/api/modules'

export const moduleKeys = {
  status: ['modules', 'status'] as const,
  list: (agentId?: string) => ['modules', 'list', agentId ?? 'all'] as const,
  all: ['modules'] as const,
  page: (id: string, slug: string) => ['modules', 'page', id, slug] as const,
  versions: (id: string, slug: string) => ['modules', 'versions', id, slug] as const,
  reviews: ['modules', 'reviews'] as const,
  sources: ['modules', 'sources'] as const,
  recordTypes: ['record-types'] as const,
  rows: (id: string) => ['record-types', id, 'rows'] as const,
}

/** Whether this server has pages switched on (JIZZA_MODULES_ENABLED). Off answers 404: no pages, no retry. */
export function useModulesEnabled(ask = true): boolean {
  const { data } = useQuery({ queryKey: moduleKeys.status, queryFn: modulesApi.status, enabled: ask, retry: false, staleTime: 5 * 60_000 })
  return data?.enabled === true
}

export const pageLink = (moduleId: string, slug: string) => `/pages/${moduleId}/${encodeURIComponent(slug)}`
export const builderLink = (moduleId: string, slug: string) => `${pageLink(moduleId, slug)}/edit`
