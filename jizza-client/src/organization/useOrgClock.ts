import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { DEFAULT_ESCALATION } from './model/clock'
import { orgKeys } from './queryKeys'
import type { OrgEscalation } from './types'

/** What a clock chip needs from the account: its notice points and the zone its calendar is in. */
export interface ClockContext {
  escalation: OrgEscalation
  orgZone: string | null
  now: number
}

/** A clock that moves on by itself while a page stays open. */
function useNow(everyMs: number) {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const t = window.setInterval(() => setNow(Date.now()), everyMs)
    return () => window.clearInterval(t)
  }, [everyMs])
  return now
}

/** The active account's notice points and time zone, with Jizza's defaults until they are read. */
export function useOrgClock(): ClockContext {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const settings = useQuery({ queryKey: orgKeys.settings(ws), queryFn: organizationApi.settings, retry: false, staleTime: 60_000 })
  const now = useNow(60_000)
  return {
    escalation: { ...DEFAULT_ESCALATION, ...(settings.data?.escalation ?? {}) },
    orgZone: settings.data?.calendar?.tz ?? null,
    now,
  }
}
