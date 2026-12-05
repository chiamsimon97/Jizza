import { useQuery } from '@tanstack/react-query'
import { catoApi } from '@/api/cato'
import type { AgentDto } from '@/types'
import { catoKeys } from './queryKeys'

/** Cato is the built-in agent with this key; its name is the user's to change, the key is not. */
export const PROFESSIONAL_AGENT_KEY = 'professional'

/**
 * Whether the Work page is on: only for Cato, and only while the server's professional switch is
 * on. A switched-off server answers 404, which simply means "no page"; it is not retried.
 */
export function useWorkEnabled(agent: Pick<AgentDto, 'key'> | undefined): boolean {
  const isCato = agent?.key === PROFESSIONAL_AGENT_KEY
  const { data } = useQuery({
    queryKey: catoKeys.status,
    queryFn: catoApi.status,
    enabled: isCato,
    retry: false,
    staleTime: 5 * 60_000,
  })
  return isCato && data?.enabled === true
}
