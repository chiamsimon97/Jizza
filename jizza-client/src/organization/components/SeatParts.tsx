import { CircleDashed, Crown, Mail, MailCheck, MailWarning, Plane, UserRound } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import { organizationApi } from '@/api/organization'
import { useAuthorization } from '@/auth/useAuthorization'
import { awayLine } from '@/organization/model/away'
import { orgKeys } from '@/organization/queryKeys'
import { Badge } from '@/components/ui/Badge'
import { initials, seatStateLine, type SeatState } from '@/organization/model/chart'
import type { OrgSeat } from '@/organization/types'

/** Initials in a circle, or a dashed circle for a seat nobody holds. */
export function SeatAvatar({ label, vacant, size = 'md' }: { label?: string | null; vacant?: boolean; size?: 'sm' | 'md' }) {
  const box = size === 'sm' ? 'h-7 w-7 text-[11px]' : 'h-9 w-9 text-xs'
  if (vacant || !label) {
    return (
      <span aria-hidden="true"
        className={`grid shrink-0 place-items-center rounded-full border border-dashed border-gray-400 text-gray-400 dark:border-gray-600 dark:text-gray-500 ${box}`}>
        <UserRound className="h-4 w-4" />
      </span>
    )
  }
  return (
    <span aria-hidden="true"
      className={`grid shrink-0 place-items-center rounded-full bg-brand-100 font-semibold text-brand-700 dark:bg-brand-500/20 dark:text-brand-300 ${box}`}>
      {initials(label)}
    </span>
  )
}

/** A person's name with their email under it, always. A name that is only the email shows once. */
export function PersonLine({ name, email }: { name: string | null | undefined; email: string | null | undefined }) {
  const shown = name?.trim() || email || ''
  const showEmail = !!email && email !== shown
  return (
    <span className="min-w-0">
      <span className="block truncate font-medium text-gray-900 dark:text-gray-100">{shown}</span>
      {showEmail && <span className="block truncate text-xs text-gray-500 dark:text-gray-400">{email}</span>}
    </span>
  )
}

const STATE_ICON: Record<Exclude<SeatState, 'filled'>, typeof Mail> = {
  vacant: CircleDashed, planned: Mail, invited: MailCheck, expired: MailWarning,
}

/** What an empty seat is waiting for, as an icon and words together. Nothing for a seat that is filled. */
export function SeatStatus({ seat, state }: { seat: OrgSeat; state: SeatState }) {
  if (state === 'filled') return null
  const Icon = STATE_ICON[state]
  const variant = state === 'expired' ? 'warning' : state === 'invited' ? 'info' : 'default'
  return (
    <Badge variant={variant} className="gap-1">
      <Icon className="h-3 w-3" aria-hidden="true" />{seatStateLine(seat)}
    </Badge>
  )
}

export function HeadBadge() {
  return (
    <Badge variant="default" className="gap-1">
      <Crown className="h-3 w-3" aria-hidden="true" />Head seat
    </Badge>
  )
}

/**
 * "Out of office until 12 Dec, Ravi stands in" on a seat whose holder is away or about to be. A person's own away
 * state is always readable; another's is asked for only when the viewer may manage seats, and a refusal says nothing.
 */
export function AwayBadge({ userId, today, enabled }: { userId: string; today: string; enabled: boolean }) {
  const { data: snapshot } = useAuthorization()
  const ws = snapshot?.activeWorkspace.id
  const away = useQuery({
    queryKey: orgKeys.away(ws, userId), queryFn: () => organizationApi.memberAway(userId), enabled, retry: false, staleTime: 60_000,
  })
  const line = awayLine(away.data, today)
  if (!line) return null
  return (
    <Badge variant="warning" className="gap-1">
      <Plane className="h-3 w-3" aria-hidden="true" />{line}
    </Badge>
  )
}
