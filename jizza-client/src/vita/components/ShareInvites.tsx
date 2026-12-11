import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { vitaApi } from '@/api/vita'
import { Button } from '@/components/ui/Button'
import { accessWords } from '../share'
import { errorText } from '../data'
import { vitaKeys } from '../queryKeys'

/**
 * Records a Family member shared with the caller, waiting for the caller's yes (JZ-34). A share
 * gives nothing until it is accepted; declining ends it.
 */
export function ShareInvites() {
  const qc = useQueryClient()
  const invites = useQuery({ queryKey: vitaKeys.shareInvites, queryFn: vitaApi.shareInvites, retry: false })
  const done = () => {
    qc.invalidateQueries({ queryKey: vitaKeys.shareInvites })
    qc.invalidateQueries({ queryKey: vitaKeys.sharedWithMe })
  }
  const accept = useMutation({ mutationFn: vitaApi.acceptShare, onSuccess: done })
  const decline = useMutation({ mutationFn: vitaApi.declineShare, onSuccess: done })
  const list = invites.data ?? []
  if (!list.length) return null
  const error = accept.error ?? decline.error
  return (
    <section aria-label="Records shared with you" className="flex flex-col gap-2 rounded-xl border border-sky-200 bg-sky-50 p-3 dark:border-sky-900 dark:bg-sky-950/30">
      {list.map(i => (
        <div key={i.personId} className="flex flex-wrap items-center gap-2">
          <p className="min-w-0 flex-1 text-sm text-gray-800 dark:text-gray-100">
            {i.asSelf
              ? <>{i.managerEmail ?? 'A Family member'} wants to link you to the record <b>{i.personName}</b> as yourself. You could {accessWords(i.sections)}.</>
              : <>{i.managerEmail ?? 'A Family member'} shared <b>{i.personName}</b>’s health record with you. You could {accessWords(i.sections)}.</>}
          </p>
          <Button size="sm" onClick={() => accept.mutate(i.personId)} loading={accept.isPending && accept.variables === i.personId}>Accept</Button>
          <Button size="sm" variant="ghost" onClick={() => decline.mutate(i.personId)} loading={decline.isPending && decline.variables === i.personId}>Decline</Button>
        </div>
      ))}
      {error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{errorText(error, 'Could not answer that share.')}</p>}
    </section>
  )
}
